package com.s23.enhancements;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/** Downloads and verifies the MediaPipe summarizer model into the module app's filesDir. */
public final class LocalModelDownloader {

    private static final String TAG = "S23Enhancer";
    private static final int MAX_REDIRECTS = 5;
    private static final AtomicBoolean sDownloading = new AtomicBoolean(false);

    public static boolean isDownloading() {
        return sDownloading.get();
    }

    public interface Callback {
        void onDone(boolean ok, String message);
    }

    private LocalModelDownloader() {
    }

    public static void download(Context ctx, Callback callback) {
        if (!sDownloading.compareAndSet(false, true)) {
            if (callback != null) {
                String busyMsg = ctx.getString(R.string.model_dl_in_progress);
                new Handler(Looper.getMainLooper())
                        .post(() -> callback.onDone(false, busyMsg));
            }
            return;
        }
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        new Thread(() -> {
            boolean ok = false;
            String msg = appCtx.getString(R.string.model_dl_failed);
            File target = new File(appCtx.getFilesDir(), LocalSummaryProvider.MODEL_NAME);
            File tmp = new File(appCtx.getFilesDir(), LocalSummaryProvider.MODEL_NAME + ".tmp");
            HttpURLConnection conn = null;
            try {
                conn = openHttpsWithRedirects(LocalSummaryProvider.MODEL_URL);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    msg = appCtx.getString(R.string.model_dl_http_error, code);
                } else {
                    long expected = LocalSummaryProvider.MODEL_SIZE;
                    long length = conn.getContentLengthLong();
                    if (length > 0 && length != expected) {
                        msg = appCtx.getString(R.string.model_dl_unexpected_size, length);
                    } else {
                        MessageDigest digest = MessageDigest.getInstance("SHA-256");
                        long total = 0;
                        boolean exceeded = false;
                        byte[] buf = new byte[64 * 1024];
                        try (InputStream in = conn.getInputStream();
                             FileOutputStream out = new FileOutputStream(tmp)) {
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                if (total + n > expected) {
                                    exceeded = true;
                                    break;
                                }
                                out.write(buf, 0, n);
                                digest.update(buf, 0, n);
                                total += n;
                            }
                        }
                        if (exceeded) {
                            msg = appCtx.getString(R.string.model_dl_size_exceeded, expected);
                        } else if (total != expected) {
                            msg = appCtx.getString(R.string.model_dl_incomplete, total, expected);
                        } else {
                            String sha = hex(digest.digest());
                            if (!LocalSummaryProvider.MODEL_SHA256.equalsIgnoreCase(sha)) {
                                msg = appCtx.getString(R.string.model_dl_sha_mismatch);
                            } else if (!tmp.renameTo(target)) {
                                msg = appCtx.getString(R.string.model_dl_rename_failed);
                            } else {
                                ok = true;
                                msg = appCtx.getString(R.string.model_dl_ready, total);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                msg = String.valueOf(t.getMessage());
                Log.w(TAG, "Model download failed: " + t);
            } finally {
                if (conn != null) conn.disconnect();
                if (!ok) tmp.delete();
                sDownloading.set(false);
            }
            final boolean finalOk = ok;
            final String finalMsg = msg;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (callback != null) callback.onDone(finalOk, finalMsg);
                Log.i(TAG, "Model download: " + finalMsg);
            });
        }, "s23-model-download").start();
    }

    private static HttpURLConnection openHttpsWithRedirects(String urlStr) throws Exception {
        String cur = urlStr;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            URL u = new URL(cur);
            if (!"https".equalsIgnoreCase(u.getProtocol())) {
                throw new SecurityException("HTTPS required for model download");
            }
            HttpURLConnection conn = (HttpURLConnection) u.openConnection();
            try {
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) {
                        throw new IllegalStateException("Redirect without Location header");
                    }
                    cur = new URL(u, loc).toString();
                    continue;
                }
                return conn;
            } catch (Throwable t) {
                conn.disconnect();
                throw t;
            }
        }
        throw new IllegalStateException("Too many redirects");
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
