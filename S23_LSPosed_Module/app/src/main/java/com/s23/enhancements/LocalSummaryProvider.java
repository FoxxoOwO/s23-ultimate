package com.s23.enhancements;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import androidx.core.content.FileProvider;

import com.s23.enhancements.ui.PdBypassController;

import com.s23.enhancements.ui.PdBypassController;

import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizer;
import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizerResult;
import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizer.TextSummarizerOptions;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * EXPERIMENTAL on-device summarization backend.
 *
 * Runs in the module app process (not in hooked hosts) so the 200M MediaPipe model and its ~200-350 MB
 * RAM stay isolated. Hooks call summarize() through ContentResolver.call(), i.e. a synchronous Binder
 * call that starts this provider on demand.
 */
public final class LocalSummaryProvider extends ContentProvider {

    private static final String TAG = "S23Enhancer";
    public static final String AUTHORITY = "com.s23.enhancements.localsummary";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);

    public static final String MODEL_NAME = "summarization_quant_200m_2modes.litertlm";
    public static final long MODEL_SIZE = 117_587_968L;
    public static final String MODEL_URL =
            "https://huggingface.co/litert-community/MediaPipe-TextSummarizer-200M/resolve/main/"
                    + MODEL_NAME;
    public static final String MODEL_SHA256 =
            "8b2d4ef09236adb9ead3127325526ba1aa5a59feb7c5de2d3f5958f27479de59";

    public static final String METHOD_SUMMARIZE_AI = "summarize_ai";
    /** AI completion with a caller-supplied system prompt (e.g. Settings search ranking). */
    public static final String METHOD_AI_COMPLETE = "ai_complete";
    public static final String METHOD_PUT_SCS = "put_scs";
    public static final String METHOD_GET_SCS = "get_scs";
    public static final String METHOD_SHARE_APK = "share_apk";
    public static final String METHOD_ADD_APPLOCK = "add_applock";
    public static final String METHOD_REMOVE_APPLOCK_NONCE = "remove_applock_nonce";
    public static final String METHOD_POWER_MENU = "power_menu";
    public static final String METHOD_PD_STATE = "pd_state";
    public static final String ARG_ACTION = "action";
    public static final String ARG_ACTIVE = "active";
    public static final String RES_NONCE = "nonce";
    public static final String ARG_SCS_JSON = "scs_json";
    public static final String ARG_PACKAGE = "package";
    public static final String RES_SCS_AT = "scs_at";
    public static final String RES_URIS = "uris";
    public static final String RES_MIME = "mime";
    public static final String MIME_APK = "application/vnd.android.package-archive";
    public static final String MIME_APKS = "application/octet-stream";
    public static final String ARG_TEXT = "text";
    public static final String ARG_PROMPT = "prompt";
    public static final String ARG_RESULT_RECEIVER = "result_receiver";
    public static final String RES_OK = "ok";
    public static final String RES_ASYNC = "async";
    public static final String RES_SUMMARY = "summary";
    public static final String RES_ERROR = "error";

    // Separate bounded pools: the slow local model must not starve AI requests (and vice
    // versa), and neither queue may grow without bound behind a hung worker.
    private final ExecutorService localExecutor = boundedPool(1, 4, "s23enh-local");
    private final ExecutorService aiExecutor = boundedPool(2, 8, "s23enh-ai");
    private volatile TextSummarizer summarizer;

    private static ExecutorService boundedPool(int threads, int queueCapacity, String prefix) {
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, prefix);
            t.setDaemon(true);
            return t;
        };
        return new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity), factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    /** Notes SCS identity (incl. a live Samsung Account token) is process-local to this provider
     * instead of sitting in world-readable Settings.Global. */
    private volatile String mScsJson;
    private volatile long mScsAt;

    // ------------------------------------------------------------ consumer API

    /** Called from hooked processes. Returns the summary or null. */
    public static String summarize(Context ctx, String text) {
        if (ctx == null || text == null || text.isEmpty()) return null;
        try {
            Bundle extras = new Bundle();
            extras.putString("text", text);
            Bundle result = ctx.getContentResolver().call(URI, "summarize", null, extras);
            // Never log Bundle.toString(): it contains the generated summary of the user's
            // private notes/notifications. Log only the status and a character count.
            String logSummary = result == null ? null : result.getString("summary");
            Log.i(TAG, "Local summary call -> " + (logSummary == null ? "no summary"
                    : "ok (" + logSummary.length() + " chars)"));
            if (result == null) return null;
            String error = result.getString("error");
            if (error != null) {
                Log.w(TAG, "Local summary error: " + error);
                return null;
            }
            String summary = result.getString("summary");
            return summary == null || summary.isEmpty() ? null : summary;
        } catch (Throwable t) {
            Log.w(TAG, "Local summary call failed: " + t.getMessage());
            return null;
        }
    }

    /** Outcome of an AI API call: ok=false carries the error text for the self-test row. */
    public static final class AiResult {
        public final boolean ok;
        public final String text;

        AiResult(boolean ok, String text) {
            this.ok = ok;
            this.text = text;
        }
    }

    private static ResultReceiver createLatchReceiver(
            java.util.concurrent.CountDownLatch latch, boolean[] okResult, String[] out) {
        return new ResultReceiver(null) {
            @Override
            protected void onReceiveResult(int code, Bundle data) {
                if (data != null) {
                    okResult[0] = data.getBoolean(RES_OK, false);
                    out[0] = okResult[0] ? data.getString(RES_SUMMARY) : data.getString(RES_ERROR);
                }
                latch.countDown();
            }
        };
    }

    /** Same call as summarizeAi(), but also exposes the error message. */
    public static AiResult summarizeAiDetailed(Context ctx, String text) {
        if (ctx == null || text == null || text.isEmpty()) {
            return new AiResult(false, "no text");
        }
        try {
            final java.util.concurrent.CountDownLatch latch =
                    new java.util.concurrent.CountDownLatch(1);
            final String[] out = new String[1];
            final boolean[] okResult = new boolean[1];
            ResultReceiver receiver = createLatchReceiver(latch, okResult, out);
            Bundle extras = new Bundle();
            extras.putString(ARG_TEXT, text);
            extras.putParcelable(ARG_RESULT_RECEIVER, receiver);
            Bundle ack = ctx.getContentResolver().call(URI, METHOD_SUMMARIZE_AI, null, extras);
            Log.i(TAG, "AI API call -> " + (ack == null ? "null" : ack.toString()));
            if (ack != null && ack.getBoolean(RES_OK, false)) {
                if (!latch.await(45, java.util.concurrent.TimeUnit.SECONDS)) {
                    return new AiResult(false, "timeout");
                }
                if (!okResult[0]) {
                    Log.w(TAG, "AI API summary rejected: " + out[0]);
                    return new AiResult(false, out[0]);
                }
                return new AiResult(true, out[0]);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AI API call failed: " + t);
            return new AiResult(false, String.valueOf(t.getMessage()));
        }
        return new AiResult(false, "no response");
    }

    /** Hooks use this: never return an error string as if it were a summary. */
    public static String summarizeAi(Context ctx, String text) {
        AiResult r = summarizeAiDetailed(ctx, text);
        return r.ok ? r.text : null;
    }

    /** Same receiver handshake as summarizeAiDetailed(), but with a custom system prompt. */
    public static AiResult aiCompleteDetailed(Context ctx, String prompt, String text) {
        if (ctx == null || text == null || text.isEmpty()) {
            return new AiResult(false, "no text");
        }
        try {
            final java.util.concurrent.CountDownLatch latch =
                    new java.util.concurrent.CountDownLatch(1);
            final String[] out = new String[1];
            final boolean[] okResult = new boolean[1];
            ResultReceiver receiver = createLatchReceiver(latch, okResult, out);
            Bundle extras = new Bundle();
            extras.putString(ARG_TEXT, text);
            extras.putString(ARG_PROMPT, prompt);
            extras.putParcelable(ARG_RESULT_RECEIVER, receiver);
            Bundle ack = ctx.getContentResolver().call(URI, METHOD_AI_COMPLETE, null, extras);
            Log.i(TAG, "AI complete call -> " + (ack == null ? "null" : ack.toString()));
            if (ack != null && ack.getBoolean(RES_OK, false)) {
                if (!latch.await(45, java.util.concurrent.TimeUnit.SECONDS)) {
                    return new AiResult(false, "timeout");
                }
                if (!okResult[0]) {
                    Log.w(TAG, "AI complete rejected: " + out[0]);
                    return new AiResult(false, out[0]);
                }
                return new AiResult(true, out[0]);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AI complete call failed: " + t);
            return new AiResult(false, String.valueOf(t.getMessage()));
        }
        return new AiResult(false, "no response");
    }

    /** Hooks use this: never return an error string as if it were a completion. */
    public static String aiComplete(Context ctx, String prompt, String text) {
        AiResult r = aiCompleteDetailed(ctx, prompt, text);
        return r.ok ? r.text : null;
    }

    public static boolean isEnabled(Context ctx) {
        return SummaryBackend.is(ctx, SummaryBackend.LOCAL);
    }

    /** Model lives in the module app's filesDir, not in the hooked host's filesDir. Resolve it
     * from a real context so work-profile users (user 10, 11, …) are not silently broken. */
    private static String modelPath(Context ctx) {
        File files = ctx != null ? ctx.getFilesDir() : null;
        if (files == null) files = new File("/data/user/0/com.s23.enhancements/files");
        return new File(files, MODEL_NAME).getAbsolutePath();
    }

    private static boolean modelFileExists(Context ctx) {
        File f = new File(modelPath(ctx));
        return f.isFile() && f.length() == MODEL_SIZE;
    }

    /** From a hooked host process we cannot stat another app's data dir, so ask our provider. */
    public static boolean modelAvailable(Context ctx) {
        if (ctx != null && "com.s23.enhancements".equals(ctx.getPackageName())) {
            return modelFileExists(ctx);
        }
        try {
            Bundle b = ctx.getContentResolver().call(URI, "status", null, null);
            return b != null && b.getBoolean("available", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------ provider

    @Override
    public boolean onCreate() {
        Log.i(TAG, "LocalSummaryProvider created");
        return true;
    }

    /** Only system_server, this app, My Files, Notes and Settings may use the bridge. */
    private boolean callerAllowed(String method) {
        int uid = Binder.getCallingUid();
        PackageManager pm = getContext().getPackageManager();
        return callerAllowed(method, uid, Process.myUid(), pkg -> uidMatchesPackage(pm, pkg, uid));
    }

    /** Pure method-scoped allowlist decision; {@link #callerAllowed(String)} supplies the real caller UID. */
    static boolean callerAllowed(String method, int uid, int myUid, CallerLookup lookup) {
        if (uid == myUid || uid == 1000) return true;
        if (method == null || method.isEmpty()) return false;
        if (METHOD_PUT_SCS.equals(method)) {
            return lookup.matches("com.samsung.android.app.notes");
        }
        if (METHOD_GET_SCS.equals(method)) {
            return lookup.matches("com.samsung.android.app.notes")
                    || lookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_SUMMARIZE_AI.equals(method)
                || "summarize".equals(method)
                || "status".equals(method)) {
            return lookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_AI_COMPLETE.equals(method)) {
            return lookup.matches("com.android.settings.intelligence")
                    || lookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_SHARE_APK.equals(method)) {
            return lookup.matches("com.android.settings")
                    || lookup.matches("com.sec.android.app.launcher");
        }
        if (METHOD_ADD_APPLOCK.equals(method) || METHOD_REMOVE_APPLOCK_NONCE.equals(method)) {
            return lookup.matches("com.sec.android.app.launcher");
        }
        return false;
    }

    /** Resolves package ownership for a UID; a lambda in production, a fake in tests. */
    interface CallerLookup {
        boolean matches(String pkg);
    }

    static boolean uidMatchesPackage(PackageManager pm, String pkg, int uid) {
        if (pm == null || pkg == null) return false;
        try {
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null) return false;
            boolean matched = false;
            for (String p : pkgs) {
                if (pkg.equals(p)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) return false;
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                    | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (!callerAllowed(method)) {
            Log.w(TAG, "Blocked " + method + " from uid " + Binder.getCallingUid());
            out.putBoolean(RES_OK, false);
            out.putString(RES_ERROR, "caller not allowed");
            return out;
        }
        if (METHOD_ADD_APPLOCK.equals(method)) {
            String pkg = extras == null ? null : extras.getString(ARG_PACKAGE);
            if (!AppLockPolicy.canLockPackage(pkg)) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "invalid package");
                return out;
            }
            Context ctx = getContext();
            boolean enabled = Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_ENABLED, 0) != 0;
            if (!enabled) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "applock disabled");
                return out;
            }
            SharedPreferences sp = ctx.getSharedPreferences(
                    com.s23.enhancements.ui.MainActivity.PREF_NAME, Context.MODE_PRIVATE);
            String current = sp.getString(AppLockPolicy.PREF_PACKAGES, null);
            if (current == null) {
                current = Settings.Global.getString(ctx.getContentResolver(),
                        SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
            }
            String updated = AppLockPolicy.addPackage(current, pkg);
            sp.edit().putString(AppLockPolicy.PREF_PACKAGES, updated).apply();
            if (!SettingsMirror.putString(ctx, AppLockPolicy.PREF_PACKAGES, updated)) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "settings write failed");
                return out;
            }
            out.putBoolean(RES_OK, true);
            Log.i(TAG, "Added " + pkg + " to App Lock via launcher");
            return out;
        }
        // Power-menu and PD-state are privileged: only system_server/SystemUI (uid 1000,
        // where the hooks run) or this app itself may use them, whatever the general
        // allowlist above decided.
        int callingUid = Binder.getCallingUid();
        boolean privilegedCaller = callingUid == 1000 || callingUid == Process.myUid();
        if (METHOD_REMOVE_APPLOCK_NONCE.equals(method)) {
            String pkg = extras == null ? null : extras.getString(ARG_PACKAGE);
            if (!privilegedCaller && !uidMatchesPackage(
                    getContext().getPackageManager(), "com.sec.android.app.launcher", callingUid)) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            String nonce = AppLockPolicy.mintRemoveNonce(pkg);
            if (nonce == null) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "invalid package");
                return out;
            }
            out.putBoolean(RES_OK, true);
            out.putString(RES_NONCE, nonce);
            return out;
        }
        if (METHOD_POWER_MENU.equals(method)) {
            if (!privilegedCaller) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            String action = extras == null ? null : extras.getString(ARG_ACTION);
            String shellCmd = PowerMenuActionReceiver.buildShellCommand(
                    action, System.currentTimeMillis());
            if (shellCmd == null) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "invalid action");
                return out;
            }
            new Thread(() -> {
                try {
                    Log.i(TAG, "Executing extended power menu action: " + action);
                    ShellExec.runSu(shellCmd);
                } catch (Throwable t) {
                    Log.w(TAG, "Power menu exec failed: " + t.getMessage());
                }
            }, "s23enh-power-action").start();
            out.putBoolean(RES_OK, true);
            return out;
        }
        if (METHOD_PD_STATE.equals(method)) {
            if (!privilegedCaller) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            Context ctx = getContext();
            PdBypassController.showOrCancelNotification(ctx,
                    PdBypassController.isDirectPowerActiveNow(ctx));
            PdBypassController.requestTileUpdate(ctx);
            out.putBoolean(RES_OK, true);
            return out;
        }
        if (METHOD_SHARE_APK.equals(method)) {
            String pkg = extras == null ? null : extras.getString(ARG_PACKAGE);
            if (!PatchedAppRestarter.isValidPackageName(pkg)) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "invalid package");
                return out;
            }
            try {
                Context ctx = getContext();
                ApplicationInfo info = ctx.getPackageManager().getApplicationInfo(pkg, 0);
                File dir = new File(ctx.getCacheDir(), "shared_apks");
                if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("mkdir failed");
                // Copies are never reused; without this the cache grows by every shared APK
                // forever. Ten minutes is far longer than any chooser stays open.
                File[] stale = dir.listFiles();
                if (stale != null) {
                    long cutoff = System.currentTimeMillis() - 10 * 60_000L;
                    for (File f : stale) {
                        if (f.lastModified() < cutoff) {
                            try {
                                Uri oldUri = FileProvider.getUriForFile(ctx,
                                        ctx.getPackageName() + ".fileprovider", f);
                                ctx.revokeUriPermission(oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (Throwable ignored) {
                            }
                            f.delete();
                        }
                    }
                }
                File baseApk = new File(info.sourceDir);
                File[] splitApks = null;
                if (info.splitSourceDirs != null && info.splitSourceDirs.length > 0) {
                    ArrayList<File> splits = new ArrayList<>(info.splitSourceDirs.length);
                    for (String split : info.splitSourceDirs) {
                        if (split != null && !split.isEmpty()) {
                            splits.add(new File(split));
                        }
                    }
                    if (!splits.isEmpty()) {
                        splitApks = splits.toArray(new File[0]);
                    }
                }
                File target = prepareShareFile(dir, pkg, baseApk, splitApks);
                Uri uri = FileProvider.getUriForFile(getContext(),
                        getContext().getPackageName() + ".fileprovider", target);
                // The hook runs inside Settings/launcher, so that process re-sends the URI to the
                // chooser. ActivityManager refuses to forward a grant for a URI the sender itself
                // cannot read ("UID 10165 does not have permission to content://…"), so hand the
                // caller a read grant first. shortcut: grants are never revoked, so repeated
                // shares leave stale entries until reboot.
                try {
                    for (String caller : getContext().getPackageManager()
                            .getPackagesForUid(Binder.getCallingUid())) {
                        getContext().grantUriPermission(caller, uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "grantUriPermission failed: " + t);
                }
                ArrayList<String> uris = new ArrayList<>(1);
                uris.add(uri.toString());
                out.putStringArrayList(RES_URIS, uris);
                out.putString(RES_MIME, target.getName().endsWith(".apks") ? MIME_APKS : MIME_APK);
                out.putBoolean(RES_OK, true);
                Log.i(TAG, "Prepared " + target.getName() + " for " + pkg);
            } catch (Throwable t) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, String.valueOf(t.getMessage()));
            }
            return out;
        }
        if (METHOD_PUT_SCS.equals(method)) {
            String json = extras == null ? null : extras.getString(ARG_SCS_JSON);
            mScsJson = json;
            mScsAt = System.currentTimeMillis();
            out.putBoolean(RES_OK, json != null && !json.isEmpty());
            return out;
        }
        if (METHOD_GET_SCS.equals(method)) {
            out.putString(ARG_SCS_JSON, mScsJson);
            out.putLong(RES_SCS_AT, mScsAt);
            return out;
        }
        if ("status".equals(method)) {
            out.putBoolean("available", modelAvailable(getContext()));
            return out;
        }
        if (METHOD_SUMMARIZE_AI.equals(method) || METHOD_AI_COMPLETE.equals(method)) {
            String text = extras == null ? null : extras.getString(ARG_TEXT);
            String prompt = extras == null ? null : extras.getString(ARG_PROMPT);
            // The receiver subclass is loaded from this APK (R8-renamed); the default Bundle
            // classloader cannot resolve it across processes without this.
            if (extras != null) extras.setClassLoader(getContext().getClassLoader());
            ResultReceiver receiver = null;
            if (extras != null) {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    receiver = extras.getParcelable(ARG_RESULT_RECEIVER, ResultReceiver.class);
                } else {
                    // Typed overload does not exist below API 33.
                    @SuppressWarnings("deprecation")
                    ResultReceiver legacy = extras.getParcelable(ARG_RESULT_RECEIVER);
                    receiver = legacy;
                }
            }
            if (receiver == null || text == null || text.isEmpty()) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "missing text or receiver");
                return out;
            }
            final ResultReceiver target = receiver;
            try {
                aiExecutor.execute(() -> {
                    Bundle res = new Bundle();
                    String summary = METHOD_AI_COMPLETE.equals(method)
                            ? AiApiClient.complete(getContext(), prompt, text)
                            : AiApiClient.summarize(getContext(), text);
                    boolean ok = !AiApiClient.isErrorOutput(summary);
                    res.putBoolean(RES_OK, ok);
                    res.putString(ok ? RES_SUMMARY : RES_ERROR, summary);
                    target.send(0, res);
                });
            } catch (RejectedExecutionException rejected) {
                Bundle res = new Bundle();
                res.putBoolean(RES_OK, false);
                res.putString(RES_ERROR, "busy");
                target.send(0, res);
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "busy");
                return out;
            }
            out.putBoolean(RES_OK, true);
            out.putBoolean(RES_ASYNC, true);
            return out;
        }
        if (!"summarize".equals(method)) return out;

        String text = extras == null ? null : extras.getString("text");
        if (text == null || text.isEmpty()) {
            out.putString("error", "empty text");
            return out;
        }
        if (!modelAvailable(getContext())) {
            out.putString("error", "model missing (" + MODEL_SIZE + " bytes expected in filesDir)");
            return out;
        }
        Future<String> future = null;
        try {
            future = localExecutor.submit(() -> summarizeOnWorker(text));
            String summary = future.get(40, TimeUnit.SECONDS);
            if (summary == null || summary.isEmpty()) {
                out.putString("error", "empty summary");
                Log.w(TAG, "Local model returned empty summary");
            } else {
                out.putString("summary", summary);
                Log.i(TAG, "Local summary produced (" + summary.length() + " chars)");
            }
        } catch (RejectedExecutionException rejected) {
            out.putString("error", "busy");
            Log.w(TAG, "Local summarize queue full");
        } catch (Throwable t) {
            out.putString("error", String.valueOf(t.getMessage()));
            Log.w(TAG, "Local summarize failed: " + t);
        } finally {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        }
        return out;
    }

    private String summarizeOnWorker(String text) throws Exception {
        if (summarizer == null) {
            synchronized (this) {
                if (summarizer == null) {
                    TextSummarizerOptions options = TextSummarizerOptions.builder()
                            .setModelPath(modelPath(getContext()))
                            .setMode(TextSummarizerOptions.Mode.TLDR)
                            .build();
                    summarizer = TextSummarizer.createFromOptions(getContext(), options);
                    Log.i(TAG, "MediaPipe TextSummarizer initialized");
                }
            }
        }
        TextSummarizerResult result = summarizer.summarize(text);
        return result.getSummary();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    static File prepareShareFile(File dir, String pkg, File baseApk, File[] splitApks)
            throws IOException {
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("mkdir failed: " + dir);
        }
        if (splitApks == null || splitApks.length == 0) {
            File target = new File(dir, pkg + ".apk");
            Files.copy(baseApk.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return target;
        }
        File target = new File(dir, pkg + ".apks");
        File tmp = new File(dir, pkg + ".apks.tmp");
        try {
            try (ZipOutputStream zos = new ZipOutputStream(
                    new BufferedOutputStream(new FileOutputStream(tmp)))) {
                Set<String> usedNames = new HashSet<>();
                usedNames.add("base.apk");
                addStoredZipEntry(zos, baseApk, "base.apk");
                for (int i = 0; i < splitApks.length; i++) {
                    File split = splitApks[i];
                    if (split == null) continue;
                    String entryName = split.getName();
                    if (entryName.isEmpty() || !usedNames.add(entryName)) {
                        entryName = "split_" + i + ".apk";
                        while (!usedNames.add(entryName)) {
                            entryName = "split_" + i + "_" + usedNames.size() + ".apk";
                        }
                    }
                    addStoredZipEntry(zos, split, entryName);
                }
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (Throwable t) {
            tmp.delete();
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t);
        }
    }

    private static void addStoredZipEntry(ZipOutputStream zos, File src, String entryName)
            throws IOException {
        CRC32 crc = new CRC32();
        long size = 0;
        byte[] buf = new byte[64 * 1024];
        try (FileInputStream in = new FileInputStream(src)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                crc.update(buf, 0, n);
                size += n;
            }
        }
        ZipEntry entry = new ZipEntry(entryName);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(size);
        entry.setCompressedSize(size);
        entry.setCrc(crc.getValue());
        zos.putNextEntry(entry);
        try (FileInputStream in = new FileInputStream(src)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
