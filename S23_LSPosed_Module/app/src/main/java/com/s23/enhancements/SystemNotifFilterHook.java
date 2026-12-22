package com.s23.enhancements;

import android.app.Notification;
import android.os.Binder;
import android.os.Bundle;
import android.util.Log;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * {@code system_server} hook suppressing user-selected persistent system notification categories
 * inside {@code NotificationManagerService#enqueueNotificationInternal}.
 */
final class SystemNotifFilterHook {

    private static final String TAG = "S23Enhancer";

    private static boolean sInstalled;
    private static volatile String sLastCsv;
    private static volatile Set<String> sCachedCategories = Collections.emptySet();

    private SystemNotifFilterHook() {
    }

    static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        try {
            Class<?> nms = cl.loadClass("com.android.server.notification.NotificationManagerService");
            entry.hookAllMethods(nms, "enqueueNotificationInternal", chain -> {
                Set<String> enabled = enabledCategories(entry);
                if (!enabled.isEmpty()) {
                    List<Object> args = chain.getArgs();
                    String pkg = (!args.isEmpty() && args.get(0) instanceof String)
                            ? (String) args.get(0) : null;
                    if ("android".equals(pkg) || "com.android.systemui".equals(pkg)) {
                        Notification n = findNotification(args);
                        if (n != null) {
                            String tag = (args.size() > 4 && args.get(4) instanceof String)
                                    ? (String) args.get(4) : null;
                            Bundle ex = n.extras;
                            CharSequence title = ex != null ? ex.getCharSequence(Notification.EXTRA_TITLE) : null;
                            CharSequence text = ex != null ? ex.getCharSequence(Notification.EXTRA_TEXT) : null;
                            if (SystemNotifFilterPolicy.shouldSuppress(
                                    enabled,
                                    pkg,
                                    tag,
                                    n.getChannelId(),
                                    title != null ? title.toString() : null,
                                    text != null ? text.toString() : null)) {
                                return null;
                            }
                        }
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked NotificationManagerService#enqueueNotificationInternal");
        } catch (Throwable t) {
            Log.w(TAG, "Notification filter hook skipped: " + t.getMessage());
        }
    }

    private static Notification findNotification(List<Object> args) {
        for (Object arg : args) {
            if (arg instanceof Notification) return (Notification) arg;
        }
        return null;
    }

    private static synchronized Set<String> enabledCategories(HookEntry entry) {
        long token = Binder.clearCallingIdentity();
        try {
            String csv = entry.getStringPref(SystemNotifFilterPolicy.PREF_TYPES, "");
            String cur = csv == null ? "" : csv;
            if (!cur.equals(sLastCsv)) {
                sCachedCategories = SystemNotifFilterPolicy.parseCategories(cur);
                sLastCsv = cur;
            }
            return sCachedCategories;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
