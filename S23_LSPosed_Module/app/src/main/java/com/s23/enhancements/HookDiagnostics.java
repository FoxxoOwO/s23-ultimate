package com.s23.enhancements;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import com.s23.enhancements.R;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight hook health channel. LSPosed hook processes write their status to
 * Settings.Global; the companion app aggregates the per-process rows and renders them.
 *
 * Keys are namespaced by PID: several hooked processes report the same subsystem (e.g. both
 * dressroom and aodservice report "aod"), so a shared key let a healthy process overwrite a
 * failure. The error counter is also per-PID to avoid lost increments.
 */
public final class HookDiagnostics {

    public static final String PREFIX = "s23enh_hooks_";
    public static final String KEY_UPDATED_AT = PREFIX + "updated_at";
    public static final String KEY_ERRORS = PREFIX + "errors";
    public static final String KEY_LAST_ERROR = PREFIX + "last_error";

    private static final String[] PROJECTION = {"name", "value"};
    private static final String[] SUBSYSTEMS = {
            "camera", "settings", "systemui", "aod", "recents", "system_server", "telephony",
            "settings_search", "lool_autoclean", "notes", "myfiles", "galaxystore",
            "playstore", "telecom", "quickshare", "daagent", "wallet", "onehand", "android_auto", "gboard", "photos", "maps"
    };
    /** Per-PID rows older than this are dropped even when /proc is not readable. */
    static final long MAX_ROW_AGE_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final AtomicBoolean sLegacyPurged = new AtomicBoolean(false);
    private static final AtomicInteger sErrorCount = new AtomicInteger(0);
    private static final Set<String> FAILED_IN_PROCESS =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private HookDiagnostics() {
    }

    private static String pidKey(String base) {
        return base + "_" + Process.myPid();
    }

    public static void report(Context ctx, String subsystem, boolean ok) {
        if (!ok) {
            FAILED_IN_PROCESS.add(subsystem);
        } else if (FAILED_IN_PROCESS.contains(subsystem)) {
            return;
        }
        try {
            ContentResolver cr = ctx.getContentResolver();
            Settings.Global.putInt(cr, pidKey(PREFIX + subsystem), ok ? 1 : 2);
            Settings.Global.putLong(cr, pidKey(KEY_UPDATED_AT), System.currentTimeMillis());
        } catch (Throwable t) {
            Log.w("S23Enhancer", "hook status write failed: " + t.getMessage());
        }
    }

    public static void reportError(Context ctx, String subsystem, String detail) {
        report(ctx, subsystem, false);
        try {
            ContentResolver cr = ctx.getContentResolver();
            int count = sErrorCount.incrementAndGet();
            Settings.Global.putInt(cr, pidKey(KEY_ERRORS), count);
            String msg = (subsystem + ": " + (detail == null ? "unknown" : detail)).trim();
            if (msg.length() > 240) msg = msg.substring(0, 240);
            Settings.Global.putString(cr, pidKey(KEY_LAST_ERROR), msg);
        } catch (Throwable ignored) {
        }
    }

    /** All s23enh_hooks_* rows from Settings.Global (reads need no permission). */
    private static Map<String, String> readAll(Context ctx) {
        Map<String, String> out = new HashMap<>();
        try (Cursor c = ctx.getContentResolver().query(
                Settings.Global.CONTENT_URI, PROJECTION, null, null, null)) {
            if (c == null) return out;
            int n = c.getColumnIndex("name");
            int v = c.getColumnIndex("value");
            if (n < 0 || v < 0) return out;
            while (c.moveToNext()) {
                String key = c.getString(n);
                if (key != null && key.startsWith(PREFIX)) {
                    out.put(key, c.getString(v));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** True when the remainder of a key is empty (legacy) or a numeric PID. */
    static boolean matches(String key, String base) {
        if (!key.startsWith(base)) return false;
        String suffix = key.substring(base.length());
        if (suffix.isEmpty()) return true;
        if (suffix.charAt(0) == '_') suffix = suffix.substring(1);
        if (suffix.isEmpty()) return false;
        for (int i = 0; i < suffix.length(); i++) {
            if (suffix.charAt(i) < '0' || suffix.charAt(i) > '9') return false;
        }
        return true;
    }

    /** Worst status wins across the processes reporting the same subsystem. */
    static int status(Map<String, String> all, String subsystem) {
        int result = 0;
        String base = PREFIX + subsystem;
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (!matches(e.getKey(), base)) continue;
            try {
                int s = Integer.parseInt(e.getValue());
                if (s == 2) return 2;
                if (s == 1) result = 1;
            } catch (Throwable ignored) {
            }
        }
        return result;
    }

    static int errors(Map<String, String> all) {
        int total = 0;
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (!matches(e.getKey(), KEY_ERRORS)) continue;
            try {
                total += Integer.parseInt(e.getValue());
            } catch (Throwable ignored) {
            }
        }
        return total;
    }

    private static long updatedAt(Map<String, String> all) {
        long latest = 0L;
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (!matches(e.getKey(), KEY_UPDATED_AT)) continue;
            try {
                latest = Math.max(latest, Long.parseLong(e.getValue()));
            } catch (Throwable ignored) {
            }
        }
        return latest;
    }

    static String lastErrors(Map<String, String> all) {
        Set<String> messages = new LinkedHashSet<>();
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (!matches(e.getKey(), KEY_LAST_ERROR)) continue;
            if (e.getValue() != null && !e.getValue().isEmpty()) messages.add(e.getValue());
        }
        StringBuilder sb = new StringBuilder();
        for (String msg : messages) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(msg);
            if (sb.length() > 600) {
                sb.setLength(600);
                break;
            }
        }
        return sb.toString();
    }

    /** Remove the pre-per-PID rows once, so a healthy process cannot mask a stale failure. */
    private static void purgeLegacy(Context ctx) {
        if (!sLegacyPurged.compareAndSet(false, true)) return;
        try {
            String[] legacy = new String[SUBSYSTEMS.length + 3];
            for (int i = 0; i < SUBSYSTEMS.length; i++) legacy[i] = PREFIX + SUBSYSTEMS[i];
            legacy[SUBSYSTEMS.length] = KEY_UPDATED_AT;
            legacy[SUBSYSTEMS.length + 1] = KEY_ERRORS;
            legacy[SUBSYSTEMS.length + 2] = KEY_LAST_ERROR;
            SettingsMirror.delete(ctx, legacy);
        } catch (Throwable ignored) {
        }
    }

    /** PID encoded in a namespaced key, or -1 when the key carries no PID suffix. */
    static int pidFrom(String key) {
        int i = key.lastIndexOf('_');
        if (i < 0 || i + 1 >= key.length()) return -1;
        try {
            return Integer.parseInt(key.substring(i + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** True when /proc exposes other uids; with hidepid every other PID looks dead. */
    private static boolean canSeeOtherPids() {
        return new File("/proc/1").exists();
    }

    /**
     * Keys of PIDs whose last report is older than {@code maxAgeMs}. Rows of a PID share
     * the {@code updated_at} timestamp key; a PID without a parseable timestamp is kept.
     */
    static Set<String> staleKeys(Map<String, String> all, long nowMs, long maxAgeMs) {
        Set<Integer> stalePids = new LinkedHashSet<>();
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (!matches(e.getKey(), KEY_UPDATED_AT)) continue;
            int pid = pidFrom(e.getKey());
            if (pid <= 0) continue;
            try {
                if (nowMs - Long.parseLong(e.getValue()) > maxAgeMs) stalePids.add(pid);
            } catch (Throwable ignored) {
            }
        }
        Set<String> stale = new LinkedHashSet<>();
        for (String key : all.keySet()) {
            int pid = pidFrom(key);
            if (pid > 0 && stalePids.contains(pid)) stale.add(key);
        }
        return stale;
    }

    /** Age-based purge: works also when /proc hides other PIDs (hidepid mounts). */
    private static void purgeStaleRows(Context ctx, Map<String, String> all) {
        Set<String> stale = staleKeys(all, System.currentTimeMillis(), MAX_ROW_AGE_MS);
        if (!stale.isEmpty()) {
            SettingsMirror.delete(ctx, stale.toArray(new String[0]));
            all.keySet().removeAll(stale);
        }
    }

    /** Drop rows left behind by processes that are gone, so the table cannot grow forever. */
    private static void purgeDeadPids(Context ctx, Map<String, String> all) {
        if (!canSeeOtherPids()) return;
        Set<String> dead = new LinkedHashSet<>();
        for (String key : all.keySet()) {
            int pid = pidFrom(key);
            if (pid <= 0 || pid == Process.myPid()) continue;
            if (!new File("/proc/" + pid).exists()) dead.add(key);
        }
        if (!dead.isEmpty()) {
            SettingsMirror.delete(ctx, dead.toArray(new String[0]));
            all.keySet().removeAll(dead);
        }
    }

    /** Short status line for the preference summary. */
    public static String summary(Context ctx) {
        purgeLegacy(ctx);
        Map<String, String> all = readAll(ctx);
        purgeDeadPids(ctx, all);
        purgeStaleRows(ctx, all);
        StringBuilder sb = new StringBuilder();
        for (String subsystem : SUBSYSTEMS) {
            int s = status(all, subsystem);
            if (s == 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(subsystem).append(s == 1 ? " ✅" : " ❌");
        }
        if (sb.length() == 0) return ctx.getString(R.string.diag_hooks_none);
        int count = errors(all);
        if (count > 0) sb.append(" · ").append(ctx.getString(R.string.diag_hooks_errors, count));
        return sb.toString();
    }

    /** Multi-line detail shown in the dialog. */
    public static String detail(Context ctx) {
        purgeLegacy(ctx);
        Map<String, String> all = readAll(ctx);
        purgeDeadPids(ctx, all);
        purgeStaleRows(ctx, all);
        StringBuilder sb = new StringBuilder(ctx.getString(R.string.diag_hooks_detail_title))
                .append('\n');
        for (String subsystem : SUBSYSTEMS) {
            int s = status(all, subsystem);
            sb.append("• ").append(subsystem).append(": ").append(
                    s == 1 ? ctx.getString(R.string.diag_hooks_ok)
                           : s == 2 ? ctx.getString(R.string.diag_hooks_failed)
                                    : ctx.getString(R.string.diag_hooks_unknown)).append('\n');
        }
        long ts = updatedAt(all);
        if (ts > 0L) {
            sb.append('\n').append(ctx.getString(R.string.diag_hooks_last_update,
                    new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                            .format(new Date(ts))));
        }
        int count = errors(all);
        sb.append('\n').append(ctx.getString(R.string.diag_hooks_errors, count));
        String last = lastErrors(all);
        if (!last.isEmpty()) {
            sb.append('\n').append(ctx.getString(R.string.diag_hooks_last_error, last));
        }
        sb.append('\n').append(scsIdentity(ctx));
        return sb.toString();
    }

    /** Age of the Samsung Account (SCS) identity the cloud summary bridge borrows from Notes. */
    private static String scsIdentity(Context ctx) {
        long at = NotesMyFilesBridge.identityTimestamp(ctx);
        if (at <= 0L) return ctx.getString(R.string.diag_scs_missing);
        long minutes = Math.max(0L, (System.currentTimeMillis() - at) / 60000L);
        return ctx.getString(R.string.diag_scs_age, minutes);
    }
}
