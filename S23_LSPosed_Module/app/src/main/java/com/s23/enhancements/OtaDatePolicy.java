package com.s23.enhancements;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pure policy for the firmware-OTA opt-out and the system date format.
 * Single source of truth for the OTA package list so the root path,
 * the Shizuku path and the store auto-update blocker cannot drift apart.
 */
public final class OtaDatePolicy {

    /** Packages disabled with {@code pm disable-user --user 0} to stop firmware OTA. */
    public static final String[] OTA_PACKAGES = {
            "com.sec.android.soagent",
            "com.wssyncmldm",
            "com.samsung.android.app.updatecenter"
    };

    /** System date format values; "" means Samsung's automatic default. */
    public static final String[] DATE_FORMAT_VALUES = {
            "", "dd.MM.yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy-MM-dd"
    };

    private OtaDatePolicy() {
    }

    /** Shell command that disables (or re-enables) every OTA package in one go. */
    public static String buildOtaCommand(boolean disable) {
        String verb = disable ? "pm disable-user" : "pm enable";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < OTA_PACKAGES.length; i++) {
            if (i > 0) {
                sb.append(" && ");
            }
            sb.append(verb).append(" --user 0 ").append(OTA_PACKAGES[i]);
        }
        return sb.toString();
    }

    /** {@code settings put system date_format <v>}, or the delete form for the default. */
    public static String buildDateFormatCommand(String value) {
        if (value == null || value.isEmpty()) {
            return "settings delete system date_format";
        }
        return "settings put system date_format '" + value + "'";
    }

    public static boolean isKnownDateFormat(String value) {
        return value != null && Arrays.asList(DATE_FORMAT_VALUES).contains(value);
    }

    public static List<String> otaPackages() {
        return Collections.unmodifiableList(Arrays.asList(OTA_PACKAGES));
    }
}
