package com.s23.enhancements;

import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Strips {@code STRONG_AUTH_REQUIRED_AFTER_BOOT} in {@code system_server} and {@code SystemUI}
 * after a soft reboot whenever {@code sys.user.<userId>.ce_available} is already {@code true}.
 */
final class SoftRebootBiometricsHook {

    private static final String TAG = "S23Enhancer";

    private static boolean sSystemServerInstalled;
    private static boolean sSystemUiInstalled;
    private static volatile Method sGetBooleanProp;

    private SoftRebootBiometricsHook() {
    }

    private static boolean isUserCeUnlocked(int userId) {
        try {
            Method m = sGetBooleanProp;
            if (m == null) {
                Class<?> sp = Class.forName("android.os.SystemProperties");
                m = sp.getMethod("getBoolean", String.class, boolean.class);
                sGetBooleanProp = m;
            }
            Object res = m.invoke(null, "sys.user." + userId + ".ce_available", false);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static synchronized void installInSystemServer(HookEntry entry, ClassLoader cl) {
        if (sSystemServerInstalled || entry == null || cl == null) return;
        sSystemServerInstalled = true;

        try {
            Class<?> strongAuthCls = cl.loadClass("com.android.server.locksettings.LockSettingsStrongAuth");
            for (String mName : new String[]{
                    "requireStrongAuth", "handleRequireStrongAuth", "handleRequireStrongAuthOneUser"
            }) {
                hookStrongAuthReasonArg0(entry, strongAuthCls, mName, true);
            }
            hookStrongAuthReasonArg0(entry, strongAuthCls, "notifyStrongAuthTrackers", false);
            Log.i(TAG, "Hooked LockSettingsStrongAuth for soft-reboot biometrics");
        } catch (Throwable t) {
            Log.w(TAG, "LockSettingsStrongAuth hook skipped: " + t.getMessage());
        }

        for (String clsName : new String[]{
                "com.android.server.locksettings.LockSettingsService",
                "com.android.server.locksettings.LockSettingsService$SynchronizedStrongAuthTracker",
                "com.android.internal.widget.LockPatternUtils$StrongAuthTracker"
        }) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                hookGetStrongAuthForUser(entry, cls);
                if (clsName.endsWith("$StrongAuthTracker")) {
                    hookStrongAuthReasonArg0(entry, cls, "handleStrongAuthRequiredChanged", false);
                }
                Log.i(TAG, "Hooked " + clsName + " in system_server for soft-reboot biometrics");
            } catch (Throwable t) {
                Log.w(TAG, clsName + " hook skipped: " + t.getMessage());
            }
        }
    }

    static synchronized void installInSystemUi(HookEntry entry, ClassLoader cl) {
        if (sSystemUiInstalled || entry == null || cl == null) return;
        sSystemUiInstalled = true;

        for (String clsName : new String[]{
                "com.android.keyguard.KeyguardUpdateMonitor$StrongAuthTracker",
                "com.android.internal.widget.LockPatternUtils$StrongAuthTracker"
        }) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                hookGetStrongAuthForUser(entry, cls);
                if ("com.android.internal.widget.LockPatternUtils$StrongAuthTracker".equals(clsName)) {
                    hookStrongAuthReasonArg0(entry, cls, "handleStrongAuthRequiredChanged", false);
                }
                Log.i(TAG, "Hooked " + clsName + " in SystemUI for soft-reboot biometrics");
            } catch (Throwable t) {
                Log.w(TAG, "SystemUI " + clsName + " hook skipped: " + t.getMessage());
            }
        }
    }

    private static void hookStrongAuthReasonArg0(
            HookEntry entry, Class<?> cls, String methodName, boolean dropIfZero) {
        try {
            entry.hookAllMethods(cls, methodName, chain -> {
                List<Object> args = chain.getArgs();
                if (args.size() >= 2
                        && args.get(0) instanceof Integer
                        && args.get(1) instanceof Integer
                        && entry.isPref(SoftRebootBiometricsPolicy.PREF_ENABLED, false)) {
                    int reason = (Integer) args.get(0);
                    int userId = (Integer) args.get(1);
                    if ((!dropIfZero || reason != 0) && isUserCeUnlocked(userId)) {
                        int stripped = SoftRebootBiometricsPolicy.stripBootStrongAuthIfUnlocked(
                                reason, true, true);
                        if (dropIfZero && stripped == 0) {
                            return null;
                        }
                        if (stripped != reason) {
                            Object[] newArgs = args.toArray();
                            newArgs[0] = stripped;
                            return chain.proceed(newArgs);
                        }
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }
    }

    private static void hookGetStrongAuthForUser(HookEntry entry, Class<?> cls) {
        try {
            entry.hookAllMethods(cls, "getStrongAuthForUser", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)
                        || !entry.isPref(SoftRebootBiometricsPolicy.PREF_ENABLED, false)) {
                    return res;
                }
                int userId = (!chain.getArgs().isEmpty() && chain.getArg(0) instanceof Integer)
                        ? (Integer) chain.getArg(0) : 0;
                return SoftRebootBiometricsPolicy.stripBootStrongAuthIfUnlocked(
                        (Integer) res, true, isUserCeUnlocked(userId));
            });
        } catch (Throwable ignored) {
        }
    }
}
