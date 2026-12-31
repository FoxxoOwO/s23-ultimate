package com.s23.enhancements;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Phase 3/4 camera tuning: scale the gamma15 RGB LUTs inside the main-camera
 * Chromatix tuning blob and bind-mount the patched copy over the stock file.
 *
 * Verified on device (2026-12-27, SM-S918B, 12 MP Photo): the blob is read and
 * its trailing CRC32 validated at camera-provider start; LUTs at float indices
 * 51/308/565 are R/G/B (halving one channel collapsed that channel's mean,
 * halving all three took mean luma 96 -> 24 with balanced RGB). 100% unmounts
 * and restores stock. The mount does not survive reboot.
 */
public final class ChromatixGamma {

    private static final String TAG = "S23Enhancer";
    static final String TUNED_PATH = "/vendor/lib64/camera/com.samsung.tuned.lsi_s5khp2.bin";
    static final String PATCHED_PATH = "/data/local/tmp/s23_tuned_gamma.bin";
    static final String PATCHED_COPY_FILE = "s23_tuned_gamma.bin";
    static final String MARKER_FILE = "s23_tuned_applied.txt";
    static final int DATA_BASE = 0x22e750;
    private static final int SYMBOL_TABLE = 0xa8;
    private static final int RECORD = 60;
    private static final int GAMMA_REGION_SIZE = 3084;
    private static final int[] LUT_STARTS = {51, 308, 565};
    private static final int LUT_LEN = 257;
    private static final int ASF_REGION_SIZE = 4360;
    private static final int ASF_SCALAR_START = 990;
    private static final int ASF_SCALAR_LEN = 8;
    public static final int DEFAULT_PERCENT = 100;
    public static final int MIN_PERCENT = 50;
    public static final int MAX_PERCENT = 150;
    public static final int ASF_MIN_PERCENT = 0;
    public static final int ASF_MAX_PERCENT = 200;
    private static final int ANR_REGION_SIZE = 8544;
    private static final int TF_REGION_SIZE = 5472;
    // First halves are operative in 12 MP Photo (zeroing: ANR 5.09 MB,
    // TF 1.67 MB vs stock ~4 MB); second halves were inert.
    private static final int ANR_ZERO_START = 51;
    private static final int ANR_ZERO_END = 1093;
    private static final int TF_ZERO_START = 51;
    private static final int TF_ZERO_END = 709;
    public static final int ANR_MIN_PERCENT = 25;
    public static final int ANR_MAX_PERCENT = 200;
    // Integer threshold/weight fields only (2..4096), header and 1.0 gain
    // arrays excluded; scaling measured monotonic (50%: 5.54 MB, stock
    // 3.34 MB, 200%: 3.14 MB). TF equivalent broke capture at 200%.
    private static final int[][] ANR_THRESH_RANGES = {{115, 464}, {649, 998}};

    static String lastReject;

    private static byte[] reject(String why) { lastReject = why; return null; }

    private ChromatixGamma() {
    }

    /**
     * Returns a patched copy of {@code stock} with every unique gamma15 LUT
     * scaled by {@code percent}/100 and the trailing CRC32 recomputed, or
     * null if the blob does not match the verified layout.
     */
    static byte[] patch(byte[] stock, int percent) {
        return patch(stock, percent, DEFAULT_PERCENT);
    }

    static byte[] patch(byte[] stock, int percent, int asfPercent) {
        return patch(stock, percent, asfPercent, false, false, DEFAULT_PERCENT);
    }

    static byte[] patch(byte[] stock, int percent, int asfPercent,
                        boolean anrOff, boolean tfOff, int anrPercent) {
        if (stock == null || stock.length < DATA_BASE + 4) return reject("length");
        ByteBuffer buf = ByteBuffer.wrap(stock).order(ByteOrder.LITTLE_ENDIAN);
        String magic = new String(stock, 0, 20, StandardCharsets.US_ASCII);
        if (!"QTI Chromatix Header".equals(magic)) return reject("magic:" + magic);
        if (buf.getInt(0x1c) != stock.length - 4) return reject("sizefield");
        String module = cString(stock, 0x58, 40);
        if (!"com.samsung.tuned.lsi_s5khp2".equals(module)) return reject("module:" + module);
        CRC32 crc = new CRC32();
        crc.update(stock, 0, stock.length - 4);
        if ((int) crc.getValue() != buf.getInt(stock.length - 4)) return reject("crc");

        Set<Integer> offsets = gammaOffsets(stock);
        if (offsets.isEmpty()) return reject("no gamma offsets");
        byte[] out = stock.clone();
        ByteBuffer ob = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        float factor = percent / 100f;
        for (int offset : offsets) {
            for (int start : LUT_STARTS) {
                int pos = DATA_BASE + offset + start * 4;
                if (pos + LUT_LEN * 4 > out.length - 4) return reject("lut bounds " + offset);
                float prev = -1f;
                for (int i = 0; i < LUT_LEN; i++) {
                    float v = buf.getFloat(pos + i * 4);
                    if (Float.isNaN(v) || v < prev) return reject("lut mono " + offset + "/" + start + "/" + i + "=" + v);
                    prev = v;
                    ob.putFloat(pos + i * 4, v * factor);
                }
                if (buf.getFloat(pos) != 0f) return reject("lut start " + offset);
            }
        }
        if (asfPercent != DEFAULT_PERCENT) {
            Set<Integer> asfOffsets = moduleOffsets(stock, "asf35", ASF_REGION_SIZE);
            if (asfOffsets.isEmpty()) return reject("no asf offsets");
            float asfFactor = asfPercent / 100f;
            for (int offset : asfOffsets) {
                int pos = DATA_BASE + offset + ASF_SCALAR_START * 4;
                if (pos + ASF_SCALAR_LEN * 4 > out.length - 4) return reject("asf bounds " + offset);
                for (int i = 0; i < ASF_SCALAR_LEN; i++) {
                    float v = buf.getFloat(pos + i * 4);
                    if (Float.isNaN(v) || Float.isInfinite(v) || v < 0f || v > 10f) {
                        return reject("asf scalar " + offset + "/" + i + "=" + v);
                    }
                    ob.putFloat(pos + i * 4, v * asfFactor);
                }
            }
        }
        if (!anrOff && anrPercent != DEFAULT_PERCENT
                && !scaleAnrThresholds(stock, out, ob, anrPercent / 100f)) return null;
        if (anrOff && !zeroRange(stock, out, ob, "anr14", ANR_REGION_SIZE,
                ANR_ZERO_START, ANR_ZERO_END)) return null;
        if (tfOff && !zeroRange(stock, out, ob, "tf22", TF_REGION_SIZE,
                TF_ZERO_START, TF_ZERO_END)) return null;
        CRC32 outCrc = new CRC32();
        outCrc.update(out, 0, out.length - 4);
        ob.putInt(out.length - 4, (int) outCrc.getValue());
        return out;
    }

    private static boolean scaleAnrThresholds(byte[] stock, byte[] out,
                                              ByteBuffer ob, float factor) {
        Set<Integer> offsets = moduleOffsets(stock, "anr14", ANR_REGION_SIZE);
        if (offsets.isEmpty()) { reject("no anr14 offsets"); return false; }
        ByteBuffer buf = ByteBuffer.wrap(stock).order(ByteOrder.LITTLE_ENDIAN);
        for (int offset : offsets) {
            for (int[] range : ANR_THRESH_RANGES) {
                for (int i = range[0]; i <= range[1]; i++) {
                    int pos = DATA_BASE + offset + i * 4;
                    if (pos + 4 > out.length - 4) { reject("anr bounds " + offset); return false; }
                    float v = buf.getFloat(pos);
                    if (v == (int) v && v >= 2f && v <= 4096f) ob.putFloat(pos, v * factor);
                }
            }
        }
        return true;
    }

    private static boolean zeroRange(byte[] stock, byte[] out, ByteBuffer ob,
                                     String module, int regionSize, int start, int end) {
        Set<Integer> offsets = moduleOffsets(stock, module, regionSize);
        if (offsets.isEmpty()) { reject("no " + module + " offsets"); return false; }
        for (int offset : offsets) {
            int pos = DATA_BASE + offset + start * 4;
            int len = (end - start + 1) * 4;
            if (pos + len > out.length - 4) { reject(module + " bounds " + offset); return false; }
            for (int i = 0; i < len; i += 4) ob.putFloat(pos + i, 0f);
        }
        return true;
    }

    /**
     * Unique data offsets of gamma15 regions, by symbol-table entry order.
     * Record layout (verified against the stock blob): ten u32 fields, then a
     * 20-byte name; names longer than 20 bytes continue in the first 20 bytes
     * of the next record. f[6] is the data offset, f[7] the data size. The
     * main table has 36849 records; a second instance table follows it.
     */
    static Set<Integer> gammaOffsets(byte[] stock) {
        return moduleOffsets(stock, "gamma15", GAMMA_REGION_SIZE);
    }

    static Set<Integer> moduleOffsets(byte[] stock, String module, int regionSize) {
        Set<Integer> offsets = new LinkedHashSet<>();
        ByteBuffer buf = ByteBuffer.wrap(stock).order(ByteOrder.LITTLE_ENDIAN);
        String currentModule = null;
        for (int i = 0; i < 36849; i++) {
            int pos = SYMBOL_TABLE + i * RECORD;
            if (pos + RECORD > DATA_BASE) break;
            String name = cString(stock, pos + 40, 20);
            if (name.length() == 20) name += cString(stock, pos + RECORD, 20);
            if (name.startsWith("mod_") && name.endsWith("_trigger_data")) {
                currentModule = name.substring(4, name.length() - "_trigger_data".length());
            } else if (module.equals(currentModule) && "region".equals(name)) {
                int offset = buf.getInt(pos + 24);
                int size = buf.getInt(pos + 28);
                if (size == regionSize && offset > 0) offsets.add(offset);
            }
        }
        return offsets;
    }

    private static String cString(byte[] data, int pos, int max) {
        int end = pos;
        while (end < pos + max && end < data.length && data[end] != 0) end++;
        return new String(data, pos, end - pos, StandardCharsets.US_ASCII);
    }

    static String buildApplyScript(String appCopyPath) {
        return "am force-stop com.sec.android.app.camera; "
                + "umount " + TUNED_PATH + " 2>/dev/null; "
                + "cp " + ShellExec.quoteArg(appCopyPath) + " " + PATCHED_PATH + " && "
                + "chown root:root " + PATCHED_PATH + " && chmod 644 " + PATCHED_PATH
                + " && chcon u:object_r:vendor_file:s0 " + PATCHED_PATH
                + " && mount --bind " + PATCHED_PATH + " " + TUNED_PATH
                + " && setprop ctl.restart sec-camera-provider";
    }

    static String buildRestoreScript() {
        return "am force-stop com.sec.android.app.camera; "
                + "umount " + TUNED_PATH + " 2>/dev/null; "
                + "rm -f " + PATCHED_PATH + "; "
                + "setprop ctl.restart sec-camera-provider; true";
    }

    /** Reports the SHA-256 of the currently visible blob only when the bind mount is active. */
    static String buildMountProbeScript() {
        return "grep -q ' " + TUNED_PATH + " ' /proc/self/mountinfo && sha256sum " + TUNED_PATH;
    }

    /** Canonical parameter fingerprint stored in the marker file after a successful mount. */
    static String paramsSignature(int percent, int asfPercent, boolean anrOff, boolean tfOff,
                                  int anrPercent) {
        return percent + "/" + asfPercent + "/" + (anrOff ? "1" : "0") + "/"
                + (tfOff ? "1" : "0") + "/" + anrPercent;
    }

    /**
     * True when the live bind mount already exposes the exact patched copy for the current
     * parameters, so a reapply can skip unmount/remount and the camera provider restart.
     */
    static boolean isAlreadyApplied(String marker, String signature,
                                    String mountedSha256, String localSha256) {
        if (marker == null || signature == null || !signature.equals(marker.trim())) return false;
        if (mountedSha256 == null || localSha256 == null) return false;
        String mounted = mountedSha256.trim();
        String local = localSha256.trim();
        return mounted.length() == 64 && mounted.equalsIgnoreCase(local);
    }

    /** First 64-hex token of {@code sha256sum} output, or null. */
    static String parseSha256(String output) {
        if (output == null) return null;
        String trimmed = output.trim();
        if (trimmed.length() < 64) return null;
        String token = trimmed.substring(0, 64);
        for (int i = 0; i < 64; i++) {
            char c = token.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hex) return null;
        }
        return token.toLowerCase(java.util.Locale.ROOT);
    }

    static String sha256Hex(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16));
                sb.append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String mountedSha256() {
        try {
            ShellExec.Result r = ShellExec.runCapture(
                    new String[]{"su", "-M", "-c", buildMountProbeScript()}, null, 10_000);
            return r.exitCode == 0 ? parseSha256(r.output) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Applies {@code percent} (100 restores stock). Blocking; call off the UI
     * thread. Unmounts first so the stock blob is read, never a patched copy.
     */
    public static boolean apply(Context context, int percent) {
        return apply(context, percent, DEFAULT_PERCENT);
    }

    public static boolean apply(Context context, int percent, int asfPercent) {
        return apply(context, percent, asfPercent, false, false, DEFAULT_PERCENT);
    }

    public static boolean apply(Context context, int percent, int asfPercent,
                                boolean anrOff, boolean tfOff, int anrPercent) {
        try {
            int clamped = Math.max(MIN_PERCENT, Math.min(MAX_PERCENT, percent));
            int asfClamped = Math.max(ASF_MIN_PERCENT, Math.min(ASF_MAX_PERCENT, asfPercent));
            int anrClamped = Math.max(ANR_MIN_PERCENT, Math.min(ANR_MAX_PERCENT, anrPercent));
            File marker = new File(context.getFilesDir(), MARKER_FILE);
            if (clamped == DEFAULT_PERCENT && asfClamped == DEFAULT_PERCENT && !anrOff && !tfOff
                    && anrClamped == DEFAULT_PERCENT) {
                int rc = ShellExec.runSuM(buildRestoreScript(), ShellExec.DEFAULT_TIMEOUT_MS);
                if (rc == 0) marker.delete();
                Log.i(TAG, "Gamma restore rc=" + rc);
                return rc == 0;
            }
            File copy = new File(context.getFilesDir(), PATCHED_COPY_FILE);
            String signature = paramsSignature(clamped, asfClamped, anrOff, tfOff, anrClamped);
            String localSha = copy.isFile()
                    ? sha256Hex(Files.readAllBytes(copy.toPath())) : null;
            String markerValue = marker.isFile()
                    ? new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim()
                    : null;
            if (isAlreadyApplied(markerValue, signature, mountedSha256(), localSha)) {
                Log.i(TAG, "Chromatix already applied (" + signature + "), keeping mount");
                return true;
            }
            // The app domain cannot read the vendor blob directly (SELinux),
            // so root copies stock into our files dir first.
            File stockCopy = new File(context.getFilesDir(), "s23_tuned_stock.bin");
            int uid = context.getApplicationInfo().uid;
            int copyRc = ShellExec.runSuM("umount " + TUNED_PATH + " 2>/dev/null; "
                            + "cp " + TUNED_PATH + " " + ShellExec.quoteArg(stockCopy.getAbsolutePath())
                            + " && chown " + uid + ":" + uid + " "
                            + ShellExec.quoteArg(stockCopy.getAbsolutePath())
                            + " && chmod 600 " + ShellExec.quoteArg(stockCopy.getAbsolutePath())
                            + " && restorecon " + ShellExec.quoteArg(stockCopy.getAbsolutePath()),
                    ShellExec.DEFAULT_TIMEOUT_MS);
            if (copyRc != 0) {
                Log.w(TAG, "Gamma stock copy rc=" + copyRc);
                return false;
            }
            byte[] stock = Files.readAllBytes(stockCopy.toPath());
            byte[] patched = patch(stock, clamped, asfClamped, anrOff, tfOff, anrClamped);
            if (patched == null) {
                Log.w(TAG, "Gamma patch rejected blob layout: " + lastReject);
                return false;
            }
            try (FileOutputStream os = new FileOutputStream(copy)) {
                os.write(patched);
            }
            int rc = ShellExec.runSuM(buildApplyScript(copy.getAbsolutePath()),
                    ShellExec.DEFAULT_TIMEOUT_MS);
            if (rc == 0) {
                Files.write(marker.toPath(), signature.getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "Chromatix apply gamma=" + clamped + " asf=" + asfClamped
                    + " anrOff=" + anrOff + " tfOff=" + tfOff + " anr=" + anrClamped
                    + " sha=" + sha256Hex(patched) + " rc=" + rc);
            return rc == 0;
        } catch (Throwable t) {
            Log.w(TAG, "Gamma apply failed: " + t.getMessage());
            return false;
        }
    }
}
