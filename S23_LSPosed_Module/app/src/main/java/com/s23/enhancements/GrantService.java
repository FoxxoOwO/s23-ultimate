package com.s23.enhancements;

import android.content.Context;
import android.os.Binder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Shizuku user service running as shell/root; used to grant the module's permissions. */
public class GrantService extends IGrantService.Stub {

    private static final String TAG = "S23Enhancer";
    private static final String SELF_PACKAGE = "com.s23.enhancements";

    /** Shizuku forwards the caller's UID to user services; accept only our own package. */
    private static boolean callerAllowed() {
        int uid = Binder.getCallingUid();
        if (uid == android.os.Process.myUid()) return true;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Method getSystemContext = at.getDeclaredMethod("getSystemContext");
            getSystemContext.setAccessible(true);
            Context ctx = (Context) getSystemContext.invoke(thread);
            if (ctx != null) {
                String[] packages = ctx.getPackageManager().getPackagesForUid(uid);
                if (packages != null) {
                    for (String pkg : packages) {
                        if (SELF_PACKAGE.equals(pkg)) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        Log.w(TAG, "Blocked AIDL caller uid=" + uid);
        return false;
    }

    /** Typed operations only: there is intentionally no way to pass an arbitrary command. */
    @Override
    public int grantPermissions() {
        if (!callerAllowed()) return -1;
        // Fixed package: this service is only ever bound by this module's own companion app.
        String pkg = "com.s23.enhancements";
        int a = run(new String[]{"pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"});
        int b = run(new String[]{"appops", "set", pkg, "WRITE_SETTINGS", "allow"});
        return a == 0 && b == 0 ? 0 : (a != 0 ? a : b);
    }

    /** Fixed operations only - no caller-supplied command strings. */
    @Override
    public int configureAdbTcp(boolean enable) {
        if (!callerAllowed()) return -1;
        int a = run(new String[]{"setprop", "service.adb.tcp.port", enable ? "5555" : "0"});
        int b = run(new String[]{"setprop", "ctl.restart", "adbd"});
        return a == 0 && b == 0 ? 0 : (a != 0 ? a : b);
    }

    @Override
    public int setVulkanRenderer(boolean enable) {
        if (!callerAllowed()) return -1;
        if (enable) return run(new String[]{"setprop", "debug.hwui.renderer", "skiavk"});
        // resetprop deletes the property; plain setprop can only blank it.
        int cleared = run(new String[]{"resetprop", "-d", "debug.hwui.renderer"});
        return cleared == 0 ? 0 : run(new String[]{"setprop", "debug.hwui.renderer", ""});
    }

    /** Restart validated non-core packages from the module's hooked scope. */
    @Override
    public int restartPatchedApps(String[] forceStopPackages, String[] serviceKillPackages) {
        if (!callerAllowed()) return -1;
        boolean attempted = false;
        boolean anyOk = false;
        if (forceStopPackages != null) {
            for (String pkg : forceStopPackages) {
                if (!PatchedAppRestarter.isValidPackageName(pkg)
                        || PatchedAppRestarter.isExcludedPackage(pkg)) {
                    continue;
                }
                attempted = true;
                if (run(new String[]{"am", "force-stop", pkg}) == 0) {
                    anyOk = true;
                }
            }
        }
        if (serviceKillPackages != null) {
            for (String pkg : serviceKillPackages) {
                if (!PatchedAppRestarter.isValidPackageName(pkg)
                        || PatchedAppRestarter.isExcludedPackage(pkg)) {
                    continue;
                }
                attempted = true;
                int res = run(new String[]{"killall", pkg});
                if (res != 0) {
                    res = run(new String[]{"am", "force-stop", pkg});
                }
                if (res == 0) {
                    anyOk = true;
                }
            }
        }
        return (!attempted || anyOk) ? 0 : -1;
    }

    @Override
    public int setOtaUpdatesDisabled(boolean disable) {
        if (!callerAllowed()) return -1;
        String verb = disable ? "disable-user" : "enable";
        for (String pkg : OtaDatePolicy.OTA_PACKAGES) {
            int res = run(new String[]{"pm", verb, "--user", "0", pkg});
            if (res != 0) return res;
        }
        return 0;
    }

    private static int run(String[] argv) {
        Process process = null;
        try {
            process = new ProcessBuilder(argv)
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                while (reader.readLine() != null) {
                    // Drain merged stdout/stderr without logging command output.
                }
            }
            int exit;
            try {
                if (!process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    exit = -1;
                } else {
                    exit = process.exitValue();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                return -1;
            }
            // Never log command output: it can contain package/permission details and is not
            // needed by the UI. The command itself is a fixed array built above.
            Log.i(TAG, "Shizuku grant " + argv[0] + " -> " + exit);
            return exit;
        } catch (Throwable t) {
            Log.w(TAG, "Shizuku grant " + argv[0] + " failed: " + t.getMessage());
            return -1;
        } finally {
            if (process != null) process.destroy();
        }
    }
}
