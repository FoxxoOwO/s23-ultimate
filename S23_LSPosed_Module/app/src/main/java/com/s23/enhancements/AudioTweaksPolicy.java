package com.s23.enhancements;

/**
 * Pure policy for custom media volume step granularity (Samsung SoundAssistant {@code media_volume_step_index})
 * and audio safety overrides.
 */
public final class AudioTweaksPolicy {

    public static final String SETTING_MEDIA_VOLUME_STEP_INDEX = "media_volume_step_index";
    public static final int MIN_STEP_INDEX = 1;
    public static final int MAX_STEP_INDEX = 10;
    public static final int DEFAULT_STEP_INDEX = 10;

    private AudioTweaksPolicy() {
    }

    /** Normalizes any persisted or slider value into a Samsung step size ({@code 1..10}). */
    public static int normalizeStepSize(int raw) {
        return stepIndexForVolumeSteps(raw);
    }

    /**
     * Converts either a direct step size ({@code 1..10}) or a legacy total-step count
     * ({@code 17..150}) into Samsung's {@code media_volume_step_index} delta per key press
     * ({@code 1} = finest 150 steps, {@code 10} = stock 15 steps).
     */
    public static int stepIndexForVolumeSteps(int raw) {
        if (raw >= MIN_STEP_INDEX && raw <= MAX_STEP_INDEX) {
            return raw;
        }
        switch (raw) {
            case 150:
                return 1;
            case 75:
                return 2;
            case 50:
                return 3;
            case 38:
                return 4;
            case 30:
                return 5;
            case 25:
                return 6;
            case 22:
                return 7;
            case 19:
                return 8;
            case 17:
                return 9;
            default:
                return DEFAULT_STEP_INDEX;
        }
    }

    /** Parameter string accepted by {@code AudioService#setAudioServiceConfig}. */
    public static String audioServiceConfigParam(int raw) {
        return "sound_assistant;media_volume_step_index=" + stepIndexForVolumeSteps(raw);
    }
}
