package com.s23.enhancements;

import android.util.Log;

/**
 * Makes the AOD clock use the lock screen stroke weight on the S23 Ultra.
 *
 * <p>Stock keeps {@code SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_FULLSCREEN} at {@code 0}, so
 * {@code aod.ha6.K0} is {@code false} and the AOD falls back to the thin clock. Forcing the two
 * floating-feature flags inside the AOD process switches it to the same clock as the lock screen,
 * without enabling the wallpaper itself (measured on SM-S918B: wallpaper setting {@code 0} still
 * gives the thick clock as long as the flags report {@code 1}).
 *
 * <p>The flags are computed in {@code aod.ha6.<clinit>} from {@code SemFloatingFeature#getInt}, so
 * hooking that getter is enough — no field edit and no file patch.
 */
final class AodClockWeightHook {

    private static final String TAG = "S23Enhancer";
    private static final String FEATURE_FULLSCREEN = "SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_FULLSCREEN";
    private static final String FEATURE_BRIGHTNESS_ANIM =
            "SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_BRIGHTNESS_ANIMATION";

    private static boolean sInstalled;

    private AodClockWeightHook() {
    }

    static void install(HookEntry module, ClassLoader cl) {
        if (module == null || cl == null || sInstalled) return;
        sInstalled = true;

        try {
            Class<?> feature = Class.forName("com.samsung.android.feature.SemFloatingFeature", false, cl);
            module.hookAllMethods(feature, "getInt", chain -> {
                Object key = chain.getArg(0);
                if (enabled(module) && (FEATURE_FULLSCREEN.equals(key) || FEATURE_BRIGHTNESS_ANIM.equals(key))) {
                    return 1;
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked SemFloatingFeature#getInt for AOD clock weight");
        } catch (Throwable t) {
            module.reportIssue("aod", "SemFloatingFeature getInt hook", t);
        }
    }

    private static boolean enabled(HookEntry module) {
        // Two switches, one hook: the clock is thick either way, the wallpaper setting differs.
        return module.isPref(PrefKeys.AOD_CLOCK_WEIGHT, false)
                || module.isPref(PrefKeys.AOD_CLOCK_WALLPAPER, false);
    }
}
