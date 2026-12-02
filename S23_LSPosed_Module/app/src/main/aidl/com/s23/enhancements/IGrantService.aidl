package com.s23.enhancements;

/** Runs a small fixed set of privileged operations inside a Shizuku user service. */
interface IGrantService {
    int grantPermissions();

    /** Put adbd on a fixed TCP port so ADB works without Wi-Fi (over VPN). */
    int configureAdbTcp(boolean enable);

    /** Restart hooked target apps and services from the fixed scope list. */
    int restartPatchedApps(in String[] forceStopPackages, in String[] serviceKillPackages);
}
