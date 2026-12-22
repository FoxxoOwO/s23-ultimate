package com.s23.enhancements;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Recovers performance after soft reboots (triggered by KernelSU/modules or S23 Enhancer) where
 * {@code zygote64}/{@code system_server} restart without firing {@code init.svc.zygote=restarting}
 * or without restarting Samsung/Qualcomm performance HALs and unfreezing cgroup freezers.
 */
public final class SoftRebootPerfFix {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX;
    static final long HEAL_TIMEOUT_MS = 8_000L;
    static final long STALE_MARGIN_TICKS = 1500L;

    static final String[][] PERF_HAL_SERVICES = {
            {"vendor.samsung.hardware.hyper-default", "vendor.samsung.hardware.hyper-service"},
            {"vendor.samsung.power-default", "android.hardware.power.samsung-service"},
            {"perfsdkserver", "perfsdkserver"},
            {"perfmond", "perfmond"},
            {"emservice", "emservice"},
            {"sec-thermal-1-0", "vendor.samsung.hardware.thermal@1.0-service"},
            {"perf-hal-2-3", "vendor.qti.hardware.perf-hal-service"},
            {"vendor.perfservice", "perfservice"}
    };

    static final String[] FREEZER_PATHS = {
            "/dev/freezer/olaf/freezer.state",
            "/dev/freezer/frozen/freezer.state",
            "/dev/freezer/abnormal/freezer.state"
    };

    private SoftRebootPerfFix() {
    }

    static boolean isServiceStale(
            long serviceStartTicks, long zygoteStartTicks, boolean softRebootConfirmed) {
        if (serviceStartTicks < 0L || zygoteStartTicks <= 0L) return false;
        if (softRebootConfirmed && serviceStartTicks < zygoteStartTicks) return true;
        return serviceStartTicks + STALE_MARGIN_TICKS < zygoteStartTicks;
    }

    /** Shell compound block that thaws cgroup freezers and restarts all perf/thermal/HAL services. */
    public static String buildThawAndRestartHalsSnippet() {
        StringBuilder sb = new StringBuilder("{ for f in");
        for (String path : FREEZER_PATHS) {
            sb.append(' ').append(ShellExec.quoteArg(path));
        }
        sb.append("; do [ -w \"$f\" ] && echo THAWED > \"$f\" 2>/dev/null; done; for s in");
        for (String[] pair : PERF_HAL_SERVICES) {
            sb.append(' ').append(ShellExec.quoteArg(pair[0]));
        }
        sb.append("; do [ -n \"$(getprop \"init.svc.$s\")\" ] && setprop ctl.restart \"$s\"; done; true; }");
        return sb.toString();
    }

    static String buildForceHealScript() {
        return buildThawAndRestartHalsSnippet();
    }

    public static final class Diagnostics {
        public final int totalHals;
        public final int staleHals;
        public final int deadHyperLocks;
        public final String summary;
        public final String detail;

        Diagnostics(int totalHals, int staleHals, int deadHyperLocks, String summary, String detail) {
            this.totalHals = totalHals;
            this.staleHals = staleHals;
            this.deadHyperLocks = deadHyperLocks;
            this.summary = summary;
            this.detail = detail;
        }

        public boolean hasIssues() {
            return staleHals > 0 || deadHyperLocks > 0;
        }
    }

    private static String quotedPairs() {
        StringBuilder pairs = new StringBuilder();
        for (String[] pair : PERF_HAL_SERVICES) {
            if (pairs.length() > 0) pairs.append(' ');
            pairs.append(ShellExec.quoteArg(pair[0] + ":" + pair[1]));
        }
        return pairs.toString();
    }

    private static String quotedFreezers() {
        StringBuilder freezers = new StringBuilder();
        for (String path : FREEZER_PATHS) {
            if (freezers.length() > 0) freezers.append(' ');
            freezers.append(ShellExec.quoteArg(path));
        }
        return freezers.toString();
    }

    static String buildAutoHealScript() {
        String pairs = quotedPairs();
        String freezers = quotedFreezers();
        return "zpid=$(pidof zygote64 2>/dev/null | awk '{print $1}')\n"
                + "[ -n \"$zpid\" ] || exit 0\n"
                + "zstart=$(sed 's/.*) //' \"/proc/$zpid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "case \"$zstart\" in ''|*[!0-9]*) exit 0 ;; esac\n"
                + "soft_reboot=0\n"
                + "psdk_pid=$(pidof perfsdkserver 2>/dev/null | awk '{print $1}')\n"
                + "if [ -n \"$psdk_pid\" ]; then\n"
                + "  psdk_st=$(sed 's/.*) //' \"/proc/$psdk_pid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "  case \"$psdk_st\" in ''|*[!0-9]*) ;; *) [ \"$psdk_st\" -lt \"$zstart\" ] && soft_reboot=1 ;; esac\n"
                + "fi\n"
                + "restarted=0\n"
                + "for pair in " + pairs + "; do\n"
                + "  svc=${pair%%:*}\n"
                + "  proc=${pair##*:}\n"
                + "  pid=$(pidof \"$proc\" 2>/dev/null | awk '{print $1}')\n"
                + "  [ -n \"$pid\" ] || continue\n"
                + "  st=$(sed 's/.*) //' \"/proc/$pid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "  case \"$st\" in ''|*[!0-9]*) continue ;; esac\n"
                + "  stale=0\n"
                + "  if [ \"$soft_reboot\" -eq 1 ] && [ \"$st\" -lt \"$zstart\" ]; then stale=1\n"
                + "  elif [ $((st + " + STALE_MARGIN_TICKS + ")) -lt \"$zstart\" ]; then stale=1\n"
                + "  fi\n"
                + "  if [ \"$stale\" -eq 1 ] && [ -n \"$(getprop \"init.svc.$svc\")\" ]; then\n"
                + "    setprop ctl.restart \"$svc\"\n"
                + "    restarted=$((restarted + 1))\n"
                + "  fi\n"
                + "done\n"
                + "if [ \"$restarted\" -gt 0 ]; then\n"
                + "  for f in " + freezers + "; do\n"
                + "    [ -w \"$f\" ] && echo THAWED > \"$f\" 2>/dev/null\n"
                + "  done\n"
                + "  echo \"restarted=$restarted\"\n"
                + "fi\n"
                + "exit 0";
    }

    /** Read-only root snapshot of HAL start times vs zygote64, HyPer locks, freezers and CPU caps. */
    static String buildDiagnosticsScript() {
        String pairs = quotedPairs();
        String freezers = quotedFreezers();
        return "zpid=$(pidof zygote64 2>/dev/null | awk '{print $1}')\n"
                + "zstart=''\n"
                + "if [ -n \"$zpid\" ]; then\n"
                + "  zstart=$(sed 's/.*) //' \"/proc/$zpid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "fi\n"
                + "echo \"ZYGOTE=$zpid|$zstart\"\n"
                + "soft_reboot=0\n"
                + "psdk_pid=$(pidof perfsdkserver 2>/dev/null | awk '{print $1}')\n"
                + "if [ -n \"$psdk_pid\" ]; then\n"
                + "  psdk_st=$(sed 's/.*) //' \"/proc/$psdk_pid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "  case \"$psdk_st\" in ''|*[!0-9]*) ;; *) case \"$zstart\" in ''|*[!0-9]*) ;; *) [ \"$psdk_st\" -lt \"$zstart\" ] && soft_reboot=1 ;; esac ;; esac\n"
                + "fi\n"
                + "for pair in " + pairs + "; do\n"
                + "  svc=${pair%%:*}\n"
                + "  proc=${pair##*:}\n"
                + "  pid=$(pidof \"$proc\" 2>/dev/null | awk '{print $1}')\n"
                + "  st=''\n"
                + "  stale=0\n"
                + "  if [ -n \"$pid\" ]; then\n"
                + "    st=$(sed 's/.*) //' \"/proc/$pid/stat\" 2>/dev/null | awk '{print $20}')\n"
                + "    case \"$st\" in ''|*[!0-9]*) ;; *) case \"$zstart\" in ''|*[!0-9]*) ;; *) "
                + "if [ \"$soft_reboot\" -eq 1 ] && [ \"$st\" -lt \"$zstart\" ]; then stale=1; "
                + "elif [ $((st + " + STALE_MARGIN_TICKS + ")) -lt \"$zstart\" ]; then stale=1; fi ;; esac ;; esac\n"
                + "  fi\n"
                + "  echo \"HAL=$svc|$proc|$pid|$st|$stale\"\n"
                + "done\n"
                + "for f in " + freezers + "; do\n"
                + "  echo \"FREEZER=$f=$(cat \"$f\" 2>/dev/null)\"\n"
                + "done\n"
                + "for p in /sys/devices/system/cpu/cpufreq/policy*; do\n"
                + "  [ -d \"$p\" ] || continue\n"
                + "  pol=${p##*/}\n"
                + "  echo \"CPU=$pol:$(cat \"$p/scaling_cur_freq\" 2>/dev/null):$(cat \"$p/scaling_max_freq\" 2>/dev/null):$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null)\"\n"
                + "done\n"
                + "dumpsys vendor.samsung.hardware.hyper.ISehHyPer/default 2>/dev/null | while IFS= read -r line; do\n"
                + "  case \"$line\" in *'|'*'=>'*) ;;\n"
                + "    *) continue ;; esac\n"
                + "  pid=$(printf '%s' \"$line\" | awk -F'|' '{gsub(/[^0-9]/, \"\", $2); print $2}')\n"
                + "  info=${line#*=> }\n"
                + "  [ -n \"$pid\" ] || continue\n"
                + "  if [ -d \"/proc/$pid\" ]; then alive=alive; else alive=dead; fi\n"
                + "  echo \"HYPER_LOCK=$pid|$alive|$info\"\n"
                + "done\n"
                + "exit 0";
    }

    /** Parses the output of {@link #buildDiagnosticsScript()} into a structured diagnostic summary. */
    public static Diagnostics parseDiagnostics(String rawOutput) {
        return parseDiagnostics(null, rawOutput);
    }

    /** Context-aware variant returning localized UI strings when {@code ctx} is non-null. */
    public static Diagnostics parseDiagnostics(Context ctx, String rawOutput) {
        if (rawOutput == null || rawOutput.trim().isEmpty()) {
            return new Diagnostics(0, 0, 0,
                    str(ctx, R.string.diag_perf_root_unavailable, "⚪ root unavailable"),
                    str(ctx, R.string.diag_perf_root_required,
                            "Root access is required to inspect performance HALs."));
        }
        String zygoteLine = null;
        List<String> halLines = new ArrayList<>();
        List<String> freezerLines = new ArrayList<>();
        List<String> cpuLines = new ArrayList<>();
        List<String> hyperLines = new ArrayList<>();
        int totalHals = 0;
        int staleHals = 0;
        int deadHyperLocks = 0;

        for (String line : rawOutput.split("\r?\n")) {
            if (line.startsWith("ZYGOTE=")) {
                String[] parts = line.substring(7).split("\\|", -1);
                String zpid = parts.length > 0 && !parts[0].isEmpty() ? parts[0] : "?";
                String zst = parts.length > 1 && !parts[1].isEmpty() ? parts[1] : "?";
                zygoteLine = str(ctx, R.string.diag_perf_zygote_header,
                        "zygote64 PID " + zpid + " (start " + zst + ")", zpid, zst);
            } else if (line.startsWith("HAL=")) {
                String[] parts = line.substring(4).split("\\|", -1);
                if (parts.length < 5) continue;
                totalHals++;
                boolean stale = "1".equals(parts[4]);
                if (stale) staleHals++;
                String pid = parts[2].isEmpty()
                        ? str(ctx, R.string.diag_perf_hal_stopped, "stopped")
                        : str(ctx, R.string.diag_perf_pid, "PID " + parts[2], parts[2]);
                String tag = stale
                        ? str(ctx, R.string.diag_perf_hal_stale, "❌ STALE")
                        : (parts[2].isEmpty() ? "⚪" : "✅");
                halLines.add("• " + parts[0] + ": " + tag + " (" + pid + ")");
            } else if (line.startsWith("FREEZER=")) {
                String val = line.substring(8);
                int eq = val.indexOf('=');
                if (eq > 0) {
                    String path = val.substring(0, eq);
                    String state = val.substring(eq + 1).trim();
                    String name = path.replace("/dev/freezer/", "").replace("/freezer.state", "");
                    freezerLines.add("• " + name + ": " + (state.isEmpty()
                            ? str(ctx, R.string.diag_perf_freezer_unknown, "unknown") : state));
                }
            } else if (line.startsWith("CPU=")) {
                String[] parts = line.substring(4).split(":", -1);
                if (parts.length >= 4) {
                    String curMhz = formatMhz(parts[1]);
                    String maxMhz = formatMhz(parts[2]);
                    String hwMhz = formatMhz(parts[3]);
                    cpuLines.add(str(ctx, R.string.diag_perf_cpu_line,
                            "• " + parts[0] + ": " + curMhz + " / max " + maxMhz + " (hw " + hwMhz + ")",
                            parts[0], curMhz, maxMhz, hwMhz));
                }
            } else if (line.startsWith("HYPER_LOCK=")) {
                String[] parts = line.substring(11).split("\\|", 3);
                if (parts.length >= 3) {
                    boolean dead = "dead".equals(parts[1]);
                    if (dead) deadHyperLocks++;
                    String state = dead
                            ? str(ctx, R.string.diag_perf_hyper_dead, "DEAD")
                            : str(ctx, R.string.diag_perf_hyper_alive, "alive");
                    hyperLines.add("• PID " + parts[0] + " (" + state + "): " + parts[2].trim());
                }
            }
        }

        if (totalHals == 0) {
            return new Diagnostics(0, 0, deadHyperLocks,
                    str(ctx, R.string.diag_perf_root_unavailable, "⚪ root unavailable"),
                    str(ctx, R.string.diag_perf_no_hal_status, "Could not read HAL process status."));
        }

        int healthy = totalHals - staleHals;
        String summary;
        if (staleHals == 0 && deadHyperLocks == 0) {
            summary = str(ctx, R.string.diag_perf_summary_ok,
                    "✅ " + healthy + "/" + totalHals + " HALs OK · 0 dead HyPer locks",
                    healthy, totalHals);
        } else {
            summary = str(ctx, R.string.diag_perf_summary_issues,
                    "⚠ " + staleHals + " stale HALs · " + deadHyperLocks + " dead HyPer locks",
                    staleHals, deadHyperLocks);
        }

        StringBuilder detail = new StringBuilder();
        if (zygoteLine != null) detail.append(zygoteLine).append("\n\n");
        detail.append(str(ctx, R.string.diag_perf_hals_header,
                "HALs (" + healthy + "/" + totalHals + " OK):", healthy, totalHals)).append('\n');
        for (String h : halLines) detail.append(h).append('\n');
        if (!hyperLines.isEmpty()) {
            detail.append('\n').append(str(ctx, R.string.diag_perf_hyper_header, "HyPer locks:")).append('\n');
            for (String l : hyperLines) detail.append(l).append('\n');
        }
        if (!cpuLines.isEmpty()) {
            detail.append('\n').append(str(ctx, R.string.diag_perf_cpu_header, "CPU frequency caps:")).append('\n');
            for (String c : cpuLines) detail.append(c).append('\n');
        }
        if (!freezerLines.isEmpty()) {
            detail.append('\n').append(str(ctx, R.string.diag_perf_freezer_header, "Cgroup freezers:")).append('\n');
            for (String f : freezerLines) detail.append(f).append('\n');
        }
        return new Diagnostics(totalHals, staleHals, deadHyperLocks, summary, detail.toString().trim());
    }

    private static String str(Context ctx, int resId, String fallback, Object... args) {
        if (ctx == null) return fallback;
        return args.length == 0 ? ctx.getString(resId) : ctx.getString(resId, args);
    }

    private static String formatMhz(String khzRaw) {
        try {
            long khz = Long.parseLong(khzRaw.trim());
            return (khz / 1000L) + " MHz";
        } catch (Throwable ignored) {
            return "?";
        }
    }

    public static Diagnostics collectDiagnostics() {
        return collectDiagnostics(null);
    }

    public static Diagnostics collectDiagnostics(Context ctx) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", buildDiagnosticsScript()},
                    null,
                    5_000L);
            if (r.exitCode != 0) {
                return new Diagnostics(0, 0, 0,
                        str(ctx, R.string.diag_perf_root_unavailable, "⚪ root unavailable"),
                        str(ctx, R.string.diag_perf_root_required,
                                "Root access is required to inspect performance HALs."));
            }
            return parseDiagnostics(ctx, r.output);
        } catch (Throwable t) {
            return new Diagnostics(0, 0, 0,
                    str(ctx, R.string.diag_perf_root_unavailable, "⚪ root unavailable"),
                    String.valueOf(t.getMessage()));
        }
    }

    /** Restarts only perf/HAL services whose processes predate {@code zygote64}. */
    public static boolean healIfStale() {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", buildAutoHealScript()},
                    null,
                    HEAL_TIMEOUT_MS);
            if (r.exitCode == 0 && r.output != null && r.output.contains("restarted=")) {
                Log.i(TAG, "Recovered stale perf HALs after soft reboot: " + r.output.trim());
            }
            return r.exitCode == 0;
        } catch (Throwable t) {
            Log.w(TAG, "Soft-reboot auto-heal failed: " + t.getMessage());
            return false;
        }
    }

    /** Unconditionally thaws freezers and restarts all 8 perf/thermal/HAL services. */
    public static boolean healNow() {
        try {
            return ShellExec.runSu(buildForceHealScript(), null, HEAL_TIMEOUT_MS) == 0;
        } catch (Throwable t) {
            Log.w(TAG, "Manual soft-reboot perf fix failed: " + t.getMessage());
            return false;
        }
    }
}
