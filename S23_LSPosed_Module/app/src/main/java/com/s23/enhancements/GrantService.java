package com.s23.enhancements;

import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Shizuku user service running as shell/root; used to grant the module's permissions. */
public class GrantService extends IGrantService.Stub {

    private static final String TAG = "S23Enhancer";

    /** Typed operations only: there is intentionally no way to pass an arbitrary command. */
    @Override
    public int grantPermissions() {
        // Fixed package: this service is only ever bound by this module's own companion app.
        String pkg = "com.s23.enhancements";
        int a = run(new String[]{"pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"});
        int b = run(new String[]{"appops", "set", pkg, "WRITE_SETTINGS", "allow"});
        return a == 0 && b == 0 ? 0 : (a != 0 ? a : b);
    }

    /** Fixed operations only - no caller-supplied command strings. */
    @Override
    public int configureAdbTcp(boolean enable) {
        int a = run(new String[]{"setprop", "service.adb.tcp.port", enable ? "5555" : "0"});
        int b = run(new String[]{"setprop", "ctl.restart", "adbd"});
        return a == 0 && b == 0 ? 0 : (a != 0 ? a : b);
    }

    /** Restart validated non-core packages from the module's hooked scope. */
    @Override
    public int restartPatchedApps(String[] forceStopPackages, String[] serviceKillPackages) {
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
            int exit = process.waitFor();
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
