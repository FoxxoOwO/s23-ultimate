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
 * capability property. A zygote restart (soft reboot) then makes Bluetooth load the
 * patched library - a Bluetooth-only restart is not enough, because zygote puts its
 * own APEX mount over the bind in the Bluetooth namespace (verified on device).
 * Only the S918BXXSAGZK4 build's library is supported; anything else is refused by MD5.
 *
 * The bind mount does not survive a reboot: MainActivity re-applies on open while the
 * preference is on (same pattern as the network-mode carrier patch).
 */
public final class AptxHdUnlock {

    private static final String TAG = "S23Enhancer";

    static final String LIB_PATH = "/apex/com.android.bt/lib64/libbluetooth_jni.so";
    static final String STOCK_MD5 = "c4064afd6508ad8e73b966e4f5c380b2";
    static final String PATCHED_MD5 = "2b22dd2a14c88c2c97fc9784eb54dccc";
    static final long PATCH_OFFSET = 9804017L;
    static final String PROP = "persist.bluetooth.samsung.a2dp_offload.cap";

    private static final String WORK_DIR = "/data/adb/s23enh/aptxhd";
    private static final String PATCHED_COPY = WORK_DIR + "/libbluetooth_jni.patched.so";
    private static final String UNDO_FILE = WORK_DIR + "/cap.undo";

    private AptxHdUnlock() {
    }

    /** Applies the patch + capability property and restarts Bluetooth. Safe to call again. */
    public static boolean apply() {
        try {
            String target = resolveTarget();
            if (target.isEmpty()) return false;
            String md5 = md5Of(target);
            boolean mountCreated = false;
            if (PATCHED_MD5.equals(md5)) {
                // Already patched (mounted by us or by the tweaks module): make sure the
                // capability property carries aptx_hd and the mount is present.
                if (!ensureCap()) return false;
                if (!isMounted(target)) {
                    if (mountNow(target) != 0) return false;
                    mountCreated = true;
                }
                if (mountCreated || !btLoadedPatched(target)) restartZygote();
                return PATCHED_MD5.equals(md5Of(target));
            }
            if (!STOCK_MD5.equals(md5)) {
                Log.w(TAG, "aptX HD: unsupported Bluetooth library build (md5 " + md5 + ")");
                return false;
            }
            if (!PATCHED_MD5.equals(md5Of(PATCHED_COPY))) {
                if (runSu("mkdir -p " + WORK_DIR) != 0) return false;
                String tmp = PATCHED_COPY + ".new";
                if (runSu("cp " + target + " " + tmp) != 0) return false;
                if (runSu("printf '\\035' | dd of=" + tmp + " bs=1 seek=" + PATCH_OFFSET
                        + " conv=notrunc") != 0) return false;
                if (!PATCHED_MD5.equals(md5Of(tmp))) {
                    Log.w(TAG, "aptX HD: patched copy failed MD5 verification");
                    return false;
                }
                if (runSu("mv " + tmp + " " + PATCHED_COPY) != 0) return false;
            }
            runSu("chown 0:0 " + PATCHED_COPY + "; chmod 644 " + PATCHED_COPY
                    + "; chcon u:object_r:system_file:s0 " + PATCHED_COPY + " 2>/dev/null; true");
            saveUndoOnce();
            if (!ensureCap()) return false;
            if (!isMounted(target)) {
                if (mountNow(target) != 0) return false;
                mountCreated = true;
            }
            // A bind mount made at runtime is covered by the per-process APEX mount zygote
            // puts into Bluetooth's namespace, so a Bluetooth-only restart still loads the
            // stock library. A zygote restart (soft reboot) recreates that stacking with our
            // bind on top, exactly like applying at boot.
            if (mountCreated || !btLoadedPatched(target)) restartZygote();
            return PATCHED_MD5.equals(md5Of(target));
        } catch (Throwable t) {
            Log.w(TAG, "aptX HD apply failed: " + t.getMessage());
            return false;
        }
    }

    /** Unmounts the patched library, restores the capability property and restarts Bluetooth. */
    public static boolean remove() {
        try {
            String target = resolveTarget();
            if (!target.isEmpty() && isMounted(target)) {
                ShellExec.runSuM("umount " + target + " || umount -l " + target,
                        ShellExec.DEFAULT_TIMEOUT_MS);
            }
            String saved = readUndo();
            String cap = saved != null ? saved : capWithoutAptxHd(getProp(PROP));
            runSu("setprop " + PROP + " " + cap);
            runSu("rm -f " + UNDO_FILE);
            restartBluetooth();
            return !isMounted(target) && !getProp(PROP).contains("aptx_hd");
        } catch (Throwable t) {
            Log.w(TAG, "aptX HD remove failed: " + t.getMessage());
            return false;
        }
    }

    /** True when the patched library is mounted, Bluetooth actually loaded it, and the
     * capability carries aptx_hd alongside the stock tokens. */
    public static boolean isApplied() {
        try {
            String target = resolveTarget();
            String cap = getProp(PROP);
            return !target.isEmpty() && PATCHED_MD5.equals(md5Of(target))
                    && isMounted(target) && cap.contains("aptx_hd") && cap.contains("sbc")
                    && btLoadedPatched(target);
        } catch (Throwable ignored) {
            return false;
        }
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
            // A truncated value from an earlier buggy apply: start from the saved stock value.
            String undo = readUndo();
            if (undo != null && undo.contains("sbc")) cap = undo;
        }
        String want = capWithAptxHd(cap);
        if (want.equals(cap)) return true;
        return runSu("setprop " + PROP + " " + want) == 0;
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

    private static void restartBluetooth() {
        runSu("kill $(pidof com.android.bluetooth) 2>/dev/null; true");
    }

    private static int mountNow(String target) {
        try {
            return ShellExec.runSuM("mount -o bind,ro " + PATCHED_COPY + " " + target,
                    ShellExec.DEFAULT_TIMEOUT_MS);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void restartZygote() {
        Log.i(TAG, "aptX HD: restarting zygote so Bluetooth loads the patched library");
        runSu("setprop ctl.restart zygote");
    }

    /** True when the running Bluetooth process has the patched file mapped (inode match). */
    private static boolean btLoadedPatched(String target) {
        try {
            String pid = captureSu("pidof com.android.bluetooth").trim();
            if (pid.isEmpty()) return false;
            pid = pid.split("\\s+")[0];
            String inode = captureSu("stat -c %i " + target).trim();
            String maps = captureSu("grep bluetooth_jni /proc/" + pid + "/maps | head -1").trim();
            String[] f = maps.split("\\s+");
            return f.length > 4 && f[4].equals(inode);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String captureSu(String command) {
        try {
            ShellExec.Result r = ShellExec.runCapture(new String[]{"su", "-c", command}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 ? r.output : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isMounted(String target) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-M", "-c", "mountpoint -q " + target + " && echo mounted"},
                    null, ShellExec.DEFAULT_TIMEOUT_MS);
            return r.output.contains("mounted");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String resolveTarget() {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "readlink -f " + LIB_PATH}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            String t = r.output.trim();
            return t.isEmpty() ? LIB_PATH : t;
        } catch (Throwable ignored) {
            return LIB_PATH;
        }
    }

    private static String md5Of(String path) {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-c", "md5sum " + path}, null,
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
    // silently returns the default, which once truncated the capability property to just
    // "aptx_hd". Read via the getprop binary instead.
    private static String getProp(String key) {
        try {
            ShellExec.Result r = ShellExec.runCapture(new String[]{"getprop", key}, null,
                    ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 ? r.output.trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }
}
