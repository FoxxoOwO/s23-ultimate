package com.s23.enhancements;

import android.os.Binder;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Prevents {@code PowerManagerService} from waking up the screen when a charger is plugged in
 * or unplugged ({@code WAKE_REASON_PLUGGED_IN = 3} / {@code android.server.power:PLUGGED:*}).
 */
public final class ChargeWakeHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.BATTERY_NO_WAKE_ON_CHARGE;
    static final int WAKE_REASON_PLUGGED_IN = 3;

    private static final AtomicBoolean sLoggedSuppressed = new AtomicBoolean(false);

    private ChargeWakeHook() {
    }

    static boolean isPlugWakeCall(int reason, Object details) {
        if (reason == WAKE_REASON_PLUGGED_IN) {
            return true;
        }
        return details instanceof String
                && ((String) details).startsWith("android.server.power:PLUGGED:");
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> pmsClass = cl.loadClass("com.android.server.power.PowerManagerService");
            int hooked = 0;
            for (Method m : pmsClass.getDeclaredMethods()) {
                if (!"wakePowerGroupLocked".equals(m.getName()) || m.getParameterCount() < 4) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object reasonObj = chain.getArg(2);
                    Object detailsObj = chain.getArg(3);
                    if (reasonObj instanceof Integer
                            && isPlugWakeCall((Integer) reasonObj, detailsObj)) {
                        long token = Binder.clearCallingIdentity();
                        boolean enabled;
                        try {
                            enabled = entry.isPref(PREF, false);
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        if (enabled) {
                            if (sLoggedSuppressed.compareAndSet(false, true)) {
                                Log.i(TAG, "Suppressed screen wake on charger change: " + detailsObj);
                            }
                            return null;
                        }
                    }
                    return chain.proceed();
                });
                hooked++;
            }
            Log.i(TAG, "Hooked PowerManagerService#wakePowerGroupLocked (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook PowerManagerService wake-on-plug: " + t.getMessage());
        }
    }
}
