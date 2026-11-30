package com.s23.enhancements;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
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

import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizer;
import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizerResult;
import com.google.mediapipe.tasks.text.textsummarizer.TextSummarizer.TextSummarizerOptions;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
    public static final String ARG_TEXT = "text";
    public static final String ARG_RESULT_RECEIVER = "result_receiver";
    public static final String RES_OK = "ok";
    public static final String RES_ASYNC = "async";
    public static final String RES_SUMMARY = "summary";
    public static final String RES_ERROR = "error";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile TextSummarizer summarizer;

    // ------------------------------------------------------------ consumer API

    /** Called from hooked processes. Returns the summary or null. */
    public static String summarize(Context ctx, String text) {
        if (ctx == null || text == null || text.isEmpty()) return null;
        try {
            Bundle extras = new Bundle();
            extras.putString("text", text);
            Bundle result = ctx.getContentResolver().call(URI, "summarize", null, extras);
            Log.i(TAG, "Local summary call -> " + (result == null ? "null" : result.toString()));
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
            ResultReceiver receiver = new ResultReceiver(new Handler(Looper.getMainLooper())) {
                @Override
                protected void onReceiveResult(int code, Bundle data) {
                    if (data != null) {
                        okResult[0] = data.getBoolean(RES_OK, false);
                        out[0] = okResult[0] ? data.getString(RES_SUMMARY) : data.getString(RES_ERROR);
                    }
                    latch.countDown();
                }
            };
            Bundle extras = new Bundle();
            extras.putString(ARG_TEXT, text);
            extras.putParcelable(ARG_RESULT_RECEIVER, receiver);
            Bundle ack = ctx.getContentResolver().call(URI, METHOD_SUMMARIZE_AI, null, extras);
            Log.i(TAG, "AI API call -> " + (ack == null ? "null" : ack.toString()));
            if (ack != null && ack.getBoolean(RES_OK, false)) {
                latch.await(45, java.util.concurrent.TimeUnit.SECONDS);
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

    public static boolean isEnabled(Context ctx) {
        return SummaryBackend.is(ctx, SummaryBackend.LOCAL);
    }

    /** Model lives in the module app's filesDir, not in the hooked host's filesDir. */
    public static final String MODEL_PATH =
            "/data/user/0/com.s23.enhancements/files/" + MODEL_NAME;

    private static boolean modelFileExists() {
        File f = new File(MODEL_PATH);
        return f.isFile() && f.length() == MODEL_SIZE;
    }

    /** From a hooked host process we cannot stat another app's data dir, so ask our provider. */
    public static boolean modelAvailable(Context ctx) {
        if (ctx != null && "com.s23.enhancements".equals(ctx.getPackageName())) {
            return modelFileExists();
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

    /** Only system_server, this app and My Files may use the summarization bridge. */
    private boolean callerAllowed() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid == 1000) return true;
        try {
            return getContext().getPackageManager()
                    .getPackageUid("com.sec.android.app.myfiles", 0) == uid;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (!callerAllowed()) {
            out.putBoolean(RES_OK, false);
            out.putString(RES_ERROR, "caller not allowed");
            return out;
        }
        if ("status".equals(method)) {
            out.putBoolean("available", modelAvailable(getContext()));
            return out;
        }
        if (METHOD_SUMMARIZE_AI.equals(method)) {
            String text = extras == null ? null : extras.getString(ARG_TEXT);
            // The receiver subclass is loaded from this APK (R8-renamed); the default Bundle
            // classloader cannot resolve it across processes without this.
            if (extras != null) extras.setClassLoader(getContext().getClassLoader());
            ResultReceiver receiver = extras == null ? null
                    : extras.getParcelable(ARG_RESULT_RECEIVER, ResultReceiver.class);
            if (receiver == null || text == null || text.isEmpty()) {
                out.putBoolean(RES_OK, false);
                out.putString(RES_ERROR, "missing text or receiver");
                return out;
            }
            executor.execute(() -> {
                Bundle res = new Bundle();
                String summary = AiApiClient.summarize(getContext(), text);
                boolean ok = summary != null && !summary.isEmpty()
                        && !summary.startsWith("AI API error:")
                        && !summary.startsWith("AI API key not configured");
                res.putBoolean(RES_OK, ok);
                res.putString(ok ? RES_SUMMARY : RES_ERROR, summary);
                receiver.send(0, res);
            });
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
        try {
            Future<String> future = executor.submit(() -> summarizeOnWorker(text));
            String summary = future.get(40, TimeUnit.SECONDS);
            if (summary == null || summary.isEmpty()) {
                out.putString("error", "empty summary");
                Log.w(TAG, "Local model returned empty summary");
            } else {
                out.putString("summary", summary);
                Log.i(TAG, "Local summary produced (" + summary.length() + " chars)");
            }
        } catch (Throwable t) {
            out.putString("error", String.valueOf(t.getMessage()));
            Log.w(TAG, "Local summarize failed: " + t);
        }
        return out;
    }

    private String summarizeOnWorker(String text) throws Exception {
        if (summarizer == null) {
            synchronized (this) {
                if (summarizer == null) {
                    TextSummarizerOptions options = TextSummarizerOptions.builder()
                            .setModelPath(MODEL_PATH)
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

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
