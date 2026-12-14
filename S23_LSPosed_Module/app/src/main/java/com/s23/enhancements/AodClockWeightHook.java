package com.s23.enhancements;

import android.util.Log;

/**
 * Makes the AOD clock use the lock screen stroke weight on the S23 Ultra.
 *
 * <p>Stock keeps {@code SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_FULLSCREEN} at {@code 0}, so
 * {@code aod.ha6.K0} is {@code false} and the AOD falls back to the thin clock. Forcing the two
 * floating-feature flags inside the process switches it to the same clock as the lock screen.
 *
 * <p>The flags are computed in {@code aod.ha6.<clinit>} from {@code SemFloatingFeature#getInt}, so
 * hooking that getter is enough — no field edit and no file patch. The wallpaper side is read by
 * system_server when it starts, hence {@link #installFrozen} there.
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
        install(module, cl, () -> enabled(module));
    }

    /**
     * For system_server: the pref is read once here, because the hook runs on every floating-feature
     * read and a Settings.Global lookup from inside system_server can recurse into the provider.
     */
    static void installFrozen(HookEntry module, ClassLoader cl) {
        final boolean force = enabled(module);
        Log.i("S23Enhancer", "AOD wallpaper flag in system_server: force=" + force);
        install(module, cl, () -> force);
    }

    private static void install(HookEntry module, ClassLoader cl,
                                java.util.function.BooleanSupplier gate) {
        if (module == null || cl == null || sInstalled) return;
        sInstalled = true;

        try {
            Class<?> feature = Class.forName("com.samsung.android.feature.SemFloatingFeature", false, cl);
            module.hookAllMethods(feature, "getInt", chain -> {
                Object key = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if ((FEATURE_FULLSCREEN.equals(key) || FEATURE_BRIGHTNESS_ANIM.equals(key))
                        && gate.getAsBoolean()) {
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
