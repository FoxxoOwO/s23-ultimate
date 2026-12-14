package com.s23.enhancements;

import android.util.Log;

/**
 * Enables the aptX HD Bluetooth codec Samsung disables on the S23, modelled on the
 * s23-ultra-tweaks module's aptxhd tweak (#50).
 *
 * Samsung ships the aptX HD encoder in libbluetooth_jni.so but isSupportedCodecSs()
 * returns false for codec type 3 ("Disable APTX HD"). One byte (cmp w8,#3 -> cmp w8,#7
 * at a fixed offset) lets type 3 through. The patched copy is made on-device from the
 * phone's own stock library (exact MD5 checked both ways), bind-mounted over the APEX
 * library in the global mount namespace, and aptx_hd is added to the A2DP offload
 * capability property. The mount alone does not make Bluetooth load the patched
 * library - zygote puts its own APEX mount over the bind in the Bluetooth namespace
 * (verified on device) - so prepare*() only stages everything and the actual switch
 * happens at the next zygote restart, which MainActivity drives through its normal
 * pending-restart Apply flow. Only the S918BXXSAGZK4 build's library is supported;
 * anything else is refused by MD5.
 *
 * The bind mount does not survive a reboot: MainActivity re-prepares it on open while
 * the preference is on and queues the zygote restart (same pattern as the network-mode
 * carrier patch).
 */
public final class AptxHdUnlock {

    private static final String TAG = "S23Enhancer";

    static final String LIB_PATH = "/apex/com.android.bt/lib64/libbluetooth_jni.so";
    static final String STOCK_MD5 = "c4064afd6508ad8e73b966e4f5c380b2";
    static final String PATCHED_MD5 = "2b22dd2a14c88c2c97fc9784eb54dccc";
    static final long PATCH_OFFSET = 9804017L;
    static final String PROP = "persist.bluetooth.samsung.a2dp_offload.cap";
    /** Stock capability value of the one supported build (S918BXXSAGZK4); used to repair a
     * truncated value when no undo file exists. */
    static final String STOCK_CAP = "sbc-aptx-ssc-hifi";

    private static final String WORK_DIR = "/data/adb/s23enh/aptxhd";
    private static final String PATCHED_COPY = WORK_DIR + "/libbluetooth_jni.patched.so";
    private static final String UNDO_FILE = WORK_DIR + "/cap.undo";

    private AptxHdUnlock() {
    }

    /**
     * Stages the patch + capability property (patched copy, bind mount, cap). Takes
     * effect at the next zygote restart, which MainActivity drives via its pending-restart
     * Apply flow right after calling prepareForRestart(). Safe to call again.
     */
    public static boolean prepareApply() {
        try {
            String target = resolveTarget();
            if (target.isEmpty()) return false;
            String md5 = md5Of(target);
            if (PATCHED_MD5.equals(md5)) {
                // Already patched (mounted by us or by the tweaks module): make sure the
                // capability property carries aptx_hd and the mount is present.
                if (!ensureCap()) return false;
                if (!isMounted(target) && mountNow(target) != 0) return false;
                return true;
            }
            if (!STOCK_MD5.equals(md5)) {
                Log.w(TAG, "aptX HD: unsupported Bluetooth library build (md5 " + md5 + ")");
                return false;
            }
            if (!PATCHED_MD5.equals(md5Of(PATCHED_COPY))) {
                if (runSu("mkdir -p " + WORK_DIR) != 0) return false;
                String tmp = PATCHED_COPY + ".new";
                String qTarget = ShellExec.quoteArg(target);
                String qTmp = ShellExec.quoteArg(tmp);
                String qCopy = ShellExec.quoteArg(PATCHED_COPY);
                if (runSu("cp " + qTarget + " " + qTmp) != 0) return false;
                if (runSu("printf '\\035' | dd of=" + qTmp + " bs=1 seek=" + PATCH_OFFSET
                        + " conv=notrunc") != 0) return false;
                if (!PATCHED_MD5.equals(md5Of(tmp))) {
                    Log.w(TAG, "aptX HD: patched copy failed MD5 verification");
                    return false;
                }
                if (runSu("mv " + qTmp + " " + qCopy) != 0) return false;
            }
            String qCopy = ShellExec.quoteArg(PATCHED_COPY);
            runSu("chown 0:0 " + qCopy + "; chmod 644 " + qCopy
                    + "; chcon u:object_r:system_file:s0 " + qCopy + " 2>/dev/null; true");
            saveUndoOnce();
            if (!ensureCap()) return false;
            if (!isMounted(target) && mountNow(target) != 0) return false;
            return PATCHED_MD5.equals(md5Of(target));
        } catch (Throwable t) {
            Log.w(TAG, "aptX HD prepare failed: " + t.getMessage());
            return false;
        }
    }

    /** Stages either side of the switch for the pending zygote restart. */
    public static boolean prepareForRestart(boolean enable) {
        boolean ok = enable ? prepareApply() : prepareRemove();
        Log.i(TAG, "aptX HD prepareForRestart(enable=" + enable + ") -> " + ok);
        return ok;
    }

    /** Unmounts the patched library and restores the capability property; takes effect
     * at the next zygote restart. */
    public static boolean prepareRemove() {
        try {
            String target = resolveTarget();
            // Peel every stacked bind (an earlier build's broken mountpoint check could
            // stack several) until the path resolves to the stock library again.
            for (int i = 0; i < 3 && !target.isEmpty() && isMounted(target); i++) {
                String qTarget = ShellExec.quoteArg(target);
                ShellExec.runSuM("umount " + qTarget + " || umount -l " + qTarget,
                        ShellExec.DEFAULT_TIMEOUT_MS);
            }
            String saved = readUndo();
            String cap = saved != null ? saved : capWithoutAptxHd(getProp(PROP));
            if (!cap.contains("sbc") || !ShellExec.isSafeToken(cap)) cap = STOCK_CAP;
            runSu("setprop " + PROP + " " + ShellExec.quoteArg(cap));
            runSu("rm -f " + ShellExec.quoteArg(UNDO_FILE));
            return !isMounted(target) && !getProp(PROP).contains("aptx_hd");
        } catch (Throwable t) {
            Log.w(TAG, "aptX HD prepareRemove failed: " + t.getMessage());
            return false;
        }
    }

    /** True when the patched library is staged/mounted, capability carries aptx_hd, and
     * either Bluetooth has loaded the patched library or Bluetooth is currently stopped. */
    public static boolean isApplied() {
        try {
            String target = resolveTarget();
            String cap = getProp(PROP);
            boolean staged = !target.isEmpty() && PATCHED_MD5.equals(md5Of(target))
                    && isMounted(target) && cap.contains("aptx_hd") && cap.contains("sbc");
            if (!staged) return false;
            String pids = ShellExec.captureSu("pidof com.android.bluetooth").trim();
            return isAppliedState(true, pids, btLoadedPatched(target, pids));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isAppliedState(boolean staged, String bluetoothPids, boolean btLoadedPatched) {
        if (!staged) return false;
        if (bluetoothPids == null || bluetoothPids.trim().isEmpty()) {
            return true;
        }
        return btLoadedPatched;
    }

    static String capWithAptxHd(String cap) {
        String c = cap == null ? "" : cap;
        if (c.contains("aptx_hd")) return c;
        return c.isEmpty() ? "aptx_hd" : c + "-aptx_hd";
    }

    static String capWithoutAptxHd(String cap) {
        if (cap == null) return "";
        String c = cap.replace("-aptx_hd", "").replace("aptx_hd-", "").replace("aptx_hd", "");
        while (c.startsWith("-")) c = c.substring(1);
        while (c.endsWith("-")) c = c.substring(0, c.length() - 1);
        return c;
    }

    private static boolean ensureCap() {
        String cap = getProp(PROP);
        if (!cap.contains("sbc")) {
            // A truncated value from an earlier buggy apply: start from the saved stock
            // value, or the known stock value of the supported build.
            String undo = readUndo();
            cap = (undo != null && undo.contains("sbc")) ? undo : STOCK_CAP;
        }
        String want = capWithAptxHd(cap);
        if (want.equals(cap)) return true;
        if (!ShellExec.isSafeToken(want)) return false;
        return runSu("setprop " + PROP + " " + ShellExec.quoteArg(want)) == 0;
    }

    private static void saveUndoOnce() {
        if (runSu("test -f " + UNDO_FILE) == 0) return;
        runSu("mkdir -p " + WORK_DIR + "; getprop " + PROP + " > " + UNDO_FILE);
    }

    private static String readUndo() {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "cat " + UNDO_FILE}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 ? r.output.trim() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int mountNow(String target) {
        try {
            return ShellExec.runSuM("mount -o bind,ro " + ShellExec.quoteArg(PATCHED_COPY)
                    + " " + ShellExec.quoteArg(target), ShellExec.DEFAULT_TIMEOUT_MS);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * True when a running Bluetooth process resolves the library path to the patched
     * content. Comparing inodes across mount namespaces is unreliable (the same file
     * legitimately shows different inode numbers through the APEX dm mount and through
     * the bind mount), which once made every app open re-apply and restart zygote.
     * Hashing through /proc/<pid>/root asks the process's own namespace instead.
     */
    private static boolean btLoadedPatched(String target, String pids) {
        try {
            if (pids == null || pids.trim().isEmpty()) return false;
            for (String pid : pids.trim().split("\\s+")) {
                if (!pid.matches("[0-9]+")) continue;
                String out = ShellExec.captureSu("md5sum " + ShellExec.quoteArg("/proc/" + pid + "/root" + target)
                        + " 2>/dev/null").trim();
                if (out.isEmpty()) continue;
                if (PATCHED_MD5.equals(out.split("\\s+")[0])) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // toybox mountpoint(1) reports false for this file bind mount over the APEX path even
    // when it is mounted (verified on device), which stacked duplicate mounts. Ask
    // /proc/self/mountinfo in the global namespace instead.
    private static boolean isMounted(String target) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-M", "-c", "grep -F " + ShellExec.quoteArg(" " + target + " ")
                            + " /proc/self/mountinfo"},
                    null, ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 && !r.output.trim().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String resolveTarget() {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "readlink -f " + ShellExec.quoteArg(LIB_PATH)}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            String t = r.output.trim();
            return (!t.isEmpty() && t.startsWith("/") && ShellExec.isSafeToken(t)) ? t : LIB_PATH;
        } catch (Throwable ignored) {
            return LIB_PATH;
        }
    }

    private static String md5Of(String path) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "md5sum " + ShellExec.quoteArg(path)}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            String out = r.output.trim();
            int sp = out.indexOf(' ');
            return sp > 0 ? out.substring(0, sp) : out;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int runSu(String command) {
        try {
            return ShellExec.runSu(command);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    // SystemProperties reflection is hidden-API blocked in this (non-system) process and
    // silently returns the default, and a bare getprop also returned empty from here -
    // both once truncated the capability property to just "aptx_hd". Read via su instead
    // (every caller of getProp already requires root).
    private static String getProp(String key) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "getprop " + key}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 ? r.output.trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }
}
