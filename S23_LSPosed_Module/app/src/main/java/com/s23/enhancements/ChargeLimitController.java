package com.s23.enhancements;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;
import android.util.Log;

/**
 * Applies custom battery charge limits (50%–99%) via Samsung's native Battery Protection
 * settings ({@code protect_battery=1} + {@code battery_protection_threshold=<limit>}), and
 * restores the user's previous Battery Protection mode when disabled ({@code 0}).
 */
public final class ChargeLimitController {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.BATTERY_CHARGE_LIMIT;
    public static final int OFF = 0;
    public static final int MIN_LIMIT = 50;
    public static final int MAX_LIMIT = 99;

    static final String GLOBAL_PROTECT_BATTERY = "protect_battery";
    static final String GLOBAL_THRESHOLD = "battery_protection_threshold";
    static final String STATE_PREV_MODE = "s23enh_state_prev_protect_battery";
    static final String STATE_PREV_THRESHOLD = "s23enh_state_prev_protect_threshold";

    private ChargeLimitController() {
    }

    public static int normalizeLimit(int raw) {
        if (raw <= 0) return OFF;
        if (raw < MIN_LIMIT) return MIN_LIMIT;
        if (raw > MAX_LIMIT) return MAX_LIMIT;
        return raw;
    }

    public static boolean apply(Context ctx, int rawLimit) {
        if (ctx == null) return false;
        final ContentResolver cr = ctx.getContentResolver();
        final int limit = normalizeLimit(rawLimit);
        try {
            if (limit > 0) {
                int savedMode = Settings.Global.getInt(cr, STATE_PREV_MODE, -1);
                if (savedMode < 0) {
                    int curMode = Settings.Global.getInt(cr, GLOBAL_PROTECT_BATTERY, 0);
                    int curThresh = Settings.Global.getInt(cr, GLOBAL_THRESHOLD, 80);
                    Settings.Global.putInt(cr, STATE_PREV_MODE, curMode);
                    Settings.Global.putInt(cr, STATE_PREV_THRESHOLD, curThresh);
                }
                boolean okThresh = Settings.Global.putInt(cr, GLOBAL_THRESHOLD, limit);
                boolean okMode = Settings.Global.putInt(cr, GLOBAL_PROTECT_BATTERY, 1);
                return okThresh && okMode;
            } else {
                int prevMode = Settings.Global.getInt(cr, STATE_PREV_MODE, -1);
                int prevThresh = Settings.Global.getInt(cr, STATE_PREV_THRESHOLD, -1);
                int restoreMode = prevMode >= 0 ? prevMode : 0;
                int restoreThresh = (prevThresh >= MIN_LIMIT && prevThresh <= MAX_LIMIT)
                        ? prevThresh : 80;
                boolean okThresh = Settings.Global.putInt(cr, GLOBAL_THRESHOLD, restoreThresh);
                boolean okMode = Settings.Global.putInt(cr, GLOBAL_PROTECT_BATTERY, restoreMode);
                Settings.Global.putInt(cr, STATE_PREV_MODE, -1);
                Settings.Global.putInt(cr, STATE_PREV_THRESHOLD, -1);
                return okThresh && okMode;
            }
        } catch (SecurityException se) {
            Log.w(TAG, "ChargeLimitController falling back to su: " + se.getMessage());
            runRootFallback(cr, limit);
            return false;
        } catch (Throwable t) {
            Log.w(TAG, "ChargeLimitController apply failed: " + t.getMessage());
            return false;
        }
    }

    private static void runRootFallback(ContentResolver cr, int limit) {
        final String cmd;
        if (limit > 0) {
            cmd = "settings put global " + GLOBAL_THRESHOLD + " " + limit
                    + " && settings put global " + GLOBAL_PROTECT_BATTERY + " 1";
        } else {
            int prevMode = 0;
            int prevThresh = 80;
            try {
                int savedMode = Settings.Global.getInt(cr, STATE_PREV_MODE, -1);
                int savedThresh = Settings.Global.getInt(cr, STATE_PREV_THRESHOLD, -1);
                if (savedMode >= 0) prevMode = savedMode;
                if (savedThresh >= MIN_LIMIT && savedThresh <= MAX_LIMIT) prevThresh = savedThresh;
            } catch (Throwable ignored) {
            }
            cmd = "settings put global " + GLOBAL_THRESHOLD + " " + prevThresh
                    + " && settings put global " + GLOBAL_PROTECT_BATTERY + " " + prevMode
                    + " && settings put global " + STATE_PREV_MODE + " -1"
                    + " && settings put global " + STATE_PREV_THRESHOLD + " -1";
        }
        new Thread(() -> {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", cmd}).waitFor();
            } catch (Throwable t) {
                Log.w(TAG, "ChargeLimitController su fallback failed: " + t.getMessage());
            }
        }, "s23enh-charge-limit").start();
    }
}
