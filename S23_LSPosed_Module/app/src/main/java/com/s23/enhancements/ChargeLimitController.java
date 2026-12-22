package com.s23.enhancements;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "s23enh-charge-limit");
        t.setDaemon(true);
        return t;
    });

    private ChargeLimitController() {
    }

    public static int normalizeLimit(int raw) {
        if (raw <= 0) return OFF;
        if (raw < MIN_LIMIT) return MIN_LIMIT;
        if (raw > MAX_LIMIT) return MAX_LIMIT;
        return raw;
    }

    public static boolean apply(Context ctx, int rawLimit) {
        return apply(ctx, rawLimit, null);
    }

    public static boolean apply(Context ctx, int rawLimit, Runnable onAsyncComplete) {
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
                if (prevMode < 0) {
                    // Never clobber Samsung's stock Battery Protection when no override was active.
                    return true;
                }
                int prevThresh = Settings.Global.getInt(cr, STATE_PREV_THRESHOLD, -1);
                int restoreThresh = (prevThresh >= MIN_LIMIT && prevThresh <= MAX_LIMIT)
                        ? prevThresh : 80;
                boolean okThresh = Settings.Global.putInt(cr, GLOBAL_THRESHOLD, restoreThresh);
                boolean okMode = Settings.Global.putInt(cr, GLOBAL_PROTECT_BATTERY, prevMode);
                Settings.Global.putInt(cr, STATE_PREV_MODE, -1);
                Settings.Global.putInt(cr, STATE_PREV_THRESHOLD, -1);
                return okThresh && okMode;
            }
        } catch (SecurityException se) {
            Log.w(TAG, "ChargeLimitController falling back to su: " + se.getMessage());
            runRootFallback(cr, limit, onAsyncComplete);
            return false;
        } catch (Throwable t) {
            Log.w(TAG, "ChargeLimitController apply failed: " + t.getMessage());
            return false;
        }
    }

    private static void runRootFallback(ContentResolver cr, int limit, Runnable onAsyncComplete) {
        final String cmd;
        if (limit > 0) {
            int savedMode = -1;
            int curMode = 0;
            int curThresh = 80;
            try {
                savedMode = Settings.Global.getInt(cr, STATE_PREV_MODE, -1);
                if (savedMode < 0) {
                    curMode = Settings.Global.getInt(cr, GLOBAL_PROTECT_BATTERY, 0);
                    curThresh = Settings.Global.getInt(cr, GLOBAL_THRESHOLD, 80);
                }
            } catch (Throwable ignored) {
            }
            String prefix = savedMode < 0
                    ? ("settings put global " + STATE_PREV_MODE + " " + curMode
                            + " && settings put global " + STATE_PREV_THRESHOLD + " " + curThresh + " && ")
                    : "";
            cmd = prefix
                    + "settings put global " + GLOBAL_THRESHOLD + " " + limit
                    + " && settings put global " + GLOBAL_PROTECT_BATTERY + " 1";
        } else {
            int savedMode = -1;
            int savedThresh = -1;
            try {
                savedMode = Settings.Global.getInt(cr, STATE_PREV_MODE, -1);
                savedThresh = Settings.Global.getInt(cr, STATE_PREV_THRESHOLD, -1);
            } catch (Throwable ignored) {
            }
            if (savedMode < 0) {
                if (onAsyncComplete != null) MAIN_HANDLER.post(onAsyncComplete);
                return;
            }
            int prevThresh = (savedThresh >= MIN_LIMIT && savedThresh <= MAX_LIMIT) ? savedThresh : 80;
            cmd = "settings put global " + GLOBAL_THRESHOLD + " " + prevThresh
                    + " && settings put global " + GLOBAL_PROTECT_BATTERY + " " + savedMode
                    + " && settings put global " + STATE_PREV_MODE + " -1"
                    + " && settings put global " + STATE_PREV_THRESHOLD + " -1";
        }
        EXECUTOR.execute(() -> {
            try {
                ShellExec.runSu(cmd);
            } catch (Throwable t) {
                Log.w(TAG, "ChargeLimitController su fallback failed: " + t.getMessage());
            } finally {
                if (onAsyncComplete != null) MAIN_HANDLER.post(onAsyncComplete);
            }
        });
    }
}
