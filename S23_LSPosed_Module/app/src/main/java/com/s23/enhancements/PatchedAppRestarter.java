package com.s23.enhancements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds safe restart plans for hooked target packages declared in {@code R.array.xposed_scope}.
 *
 * Skips critical system/phone processes that cannot be restarted without soft-rebooting the
 * device, handles bound system services via process kill + am force-stop fallback, and defers
 * {@code com.android.systemui} to restart last.
 */
public final class PatchedAppRestarter {

    public static final String SYSTEMUI_PACKAGE = "com.android.systemui";

    public static final Set<String> SCOPE_PACKAGES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "system",
                    "android",
                    "com.sec.android.app.camera",
                    "com.android.settings",
                    "com.android.systemui",
                    "com.samsung.android.incallui",
                    "com.samsung.android.dialer",
                    "com.samsung.android.app.telephonyui",
                    "com.android.phone",
                    "com.samsung.android.app.aodservice",
                    "com.samsung.android.app.dressroom",
                    "com.sec.android.app.launcher",
                    "com.samsung.android.spay",
                    "com.samsung.android.spayfw",
                    "com.samsung.android.spaymini",
                    "com.samsung.android.samsungpass",
                    "com.sec.android.app.myfiles",
                    "com.samsung.android.app.notes",
                    "com.sec.android.easyonehand",
                    "com.sec.android.app.samsungapps",
                    "com.android.vending",
                    "com.android.server.telecom",
                    "com.samsung.android.app.sharelive",
                    "com.samsung.android.da.daagent",
                    "com.android.settings.intelligence",
                    "com.samsung.android.lool",
                    "com.google.android.projection.gearhead",
                    "com.google.android.inputmethod.latin",
                    "com.google.android.apps.photos",
                    "com.google.android.apps.maps",
                    "com.google.android.googlequicksearchbox",
                    "com.vivaldi.browser",
                    "com.android.chrome",
                    "com.sec.android.app.sbrowser",
                    "com.brave.browser",
                    "org.mozilla.firefox"
            )));

    private static final Set<String> EXCLUDED_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "system",
                    "android",
                    "com.android.phone",
                    "com.s23.enhancements"
            )));

    private static final Set<String> SERVICE_KILL_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.sec.android.easyonehand",
                    "com.samsung.android.app.aodservice"
            )));

    public static final class Plan {
        public final List<String> forceStopPackages;
        public final List<String> serviceKillPackages;
        public final boolean restartSystemUi;

        Plan(List<String> forceStopPackages, List<String> serviceKillPackages, boolean restartSystemUi) {
            this.forceStopPackages = Collections.unmodifiableList(forceStopPackages);
            this.serviceKillPackages = Collections.unmodifiableList(serviceKillPackages);
            this.restartSystemUi = restartSystemUi;
        }

        public int totalCount() {
            return forceStopPackages.size() + serviceKillPackages.size() + (restartSystemUi ? 1 : 0);
        }
    }

    private PatchedAppRestarter() {
    }

    public static boolean isExcludedPackage(String pkg) {
        return pkg == null || EXCLUDED_PACKAGES.contains(pkg);
    }

    public static boolean isAllowedScopePackage(String pkg) {
        return isValidPackageName(pkg) && SCOPE_PACKAGES.contains(pkg) && !isExcludedPackage(pkg);
    }

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.length() < 3) return false;
        if (pkg.startsWith(".") || pkg.endsWith(".") || pkg.contains("..")) return false;
        boolean hasDot = false;
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            if (c == '.') {
                hasDot = true;
            } else if (!((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_')) {
                return false;
            }
        }
        return hasDot;
    }

    public static Plan buildPlan(String[] scopePackages) {
        List<String> forceStop = new ArrayList<>();
        List<String> serviceKill = new ArrayList<>();
        boolean restartSysUi = false;

        if (scopePackages != null) {
            Set<String> seen = new LinkedHashSet<>();
            for (String raw : scopePackages) {
                if (raw == null) continue;
                String pkg = raw.trim();
                if (!seen.add(pkg) || isExcludedPackage(pkg) || !isValidPackageName(pkg)) {
                    continue;
                }
                if (SYSTEMUI_PACKAGE.equals(pkg)) {
                    restartSysUi = true;
                } else if (SERVICE_KILL_PACKAGES.contains(pkg)) {
                    serviceKill.add(pkg);
                } else {
                    forceStop.add(pkg);
                }
            }
        }
        return new Plan(forceStop, serviceKill, restartSysUi);
    }

    public static String buildRootShellScript(Plan plan) {
        StringBuilder sb = new StringBuilder();
        if (plan != null) {
            for (String pkg : plan.forceStopPackages) {
                if (!isValidPackageName(pkg) || isExcludedPackage(pkg)) continue;
                sb.append("am force-stop ").append(pkg).append('\n');
            }
            for (String pkg : plan.serviceKillPackages) {
                if (!isValidPackageName(pkg) || isExcludedPackage(pkg)) continue;
                sb.append("(killall ").append(pkg)
                        .append(" 2>/dev/null || pkill -x ").append(pkg)
                        .append(" 2>/dev/null || am force-stop ").append(pkg)
                        .append(")\n");
            }
        }
        sb.append("true");
        return sb.toString();
    }

    public static String buildZygoteRestartScript(
            String pendingZygoteKey, String pendingRestartKey, String appliedAtKey, long nowMs) {
        return "settings put global " + pendingZygoteKey + " 0"
                + " && settings put global " + pendingRestartKey + " ''"
                + " && settings put global " + appliedAtKey + " " + nowMs
                + " && sleep 1"
                + " && " + SoftRebootPerfFix.buildThawAndRestartHalsSnippet()
                + "; setprop ctl.restart surfaceflinger"
                + "; if [ \"$(getprop init.svc.zygote)\" != restarting ]; then setprop ctl.restart zygote; fi";
    }

    public static boolean isZygotePendingActive(long pendingAt, long systemStartedAt) {
        if (pendingAt <= 0L) return false;
        return !(systemStartedAt > 0L && systemStartedAt >= pendingAt);
    }

    /** Returns {@code true} when {@code system_server} started before the currently installed APK. */
    public static boolean isSystemServerOutdated(
            long systemStartedAt, long apkInstalledAt, long appliedAt) {
        if (apkInstalledAt <= 0L || appliedAt >= apkInstalledAt) return false;
        return systemStartedAt > 0L && systemStartedAt < apkInstalledAt;
    }
}
