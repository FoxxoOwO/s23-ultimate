package com.s23.enhancements;

/**
 * Policy for bypassing Android's {@code STRONG_AUTH_REQUIRED_AFTER_BOOT} lock-screen PIN gate
 * after a soft reboot when CE user storage is already unlocked.
 */
public final class SoftRebootBiometricsPolicy {

    public static final String PREF_ENABLED = PrefKeys.LOCKSCREEN_SOFT_REBOOT_BIOMETRICS;
    public static final int STRONG_AUTH_REQUIRED_AFTER_BOOT = 0x1;

    private SoftRebootBiometricsPolicy() {
    }

    /**
     * Clears {@link #STRONG_AUTH_REQUIRED_AFTER_BOOT} only when enabled AND the user's CE
     * credential-encrypted storage is already unlocked (never bypasses cold-boot FBE).
     */
    public static int stripBootStrongAuthIfUnlocked(
            int flags, boolean enabled, boolean ceUnlocked) {
        if (!enabled || !ceUnlocked) return flags;
        return flags & ~STRONG_AUTH_REQUIRED_AFTER_BOOT;
    }
}
