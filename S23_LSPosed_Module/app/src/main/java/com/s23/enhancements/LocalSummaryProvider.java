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
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    public static final String METHOD_LOCK_APPLOCK_NONCE = "lock_applock_nonce";
    public static final String METHOD_PAUSE_POINT_NONCE = "pause_point_nonce";
    public static final String METHOD_PAUSE_POINT_WEBSITES = "pause_point_websites";
    public static final String RES_WEBSITES = "websites";
    public static final Uri WEBSITES_URI = Uri.withAppendedPath(URI, "pause_point_websites");
    public static final String METHOD_POWER_MENU = "power_menu";
    public static final String METHOD_PD_STATE = "pd_state";
    public static final String ARG_ACTION = "action";
    public static final String ARG_ACTIVE = "active";
    public static final String ARG_USER_ID = "user_id";
    public static final String ARG_NONCE = "nonce";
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
    private static final int MAX_INPUT_CHARS = 64 * 1024;
    private static final long MAX_SHARE_APK_TOTAL_BYTES = 512L * 1024L * 1024L;

    // Separate bounded pools: the slow local model must not starve AI requests (and vice
    // versa), and neither queue may grow without bound behind a hung worker.
    private static final ExecutorService LOCAL_EXECUTOR = boundedPool(1, 4, "s23enh-local");
    private final ExecutorService aiExecutor = boundedPool(2, 8, "s23enh-ai");
    private final ExecutorService powerMenuExecutor = boundedPool(1, 2, "s23enh-power");
    private final ScheduledExecutorService cleanupScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "s23enh-share-cleanup");
                t.setDaemon(true);
                return t;
            });
    private static final AtomicBoolean sPowerActionRunning = new AtomicBoolean(false);
    private static final Object SUMMARIZER_LOCK = new Object();
    private static volatile TextSummarizer sSummarizer;
    private static final Object SHARE_APK_LOCK = new Object();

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

    static String clampText(String text) {
        if (text == null || text.length() <= MAX_INPUT_CHARS) return text;
        return text.substring(0, MAX_INPUT_CHARS);
    }

    /** Closes and releases the cached MediaPipe native model (e.g., on model delete or trimMemory). */
    public static void releaseModel() {
        try {
            LOCAL_EXECUTOR.execute(() -> {
                synchronized (SUMMARIZER_LOCK) {
                    if (sSummarizer != null) {
                        try {
                            sSummarizer.close();
                        } catch (Throwable ignored) {
                        }
                        sSummarizer = null;
                        Log.i(TAG, "MediaPipe TextSummarizer released");
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND) {
            releaseModel();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        releaseModel();
    }

    /** Called from hooked processes. Returns the summary or null. */
    public static String summarize(Context ctx, String text) {
        if (ctx == null || text == null || text.isEmpty()) return null;
        try {
            Bundle extras = new Bundle();
            extras.putString("text", clampText(text));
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
            extras.putString(ARG_TEXT, clampText(text));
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
            extras.putString(ARG_TEXT, clampText(text));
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

    /** Only system_server, this app, My Files, Notes, Settings and allowed browsers may use the bridge. */
    private boolean callerAllowed(String method) {
        int uid = Binder.getCallingUid();
        PackageManager pm = getContext().getPackageManager();
        return callerAllowed(method, uid, Process.myUid(),
                pkg -> uidMatchesPackage(pm, pkg, uid),
                pkg -> uidMatchesAnyPackage(pm, pkg, uid));
    }

    /** Pure method-scoped allowlist decision; {@link #callerAllowed(String)} supplies real caller lookups. */
    static boolean callerAllowed(String method, int uid, int myUid, CallerLookup lookup) {
        return callerAllowed(method, uid, myUid, lookup, lookup);
    }

    static boolean callerAllowed(String method, int uid, int myUid,
                                 CallerLookup systemLookup, CallerLookup browserLookup) {
        if (uid == myUid || uid == 1000) return true;
        if (method == null || method.isEmpty()) return false;
        if (METHOD_PUT_SCS.equals(method)) {
            return systemLookup.matches("com.samsung.android.app.notes");
        }
        if (METHOD_GET_SCS.equals(method)) {
            return systemLookup.matches("com.samsung.android.app.notes")
                    || systemLookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_SUMMARIZE_AI.equals(method)
                || "summarize".equals(method)
                || "status".equals(method)) {
            return systemLookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_AI_COMPLETE.equals(method)) {
            return systemLookup.matches("com.android.settings.intelligence")
                    || systemLookup.matches("com.sec.android.app.myfiles");
        }
        if (METHOD_SHARE_APK.equals(method)) {
            return systemLookup.matches("com.android.settings")
                    || systemLookup.matches("com.sec.android.app.launcher");
        }
        if (METHOD_ADD_APPLOCK.equals(method) || METHOD_REMOVE_APPLOCK_NONCE.equals(method)) {
            return systemLookup.matches("com.sec.android.app.launcher");
        }
        if (METHOD_POWER_MENU.equals(method)
                || METHOD_PD_STATE.equals(method)
                || METHOD_LOCK_APPLOCK_NONCE.equals(method)) {
            return systemLookup.matches("com.android.systemui");
        }
        if (METHOD_PAUSE_POINT_NONCE.equals(method)
                || METHOD_PAUSE_POINT_WEBSITES.equals(method)) {
            if (systemLookup.matches("com.android.systemui")) return true;
            for (String browserPkg : PausePointBrowserHook.TARGET_PACKAGES) {
                if (browserLookup.matches(browserPkg)) return true;
            }
            return false;
        }
        return false;
    }

    private String findAllowedBrowserPackage(int callingUid) {
        if (getContext() == null) return null;
        PackageManager pm = getContext().getPackageManager();
        for (String browserPkg : PausePointBrowserHook.TARGET_PACKAGES) {
            if (uidMatchesAnyPackage(pm, browserPkg, callingUid)) return browserPkg;
        }
        return null;
    }

    /** Resolves package ownership for a UID; a lambda in production, a fake in tests. */
    interface CallerLookup {
        boolean matches(String pkg);
    }

    static boolean uidMatchesAnyPackage(PackageManager pm, String pkg, int uid) {
        if (pm == null || pkg == null) return false;
        try {
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null) return false;
            for (String p : pkgs) {
                if (pkg.equals(p)) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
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
            synchronized (AppLockPolicy.PREF_PACKAGES_LOCK) {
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
            }
            out.putBoolean(RES_OK, true);
            Log.i(TAG, "Added " + pkg + " to App Lock via launcher");
            return out;
        }
        // Power-menu, PD-state, and lock-mode nonce registration are privileged: only system_server
        // (uid 1000), SystemUI (system app uid), or this app itself may use them.
        int callingUid = Binder.getCallingUid();
        boolean privilegedCaller = callingUid == 1000
                || callingUid == Process.myUid()
                || uidMatchesPackage(getContext().getPackageManager(), "com.android.systemui", callingUid);
        if (METHOD_LOCK_APPLOCK_NONCE.equals(method)) {
            if (!privilegedCaller) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            String pkg = extras == null ? null : extras.getString(ARG_PACKAGE);
            String nonce = extras == null ? null : extras.getString(ARG_NONCE);
            int userId = extras == null ? 0 : extras.getInt(ARG_USER_ID, 0);
            boolean registered = AppLockPolicy.registerLockNonce(userId, pkg, nonce);
            out.putBoolean(RES_OK, registered);
            if (!registered) {
                out.putString(RES_ERROR, "invalid lock nonce");
            }
            return out;
        }
        if (METHOD_PAUSE_POINT_WEBSITES.equals(method)) {
            String matchedBrowser = privilegedCaller ? null : findAllowedBrowserPackage(callingUid);
            if (!privilegedCaller && matchedBrowser == null) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            Context ctx = getContext();
            SharedPreferences sp = ctx.getSharedPreferences(
                    com.s23.enhancements.ui.MainActivity.PREF_NAME, Context.MODE_PRIVATE);
            String csv = sp.getString(PausePointPolicy.PREF_WEBSITES, null);
            if (csv == null) {
                csv = Settings.Global.getString(ctx.getContentResolver(),
                        SettingsMirror.PREFIX + PausePointPolicy.PREF_WEBSITES);
            }
            out.putBoolean(RES_OK, true);
            out.putString(RES_WEBSITES, csv == null ? "" : csv);
            return out;
        }
        if (METHOD_PAUSE_POINT_NONCE.equals(method)) {
            String matchedBrowser = privilegedCaller ? null : findAllowedBrowserPackage(callingUid);
            if (!privilegedCaller && matchedBrowser == null) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "caller not allowed");
                return out;
            }
            String pkg = extras == null ? null : extras.getString(ARG_PACKAGE);
            String nonce = extras == null ? null : extras.getString(ARG_NONCE);
            if (nonce == null || nonce.length() < 16 || nonce.length() > 64) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "invalid pause nonce");
                return out;
            }
            int userId = extras == null ? 0 : extras.getInt(ARG_USER_ID, 0);
            if (matchedBrowser != null) {
                if (!PausePointPolicy.isWebTarget(pkg)) {
                    out.putBoolean(RES_OK, false);
                    out.putString(RES_ERROR, "browser caller limited to web targets");
                    return out;
                }
                userId = callingUid / 100_000;
                Context ctx = getContext();
                SharedPreferences sp = ctx.getSharedPreferences(
                        com.s23.enhancements.ui.MainActivity.PREF_NAME, Context.MODE_PRIVATE);
                boolean enabled = sp.getBoolean(PausePointPolicy.PREF_ENABLED, false);
                String csv = sp.getString(PausePointPolicy.PREF_WEBSITES, "");
                if (!enabled || !PausePointPolicy.parseDomains(csv)
                        .contains(PausePointPolicy.displayTarget(pkg))) {
                    out.putBoolean(RES_OK, false);
                    out.putString(RES_ERROR, "website not paused");
                    return out;
                }
            }
            String originPkg = privilegedCaller ? "com.android.systemui" : matchedBrowser;
            boolean registered = PausePointPolicy.registerPauseNonce(userId, pkg, nonce, originPkg);
            out.putBoolean(RES_OK, registered);
            if (!registered) {
                out.putString(RES_ERROR, "invalid pause nonce");
            }
            return out;
        }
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
            if (!sPowerActionRunning.compareAndSet(false, true)) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "busy");
                return out;
            }
            try {
                powerMenuExecutor.execute(() -> {
                    try {
                        Log.i(TAG, "Executing extended power menu action: " + action);
                        ShellExec.runSu(shellCmd);
                    } catch (Throwable t) {
                        Log.w(TAG, "Power menu exec failed: " + t.getMessage());
                    } finally {
                        sPowerActionRunning.set(false);
                    }
                });
            } catch (RejectedExecutionException rejected) {
                sPowerActionRunning.set(false);
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "busy");
                return out;
            }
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
                long totalSize = baseApk.length();
                if (info.splitSourceDirs != null && info.splitSourceDirs.length > 0) {
                    ArrayList<File> splits = new ArrayList<>(info.splitSourceDirs.length);
                    for (String split : info.splitSourceDirs) {
                        if (split != null && !split.isEmpty()) {
                            File sf = new File(split);
                            splits.add(sf);
                            totalSize += sf.length();
                        }
                    }
                    if (!splits.isEmpty()) {
                        splitApks = splits.toArray(new File[0]);
                    }
                }
                if (totalSize <= 0 || totalSize > MAX_SHARE_APK_TOTAL_BYTES) {
                    throw new IllegalStateException("APK size exceeds limit");
                }
                final File target;
                synchronized (SHARE_APK_LOCK) {
                    target = prepareShareFile(dir, pkg, baseApk, splitApks);
                }
                final Uri uri = FileProvider.getUriForFile(ctx,
                        ctx.getPackageName() + ".fileprovider", target);
                try {
                    PackageManager pm = ctx.getPackageManager();
                    int uid = Binder.getCallingUid();
                    String grantPkg = null;
                    for (String candidate : new String[]{"com.android.settings", "com.sec.android.app.launcher"}) {
                        if (uidMatchesPackage(pm, candidate, uid)) {
                            grantPkg = candidate;
                            break;
                        }
                    }
                    if (grantPkg != null) {
                        ctx.grantUriPermission(grantPkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } else if (uid == Process.myUid()) {
                        ctx.grantUriPermission(ctx.getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "grantUriPermission failed: " + t);
                }
                final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                cleanupScheduler.schedule(() -> {
                    try {
                        appCtx.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Throwable ignored) {
                    }
                    target.delete();
                }, 10L, TimeUnit.MINUTES);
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
            // The receiver subclass is loaded from this APK (R8-renamed); set the ClassLoader
            // BEFORE unparceling any extras keys.
            if (extras != null) extras.setClassLoader(getContext().getClassLoader());
            String text = extras == null ? null : clampText(extras.getString(ARG_TEXT));
            String prompt = extras == null ? null : extras.getString(ARG_PROMPT);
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
            final Context appCtx = getContext().getApplicationContext() != null
                    ? getContext().getApplicationContext() : getContext();
            try {
                aiExecutor.execute(() -> {
                    Bundle res = new Bundle();
                    try {
                        AiApiClient.CompletionResult r = AiApiClient.completeDetailed(
                                appCtx, METHOD_AI_COMPLETE.equals(method) ? prompt : null, text);
                        res.putBoolean(RES_OK, r.ok);
                        res.putString(r.ok ? RES_SUMMARY : RES_ERROR, r.text);
                    } catch (Throwable t) {
                        res.putBoolean(RES_OK, false);
                        res.putString(RES_ERROR, t.getMessage() != null ? t.getMessage() : "ai error");
                    }
                    try {
                        target.send(0, res);
                    } catch (Throwable ignored) {
                    }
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

        String rawText = extras == null ? null : extras.getString("text");
        if (rawText == null || rawText.isEmpty()) {
            out.putString("error", "empty text");
            return out;
        }
        final String text = clampText(rawText);
        if (!modelAvailable(getContext())) {
            out.putString("error", "model missing (" + MODEL_SIZE + " bytes expected in filesDir)");
            return out;
        }
        Future<String> future = null;
        try {
            final Context appCtx = getContext().getApplicationContext() != null
                    ? getContext().getApplicationContext() : getContext();
            future = LOCAL_EXECUTOR.submit(() -> summarizeOnWorker(appCtx, text));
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

    private static String summarizeOnWorker(Context ctx, String text) throws Exception {
        synchronized (SUMMARIZER_LOCK) {
            if (sSummarizer == null) {
                TextSummarizerOptions options = TextSummarizerOptions.builder()
                        .setModelPath(modelPath(ctx))
                        .setMode(TextSummarizerOptions.Mode.TLDR)
                        .build();
                sSummarizer = TextSummarizer.createFromOptions(ctx, options);
                Log.i(TAG, "MediaPipe TextSummarizer initialized");
            }
            TextSummarizerResult result = sSummarizer.summarize(text);
            return result.getSummary();
        }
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
            File tmp = File.createTempFile(pkg + "_", ".apk.tmp", dir);
            try {
                Files.copy(baseApk.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return target;
            } catch (Throwable t) {
                tmp.delete();
                if (t instanceof IOException) throw (IOException) t;
                throw new IOException(t);
            }
        }
        File target = new File(dir, pkg + ".apks");
        File tmp = File.createTempFile(pkg + "_", ".apks.tmp", dir);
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
