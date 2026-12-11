package com.s23.enhancements;

/** Runs a small fixed set of privileged operations inside a Shizuku user service. */
interface IGrantService {
    int grantPermissions();

    /** Put adbd on a fixed TCP port so ADB works without Wi-Fi (over VPN). */
    int configureAdbTcp(boolean enable);

    /** Force Skia's Vulkan backend (debug.hwui.renderer) or fall back to the stock OpenGL one. */
    int setVulkanRenderer(boolean enable);

    /** Restart hooked target apps and services from the fixed scope list. */
    int restartPatchedApps(in String[] forceStopPackages, in String[] serviceKillPackages);

    /** Disable/enable Samsung's fixed OTA updater packages (firmware updates). */
    int setOtaUpdatesDisabled(boolean disable);
}
