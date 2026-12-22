package com.s23.enhancements;

/**
 * Pure policy helpers and constants for Android Auto ({@code com.google.android.projection.gearhead})
 * hooks. All rules target Gearhead directly without touching {@code com.google.android.gms}.
 */
public final class AndroidAutoPolicy {

    public static final String TARGET_PACKAGE = "com.google.android.projection.gearhead";
    public static final String PLAY_STORE_PACKAGE = "com.android.vending";
    private static final String GMS_PACKAGE = "com.google.android.gms";

    public static final String PREF_ALLOW_ALL_APPS = PrefKeys.AA_ALLOW_ALL_APPS;
    public static final String PREF_UNLOCK_KEYBOARD = PrefKeys.AA_UNLOCK_KEYBOARD;
    public static final String PREF_BYPASS_RESTRICTIONS = PrefKeys.AA_BYPASS_RESTRICTIONS;

    // CarSensorEvent sensor types (com.google.android.gms.car.CarSensorEvent).
    public static final int SENSOR_TYPE_SPEED = 2;
    public static final int SENSOR_TYPE_PARKING_BRAKE = 7;
    public static final int SENSOR_TYPE_DRIVING_STATUS = 11;

    // DrivingStatus bitmask flags.
    public static final int DRIVING_STATUS_NO_KEYBOARD_INPUT = 0x2;

    // android.car.drivingstate.CarUxRestrictions bitmask flags.
    public static final int UX_RESTRICTIONS_NO_KEYBOARD = 0x200;

    // High safe limit replacing small tap/list caps without overflowing callers.
    public static final int UNLIMITED_CONTENT_ITEMS = 999;

    private AndroidAutoPolicy() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    /** Returns true when a queried package should appear as installed by Google Play inside Gearhead. */
    public static boolean shouldSpoofInstaller(String currentInstaller, String targetPackage) {
        if (targetPackage == null || targetPackage.isEmpty()) return false;
        if (PLAY_STORE_PACKAGE.equals(targetPackage)
                || TARGET_PACKAGE.equals(targetPackage)
                || GMS_PACKAGE.equals(targetPackage)) {
            return false;
        }
        return !PLAY_STORE_PACKAGE.equals(currentInstaller);
    }

    public static int filterDrivingStatus(
            int rawStatus, boolean unlockKeyboard, boolean bypassRestrictions) {
        if (bypassRestrictions) return 0;
        if (unlockKeyboard) return rawStatus & ~DRIVING_STATUS_NO_KEYBOARD_INPUT;
        return rawStatus;
    }

    public static int filterUxRestrictions(
            int rawRestrictions, boolean unlockKeyboard, boolean bypassRestrictions) {
        if (bypassRestrictions) return 0;
        if (unlockKeyboard) return rawRestrictions & ~UX_RESTRICTIONS_NO_KEYBOARD;
        return rawRestrictions;
    }

    public static boolean shouldSpoofParked(boolean unlockKeyboard, boolean bypassRestrictions) {
        return unlockKeyboard || bypassRestrictions;
    }

    public static int filterContentLimit(int rawLimit, boolean bypassRestrictions) {
        return bypassRestrictions ? Math.max(rawLimit, UNLIMITED_CONTENT_ITEMS) : rawLimit;
    }
}
