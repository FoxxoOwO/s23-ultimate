package com.s23.enhancements;

/**
 * Pure-Java constants and policy helpers for the Quick Settings / notification shade lag fix
 * (Flagship Silk optimizations ported from supermegadude/ShadeSwitch, Apache 2.0).
 */
public final class ShadeLagFixPolicy {

    public static final String PREF_ENABLED = PrefKeys.SHADE_LAG_FIX;

    public static final int LEGACY_STEP_X = 10;
    public static final int COLORFUL_STEP_X = 8;
    public static final int WAVE_FPS_CAP = 30;

    /** Duration multiplier for QS/shade ValueAnimators (fewer expensive expand frames). */
    public static final double QS_ANIM_DURATION_SCALE = 0.6;

    private static final long VSYNC_TOLERANCE_NS = 1_500_000L;

    private ShadeLagFixPolicy() {
    }

    public static int effectiveStepX(int originalStepX, int minStepX, boolean enabled) {
        return enabled ? Math.max(originalStepX, minStepX) : originalStepX;
    }

    public static boolean shouldRedrawWave(long nowNanos, long lastRedrawNanos, int capFps) {
        if (capFps <= 0 || lastRedrawNanos <= 0L || nowNanos < lastRedrawNanos) {
            return true;
        }
        long minIntervalNs = 1_000_000_000L / capFps - VSYNC_TOLERANCE_NS;
        return (nowNanos - lastRedrawNanos) >= minIntervalNs;
    }

    public static long scaledDuration(long durationMs, double scale) {
        if (durationMs <= 0) return durationMs;
        return Math.max(1L, (long) (durationMs * scale));
    }

    public static boolean isCacheableTileUri(String scheme, String encodedUserInfo) {
        return "content".equals(scheme) && encodedUserInfo == null;
    }
}
