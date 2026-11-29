package com.s23.enhancements;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import com.s23.enhancements.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight hook health channel. LSPosed hook processes write their status to
 * Settings.Global; the companion app renders it so a silently failed hook is visible.
 */
public final class HookDiagnostics {

    public static final String PREFIX = "s23enh_hooks_";
    public static final String KEY_UPDATED_AT = PREFIX + "updated_at";
    public static final String KEY_ERRORS = PREFIX + "errors";
    public static final String KEY_LAST_ERROR = PREFIX + "last_error";

    private static final String[] SUBSYSTEMS = {
            "camera", "settings", "systemui", "aod", "recents", "system_server", "telephony"
    };

    private HookDiagnostics() {
    }

    public static void report(Context ctx, String subsystem, boolean ok) {
        try {
            Settings.Global.putInt(ctx.getContentResolver(), PREFIX + subsystem, ok ? 1 : 2);
            Settings.Global.putLong(ctx.getContentResolver(), KEY_UPDATED_AT,
                    System.currentTimeMillis());
        } catch (Throwable t) {
            Log.w("S23Enhancer", "hook status write failed: " + t.getMessage());
        }
    }

    public static void reportError(Context ctx, String subsystem, String detail) {
        report(ctx, subsystem, false);
        try {
            int count = Settings.Global.getInt(ctx.getContentResolver(), KEY_ERRORS, 0);
            Settings.Global.putInt(ctx.getContentResolver(), KEY_ERRORS, count + 1);
            String msg = (subsystem + ": " + (detail == null ? "unknown" : detail)).trim();
            if (msg.length() > 240) msg = msg.substring(0, 240);
            Settings.Global.putString(ctx.getContentResolver(), KEY_LAST_ERROR, msg);
        } catch (Throwable ignored) {
        }
    }

    private static int status(Context ctx, String subsystem) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), PREFIX + subsystem, 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Short status line for the preference summary. */
    public static String summary(Context ctx) {
        StringBuilder sb = new StringBuilder();
        for (String subsystem : SUBSYSTEMS) {
            int s = status(ctx, subsystem);
            if (s == 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(subsystem).append(s == 1 ? " ✅" : " ❌");
        }
        if (sb.length() == 0) return ctx.getString(R.string.diag_hooks_none);
        int errors = 0;
        try {
            errors = Settings.Global.getInt(ctx.getContentResolver(), KEY_ERRORS, 0);
        } catch (Throwable ignored) {
        }
        if (errors > 0) sb.append(" · ").append(ctx.getString(R.string.diag_hooks_errors, errors));
        return sb.toString();
    }

    /** Multi-line detail shown in the dialog. */
    public static String detail(Context ctx) {
        StringBuilder sb = new StringBuilder(ctx.getString(R.string.diag_hooks_detail_title))
                .append('\n');
        for (String subsystem : SUBSYSTEMS) {
            int s = status(ctx, subsystem);
            sb.append("• ").append(subsystem).append(": ").append(
                    s == 1 ? ctx.getString(R.string.diag_hooks_ok)
                           : s == 2 ? ctx.getString(R.string.diag_hooks_failed)
                                    : ctx.getString(R.string.diag_hooks_unknown)).append('\n');
        }
        try {
            long ts = Settings.Global.getLong(ctx.getContentResolver(), KEY_UPDATED_AT, 0L);
            if (ts > 0L) {
                sb.append('\n').append(ctx.getString(R.string.diag_hooks_last_update,
                        new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                                .format(new Date(ts))));
            }
            int errors = Settings.Global.getInt(ctx.getContentResolver(), KEY_ERRORS, 0);
            sb.append('\n').append(ctx.getString(R.string.diag_hooks_errors, errors));
            String last = Settings.Global.getString(ctx.getContentResolver(), KEY_LAST_ERROR);
            if (last != null && !last.isEmpty()) {
                sb.append('\n').append(ctx.getString(R.string.diag_hooks_last_error, last));
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }
}
