package com.s23.enhancements;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure-Java state and transition helpers for Samsung PD Charging Bypass (Pause USB PD Charging).
 *
 * Framework {@code BatteryService} mirrors {@code Settings.System} {@code "pass_through"} (0/1)
 * to {@code /sys/class/power_supply/battery/pass_through} globally (outside Game Booster too),
 * and sets {@link #BATTERY_MISC_EVENT_DIRECT_POWER_MODE} in {@code ACTION_BATTERY_CHANGED}'s
 * {@code "misc_event"} extra whenever a compatible USB PD charger is actively bypassing battery
 * charging.
 */
public final class PdBypassPolicy {

    public static final String PREF_ENABLED = PrefKeys.BATTERY_PD_BYPASS;
    public static final String PREF_AUTO_APPS = PrefKeys.BATTERY_PD_BYPASS_AUTO_APPS;
    public static final String SYSTEM_SETTING_PASS_THROUGH = "pass_through";
    public static final int BATTERY_MISC_EVENT_DIRECT_POWER_MODE = 0x4000;
    public static final String EXTRA_MISC_EVENT = "misc_event";

    public static final String ACTION_STATE_CHANGED = "com.s23.enhancements.PD_BYPASS_STATE";
    public static final String ACTION_DISABLE = "com.s23.enhancements.PD_BYPASS_DISABLE";
    public static final String EXTRA_BYPASS_ACTIVE = "bypass_active";
    public static final String SELF_PACKAGE = "com.s23.enhancements";

    private PdBypassPolicy() {
    }

    public static Set<String> parseAutoApps(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        for (String part : csv.split(",")) {
            String pkg = part.trim();
            if (PatchedAppRestarter.isValidPackageName(pkg)) {
                out.add(pkg);
            }
        }
        return out;
    }

    public static boolean shouldBypassBeActive(boolean manualEnabled, boolean autoAppForeground) {
        return manualEnabled || autoAppForeground;
    }

    public static boolean isDirectPowerActive(int miscEvent, int plugged) {
        return plugged != 0 && (miscEvent & BATTERY_MISC_EVENT_DIRECT_POWER_MODE) != 0;
    }

    public static boolean shouldShowNotification(boolean prefEnabled, boolean directPowerActive) {
        return prefEnabled && directPowerActive;
    }

    public static boolean shouldReassertPassThrough(boolean prefEnabled, int systemPassThrough) {
        return prefEnabled && systemPassThrough != 1;
    }
}
