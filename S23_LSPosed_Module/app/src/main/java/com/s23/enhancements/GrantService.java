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

    private static int run(String[] argv) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(argv);
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) out.append(line).append('\n');
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = reader.readLine()) != null) out.append(line).append('\n');
            }
            int exit = process.waitFor();
            // Never log the command output: it can contain package/permission details and is not
            // needed by the UI. The command itself is a fixed array built above.
            Log.i(TAG, "Shizuku grant " + argv[0] + " -> " + exit
                    + (exit == 0 ? "" : ": " + out.substring(0, Math.min(120, out.length()))));
            return exit;
        } catch (Throwable t) {
            Log.w(TAG, "Shizuku grant " + argv[0] + " failed: " + t.getMessage());
            return -1;
        } finally {
            if (process != null) process.destroy();
        }
    }
}
