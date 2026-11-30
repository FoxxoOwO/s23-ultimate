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

/** Downloads and verifies the MediaPipe summarizer model into the module app's filesDir. */
public final class LocalModelDownloader {

    private static final String TAG = "S23Enhancer";

    public interface Callback {
        void onDone(boolean ok, String message);
    }

    private LocalModelDownloader() {
    }

    public static void download(Context ctx, Callback callback) {
        new Thread(() -> {
            boolean ok = false;
            String msg = "Download failed";
            File target = new File(ctx.getFilesDir(), LocalSummaryProvider.MODEL_NAME);
            File tmp = new File(ctx.getFilesDir(), LocalSummaryProvider.MODEL_NAME + ".tmp");
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(LocalSummaryProvider.MODEL_URL).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    msg = "HTTP " + code;
                } else {
                    long expected = LocalSummaryProvider.MODEL_SIZE;
                    long length = conn.getContentLengthLong();
                    if (length > 0 && length != expected) {
                        msg = "Unexpected size: " + length;
                    } else {
                        MessageDigest digest = MessageDigest.getInstance("SHA-256");
                        long total = 0;
                        byte[] buf = new byte[64 * 1024];
                        try (InputStream in = conn.getInputStream();
                             FileOutputStream out = new FileOutputStream(tmp)) {
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                out.write(buf, 0, n);
                                digest.update(buf, 0, n);
                                total += n;
                            }
                        }
                        if (total != expected) {
                            msg = "Incomplete download: " + total + "/" + expected;
                        } else {
                            String sha = hex(digest.digest());
                            if (!LocalSummaryProvider.MODEL_SHA256.equalsIgnoreCase(sha)) {
                                msg = "SHA-256 mismatch";
                            } else if (!tmp.renameTo(target)) {
                                msg = "Cannot rename model file";
                            } else {
                                ok = true;
                                msg = "Model ready (" + total + " bytes)";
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
            }
            final boolean finalOk = ok;
            final String finalMsg = msg;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (callback != null) callback.onDone(finalOk, finalMsg);
                Log.i(TAG, "Model download: " + finalMsg);
            });
        }, "s23-model-download").start();
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
