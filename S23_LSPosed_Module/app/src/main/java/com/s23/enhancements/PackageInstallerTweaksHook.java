package com.s23.enhancements;

import android.content.pm.PackageInstaller;
import android.util.Log;

import java.lang.reflect.Field;

/**
 * Allows downgrading installed apps and installing legacy APKs ({@code targetSdk < 23}) via
 * Android's package installer when {@link PrefKeys#SYSTEM_ALLOW_APK_DOWNGRADE} is enabled.
 */
final class PackageInstallerTweaksHook {

    private static final String TAG = "S23Enhancer";
    static final int INSTALL_ALLOW_DOWNGRADE = 0x00000080;
    static final int INSTALL_REQUEST_DOWNGRADE = 0x00100000;
    static final int INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK = 0x01000000;

    private static boolean sInstalled;

    private PackageInstallerTweaksHook() {
    }

    static int applyInstallFlags(int currentFlags, boolean enabled) {
        if (!enabled) return currentFlags;
        return currentFlags
                | INSTALL_ALLOW_DOWNGRADE
                | INSTALL_REQUEST_DOWNGRADE
                | INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK;
    }

    static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        for (String clsName : new String[]{
                "com.android.server.pm.InstallPackageHelper",
                "com.android.server.pm.PackageManagerServiceUtils"
        }) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                entry.hookAllMethods(cls, "checkDowngrade", chain -> {
                    if (entry.isPref(PrefKeys.SYSTEM_ALLOW_APK_DOWNGRADE, false)) {
                        return null;
                    }
                    return chain.proceed();
                });
                Log.i(TAG, "Hooked " + clsName + "#checkDowngrade");
            } catch (Throwable ignored) {
            }
        }

        try {
            Class<?> pis = cl.loadClass("com.android.server.pm.PackageInstallerService");
            entry.hookAllMethods(pis, "createSessionInternal", chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_ALLOW_APK_DOWNGRADE, false)) {
                    for (Object arg : chain.getArgs()) {
                        if (arg instanceof PackageInstaller.SessionParams) {
                            patchSessionParams((PackageInstaller.SessionParams) arg);
                            break;
                        }
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }

        try {
            Class<?> sessionCls = cl.loadClass("com.android.server.pm.PackageInstallerSession");
            entry.hookConstructors(sessionCls, chain -> {
                if (entry.isPref(PrefKeys.SYSTEM_ALLOW_APK_DOWNGRADE, false)) {
                    for (Object arg : chain.getArgs()) {
                        if (arg instanceof PackageInstaller.SessionParams) {
                            patchSessionParams((PackageInstaller.SessionParams) arg);
                            break;
                        }
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked PackageInstallerSession constructors for legacy SDK / downgrade");
        } catch (Throwable ignored) {
        }
    }

    private static void patchSessionParams(PackageInstaller.SessionParams params) {
        try {
            Field f = HookEntry.findField(params.getClass(), "installFlags");
            if (f != null) {
                int updated = applyInstallFlags(f.getInt(params), true);
                f.setInt(params, updated);
            }
        } catch (Throwable ignored) {
        }
    }
}
