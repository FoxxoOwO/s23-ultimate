package com.s23.enhancements;

import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.Proxy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Shared SCS {@code Task} async completion helpers for NotificationSummaryBridge and
 * NotesMyFilesBridge (uses a bounded daemon pool and event-driven completion listeners).
 */
public final class BixbySummaryBridge {

    private static final String TAG = "S23Enhancer";

    public static final String KEY_REQUEST = "s23enh_bixby_request";
    public static final String KEY_RESULT = "s23enh_bixby_result";

    private static final ExecutorService BRIDGE_EXECUTOR = new ThreadPoolExecutor(
            1, 4, 30L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32),
            r -> {
                Thread t = new Thread(r, "s23enh-bridge");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.CallerRunsPolicy());

    private BixbySummaryBridge() {
    }

    public static void runAsync(Runnable task) {
        if (task != null) BRIDGE_EXECUTOR.execute(task);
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
                            forwardTask(cl, fallback, tcsCls, tcs);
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

    private static void deliverCompletedTask(Object srcTask, Class<?> tcsCls, Object dstTcs) {
        try {
            Object ex = srcTask.getClass().getMethod("getException").invoke(srcTask);
            if (ex instanceof Exception) {
                failTask(tcsCls, dstTcs, (Exception) ex);
            } else {
                Object res = srcTask.getClass().getMethod("getResult").invoke(srcTask);
                tcsCls.getMethod("setResult", Object.class).invoke(dstTcs, res);
            }
        } catch (Throwable t) {
            failTask(tcsCls, dstTcs, t instanceof Exception ? (Exception) t : new RuntimeException(t));
        }
    }

    private static void forwardTask(ClassLoader cl, Object srcTask, Class<?> tcsCls, Object dstTcs) {
        try {
            java.lang.reflect.Method isComplete = srcTask.getClass().getMethod("isComplete");
            if (Boolean.TRUE.equals(isComplete.invoke(srcTask))) {
                deliverCompletedTask(srcTask, tcsCls, dstTcs);
                return;
            }
            // Prefer event-driven listener over polling so no worker thread sleeps for 40 s.
            try {
                Class<?> listenerCls = cl.loadClass(
                        "com.samsung.android.sdk.scs.base.tasks.OnCompleteListener");
                java.lang.reflect.Method addListener =
                        srcTask.getClass().getMethod("addOnCompleteListener", listenerCls);
                Object proxy = Proxy.newProxyInstance(
                        cl,
                        new Class<?>[]{listenerCls},
                        (p, method, args) -> {
                            String name = method.getName();
                            if ("equals".equals(name)) return p == (args != null && args.length > 0 ? args[0] : null);
                            if ("hashCode".equals(name)) return System.identityHashCode(p);
                            if ("toString".equals(name)) return "ScsOnCompleteProxy";
                            if ("onComplete".equals(name)) {
                                deliverCompletedTask(srcTask, tcsCls, dstTcs);
                            }
                            return null;
                        });
                addListener.invoke(srcTask, proxy);
                return;
            } catch (Throwable ignored) {
            }

            CountDownLatch wait = new CountDownLatch(1);
            long deadline = System.currentTimeMillis() + 15_000L;
            while (System.currentTimeMillis() < deadline) {
                if (Boolean.TRUE.equals(isComplete.invoke(srcTask))) {
                    deliverCompletedTask(srcTask, tcsCls, dstTcs);
                    return;
                }
                wait.await(150L, TimeUnit.MILLISECONDS);
            }
            failTask(tcsCls, dstTcs, new IllegalStateException("Fallback task timed out"));
        } catch (Throwable t) {
            failTask(tcsCls, dstTcs, t instanceof Exception ? (Exception) t : new RuntimeException(t));
        }
    }
}
