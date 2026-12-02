package com.s23.enhancements;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

/**
 * Bixby summary helpers.
 *
 * The Bixby text bridge over Settings.Global is disabled (the Bixby backend is unsupported
 * and world-readable Settings.Global must not carry user text or conversation dumps). We still
 * provide completedTask() for NotificationSummaryBridge and NotesMyFilesBridge.
 */
public final class BixbySummaryBridge {

    private static final String TAG = "S23Enhancer";

    public static final String KEY_REQUEST = "s23enh_bixby_request";
    public static final String KEY_RESULT = "s23enh_bixby_result";

    private BixbySummaryBridge() {
    }

    public static boolean isEnabled(Context ctx) {
        return SummaryBackend.is(ctx, SummaryBackend.BIXBY);
    }

    /** Disabled: Bixby backend is unsupported and must not use world-readable Settings.Global. */
    public static String requestAndWait(Context ctx, String text) {
        return null;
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
            Class<?> resultCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Result");
            Bundle b = new Bundle();
            b.putString("content", content == null ? "" : content);
            Object result = resultCls.getConstructor(Bundle.class).newInstance(b);
            tcsCls.getMethod("setResult", Object.class).invoke(tcs, result);
            return tcsCls.getMethod("getTask").invoke(tcs);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build completed SCS task: " + t);
            return null;
        }
    }
}
