package com.s23.enhancements;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Bixby summary deprecation stub and shared SCS {@code Task} async completion helpers.
 *
 * The Bixby text bridge over Settings.Global is disabled (the Bixby backend is unsupported
 * and world-readable Settings.Global must not carry user text or conversation dumps). We still
 * keep async {@code TaskCompletionSource} helpers for NotificationSummaryBridge and NotesMyFilesBridge.
 */
public final class BixbySummaryBridge {

    private static final String TAG = "S23Enhancer";

    public static final String KEY_REQUEST = "s23enh_bixby_request";
    public static final String KEY_RESULT = "s23enh_bixby_result";

    private static final ExecutorService BRIDGE_EXECUTOR = Executors.newCachedThreadPool();

    private BixbySummaryBridge() {
    }

    public static void runAsync(Runnable task) {
        if (task != null) BRIDGE_EXECUTOR.execute(task);
    }

    /** Installed by HookEntry when the Bixby agent package is ready. */
    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Context c = entry.appContext();
            if (c != null) {
                SettingsMirror.delete(c, KEY_REQUEST, KEY_RESULT);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Build a completed SCS Task carrying a Result with the given content. */
    public static Object completedTask(ClassLoader cl, String content) {
        try {
            Class<?> tcsCls = cl.loadClass("com.samsung.android.sdk.scs.base.tasks.TaskCompletionSource");
            Object tcs = tcsCls.getConstructor().newInstance();
            resolveTask(cl, tcsCls, tcs, content);
            return tcsCls.getMethod("getTask").invoke(tcs);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build completed SCS task: " + t);
            return null;
        }
    }

    /**
     * Immediately returns an incomplete SCS {@code Task} and resolves it asynchronously on
     * {@link #BRIDGE_EXECUTOR} using {@code supplier}, preventing UI/binder ANRs.
     */
    public static Object runAsyncTask(ClassLoader cl, Supplier<String> contentSupplier,
                                      Supplier<Object> fallbackTaskSupplier) {
        try {
            Class<?> tcsCls = cl.loadClass("com.samsung.android.sdk.scs.base.tasks.TaskCompletionSource");
            Object tcs = tcsCls.getConstructor().newInstance();
            Object task = tcsCls.getMethod("getTask").invoke(tcs);
            BRIDGE_EXECUTOR.execute(() -> {
                try {
                    String content = contentSupplier.get();
                    if (content != null) {
                        resolveTask(cl, tcsCls, tcs, content);
                        return;
                    }
                    if (fallbackTaskSupplier != null) {
                        Object fallback = fallbackTaskSupplier.get();
                        if (fallback != null) {
                            forwardTask(fallback, tcsCls, tcs);
                            return;
                        }
                    }
                    failTask(tcsCls, tcs, new IllegalStateException("No summary available"));
                } catch (Throwable t) {
                    failTask(tcsCls, tcs, t instanceof Exception
                            ? (Exception) t : new RuntimeException(t));
                }
            });
            return task;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to create async SCS task: " + t);
            return null;
        }
    }

    private static void resolveTask(ClassLoader cl, Class<?> tcsCls, Object tcs, String content)
            throws Exception {
        Class<?> resultCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Result");
        Bundle b = new Bundle();
        b.putString("content", content == null ? "" : content);
        Object result = resultCls.getConstructor(Bundle.class).newInstance(b);
        tcsCls.getMethod("setResult", Object.class).invoke(tcs, result);
    }

    private static void failTask(Class<?> tcsCls, Object tcs, Exception e) {
        try {
            tcsCls.getMethod("setException", Exception.class).invoke(tcs, e);
        } catch (Throwable ignored) {
        }
    }

    private static void forwardTask(Object srcTask, Class<?> tcsCls, Object dstTcs) {
        try {
            // Poll briefly or check complete listener if available; SCS Tasks support isComplete()/getResult()/getException()
            java.lang.reflect.Method isComplete = srcTask.getClass().getMethod("isComplete");
            for (int i = 0; i < 400; i++) {
                if (Boolean.TRUE.equals(isComplete.invoke(srcTask))) {
                    Object ex = srcTask.getClass().getMethod("getException").invoke(srcTask);
                    if (ex instanceof Exception) {
                        failTask(tcsCls, dstTcs, (Exception) ex);
                    } else {
                        Object res = srcTask.getClass().getMethod("getResult").invoke(srcTask);
                        tcsCls.getMethod("setResult", Object.class).invoke(dstTcs, res);
                    }
                    return;
                }
                Thread.sleep(100L);
            }
            failTask(tcsCls, dstTcs, new IllegalStateException("Fallback task timed out"));
        } catch (Throwable t) {
            failTask(tcsCls, dstTcs, t instanceof Exception ? (Exception) t : new RuntimeException(t));
        }
    }
}
