package com.s23.enhancements;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

/**
 * Pure helpers for extended power-menu actions. The receiver itself is no longer
 * registered in the manifest: the authenticated path is a ContentProvider call from
 * the SystemUI hook process to {@code LocalSummaryProvider.METHOD_POWER_MENU}, which
 * re-checks the caller UID before building the same command here.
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
        // Dead path: not registered in the manifest. Kept as a no-op so a stray explicit
        // broadcast can never execute anything.
        Log.w(TAG, "PowerMenuActionReceiver invoked but not registered; ignoring");
    }
}
