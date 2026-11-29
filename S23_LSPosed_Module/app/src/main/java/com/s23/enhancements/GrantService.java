package com.s23.enhancements;

import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Shizuku user service running as shell/root; used to grant the module's permissions. */
public class GrantService extends IGrantService.Stub {

    private static final String TAG = "S23Enhancer";

    @Override
    public int exec(String command) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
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
            Log.i(TAG, "Shizuku grant command '" + command + "' -> " + exit + ": " + out);
            return exit;
        } catch (Throwable t) {
            Log.w(TAG, "Shizuku grant command failed: " + t.getMessage());
            return -1;
        } finally {
            if (process != null) process.destroy();
        }
    }
}
