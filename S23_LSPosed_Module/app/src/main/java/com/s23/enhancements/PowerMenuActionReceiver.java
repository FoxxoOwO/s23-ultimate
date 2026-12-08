package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

/**
 * Receives power-menu action requests dispatched from SystemUI and executes the privileged
 * reboot command after verifying the command token stored in {@code Settings.Global} (writable
 * only by the system or apps holding {@code WRITE_SECURE_SETTINGS}).
 */
public class PowerMenuActionReceiver extends BroadcastReceiver {

    private static final String TAG = "S23Enhancer";

    public static final String ACTION_POWER_MENU = "com.s23.enhancements.ACTION_POWER_MENU";
    public static final String CMD_KEY = "s23enh_power_menu_cmd";
    public static final String CMD_SOFT_REBOOT = "soft_reboot";
    public static final String CMD_RECOVERY = "recovery";
    public static final String CMD_DOWNLOAD = "download";

    private static final long MAX_FUTURE_SKEW_MS = 5000L;
    private static final long MAX_AGE_MS = 15000L;

    static String validateCommand(String raw, long nowMs) {
        if (raw == null) return null;
        int sep = raw.indexOf(':');
        if (sep <= 0 || sep >= raw.length() - 1) return null;
        String action = raw.substring(0, sep);
        if (!CMD_SOFT_REBOOT.equals(action)
                && !CMD_RECOVERY.equals(action)
                && !CMD_DOWNLOAD.equals(action)) {
            return null;
        }
        long ts;
        try {
            ts = Long.parseLong(raw.substring(sep + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (nowMs < ts - MAX_FUTURE_SKEW_MS || nowMs - ts > MAX_AGE_MS) {
            return null;
        }
        return action;
    }

    static String buildShellCommand(String action, long nowMs) {
        if (CMD_SOFT_REBOOT.equals(action)) {
            return PatchedAppRestarter.buildZygoteRestartScript(
                    "s23enh_pending_zygote",
                    "s23enh_pending_restart",
                    "s23enh_applied_at",
                    nowMs);
        }
        if (CMD_RECOVERY.equals(action)) {
            return "svc power reboot recovery || reboot recovery";
        }
        if (CMD_DOWNLOAD.equals(action)) {
            return "svc power reboot download || reboot download";
        }
        return null;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_POWER_MENU.equals(intent.getAction())) {
            return;
        }
        ContentResolver cr = context.getContentResolver();
        String raw;
        try {
            raw = Settings.Global.getString(cr, CMD_KEY);
            Settings.Global.putString(cr, CMD_KEY, "");
        } catch (Throwable t) {
            Log.w(TAG, "PowerMenuActionReceiver failed reading cmd: " + t.getMessage());
            return;
        }
        long now = System.currentTimeMillis();
        String action = validateCommand(raw, now);
        if (action == null) {
            Log.w(TAG, "PowerMenuActionReceiver rejected invalid/stale command");
            return;
        }
        String shellCmd = buildShellCommand(action, now);
        if (shellCmd == null) return;

        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                Log.i(TAG, "Executing extended power menu action: " + action);
                Runtime.getRuntime().exec(new String[]{"su", "-c", shellCmd}).waitFor();
            } catch (Throwable t) {
                Log.w(TAG, "PowerMenuActionReceiver exec failed: " + t.getMessage());
            } finally {
                if (pr != null) pr.finish();
            }
        }, "s23enh-power-action").start();
    }
}
