package com.s23.enhancements;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Policy deciding whether a PackageInstaller session request should be rejected as a silent
 * background auto-update for a user-selected package.
 */
public final class AutoUpdateBlockPolicy {

    public static final String PREF_ENABLED = PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE;
    public static final String PREF_PACKAGES = PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES;

    public static final Set<String> STORE_INSTALLERS = buildStoreInstallers();

    private static Set<String> buildStoreInstallers() {
        // Firmware OTA agents double as app stores, so they share the single OTA list.
        Set<String> installers = new HashSet<>(Arrays.asList(
                "com.android.vending",
                "com.sec.android.app.samsungapps"));
        installers.addAll(OtaDatePolicy.otaPackages());
        return Collections.unmodifiableSet(installers);
    }

    private AutoUpdateBlockPolicy() {
    }

    /** Parses a comma-separated package list, trimming tokens and ignoring blank entries. */
    public static Set<String> parsePackages(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (String raw : csv.split(",")) {
            String trimmed = raw.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /** Returns true if {@code installerPkg} is a known store or OTA app-update source. */
    public static boolean isStoreInstaller(String installerPkg) {
        return installerPkg != null && STORE_INSTALLERS.contains(installerPkg);
    }

    /**
     * Blocks silent background installs from recognized stores for target packages in {@code csv}.
     * Foreground store sessions remain allowed so manual user-initiated updates continue to work.
     */
    public static boolean shouldBlock(
            boolean enabled,
            String csv,
            String installerPkg,
            String targetPkg,
            boolean installerInForeground) {
        if (!enabled || installerInForeground || targetPkg == null) {
            return false;
        }
        if (!isStoreInstaller(installerPkg)) {
            return false;
        }
        return parsePackages(csv).contains(targetPkg);
    }
}
