package com.s23.enhancements;

/** Pure value mapping for Phase 1 camera image-tuning controls. Defaults are stock/no-op. */
public final class CameraImageTuning {
    public static final int SHARPNESS_STOCK = 0;
    public static final int SHARPNESS_OFF = 1;
    public static final int SHARPNESS_10 = 2;
    public static final int SHARPNESS_55 = 3;
    public static final int SHARPNESS_100 = 4;
    public static final int SHARPNESS_130 = 5;
    public static final int SHARPNESS_CUSTOM = 6;
    public static final int STOCK = -1;
    public static final int DEFAULT_PERCENT = 100;
    public static final int DEFAULT_INTENSITY = 100;
    public static final int LEAVE_TAG = Integer.MIN_VALUE;

    private CameraImageTuning() {}

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static int normalizeSharpnessMode(int mode) {
        return mode >= SHARPNESS_STOCK && mode <= SHARPNESS_CUSTOM ? mode : SHARPNESS_STOCK;
    }

    /** Returns {android.edge.mode, samsung.android.edge.mode}; LEAVE_TAG means untouched. */
    public static int[] edgeModes(int mode) {
        switch (normalizeSharpnessMode(mode)) {
            case SHARPNESS_OFF: return new int[]{0, 0};
            case SHARPNESS_10: return new int[]{1, 1};
            case SHARPNESS_55: return new int[]{1, 2};
            case SHARPNESS_100: return new int[]{1, 0};
            case SHARPNESS_130: return new int[]{2, 0};
            default: return new int[]{LEAVE_TAG, LEAVE_TAG};
        }
    }

    public static int normalizeNoiseReductionMode(int mode) {
        return mode >= 0 && mode <= 4 ? mode : STOCK;
    }

    public static int normalizeAiDenoiser(int value) {
        return value == 0 || value == 1 ? value : STOCK;
    }

    public static int normalizePercent(int value) { return clamp(value, 0, 200); }
    public static float percentToFloat(int value) { return normalizePercent(value) / 100f; }
    public static int normalizeSignedColor(int value) { return clamp(value, -100, 100); }
    public static int normalizeUnsignedColor(int value) { return clamp(value, 0, 100); }

    public static boolean isColorTuneActive(int contrast, int saturation, int highlight,
            int shadows, int temperature, int tint, int grainPower) {
        return normalizeSignedColor(contrast) != 0 || normalizeSignedColor(saturation) != 0
                || normalizeSignedColor(highlight) != 0 || normalizeSignedColor(shadows) != 0
                || normalizeSignedColor(temperature) != 0 || normalizeSignedColor(tint) != 0
                || normalizeUnsignedColor(grainPower) != 0;
    }
}
