package com.s23.enhancements;

import android.content.Intent;
import android.os.BatteryManager;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Disables Samsung's <= 5% low-battery restrictions when {@link PrefKeys#BATTERY_NO_LOW_LIMIT} is
 * enabled: prevents DisplayPowerController/PowerManagerService from capping screen brightness and
 * prevents Samsung Camera from locking out capture/flash below 5%.
 */
final class LowBatteryLimitHook {

    private static final String TAG = "S23Enhancer";
    private static final int CAMERA_SAFE_FLOOR_PERCENT = 20;

    private static boolean sCameraInstalled;
    private static boolean sSystemServerInstalled;
    private static volatile Method sGetBatteryLevelMethod;
    private static volatile Object sBatteryManagerInternal;

    private LowBatteryLimitHook() {
    }

    static boolean shouldSuppressBrightnessCap(boolean enabled, int batteryLevel, float capFloat) {
        return enabled && batteryLevel >= 0 && batteryLevel <= 5
                && capFloat > 0f && capFloat <= 0.35f;
    }

    static boolean shouldSuppressAutoBrightnessLimit(
            boolean enabled, int batteryLevel, int upperLimit) {
        return enabled && batteryLevel >= 0 && batteryLevel <= 5
                && upperLimit >= 0 && upperLimit <= 100;
    }

    static synchronized void installInCamera(HookEntry entry, ClassLoader cl) {
        if (sCameraInstalled || entry == null) return;
        sCameraInstalled = true;

        try {
            entry.hookAllMethods(Intent.class, "getIntExtra", chain -> {
                Object res = chain.proceed();
                if (!entry.isPref(PrefKeys.BATTERY_NO_LOW_LIMIT, false)) return res;
                if (chain.getArgs().isEmpty() || !BatteryManager.EXTRA_LEVEL.equals(chain.getArg(0))) {
                    return res;
                }
                Object self = chain.getThisObject();
                if (self instanceof Intent && Intent.ACTION_BATTERY_CHANGED.equals(((Intent) self).getAction())
                        && res instanceof Integer && (Integer) res >= 0 && (Integer) res < CAMERA_SAFE_FLOOR_PERCENT) {
                    return CAMERA_SAFE_FLOOR_PERCENT;
                }
                return res;
            });
            entry.hookAllMethods(BatteryManager.class, "getIntProperty", chain -> {
                Object res = chain.proceed();
                if (!entry.isPref(PrefKeys.BATTERY_NO_LOW_LIMIT, false)) return res;
                if (!chain.getArgs().isEmpty()
                        && Integer.valueOf(BatteryManager.BATTERY_PROPERTY_CAPACITY).equals(chain.getArg(0))
                        && res instanceof Integer && (Integer) res >= 0 && (Integer) res < CAMERA_SAFE_FLOOR_PERCENT) {
                    return CAMERA_SAFE_FLOOR_PERCENT;
                }
                return res;
            });
            Log.i(TAG, "Hooked Camera low-battery floor");
        } catch (Throwable t) {
            Log.w(TAG, "Camera low-battery hook failed: " + t.getMessage());
        }
    }

    static synchronized void installInSystemServer(HookEntry entry, ClassLoader cl) {
        if (sSystemServerInstalled || entry == null || cl == null) return;
        sSystemServerInstalled = true;

        try {
            Class<?> dpc = cl.loadClass("com.android.server.display.DisplayPowerController");
            entry.hookAllMethods(dpc, "setBrightnessCap", chain -> {
                boolean enabled = entry.isPref(PrefKeys.BATTERY_NO_LOW_LIMIT, false);
                if (enabled && !chain.getArgs().isEmpty() && chain.getArg(0) instanceof Float) {
                    float cap = (Float) chain.getArg(0);
                    int level = currentBatteryLevel(cl);
                    if (shouldSuppressBrightnessCap(true, level, cap)) {
                        return null;
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked DisplayPowerController#setBrightnessCap for <=5% bypass");
        } catch (Throwable t) {
            Log.w(TAG, "DisplayPowerController#setBrightnessCap hook skipped: " + t.getMessage());
        }

        try {
            Class<?> pms = cl.loadClass("com.android.server.power.PowerManagerService");
            for (String mName : new String[]{"setAutoBrightnessLimit", "semSetAutoBrightnessLimit"}) {
                try {
                    entry.hookAllMethods(pms, mName, chain -> {
                        if (entry.isPref(PrefKeys.BATTERY_NO_LOW_LIMIT, false)
                                && chain.getArgs().size() >= 2
                                && chain.getArg(1) instanceof Number) {
                            int upper = ((Number) chain.getArg(1)).intValue();
                            int level = currentBatteryLevel(cl);
                            if (shouldSuppressAutoBrightnessLimit(true, level, upper)) {
                                return null;
                            }
                        }
                        return chain.proceed();
                    });
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static int currentBatteryLevel(ClassLoader cl) {
        try {
            Object bmi = sBatteryManagerInternal;
            Method getter = sGetBatteryLevelMethod;
            if (bmi == null || getter == null) {
                Class<?> ls = Class.forName("com.android.server.LocalServices", false, cl);
                Class<?> bmiCls = Class.forName("android.os.BatteryManagerInternal", false, cl);
                bmi = ls.getMethod("getService", Class.class).invoke(null, bmiCls);
                if (bmi == null) return -1;
                getter = bmiCls.getMethod("getBatteryLevel");
                sBatteryManagerInternal = bmi;
                sGetBatteryLevelMethod = getter;
            }
            Object lvl = getter.invoke(bmi);
            return lvl instanceof Integer ? (Integer) lvl : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
