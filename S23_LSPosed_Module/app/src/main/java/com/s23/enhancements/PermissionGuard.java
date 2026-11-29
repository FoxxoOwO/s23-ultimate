package com.s23.enhancements;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;

/** Diagnostics for the two out-of-band permissions this module needs to work. */
public final class PermissionGuard {

    private PermissionGuard() {
    }

    public static boolean hasWriteSecureSettings(Context ctx) {
        return ctx != null && ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasWriteSettingsAppOp(Context ctx) {
        if (ctx == null) return false;
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_WRITE_SETTINGS,
                    Process.myUid(), ctx.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean allGranted(Context ctx) {
        return hasWriteSecureSettings(ctx) && hasWriteSettingsAppOp(ctx);
    }

    public static String adbCommands(String packageName) {
        return "adb shell pm grant " + packageName
                + " android.permission.WRITE_SECURE_SETTINGS\n"
                + "adb shell appops set " + packageName + " WRITE_SETTINGS allow\n"
                + "adb shell am force-stop " + packageName;
    }
}
