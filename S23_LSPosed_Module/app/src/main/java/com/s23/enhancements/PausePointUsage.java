package com.s23.enhancements;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Computes today's foreground usage duration for a target app via {@link UsageStatsManager}
 * (falling back gracefully when Usage Access is not granted).
 */
public final class PausePointUsage {

    public static final int EVENT_RESUMED = 1;
    public static final int EVENT_PAUSED = 2;
    public static final int EVENT_STOPPED = 23;
    public static final int EVENT_SCREEN_NON_INTERACTIVE = 16;
    public static final int EVENT_DEVICE_SHUTDOWN = 26;

    public static final class UsageSample {
        public final String packageName;
        public final int eventType;
        public final long timestampMs;
        public final String activityKey;

        public UsageSample(String packageName, int eventType, long timestampMs) {
            this(packageName, eventType, timestampMs, "");
        }

        public UsageSample(String packageName, int eventType, long timestampMs, String activityKey) {
            this.packageName = packageName;
            this.eventType = eventType;
            this.timestampMs = timestampMs;
            this.activityKey = activityKey != null ? activityKey : "";
        }
    }

    private PausePointUsage() {
    }

    /**
     * Accumulates foreground time spent in {@code targetPackage} between {@code dayStartMs} and
     * {@code nowMs} from chronologically ordered usage events, tracking per-activity instances so
     * intra-app transitions ({@code PAUSED(A) -> RESUMED(B) -> STOPPED(A)}) keep counting time.
     */
    public static long accumulateTodayUsageMs(List<UsageSample> events,
                                              String targetPackage,
                                              long dayStartMs,
                                              long nowMs) {
        if (targetPackage == null || targetPackage.isEmpty() || nowMs <= dayStartMs) {
            return 0L;
        }
        if (events == null || events.isEmpty()) {
            return 0L;
        }
        long maxSpan = nowMs - dayStartMs;
        long total = 0L;
        long sessionStart = -1L;
        Set<String> activeInstances = new HashSet<>();
        boolean seenTargetEvent = false;
        boolean seenGlobalInterrupt = false;

        for (UsageSample ev : events) {
            if (ev == null || ev.timestampMs < dayStartMs || ev.timestampMs > nowMs) {
                continue;
            }
            long ts = ev.timestampMs;
            int type = ev.eventType;
            if (type == EVENT_RESUMED) {
                if (targetPackage.equals(ev.packageName)) {
                    String instKey = !ev.activityKey.isEmpty() ? ev.activityKey : "_default_";
                    if (activeInstances.isEmpty()) {
                        sessionStart = ts;
                    }
                    activeInstances.add(instKey);
                    seenTargetEvent = true;
                } else {
                    if (sessionStart >= 0L) {
                        total += Math.max(0L, ts - sessionStart);
                        sessionStart = -1L;
                    }
                    activeInstances.clear();
                    seenGlobalInterrupt = true;
                }
            } else if (type == EVENT_PAUSED || type == EVENT_STOPPED) {
                if (targetPackage.equals(ev.packageName)) {
                    String instKey = !ev.activityKey.isEmpty() ? ev.activityKey : "_default_";
                    if (activeInstances.remove(instKey)) {
                        if (activeInstances.isEmpty() && sessionStart >= 0L) {
                            total += Math.max(0L, ts - sessionStart);
                            sessionStart = -1L;
                        }
                    } else if (type == EVENT_PAUSED && !seenTargetEvent && !seenGlobalInterrupt) {
                        // App was already open across local midnight.
                        total += Math.max(0L, ts - dayStartMs);
                    }
                    seenTargetEvent = true;
                }
            } else if (type == EVENT_SCREEN_NON_INTERACTIVE || type == EVENT_DEVICE_SHUTDOWN) {
                if (sessionStart >= 0L) {
                    total += Math.max(0L, ts - sessionStart);
                    sessionStart = -1L;
                }
                activeInstances.clear();
                seenGlobalInterrupt = true;
            }
        }
        if (sessionStart >= 0L) {
            total += Math.max(0L, nowMs - sessionStart);
        }
        return Math.min(total, maxSpan);
    }

    /** Formats a foreground duration using caller-provided localized format strings. */
    public static String formatDuration(long ms,
                                        String zeroMin,
                                        String lessThanMin,
                                        String minFmt,
                                        String hrFmt,
                                        String hrMinFmt) {
        if (ms <= 0L) return zeroMin;
        if (ms < 60_000L) return lessThanMin;
        long totalMin = ms / 60_000L;
        if (totalMin < 60L) {
            return String.format(Locale.getDefault(), minFmt, totalMin);
        }
        long h = totalMin / 60L;
        long m = totalMin % 60L;
        if (m == 0L) {
            return String.format(Locale.getDefault(), hrFmt, h);
        }
        return String.format(Locale.getDefault(), hrMinFmt, h, m);
    }

    /** Formats a foreground duration using the module's string resources. */
    public static String formatDuration(Context ctx, long ms) {
        return formatDuration(
                ms,
                ctx.getString(R.string.pause_point_dur_zero),
                ctx.getString(R.string.pause_point_dur_under_min),
                ctx.getString(R.string.pause_point_dur_min),
                ctx.getString(R.string.pause_point_dur_hr),
                ctx.getString(R.string.pause_point_dur_hr_min));
    }

    /** True when the companion app can query {@link UsageStatsManager}. */
    public static boolean hasUsageAccess(Context ctx) {
        if (ctx == null) return false;
        try {
            AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode = appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    ctx.getPackageName());
            if (mode == AppOpsManager.MODE_ALLOWED) return true;
            if (mode == AppOpsManager.MODE_DEFAULT) {
                return ctx.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS)
                        == PackageManager.PERMISSION_GRANTED;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Best-effort root grant for {@code GET_USAGE_STATS}. */
    public static boolean grantUsageAccessViaRoot(Context ctx) {
        if (ctx == null || !ShellExec.isSafeToken(ctx.getPackageName())) return false;
        try {
            int exit = ShellExec.runSu("appops set "
                    + ShellExec.quoteArg(ctx.getPackageName())
                    + " GET_USAGE_STATS allow");
            return exit == 0 && hasUsageAccess(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Queries today's foreground duration (since local midnight) for {@code targetPackage}.
     * Returns {@code -1L} when Usage Access is unavailable or the query fails.
     */
    public static long queryTodayUsageMs(Context ctx, String targetPackage) {
        if (ctx == null || targetPackage == null || targetPackage.isEmpty() || !hasUsageAccess(ctx)) {
            return -1L;
        }
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return -1L;
            long nowMs = System.currentTimeMillis();
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(nowMs);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long dayStartMs = cal.getTimeInMillis();
            if (nowMs <= dayStartMs) return 0L;

            UsageEvents events = usm.queryEvents(dayStartMs, nowMs);
            if (events == null) return 0L;
            List<UsageSample> samples = new ArrayList<>();
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == EVENT_RESUMED
                        || type == EVENT_PAUSED
                        || type == EVENT_STOPPED
                        || type == EVENT_SCREEN_NON_INTERACTIVE
                        || type == EVENT_DEVICE_SHUTDOWN) {
                    String cls = event.getClassName() != null ? event.getClassName() : "";
                    samples.add(new UsageSample(event.getPackageName(), type, event.getTimeStamp(), cls));
                }
            }
            return accumulateTodayUsageMs(samples, targetPackage, dayStartMs, nowMs);
        } catch (Throwable ignored) {
            return -1L;
        }
    }
}
