package com.s23.enhancements;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Minimal, zero-dependency pure-Java DEX scanner that locates obfuscated methods and field-write
 * targets by exact {@code const-string} / {@code const-string/jumbo} literals inside an APK's
 * {@code classes*.dex} entries.
 *
 * <p>Only parses dex files whose {@code string_ids} table actually contains at least one requested
 * needle. Callers should cache resolved results per app {@code versionCode} + {@code lastUpdateTime}.
 */
public final class DexStringFinder {

    private static final String TAG = "S23Enhancer";

    public static final class MethodRef {
        public final String className;
        public final String methodName;
        public final String descriptor;
        public final String dexName;

        public MethodRef(String className, String methodName, String descriptor, String dexName) {
            this.className = className;
            this.methodName = methodName;
            this.descriptor = descriptor;
            this.dexName = dexName;
        }

        @Override
        public String toString() {
            return className + "->" + methodName + descriptor + " (" + dexName + ")";
        }
    }

    public static final class MapsTargets {
        // Hide ads
        public String navAdsClass;
        public String navAdsMethod;
        public String promotedPinClass;
        public String promotedPinMethod;
        // Speedometer & speed limits
        public String hideSpeedLimitClass;
        public String hideSpeedLimitMethod;
        public String speedStateClass;
        public String speedLimitSettingField;   // p
        public String speedometerSettingField;  // q
        public String speedEligibleField;       // r
        public String speedWrapperClass;
        public String speedLimitSetterMethod;   // r(Z)V
        public String speedometerSetterMethod;  // s(Z)V
        public String speedPrefsClass;          // Lazja (holds Lazir static fields)
        // Zoom buttons
        public String mapButtonsCtrlClass;      // Lrjt
        public String mapButtonsCheckMethod;    // Lrjt.x()Z
        public String mapButtonsRefreshMethod;  // Lrjt.m()V
        public String mapButtonsUpdateMethod;   // Lrjt.o()V
        public String mapButtonsVmField;        // Lrjt.l (Lrlu)
        public String zoomVmClass;              // Lrlu
        public String zoomVmVisibleMethod;      // Lrlu.b()Z
        public String zoomVmShowField;          // Lrlu.d:Z
        public String zoomVmEnabledField;       // Lrlu.e:Z
        // Power saving mode (MinMode)
        public String minModeEnabledClass;      // Labux
        public String minModeEnabledMethod;     // Labux.a()Z
        public String minModeCtlClass;          // Laemz
        public String minModeVersionMethod;     // Laemz.B()I
        public String minModeToggleMethod;      // Laemz.C(Z)V
        // Speeding chime
        public String chimeSpeedMethod;         // Lavnw.t(F)V
        public String chimeLimitMethod;         // Lavnw.u(ILciex;)V
        public String chimeWrapperField;        // Lavnw.a (Ljava/lang/Object;)
        public String chimeSpeedField;          // Lahzw.n:I
        public String chimeLimitField;          // Lahzw.m:I
        public String chimeUnitsField;          // Lahzw.k:Lciex;
        public String chimeKmhClass;            // ciex
        public String chimeKmhField;            // a

        public String serialize() {
            return join(
                    navAdsClass, navAdsMethod,
                    promotedPinClass, promotedPinMethod,
                    hideSpeedLimitClass, hideSpeedLimitMethod,
                    speedStateClass, speedLimitSettingField, speedometerSettingField, speedEligibleField,
                    speedWrapperClass, speedLimitSetterMethod, speedometerSetterMethod,
                    speedPrefsClass,
                    mapButtonsCtrlClass, mapButtonsCheckMethod, mapButtonsRefreshMethod,
                    mapButtonsUpdateMethod, mapButtonsVmField,
                    zoomVmClass, zoomVmVisibleMethod, zoomVmShowField, zoomVmEnabledField,
                    minModeEnabledClass, minModeEnabledMethod,
                    minModeCtlClass, minModeVersionMethod, minModeToggleMethod,
                    chimeSpeedMethod, chimeLimitMethod, chimeWrapperField,
                    chimeSpeedField, chimeLimitField, chimeUnitsField,
                    chimeKmhClass, chimeKmhField);
        }

        public static MapsTargets deserialize(String s) {
            if (s == null || s.isEmpty()) return null;
            String[] p = s.split("\n", -1);
            if (p.length != 36) return null;
            MapsTargets t = new MapsTargets();
            int i = 0;
            t.navAdsClass = emptyToNull(p[i++]);
            t.navAdsMethod = emptyToNull(p[i++]);
            t.promotedPinClass = emptyToNull(p[i++]);
            t.promotedPinMethod = emptyToNull(p[i++]);
            t.hideSpeedLimitClass = emptyToNull(p[i++]);
            t.hideSpeedLimitMethod = emptyToNull(p[i++]);
            t.speedStateClass = emptyToNull(p[i++]);
            t.speedLimitSettingField = emptyToNull(p[i++]);
            t.speedometerSettingField = emptyToNull(p[i++]);
            t.speedEligibleField = emptyToNull(p[i++]);
            t.speedWrapperClass = emptyToNull(p[i++]);
            t.speedLimitSetterMethod = emptyToNull(p[i++]);
            t.speedometerSetterMethod = emptyToNull(p[i++]);
            t.speedPrefsClass = emptyToNull(p[i++]);
            t.mapButtonsCtrlClass = emptyToNull(p[i++]);
            t.mapButtonsCheckMethod = emptyToNull(p[i++]);
            t.mapButtonsRefreshMethod = emptyToNull(p[i++]);
            t.mapButtonsUpdateMethod = emptyToNull(p[i++]);
            t.mapButtonsVmField = emptyToNull(p[i++]);
            t.zoomVmClass = emptyToNull(p[i++]);
            t.zoomVmVisibleMethod = emptyToNull(p[i++]);
            t.zoomVmShowField = emptyToNull(p[i++]);
            t.zoomVmEnabledField = emptyToNull(p[i++]);
            t.minModeEnabledClass = emptyToNull(p[i++]);
            t.minModeEnabledMethod = emptyToNull(p[i++]);
            t.minModeCtlClass = emptyToNull(p[i++]);
            t.minModeVersionMethod = emptyToNull(p[i++]);
            t.minModeToggleMethod = emptyToNull(p[i++]);
            t.chimeSpeedMethod = emptyToNull(p[i++]);
            t.chimeLimitMethod = emptyToNull(p[i++]);
            t.chimeWrapperField = emptyToNull(p[i++]);
            t.chimeSpeedField = emptyToNull(p[i++]);
            t.chimeLimitField = emptyToNull(p[i++]);
            t.chimeUnitsField = emptyToNull(p[i++]);
            t.chimeKmhClass = emptyToNull(p[i++]);
            t.chimeKmhField = emptyToNull(p[i++]);
            return t;
        }

        private static String join(String... vals) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < vals.length; i++) {
                if (i > 0) sb.append('\n');
                if (vals[i] != null) sb.append(vals[i]);
            }
            return sb.toString();
        }

        private static String emptyToNull(String v) {
            return v == null || v.isEmpty() ? null : v;
        }
    }

    /**
     * Resolves Google Maps' obfuscated classes, methods, and fields in a single pass over
     * {@code classes*.dex} inside {@code apkPath}. Zero hardcoded obfuscated names.
     */
    public static MapsTargets resolveMapsTargets(String apkPath) {
        MapsTargets t = new MapsTargets();
        if (apkPath == null || apkPath.isEmpty()) return t;

        final String nNavAds = "NavigationAdsLabelController.onNavigationUiStateChanged";
        final String nPromotedPin = "ListPromotedPinAds";
        final String nHideSpeed = "requestHideSpeedLimitAndWatermark";
        final String nSpeedMgr = "SpeedLimitManager: ";
        final String nSpeedLimitSet = "speedLimitSettingEnabled: ";
        final String nSpeedometerSet = "speedometerSettingEnabled: ";
        final String nSpeedEligible = "isSpeedometerEligible: ";
        final String nSpeedPrefKey = "speedometer_enabled";
        final String nMapButtons = "MapButtonsController.explicitConstraints";
        final String nZoomDisable = "requestDisableZoomButtons";
        final String nMinModeConfig = "config_minmode_enabled";
        final String nMinModeVersion = "minModeVersion";
        final String nMinModeBinder = "minmode_binder";

        Set<String> needles = new HashSet<>();
        Collections.addAll(needles,
                nNavAds, nPromotedPin, nHideSpeed, nSpeedMgr,
                nSpeedPrefKey, nMapButtons, nZoomDisable,
                nMinModeConfig, nMinModeVersion, nMinModeBinder);

        // Keep loaded dex bytes only for the 1-2 dex files that actually hold our target classes.
        Map<String, List<MethodRef>> hits = new HashMap<>();
        byte[] speedMgrBytes = null;
        byte[] mapButtonsBytes = null;
        List<byte[]> candidateSetterDexes = new ArrayList<>();
        List<String> candidateSetterNames = new ArrayList<>();

        try (ZipFile zip = new ZipFile(apkPath)) {
            java.util.Enumeration<? extends ZipEntry> en = zip.entries();
            List<ZipEntry> dexEntries = new ArrayList<>();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String name = ze.getName();
                if (name.startsWith("classes") && name.endsWith(".dex") && name.indexOf('/') < 0) {
                    dexEntries.add(ze);
                }
            }
            for (ZipEntry ze : dexEntries) {
                byte[] dex = readEntry(zip, ze);
                if (dex == null || dex.length < 112) continue;
                String dexName = ze.getName();
                Map<String, List<MethodRef>> local = new HashMap<>();
                scanDexForConstStrings(dex, dexName, needles, local);
                if (local.isEmpty()) continue;

                for (Map.Entry<String, List<MethodRef>> e : local.entrySet()) {
                    hits.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).addAll(e.getValue());
                }
                if (local.containsKey(nSpeedMgr)) {
                    speedMgrBytes = dex;
                }
                if (local.containsKey(nMapButtons)) {
                    mapButtonsBytes = dex;
                }
                // Keep small reference to dex containing speedPrefKey (same dex holds Lavnw setters).
                if (local.containsKey(nSpeedPrefKey)) {
                    candidateSetterDexes.add(dex);
                    candidateSetterNames.add(dexName);
                }
            }

            // 1. Hide ads targets.
            MethodRef navAds = firstMatching(hits.get(nNavAds), r -> r.descriptor.endsWith(")V"));
            if (navAds != null) {
                t.navAdsClass = navAds.className;
                t.navAdsMethod = navAds.methodName;
            }
            MethodRef pinRef = firstMatching(hits.get(nPromotedPin),
                    r -> r.descriptor.equals("(Ljava/lang/Class;)Ljava/util/Set;"));
            if (pinRef != null) {
                t.promotedPinClass = pinRef.className;
                t.promotedPinMethod = pinRef.methodName;
            }

            // 2. Speedometer targets.
            MethodRef hideSpd = firstMatching(hits.get(nHideSpeed),
                    r -> r.descriptor.equals("(Ljava/lang/Object;)V"));
            if (hideSpd != null) {
                t.hideSpeedLimitClass = hideSpd.className;
                t.hideSpeedLimitMethod = hideSpd.methodName;
            }
            MethodRef prefRef = firstMatching(hits.get(nSpeedPrefKey), r -> "<clinit>".equals(r.methodName));
            if (prefRef != null) {
                t.speedPrefsClass = prefRef.className;
            }
            MethodRef spdMgr = firstMatching(hits.get(nSpeedMgr),
                    r -> r.descriptor.equals("(Ljava/lang/String;Ljava/io/PrintWriter;)V"));
            if (spdMgr != null && speedMgrBytes != null) {
                resolveSpeedStateFieldsFromDumpMethod(
                        speedMgrBytes, spdMgr.className, spdMgr.methodName, spdMgr.descriptor,
                        nSpeedLimitSet, nSpeedometerSet, nSpeedEligible, t);
            }
            if (t.speedStateClass != null && t.speedLimitSettingField != null && t.speedometerSettingField != null) {
                String stateDesc = classNameToDescriptor(t.speedStateClass);
                for (int i = 0; i < candidateSetterDexes.size(); i++) {
                    resolveBooleanFieldSetters(
                            candidateSetterDexes.get(i), stateDesc,
                            t.speedLimitSettingField, t.speedometerSettingField, t);
                    if (t.speedWrapperClass != null) break;
                }
                // Fallback: scan all dexes if setter wasn't in the speedPrefKey dex.
                if (t.speedWrapperClass == null) {
                    for (ZipEntry ze : dexEntries) {
                        if (candidateSetterNames.contains(ze.getName())) continue;
                        byte[] dex = readEntry(zip, ze);
                        if (dex == null || dex.length < 112) continue;
                        resolveBooleanFieldSetters(dex, stateDesc,
                                t.speedLimitSettingField, t.speedometerSettingField, t);
                        if (t.speedWrapperClass != null) break;
                    }
                }
            }
            candidateSetterDexes.clear();

            // 3. Zoom buttons targets (MapButtonsController + ZoomButtons view model).
            MethodRef mbInit = firstMatching(hits.get(nMapButtons), r -> "<init>".equals(r.methodName));
            if (mbInit != null && mapButtonsBytes != null) {
                t.mapButtonsCtrlClass = mbInit.className;
                resolveMapButtonsTargets(mapButtonsBytes, mbInit.className, t);
            }

            // 4. Power saving mode (MinMode) targets.
            MethodRef mmEnabled = firstMatching(hits.get(nMinModeConfig), r -> "()Z".equals(r.descriptor));
            if (mmEnabled != null) {
                t.minModeEnabledClass = mmEnabled.className;
                t.minModeEnabledMethod = mmEnabled.methodName;
            }
            MethodRef mmVer = firstMatching(hits.get(nMinModeVersion), r -> "()I".equals(r.descriptor));
            if (mmVer != null) {
                t.minModeCtlClass = mmVer.className;
                t.minModeVersionMethod = mmVer.methodName;
            }
            MethodRef mmToggle = firstMatching(hits.get(nMinModeBinder), r -> "(Z)V".equals(r.descriptor));
            if (mmToggle != null) {
                t.minModeCtlClass = mmToggle.className;
                t.minModeToggleMethod = mmToggle.methodName;
            }
        } catch (Throwable ex) {
            Log.w(TAG, "DexStringFinder.resolveMapsTargets failed: " + ex);
        }
        return t;
    }

    private interface MethodRefPredicate {
        boolean test(MethodRef r);
    }

    private static MethodRef firstMatching(List<MethodRef> list, MethodRefPredicate pred) {
        if (list == null) return null;
        for (MethodRef r : list) {
            if (pred.test(r)) return r;
        }
        return null;
    }

    private static String classNameToDescriptor(String cls) {
        return "L" + cls.replace('.', '/') + ";";
    }

    /**
     * Parses {@code SpeedLimitManager.lS(String, PrintWriter)} bytecode to extract the exact
     * {@code SpeedLimitState} class and the boolean fields read immediately before
     * {@code "speedLimitSettingEnabled: "}, {@code "speedometerSettingEnabled: "}, and
     * {@code "isSpeedometerEligible: "}.
     */
    private static void resolveSpeedStateFieldsFromDumpMethod(
            byte[] dex, String mgrClass, String mgrMethod, String mgrDesc,
            String lblLimit, String lblSpeedo, String lblEligible, MapsTargets out) {
        ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        DexHeader h = new DexHeader(buf, dex);
        int codeOff = findMethodCodeOff(buf, dex, h, classNameToDescriptor(mgrClass), mgrMethod, mgrDesc);
        if (codeOff <= 0) return;

        int insnsSize = buf.getInt(codeOff + 12);
        int insnsStart = codeOff + 16;
        // Track the last iget-boolean (0x55) seen before each const-string label, and if R8
        // hoisted the StringBuilder construction above the read, capture the next iget-boolean.
        String lastBoolOwner = null;
        String lastBoolName = null;
        String pendingLabel = null;
        int pc = 0;
        while (pc < insnsSize) {
            int off = insnsStart + pc * 2;
            int unit = buf.getShort(off) & 0xFFFF;
            int opcode = unit & 0xFF;
            if (opcode == 0x55 && pc + 1 < insnsSize) { // iget-boolean
                int fIdx = buf.getShort(off + 2) & 0xFFFF;
                String[] f = readFieldInfo(buf, dex, h, fIdx);
                if (f != null && "Z".equals(f[2])) {
                    if (pendingLabel != null) {
                        assignSpeedLabel(pendingLabel, f[0], f[1], lblLimit, lblSpeedo, lblEligible, out);
                        pendingLabel = null;
                    } else {
                        lastBoolOwner = f[0];
                        lastBoolName = f[1];
                    }
                }
                pc += 2;
                continue;
            }
            if ((opcode == 0x1a && pc + 1 < insnsSize) || (opcode == 0x1b && pc + 2 < insnsSize)) {
                int strIdx = (opcode == 0x1a) ? (buf.getShort(off + 2) & 0xFFFF) : buf.getInt(off + 2);
                String s = readStringByIndex(buf, dex, h, strIdx);
                if (lblLimit.equals(s) || lblSpeedo.equals(s) || lblEligible.equals(s)) {
                    if (lastBoolOwner != null && lastBoolName != null) {
                        assignSpeedLabel(s, lastBoolOwner, lastBoolName, lblLimit, lblSpeedo, lblEligible, out);
                        lastBoolOwner = null;
                        lastBoolName = null;
                    } else {
                        pendingLabel = s;
                    }
                }
                pc += (opcode == 0x1a) ? 2 : 3;
                continue;
            }
            int w = dalvikInstructionWidth(buf, off, unit, opcode, insnsSize - pc);
            if (w <= 0) break;
            pc += w;
        }
    }

    private static void assignSpeedLabel(
            String label, String ownerDesc, String fieldName,
            String lblLimit, String lblSpeedo, String lblEligible, MapsTargets out) {
        out.speedStateClass = descriptorToClassName(ownerDesc);
        if (lblLimit.equals(label)) {
            out.speedLimitSettingField = fieldName;
        } else if (lblSpeedo.equals(label)) {
            out.speedometerSettingField = fieldName;
        } else if (lblEligible.equals(label)) {
            out.speedEligibleField = fieldName;
        }
    }

    /**
     * Finds the {@code (Z)V} setter methods that execute {@code iput-boolean} on
     * {@code stateDesc.limitField} and {@code stateDesc.speedoField} (e.g. {@code Lavnw.r/s}).
     */
    private static void resolveBooleanFieldSetters(
            byte[] dex, String stateDesc, String limitField, String speedoField, MapsTargets out) {
        ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        DexHeader h = new DexHeader(buf, dex);
        int limitFieldIdx = findFieldIdx(buf, dex, h, stateDesc, limitField, "Z");
        int speedoFieldIdx = findFieldIdx(buf, dex, h, stateDesc, speedoField, "Z");
        if (limitFieldIdx < 0 && speedoFieldIdx < 0) return;

        for (int ci = 0; ci < h.classDefsSize; ci++) {
            int cdOff = h.classDefsOff + ci * 32;
            if (cdOff + 32 > dex.length) break;
            int classDataOff = buf.getInt(cdOff + 24);
            if (classDataOff == 0 || classDataOff >= dex.length) continue;
            int[] pos = {classDataOff};
            int sf = readUleb128(dex, pos);
            int inf = readUleb128(dex, pos);
            int dm = readUleb128(dex, pos);
            int vm = readUleb128(dex, pos);
            for (int f = 0; f < sf + inf; f++) {
                readUleb128(dex, pos);
                readUleb128(dex, pos);
            }
            int classIdx = buf.getInt(cdOff);
            for (int pass = 0; pass < 2; pass++) {
                int count = (pass == 0) ? dm : vm;
                int methodIdx = 0;
                for (int m = 0; m < count; m++) {
                    methodIdx += readUleb128(dex, pos);
                    readUleb128(dex, pos);
                    int codeOff = readUleb128(dex, pos);
                    if (codeOff == 0 || codeOff + 16 > dex.length) continue;
                    String[] md = readMethodNameAndDesc(buf, dex, methodIdx,
                            h.methodIdsSize, h.methodIdsOff, h.protoIdsSize, h.protoIdsOff,
                            h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
                    if (md == null || !"(Z)V".equals(md[1])) continue;
                    int insnsSize = buf.getInt(codeOff + 12);
                    int insnsStart = codeOff + 16;
                    if (insnsSize <= 0 || insnsStart + insnsSize * 2 > dex.length) continue;
                    int pc = 0;
                    while (pc < insnsSize) {
                        int off = insnsStart + pc * 2;
                        int unit = buf.getShort(off) & 0xFFFF;
                        int opcode = unit & 0xFF;
                        if (opcode == 0x5c && pc + 1 < insnsSize) { // iput-boolean
                            int fIdx = buf.getShort(off + 2) & 0xFFFF;
                            if (fIdx == limitFieldIdx) {
                                out.speedWrapperClass = descriptorToClassName(
                                        readTypeDescriptor(buf, dex, classIdx,
                                                h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff));
                                out.speedLimitSetterMethod = md[0];
                            } else if (fIdx == speedoFieldIdx) {
                                out.speedWrapperClass = descriptorToClassName(
                                        readTypeDescriptor(buf, dex, classIdx,
                                                h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff));
                                out.speedometerSetterMethod = md[0];
                            }
                        }
                        int w = dalvikInstructionWidth(buf, off, unit, opcode, insnsSize - pc);
                        if (w <= 0) break;
                        pc += w;
                    }
                }
            }
        }
        if (out.speedWrapperClass != null) {
            resolveSpeedingChimeTargets(buf, dex, h, stateDesc, out);
        }
    }

    /**
     * Locates the navigation speedometer's {@code (F)V} speed setter (identified uniquely by
     * float constants {@code 3.6f} and {@code 2.2369363f}) and sibling {@code (I, units)V} limit
     * setter inside {@code out.speedWrapperClass}, recording the field names needed to read speed,
     * speed limit, and km/h unit at runtime.
     */
    private static void resolveSpeedingChimeTargets(
            ByteBuffer buf, byte[] dex, DexHeader h, String stateDesc, MapsTargets out) {
        final int litKmh = Float.floatToRawIntBits(3.6f);       // 0x40666666
        final int litMph = Float.floatToRawIntBits(2.2369363f); // 0x400f29f7
        String wrapperDesc = "L" + out.speedWrapperClass.replace('.', '/') + ";";
        for (int ci = 0; ci < h.classDefsSize; ci++) {
            int cdOff = h.classDefsOff + ci * 32;
            if (cdOff + 32 > dex.length) break;
            int classIdx = buf.getInt(cdOff);
            String clsDesc = readTypeDescriptor(
                    buf, dex, classIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
            if (!wrapperDesc.equals(clsDesc)) continue;
            int classDataOff = buf.getInt(cdOff + 24);
            if (classDataOff == 0 || classDataOff >= dex.length) return;
            int[] pos = {classDataOff};
            int sf = readUleb128(dex, pos);
            int inf = readUleb128(dex, pos);
            int dm = readUleb128(dex, pos);
            int vm = readUleb128(dex, pos);
            for (int f = 0; f < sf + inf; f++) {
                readUleb128(dex, pos);
                readUleb128(dex, pos);
            }
            String unitsDesc = null;
            int savedLimitCodeOff = -1;
            java.util.List<Object[]> twoArgIntMethods = new java.util.ArrayList<>();
            for (int pass = 0; pass < 2; pass++) {
                int count = (pass == 0) ? dm : vm;
                int methodIdx = 0;
                for (int m = 0; m < count; m++) {
                    methodIdx += readUleb128(dex, pos);
                    readUleb128(dex, pos);
                    int codeOff = readUleb128(dex, pos);
                    if (codeOff == 0 || codeOff + 16 > dex.length) continue;
                    String[] md = readMethodNameAndDesc(buf, dex, methodIdx,
                            h.methodIdsSize, h.methodIdsOff, h.protoIdsSize, h.protoIdsOff,
                            h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
                    if (md == null) continue;
                    if (md[1].startsWith("(IL") && md[1].endsWith(";)V")) {
                        twoArgIntMethods.add(new Object[]{md[0], md[1], codeOff});
                        continue;
                    }
                    if (!"(F)V".equals(md[1])) continue;
                    int insnsSize = buf.getInt(codeOff + 12);
                    int insnsStart = codeOff + 16;
                    if (insnsSize <= 0 || insnsStart + insnsSize * 2 > dex.length) continue;
                    List<Integer> kmhPcs = new ArrayList<>();
                    List<Integer> mphPcs = new ArrayList<>();
                    String wrapperField = null;
                    List<String[]> stateObjFields = new ArrayList<>();
                    List<Object[]> sgetEntries = new ArrayList<>();
                    List<int[]> branches = new ArrayList<>(); // {pc, op, targetPc}
                    String speedField = null;
                    int pc = 0;
                    while (pc < insnsSize) {
                        int off = insnsStart + pc * 2;
                        int unit = buf.getShort(off) & 0xFFFF;
                        int op = unit & 0xFF;
                        if (op == 0x14 && pc + 2 < insnsSize) { // const vAA, #+BBBBBBBB
                            int val = buf.getInt(off + 2);
                            if (val == litKmh) kmhPcs.add(pc);
                            else if (val == litMph) mphPcs.add(pc);
                        } else if (op == 0x54 && pc + 1 < insnsSize) { // iget-object
                            int fIdx = buf.getShort(off + 2) & 0xFFFF;
                            String[] fInfo = readFieldTriple(buf, dex, h, fIdx);
                            if (fInfo != null) {
                                if (wrapperDesc.equals(fInfo[0]) && wrapperField == null
                                        && ("Ljava/lang/Object;".equals(fInfo[2]) || stateDesc.equals(fInfo[2]))) {
                                    wrapperField = fInfo[1];
                                } else if (stateDesc.equals(fInfo[0]) && fInfo[2].startsWith("L")) {
                                    stateObjFields.add(fInfo);
                                }
                            }
                        } else if (op == 0x62 && pc + 1 < insnsSize) { // sget-object
                            int fIdx = buf.getShort(off + 2) & 0xFFFF;
                            String[] fInfo = readFieldTriple(buf, dex, h, fIdx);
                            if (fInfo != null && fInfo[2].startsWith("L")) {
                                sgetEntries.add(new Object[]{pc, fInfo[0], fInfo[1], fInfo[2]});
                            }
                        } else if ((op == 0x32 || op == 0x33) && pc + 1 < insnsSize) { // if-eq / if-ne
                            short rel = buf.getShort(off + 2);
                            branches.add(new int[]{pc, op, pc + rel});
                        } else if (op == 0x59 && pc + 1 < insnsSize) { // iput
                            int fIdx = buf.getShort(off + 2) & 0xFFFF;
                            String[] fInfo = readFieldTriple(buf, dex, h, fIdx);
                            if (fInfo != null && stateDesc.equals(fInfo[0]) && "I".equals(fInfo[2])) {
                                speedField = fInfo[1];
                            }
                        }
                        int w = dalvikInstructionWidth(buf, off, unit, op, insnsSize - pc);
                        if (w <= 0) break;
                        pc += w;
                    }
                    if (!kmhPcs.isEmpty() && !mphPcs.isEmpty() && speedField != null && wrapperField != null) {
                        String unitsField = null;
                        String unitsType = null;
                        for (String[] stateField : stateObjFields) {
                            for (Object[] sg : sgetEntries) {
                                if (stateField[2].equals(sg[3])) {
                                    unitsField = stateField[1];
                                    unitsType = stateField[2];
                                    break;
                                }
                            }
                            if (unitsField != null) break;
                        }
                        if (unitsField != null && unitsType != null) {
                            String kmhCls = null;
                            String kmhField = null;
                            for (Object[] sg : sgetEntries) {
                                if (!unitsType.equals(sg[3])) continue;
                                int sgetPc = (Integer) sg[0];
                                boolean matchesKmh = false;
                                boolean matchesMph = false;
                                for (int[] br : branches) {
                                    int brPc = br[0];
                                    if (brPc > sgetPc && brPc - sgetPc <= 10) {
                                        int eqTarget = (br[1] == 0x32) ? br[2] : (brPc + 2);
                                        int neTarget = (br[1] == 0x32) ? (brPc + 2) : br[2];
                                        for (int kp : kmhPcs) {
                                            if (kp >= eqTarget && kp < eqTarget + 10) matchesKmh = true;
                                            if (br[1] == 0x32 && kp >= neTarget && kp < neTarget + 10) matchesMph = true;
                                        }
                                        for (int mp : mphPcs) {
                                            if (mp >= eqTarget && mp < eqTarget + 10) matchesMph = true;
                                            if (br[1] == 0x32 && mp >= neTarget && mp < neTarget + 10) matchesKmh = true;
                                        }
                                        break;
                                    }
                                }
                                if (matchesKmh && !matchesMph) {
                                    kmhCls = descriptorToClassName((String) sg[1]);
                                    kmhField = (String) sg[2];
                                    break;
                                }
                            }
                            if (kmhCls == null) {
                                for (Object[] sg : sgetEntries) {
                                    if (unitsType.equals(sg[3])) {
                                        kmhCls = descriptorToClassName((String) sg[1]);
                                        kmhField = (String) sg[2];
                                        break;
                                    }
                                }
                            }
                            if (kmhCls != null && kmhField != null) {
                                out.chimeSpeedMethod = md[0];
                                out.chimeWrapperField = wrapperField;
                                out.chimeUnitsField = unitsField;
                                out.chimeKmhClass = kmhCls;
                                out.chimeKmhField = kmhField;
                                out.chimeSpeedField = speedField;
                                unitsDesc = unitsType;
                            }
                        }
                    }
                }
            }
            if (unitsDesc != null && out.chimeSpeedField != null) {
                String expectedDesc = "(I" + unitsDesc + ")V";
                for (Object[] cand : twoArgIntMethods) {
                    if (!expectedDesc.equals(cand[1])) continue;
                    int codeOff = (Integer) cand[2];
                    int insnsSize = buf.getInt(codeOff + 12);
                    int insnsStart = codeOff + 16;
                    if (insnsSize <= 0 || insnsStart + insnsSize * 2 > dex.length) continue;
                    int pc = 0;
                    while (pc < insnsSize) {
                        int off = insnsStart + pc * 2;
                        int unit = buf.getShort(off) & 0xFFFF;
                        int op = unit & 0xFF;
                        if (op == 0x59 && pc + 1 < insnsSize) { // iput
                            int fIdx = buf.getShort(off + 2) & 0xFFFF;
                            String[] fInfo = readFieldTriple(buf, dex, h, fIdx);
                            if (fInfo != null && stateDesc.equals(fInfo[0]) && "I".equals(fInfo[2])
                                    && !out.chimeSpeedField.equals(fInfo[1])) {
                                out.chimeLimitMethod = (String) cand[0];
                                out.chimeLimitField = fInfo[1];
                                return;
                            }
                        }
                        int w = dalvikInstructionWidth(buf, off, unit, op, insnsSize - pc);
                        if (w <= 0) break;
                        pc += w;
                    }
                }
            }
            return;
        }
    }

    private static String[] readFieldTriple(ByteBuffer buf, byte[] dex, DexHeader h, int fieldIdx) {
        if (fieldIdx < 0 || fieldIdx >= h.fieldIdsSize) return null;
        int fOff = h.fieldIdsOff + fieldIdx * 8;
        if (fOff + 8 > dex.length) return null;
        int clsIdx = buf.getShort(fOff) & 0xFFFF;
        int typeIdx = buf.getShort(fOff + 2) & 0xFFFF;
        int nameIdx = buf.getInt(fOff + 4);
        if (nameIdx < 0 || nameIdx >= h.stringIdsSize) return null;
        String cls = readTypeDescriptor(buf, dex, clsIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        String type = readTypeDescriptor(buf, dex, typeIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        String name = readMutf8String(dex, buf.getInt(h.stringIdsOff + nameIdx * 4));
        if (cls == null || type == null || name == null) return null;
        return new String[]{cls, name, type};
    }

    /**
     * Parses {@code MapButtonsController} ({@code Lrjt;}) and its ZoomButtons ViewModel ({@code Lrlu;}):
     * finds {@code rjt.o()V} (updates {@code rlu.d}), {@code rjt.x()Z} (called right before
     * writing {@code rlu.d}), {@code rjt.m()V} (publishes {@code rlu}), {@code rlu.b()Z}
     * (reads {@code rlu.d} and calls {@code rlu.f()Z}), and {@code rlu.e:Z} (written in {@code rjr.h()V}).
     */
    private static void resolveMapButtonsTargets(byte[] dex, String ctrlClass, MapsTargets out) {
        ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        DexHeader h = new DexHeader(buf, dex);
        String ctrlDesc = classNameToDescriptor(ctrlClass);

        // Find the private ()Z method x() whose return value is written into a boolean field d
        // on a ViewModel class (rlu) inside a ()V method (rjt.o()).
        List<MethodCode> ctrlMethods = collectClassMethods(buf, dex, h, ctrlDesc);
        for (MethodCode mc : ctrlMethods) {
            if (!"()V".equals(mc.desc)) continue;
            // Detect pattern: invoke-direct {this}, ctrl->x()Z ; move-result v1 ; iget-boolean v2, vm->d:Z ; if-eq ; iput-boolean v1, vm->d:Z
            String vmFieldName = null;
            String vmTypeDesc = null;
            String lastCalledCheck = null;
            String lastGotVmField = null;
            String lastGotVmType = null;
            boolean sawMoveResultAfterCheck = false;
            int pc = 0;
            while (pc < mc.insnsSize) {
                int off = mc.insnsStart + pc * 2;
                int unit = buf.getShort(off) & 0xFFFF;
                int opcode = unit & 0xFF;
                if (opcode == 0x54 && pc + 1 < mc.insnsSize) { // iget-object
                    String[] f = readFieldInfo(buf, dex, h, buf.getShort(off + 2) & 0xFFFF);
                    if (f != null && ctrlDesc.equals(f[0])) {
                        lastGotVmField = f[1];
                        lastGotVmType = f[2];
                    }
                } else if ((opcode == 0x70 || opcode == 0x6e) && pc + 2 < mc.insnsSize) { // invoke-direct / virtual
                    String[] m = readMethodInfo(buf, dex, h, buf.getShort(off + 2) & 0xFFFF);
                    if (m != null && ctrlDesc.equals(m[0]) && "()Z".equals(m[2])) {
                        lastCalledCheck = m[1];
                        sawMoveResultAfterCheck = false;
                    } else if (m != null && vmTypeDesc != null && vmTypeDesc.equals(m[0]) && "()Z".equals(m[2])) {
                        // In rjt.o(), right after writing rlu.d, it calls rlu.b()Z.
                        if (out.zoomVmVisibleMethod == null) {
                            out.zoomVmVisibleMethod = m[1];
                        }
                    }
                } else if (opcode == 0x0a && lastCalledCheck != null) { // move-result
                    sawMoveResultAfterCheck = true;
                } else if (opcode == 0x5c && pc + 1 < mc.insnsSize && sawMoveResultAfterCheck) { // iput-boolean
                    String[] f = readFieldInfo(buf, dex, h, buf.getShort(off + 2) & 0xFFFF);
                    if (f != null && lastGotVmType != null && lastGotVmType.equals(f[0]) && "Z".equals(f[2])) {
                        vmFieldName = lastGotVmField;
                        vmTypeDesc = lastGotVmType;
                        out.mapButtonsUpdateMethod = mc.name;
                        out.mapButtonsCheckMethod = lastCalledCheck;
                        out.mapButtonsVmField = vmFieldName;
                        out.zoomVmClass = descriptorToClassName(vmTypeDesc);
                        out.zoomVmShowField = f[1];
                        sawMoveResultAfterCheck = false;
                    }
                }
                int w = dalvikInstructionWidth(buf, off, unit, opcode, mc.insnsSize - pc);
                if (w <= 0) break;
                pc += w;
            }
            if (out.zoomVmClass != null) break;
        }

        if (out.zoomVmClass == null) return;
        String vmDesc = classNameToDescriptor(out.zoomVmClass);

        // Find rjt.m()V: short ()V method referencing rjt.l (vmField) and invoking publish.
        for (MethodCode mc : ctrlMethods) {
            if (!"()V".equals(mc.desc) || mc.insnsSize > 16 || mc.name.equals(out.mapButtonsUpdateMethod)) continue;
            boolean readsVmField = false;
            int pc = 0;
            while (pc < mc.insnsSize) {
                int off = mc.insnsStart + pc * 2;
                int unit = buf.getShort(off) & 0xFFFF;
                int opcode = unit & 0xFF;
                if (opcode == 0x54 && pc + 1 < mc.insnsSize) {
                    String[] f = readFieldInfo(buf, dex, h, buf.getShort(off + 2) & 0xFFFF);
                    if (f != null && ctrlDesc.equals(f[0]) && out.mapButtonsVmField.equals(f[1])) {
                        readsVmField = true;
                        break;
                    }
                }
                int w = dalvikInstructionWidth(buf, off, unit, opcode, mc.insnsSize - pc);
                if (w <= 0) break;
                pc += w;
            }
            if (readsVmField) {
                out.mapButtonsRefreshMethod = mc.name;
                break;
            }
        }

        // Find rlu.e:Z: the boolean field on zoomVmClass set to true in its <init>.
        List<MethodCode> vmMethods = collectClassMethods(buf, dex, h, vmDesc);
        for (MethodCode mc : vmMethods) {
            if (!"<init>".equals(mc.name)) continue;
            int pc = 0;
            while (pc < mc.insnsSize) {
                int off = mc.insnsStart + pc * 2;
                int unit = buf.getShort(off) & 0xFFFF;
                int opcode = unit & 0xFF;
                if (opcode == 0x5c && pc + 1 < mc.insnsSize) { // iput-boolean
                    String[] f = readFieldInfo(buf, dex, h, buf.getShort(off + 2) & 0xFFFF);
                    if (f != null && vmDesc.equals(f[0]) && "Z".equals(f[2])
                            && !f[1].equals(out.zoomVmShowField)) {
                        out.zoomVmEnabledField = f[1];
                        break;
                    }
                }
                int w = dalvikInstructionWidth(buf, off, unit, opcode, mc.insnsSize - pc);
                if (w <= 0) break;
                pc += w;
            }
            if (out.zoomVmEnabledField != null) break;
        }
    }

    private static final class DexHeader {
        final int stringIdsSize, stringIdsOff;
        final int typeIdsSize, typeIdsOff;
        final int protoIdsSize, protoIdsOff;
        final int fieldIdsSize, fieldIdsOff;
        final int methodIdsSize, methodIdsOff;
        final int classDefsSize, classDefsOff;

        DexHeader(ByteBuffer buf, byte[] dex) {
            this.stringIdsSize = buf.getInt(56);
            this.stringIdsOff = buf.getInt(60);
            this.typeIdsSize = buf.getInt(64);
            this.typeIdsOff = buf.getInt(68);
            this.protoIdsSize = buf.getInt(72);
            this.protoIdsOff = buf.getInt(76);
            this.fieldIdsSize = buf.getInt(80);
            this.fieldIdsOff = buf.getInt(84);
            this.methodIdsSize = buf.getInt(88);
            this.methodIdsOff = buf.getInt(92);
            this.classDefsSize = buf.getInt(96);
            this.classDefsOff = buf.getInt(100);
        }
    }

    private static final class MethodCode {
        final String name;
        final String desc;
        final int insnsStart;
        final int insnsSize;

        MethodCode(String name, String desc, int insnsStart, int insnsSize) {
            this.name = name;
            this.desc = desc;
            this.insnsStart = insnsStart;
            this.insnsSize = insnsSize;
        }
    }

    private static String readStringByIndex(ByteBuffer buf, byte[] dex, DexHeader h, int idx) {
        if (idx < 0 || idx >= h.stringIdsSize) return null;
        int off = buf.getInt(h.stringIdsOff + idx * 4);
        return (off > 0 && off < dex.length) ? readMutf8String(dex, off) : null;
    }

    private static String[] readFieldInfo(ByteBuffer buf, byte[] dex, DexHeader h, int fieldIdx) {
        if (fieldIdx < 0 || fieldIdx >= h.fieldIdsSize) return null;
        int fOff = h.fieldIdsOff + fieldIdx * 8;
        if (fOff + 8 > dex.length) return null;
        int classIdx = buf.getShort(fOff) & 0xFFFF;
        int typeIdx = buf.getShort(fOff + 2) & 0xFFFF;
        int nameIdx = buf.getInt(fOff + 4);
        String owner = readTypeDescriptor(buf, dex, classIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        String type = readTypeDescriptor(buf, dex, typeIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        String name = readStringByIndex(buf, dex, h, nameIdx);
        return (owner != null && name != null && type != null) ? new String[]{owner, name, type} : null;
    }

    private static String[] readMethodInfo(ByteBuffer buf, byte[] dex, DexHeader h, int methodIdx) {
        if (methodIdx < 0 || methodIdx >= h.methodIdsSize) return null;
        int mOff = h.methodIdsOff + methodIdx * 8;
        if (mOff + 8 > dex.length) return null;
        int classIdx = buf.getShort(mOff) & 0xFFFF;
        String owner = readTypeDescriptor(buf, dex, classIdx, h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        String[] nd = readMethodNameAndDesc(buf, dex, methodIdx,
                h.methodIdsSize, h.methodIdsOff, h.protoIdsSize, h.protoIdsOff,
                h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
        return (owner != null && nd != null) ? new String[]{owner, nd[0], nd[1]} : null;
    }

    private static int findFieldIdx(ByteBuffer buf, byte[] dex, DexHeader h, String ownerDesc, String fieldName, String typeDesc) {
        for (int i = 0; i < h.fieldIdsSize; i++) {
            int fOff = h.fieldIdsOff + i * 8;
            if (fOff + 8 > dex.length) break;
            String name = readStringByIndex(buf, dex, h, buf.getInt(fOff + 4));
            if (!fieldName.equals(name)) continue;
            String owner = readTypeDescriptor(buf, dex, buf.getShort(fOff) & 0xFFFF,
                    h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
            if (!ownerDesc.equals(owner)) continue;
            String type = readTypeDescriptor(buf, dex, buf.getShort(fOff + 2) & 0xFFFF,
                    h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
            if (typeDesc.equals(type)) return i;
        }
        return -1;
    }

    private static int findMethodCodeOff(
            ByteBuffer buf, byte[] dex, DexHeader h, String ownerDesc, String name, String desc) {
        for (MethodCode mc : collectClassMethods(buf, dex, h, ownerDesc)) {
            if (name.equals(mc.name) && desc.equals(mc.desc)) {
                return mc.insnsStart - 16;
            }
        }
        return -1;
    }

    private static List<MethodCode> collectClassMethods(ByteBuffer buf, byte[] dex, DexHeader h, String ownerDesc) {
        List<MethodCode> list = new ArrayList<>();
        for (int ci = 0; ci < h.classDefsSize; ci++) {
            int cdOff = h.classDefsOff + ci * 32;
            if (cdOff + 32 > dex.length) break;
            int classIdx = buf.getInt(cdOff);
            String desc = readTypeDescriptor(buf, dex, classIdx,
                    h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
            if (!ownerDesc.equals(desc)) continue;
            int classDataOff = buf.getInt(cdOff + 24);
            if (classDataOff == 0 || classDataOff >= dex.length) break;
            int[] pos = {classDataOff};
            int sf = readUleb128(dex, pos);
            int inf = readUleb128(dex, pos);
            int dm = readUleb128(dex, pos);
            int vm = readUleb128(dex, pos);
            for (int f = 0; f < sf + inf; f++) {
                readUleb128(dex, pos);
                readUleb128(dex, pos);
            }
            for (int pass = 0; pass < 2; pass++) {
                int count = (pass == 0) ? dm : vm;
                int methodIdx = 0;
                for (int m = 0; m < count; m++) {
                    methodIdx += readUleb128(dex, pos);
                    readUleb128(dex, pos);
                    int codeOff = readUleb128(dex, pos);
                    if (codeOff == 0 || codeOff + 16 > dex.length) continue;
                    String[] nd = readMethodNameAndDesc(buf, dex, methodIdx,
                            h.methodIdsSize, h.methodIdsOff, h.protoIdsSize, h.protoIdsOff,
                            h.typeIdsSize, h.typeIdsOff, h.stringIdsSize, h.stringIdsOff);
                    int insnsSize = buf.getInt(codeOff + 12);
                    int insnsStart = codeOff + 16;
                    if (nd != null && insnsSize > 0 && insnsStart + insnsSize * 2 <= dex.length) {
                        list.add(new MethodCode(nd[0], nd[1], insnsStart, insnsSize));
                    }
                }
            }
            break;
        }
        return list;
    }

    /**
     * Resolves the Google Discover stream content container class ({@code "WithContent(sessionRepresentation="})
     * inside {@code com.google.android.googlequicksearchbox}'s APK.
     */
    public static String resolveDiscoverStreamClass(String apkPath) {
        if (apkPath == null || apkPath.isEmpty()) return null;
        final String needle = "WithContent(sessionRepresentation=";
        Map<String, List<MethodRef>> hits = findMethodsByStrings(apkPath, Collections.singleton(needle));
        MethodRef ref = firstMatching(hits.get(needle), r -> "toString".equals(r.methodName));
        if (ref == null) {
            ref = firstMatching(hits.get(needle), r -> true);
        }
        return ref != null ? ref.className : null;
    }

    /**
     * Exact {@code const-string} needle lookup over all {@code classes*.dex} entries in an APK.
     */
    public static Map<String, List<MethodRef>> findMethodsByStrings(String apkPath, Set<String> needles) {
        Map<String, List<MethodRef>> results = new HashMap<>();
        if (apkPath == null || apkPath.isEmpty() || needles == null || needles.isEmpty()) {
            return results;
        }
        try (ZipFile zip = new ZipFile(apkPath)) {
            List<ZipEntry> dexEntries = new ArrayList<>();
            java.util.Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String name = ze.getName();
                if (name.startsWith("classes") && name.endsWith(".dex") && name.indexOf('/') < 0) {
                    dexEntries.add(ze);
                }
            }
            for (ZipEntry ze : dexEntries) {
                byte[] dex = readEntry(zip, ze);
                if (dex != null && dex.length >= 112) {
                    scanDexForConstStrings(dex, ze.getName(), needles, results);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "DexStringFinder failed for " + apkPath + ": " + t);
        }
        return results;
    }

    /**
     * Scans an in-memory DEX byte array for methods whose bytecode executes {@code const-string}
     * ({@code 0x1a}) or {@code const-string/jumbo} ({@code 0x1b}) with any literal in {@code needles}.
     * Pure-JVM safe (no Android APIs).
     */
    public static void scanDexForConstStrings(
            byte[] dex,
            String dexName,
            Set<String> needles,
            Map<String, List<MethodRef>> out) {
        if (dex == null || dex.length < 112 || needles == null || needles.isEmpty()) return;
        if (dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x' || dex[3] != '\n') return;

        ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        int stringIdsSize = buf.getInt(56);
        int stringIdsOff = buf.getInt(60);
        int typeIdsSize = buf.getInt(64);
        int typeIdsOff = buf.getInt(68);
        int protoIdsSize = buf.getInt(72);
        int protoIdsOff = buf.getInt(76);
        int methodIdsSize = buf.getInt(88);
        int methodIdsOff = buf.getInt(92);
        int classDefsSize = buf.getInt(96);
        int classDefsOff = buf.getInt(100);

        if (stringIdsSize <= 0 || stringIdsOff <= 0 || stringIdsOff + stringIdsSize * 4 > dex.length) {
            return;
        }

        // Fast string_ids scan: bail out immediately if this dex lacks every needle.
        Map<Integer, String> targetStringIds = new HashMap<>();
        for (int i = 0; i < stringIdsSize; i++) {
            int dataOff = buf.getInt(stringIdsOff + i * 4);
            if (dataOff < 0 || dataOff >= dex.length) continue;
            String s = readMutf8String(dex, dataOff);
            if (s != null && needles.contains(s)) {
                targetStringIds.put(i, s);
            }
        }
        if (targetStringIds.isEmpty()) return;

        // Walk class_defs -> class_data_item -> direct/virtual methods -> code_item.
        for (int ci = 0; ci < classDefsSize; ci++) {
            int cdOff = classDefsOff + ci * 32;
            if (cdOff + 32 > dex.length) break;
            int classIdx = buf.getInt(cdOff);
            int classDataOff = buf.getInt(cdOff + 24);
            if (classDataOff == 0 || classDataOff >= dex.length) continue;

            int[] pos = {classDataOff};
            int staticFieldsSize = readUleb128(dex, pos);
            int instanceFieldsSize = readUleb128(dex, pos);
            int directMethodsSize = readUleb128(dex, pos);
            int virtualMethodsSize = readUleb128(dex, pos);

            // Skip static & instance fields (field_idx_diff, access_flags).
            for (int f = 0; f < staticFieldsSize + instanceFieldsSize; f++) {
                readUleb128(dex, pos);
                readUleb128(dex, pos);
            }

            String className = null;
            int methodIdx = 0;
            for (int pass = 0; pass < 2; pass++) {
                int count = (pass == 0) ? directMethodsSize : virtualMethodsSize;
                methodIdx = 0;
                for (int m = 0; m < count; m++) {
                    methodIdx += readUleb128(dex, pos);
                    readUleb128(dex, pos); // access_flags
                    int codeOff = readUleb128(dex, pos);
                    if (codeOff == 0 || codeOff + 16 > dex.length) continue;
                    int insnsSize = buf.getInt(codeOff + 12);
                    int insnsStart = codeOff + 16;
                    if (insnsSize <= 0 || insnsStart + insnsSize * 2 > dex.length) continue;

                    Set<String> matched = findNeedlesInCode(buf, insnsStart, insnsSize, targetStringIds);
                    if (!matched.isEmpty()) {
                        if (className == null) {
                            className = descriptorToClassName(
                                    readTypeDescriptor(buf, dex, classIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff));
                        }
                        String[] nameAndDesc = readMethodNameAndDesc(
                                buf, dex, methodIdx,
                                methodIdsSize, methodIdsOff,
                                protoIdsSize, protoIdsOff,
                                typeIdsSize, typeIdsOff,
                                stringIdsSize, stringIdsOff);
                        if (className != null && nameAndDesc != null) {
                            MethodRef ref = new MethodRef(className, nameAndDesc[0], nameAndDesc[1], dexName);
                            for (String needle : matched) {
                                out.computeIfAbsent(needle, k -> new ArrayList<>()).add(ref);
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Scans a method's bytecode for {@code const-string} ({@code 0x1a}) and
     * {@code const-string/jumbo} ({@code 0x1b}), advancing by accurate Dalvik instruction widths.
     */
    private static Set<String> findNeedlesInCode(
            ByteBuffer buf, int insnsStart, int insnsSize, Map<Integer, String> targetStringIds) {
        Set<String> hits = null;
        int pc = 0;
        while (pc < insnsSize) {
            int off = insnsStart + pc * 2;
            int unit = buf.getShort(off) & 0xFFFF;
            int opcode = unit & 0xFF;

            if (opcode == 0x1a && pc + 1 < insnsSize) {
                // const-string vAA, string@BBBB (format 21c)
                int strIdx = buf.getShort(off + 2) & 0xFFFF;
                String s = targetStringIds.get(strIdx);
                if (s != null) {
                    if (hits == null) hits = new HashSet<>();
                    hits.add(s);
                }
                pc += 2;
                continue;
            }
            if (opcode == 0x1b && pc + 2 < insnsSize) {
                // const-string/jumbo vAA, string@BBBBBBBB (format 31c)
                int strIdx = buf.getInt(off + 2);
                String s = targetStringIds.get(strIdx);
                if (s != null) {
                    if (hits == null) hits = new HashSet<>();
                    hits.add(s);
                }
                pc += 3;
                continue;
            }

            int width = dalvikInstructionWidth(buf, off, unit, opcode, insnsSize - pc);
            if (width <= 0) break;
            pc += width;
        }
        return hits != null ? hits : Collections.emptySet();
    }

    /** Exact width in 16-bit code units for all standard Dalvik opcodes (0x00..0xFF). */
    private static int dalvikInstructionWidth(ByteBuffer buf, int off, int unit, int opcode, int remaining) {
        // Payload pseudo-instructions at opcode 0x00 with non-zero high byte.
        if (opcode == 0x00) {
            if (unit == 0x0100 && remaining >= 4) { // packed-switch-payload
                int size = buf.getShort(off + 2) & 0xFFFF;
                return size * 2 + 4;
            }
            if (unit == 0x0200 && remaining >= 2) { // sparse-switch-payload
                int size = buf.getShort(off + 2) & 0xFFFF;
                return size * 4 + 2;
            }
            if (unit == 0x0300 && remaining >= 4) { // fill-array-data-payload
                int elemWidth = buf.getShort(off + 2) & 0xFFFF;
                int size = buf.getInt(off + 4);
                long bytes = (long) size * elemWidth;
                return (int) ((bytes + 1) / 2) + 4;
            }
            return 1;
        }
        return OPCODE_WIDTH[opcode];
    }

    private static final byte[] OPCODE_WIDTH = new byte[256];
    static {
        // Default 1 unit; override multi-unit opcodes per Dalvik bytecode format spec.
        for (int i = 0; i < 256; i++) OPCODE_WIDTH[i] = 1;
        // 2-unit opcodes (12x is 1; 22x, 21t, 21s, 21h, 21c, 23x, 22b, 22t, 22s, 22c, 20t)
        int[] two = {
                0x02, 0x05, 0x08, // move*/from16
                0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23, // const/16, high16, wide/16, high16, string, class, check-cast, instance-of, new-*
                0x29, // goto/16
                0x2d, 0x2e, 0x2f, 0x30, 0x31, // cmp*
                0x32, 0x33, 0x34, 0x35, 0x36, 0x37, // if-eq..if-le
                0x38, 0x39, 0x3a, 0x3b, 0x3c, 0x3d, // if-eqz..if-lez
                0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4a, // aget*
                0x4b, 0x4c, 0x4d, 0x4e, 0x4f, 0x50, 0x51, // aput*
                0x52, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, // iget*
                0x59, 0x5a, 0x5b, 0x5c, 0x5d, 0x5e, 0x5f, // iput*
                0x60, 0x61, 0x62, 0x63, 0x64, 0x65, 0x66, // sget*
                0x67, 0x68, 0x69, 0x6a, 0x6b, 0x6c, 0x6d, // sput*
                0x90, 0x91, 0x92, 0x93, 0x94, 0x95, 0x96, 0x97, 0x98, 0x99, 0x9a, // int binop
                0x9b, 0x9c, 0x9d, 0x9e, 0x9f, 0xa0, 0xa1, 0xa2, 0xa3, 0xa4, 0xa5, // long binop
                0xa6, 0xa7, 0xa8, 0xa9, 0xaa, // float binop
                0xab, 0xac, 0xad, 0xae, 0xaf, // double binop
                0xd0, 0xd1, 0xd2, 0xd3, 0xd4, 0xd5, 0xd6, 0xd7, // binop/lit16
                0xd8, 0xd9, 0xda, 0xdb, 0xdc, 0xdd, 0xde, 0xdf, 0xe0, 0xe1, 0xe2, // binop/lit8
                0xfe, 0xff // const-method-handle, const-method-type (21c)
        };
        for (int op : two) OPCODE_WIDTH[op] = 2;
        // 3-unit opcodes (32x, 31i, 31t, 31c, 35c, 3rc, 30t)
        int[] three = {
                0x03, 0x06, 0x09, // move*/16
                0x14, 0x17, 0x1b, // const, const-wide/32, const-string/jumbo
                0x24, 0x25, 0x26, // filled-new-array*, fill-array-data
                0x2a, // goto/32
                0x2b, 0x2c, // packed-switch, sparse-switch
                0x6e, 0x6f, 0x70, 0x71, 0x72, // invoke-* (35c)
                0x74, 0x75, 0x76, 0x77, 0x78, // invoke-*/range (3rc)
                0xfc, 0xfd // invoke-custom, invoke-custom/range
        };
        for (int op : three) OPCODE_WIDTH[op] = 3;
        // 4-unit opcodes (45cc, 4rcc)
        OPCODE_WIDTH[0xfa] = 4; // invoke-polymorphic
        OPCODE_WIDTH[0xfb] = 4; // invoke-polymorphic/range
        // 5-unit opcodes (51l)
        OPCODE_WIDTH[0x18] = 5; // const-wide
    }

    private static String readTypeDescriptor(
            ByteBuffer buf, byte[] dex, int typeIdx,
            int typeIdsSize, int typeIdsOff, int stringIdsSize, int stringIdsOff) {
        if (typeIdx < 0 || typeIdx >= typeIdsSize) return null;
        int descStrIdx = buf.getInt(typeIdsOff + typeIdx * 4);
        if (descStrIdx < 0 || descStrIdx >= stringIdsSize) return null;
        return readMutf8String(dex, buf.getInt(stringIdsOff + descStrIdx * 4));
    }

    private static String[] readMethodNameAndDesc(
            ByteBuffer buf, byte[] dex, int methodIdx,
            int methodIdsSize, int methodIdsOff,
            int protoIdsSize, int protoIdsOff,
            int typeIdsSize, int typeIdsOff,
            int stringIdsSize, int stringIdsOff) {
        if (methodIdx < 0 || methodIdx >= methodIdsSize) return null;
        int mOff = methodIdsOff + methodIdx * 8;
        if (mOff + 8 > dex.length) return null;
        int protoIdx = buf.getShort(mOff + 2) & 0xFFFF;
        int nameIdx = buf.getInt(mOff + 4);
        if (nameIdx < 0 || nameIdx >= stringIdsSize) return null;
        String name = readMutf8String(dex, buf.getInt(stringIdsOff + nameIdx * 4));
        if (name == null) return null;

        StringBuilder desc = new StringBuilder("(");
        if (protoIdx < protoIdsSize) {
            int pOff = protoIdsOff + protoIdx * 12;
            int retTypeIdx = buf.getInt(pOff + 4);
            int paramsOff = buf.getInt(pOff + 8);
            if (paramsOff > 0 && paramsOff + 4 <= dex.length) {
                int paramCount = buf.getInt(paramsOff);
                for (int i = 0; i < paramCount && paramsOff + 4 + (i + 1) * 2 <= dex.length; i++) {
                    int tIdx = buf.getShort(paramsOff + 4 + i * 2) & 0xFFFF;
                    String td = readTypeDescriptor(buf, dex, tIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                    if (td != null) desc.append(td);
                }
            }
            desc.append(')');
            String retTd = readTypeDescriptor(buf, dex, retTypeIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
            if (retTd != null) desc.append(retTd);
        } else {
            desc.append(')');
        }
        return new String[]{name, desc.toString()};
    }

    static String descriptorToClassName(String descriptor) {
        if (descriptor == null) return null;
        if (descriptor.startsWith("L") && descriptor.endsWith(";") && descriptor.length() > 2) {
            return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
        }
        return descriptor;
    }

    private static String readMutf8String(byte[] dex, int offset) {
        try {
            int[] pos = {offset};
            readUleb128(dex, pos); // utf16_size
            int start = pos[0];
            int end = start;
            while (end < dex.length && dex[end] != 0) end++;
            return new String(dex, start, end - start, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readUleb128(byte[] data, int[] pos) {
        int result = 0;
        int shift = 0;
        while (pos[0] < data.length) {
            int b = data[pos[0]++] & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
        }
        return result;
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry entry) {
        try (InputStream is = zip.getInputStream(entry)) {
            long sz = entry.getSize();
            if (sz > 0 && sz <= 64L * 1024L * 1024L) {
                byte[] data = new byte[(int) sz];
                new java.io.DataInputStream(is).readFully(data);
                return data;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
            byte[] tmp = new byte[32768];
            int n;
            while ((n = is.read(tmp)) != -1) {
                out.write(tmp, 0, n);
            }
            return out.toByteArray();
        } catch (IOException ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------- Gboard 18.x target discovery

    public static final class GboardTargets {
        public String flagImplClasses;   // comma-separated Java class names
        public String crmClass;
        public String crmNotifyMethod;
        public String crmRegisterMethod;
        public String tagHolderClass;
        public String intentEnumClass;
        public String ambiguityEnumClass;
        public String gateClass;
        public String gateMethods;       // comma-separated method names on gateClass

        public boolean isEmpty() {
            return flagImplClasses == null && crmClass == null && gateClass == null;
        }

        public String serialize() {
            return MapsTargets.join(
                    flagImplClasses,
                    crmClass,
                    crmNotifyMethod,
                    crmRegisterMethod,
                    tagHolderClass,
                    intentEnumClass,
                    ambiguityEnumClass,
                    gateClass,
                    gateMethods);
        }

        public static GboardTargets deserialize(String s) {
            if (s == null || s.isEmpty()) return null;
            String[] p = s.split("\n", -1);
            if (p.length != 9) return null;
            GboardTargets t = new GboardTargets();
            int i = 0;
            t.flagImplClasses = MapsTargets.emptyToNull(p[i++]);
            t.crmClass = MapsTargets.emptyToNull(p[i++]);
            t.crmNotifyMethod = MapsTargets.emptyToNull(p[i++]);
            t.crmRegisterMethod = MapsTargets.emptyToNull(p[i++]);
            t.tagHolderClass = MapsTargets.emptyToNull(p[i++]);
            t.intentEnumClass = MapsTargets.emptyToNull(p[i++]);
            t.ambiguityEnumClass = MapsTargets.emptyToNull(p[i++]);
            t.gateClass = MapsTargets.emptyToNull(p[i++]);
            t.gateMethods = MapsTargets.emptyToNull(p[i++]);
            return t;
        }
    }

    /**
     * Scans Gboard's APK DEX entries to locate obfuscated Phenotype flag getter classes,
     * {@code ComponentsReadinessManager} readiness methods, and the AI Writing Tools
     * {@code INTENT_AUTO_FIX} ambiguity gate.
     */
    public static GboardTargets resolveGboardTargets(String apkPath) {
        if (apkPath == null || apkPath.isEmpty()) return null;
        GboardTargets out = new GboardTargets();
        final String[] needles = {
                "free_cursor",
                "enable_grammar_checker",
                "enable_clipboard_history",
                "com/google/android/libraries/inputmethod/notificationcenter/ComponentsReadinessManager",
                "ComponentsReadinessManager.notifyOnComponentsReady->NotificationCenter.notify",
                "HandlerEverProvisionedTag",
                "INTENT_AUTO_FIX",
                "COMMAND_AMBIGUITY_TYPE_UNAMBIGUOUS",
        };

        Set<String> flagIfaceCandidates = new HashSet<>();
        String crmDesc = null;
        String ambEnumDesc = null;
        String intentEnumDesc = null;
        String crmTagDesc = null;

        try (ZipFile zip = new ZipFile(apkPath)) {
            List<String> dexNames = new ArrayList<>();
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String n = entries.nextElement().getName();
                if (n.startsWith("classes") && n.endsWith(".dex") && !n.contains("/")) {
                    dexNames.add(n);
                }
            }
            Collections.sort(dexNames);

            // Pass 1: locate anchor strings and extract candidate interface / class descriptors.
            for (String dn : dexNames) {
                ZipEntry ze = zip.getEntry(dn);
                if (ze == null) continue;
                byte[] dex = readEntry(zip, ze);
                if (dex == null || dex.length < 112) continue;
                ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
                int stringIdsSize = buf.getInt(56);
                int stringIdsOff = buf.getInt(60);
                int typeIdsSize = buf.getInt(64);
                int typeIdsOff = buf.getInt(68);
                int protoIdsSize = buf.getInt(72);
                int protoIdsOff = buf.getInt(76);
                int methodIdsSize = buf.getInt(88);
                int methodIdsOff = buf.getInt(92);
                int classDefsSize = buf.getInt(96);
                int classDefsOff = buf.getInt(100);

                Map<Integer, String> targetSids = new HashMap<>();
                for (int i = 0; i < stringIdsSize; i++) {
                    String s = readMutf8String(dex, buf.getInt(stringIdsOff + i * 4));
                    if (s == null) continue;
                    for (String needle : needles) {
                        if (needle.equals(s)) {
                            targetSids.put(i, s);
                            break;
                        }
                    }
                }
                if (targetSids.isEmpty()) continue;

                for (int ci = 0; ci < classDefsSize; ci++) {
                    int base = classDefsOff + ci * 32;
                    int clsIdx = buf.getInt(base);
                    int cdataOff = buf.getInt(base + 24);
                    if (cdataOff == 0) continue;
                    String clsDesc = readTypeDescriptor(
                            buf, dex, clsIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                    int[] pos = {cdataOff};
                    int sf = readUleb128(dex, pos);
                    int inf = readUleb128(dex, pos);
                    int dm = readUleb128(dex, pos);
                    readUleb128(dex, pos); // vm
                    for (int k = 0; k < sf + inf; k++) {
                        readUleb128(dex, pos);
                        readUleb128(dex, pos);
                    }
                    int mid = 0;
                    for (int k = 0; k < dm; k++) {
                        mid += readUleb128(dex, pos);
                        readUleb128(dex, pos); // access
                        int codeOff = readUleb128(dex, pos);
                        if (codeOff == 0) continue;
                        int insnsSize = buf.getInt(codeOff + 12);
                        Set<String> hits = findNeedlesInCode(buf, codeOff + 16, insnsSize, targetSids);
                        if (hits.isEmpty()) continue;
                        String[] md = readMethodNameAndDesc(
                                buf, dex, mid, methodIdsSize, methodIdsOff,
                                protoIdsSize, protoIdsOff, typeIdsSize, typeIdsOff,
                                stringIdsSize, stringIdsOff);
                        if (md == null) continue;
                        for (String str : hits) {
                            if ("<clinit>".equals(md[0])
                                    && ("free_cursor".equals(str)
                                    || "enable_grammar_checker".equals(str)
                                    || "enable_clipboard_history".equals(str))) {
                                collectInvokeReturnTypes(
                                        buf, dex, codeOff, methodIdsSize, methodIdsOff,
                                        protoIdsSize, protoIdsOff, typeIdsSize, typeIdsOff,
                                        stringIdsSize, stringIdsOff, flagIfaceCandidates);
                            } else if ("com/google/android/libraries/inputmethod/notificationcenter/ComponentsReadinessManager".equals(str)) {
                                crmDesc = clsDesc;
                                out.crmClass = descriptorToClassName(clsDesc);
                            } else if ("ComponentsReadinessManager.notifyOnComponentsReady->NotificationCenter.notify".equals(str)) {
                                crmDesc = clsDesc;
                                out.crmClass = descriptorToClassName(clsDesc);
                                out.crmNotifyMethod = md[0];
                                if (md[1].startsWith("(L") && md[1].endsWith(")Z")) {
                                    crmTagDesc = md[1].substring(1, md[1].length() - 2);
                                }
                            } else if ("HandlerEverProvisionedTag".equals(str) && "<clinit>".equals(md[0])) {
                                out.tagHolderClass = descriptorToClassName(clsDesc);
                            } else if ("INTENT_AUTO_FIX".equals(str) && "<clinit>".equals(md[0])) {
                                intentEnumDesc = clsDesc;
                                out.intentEnumClass = descriptorToClassName(clsDesc);
                            } else if ("COMMAND_AMBIGUITY_TYPE_UNAMBIGUOUS".equals(str) && "<clinit>".equals(md[0])) {
                                ambEnumDesc = clsDesc;
                                out.ambiguityEnumClass = descriptorToClassName(clsDesc);
                            }
                        }
                    }
                }
            }

            // Pass 2: resolve concrete flag impl classes (1-hop sub-interfaces), CRM register method,
            // and ambiguity gate methods.
            Set<String> allFlagIfaces = new HashSet<>(flagIfaceCandidates);
            Set<String> flagImpls = new HashSet<>();
            Set<String> gateMethodNames = new HashSet<>();

            for (String dn : dexNames) {
                ZipEntry ze = zip.getEntry(dn);
                if (ze == null) continue;
                byte[] dex = readEntry(zip, ze);
                if (dex == null || dex.length < 112) continue;
                ByteBuffer buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
                int stringIdsSize = buf.getInt(56);
                int stringIdsOff = buf.getInt(60);
                int typeIdsSize = buf.getInt(64);
                int typeIdsOff = buf.getInt(68);
                int protoIdsSize = buf.getInt(72);
                int protoIdsOff = buf.getInt(76);
                int methodIdsSize = buf.getInt(88);
                int methodIdsOff = buf.getInt(92);
                int classDefsSize = buf.getInt(96);
                int classDefsOff = buf.getInt(100);

                // Collect 1-hop sub-interfaces of flagIfaceCandidates in this dex.
                for (int ci = 0; ci < classDefsSize; ci++) {
                    int base = classDefsOff + ci * 32;
                    int access = buf.getInt(base + 4);
                    int ifacesOff = buf.getInt(base + 12);
                    if (ifacesOff == 0 || (access & 0x200) == 0) continue; // interface only
                    if (implementsAny(buf, dex, ifacesOff, flagIfaceCandidates,
                            typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff)) {
                        String clsDesc = readTypeDescriptor(
                                buf, dex, buf.getInt(base), typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                        if (clsDesc != null) allFlagIfaces.add(clsDesc);
                    }
                }

                for (int ci = 0; ci < classDefsSize; ci++) {
                    int base = classDefsOff + ci * 32;
                    int clsIdx = buf.getInt(base);
                    int access = buf.getInt(base + 4);
                    int ifacesOff = buf.getInt(base + 12);
                    int cdataOff = buf.getInt(base + 24);
                    if (cdataOff == 0) continue;
                    String clsDesc = readTypeDescriptor(
                            buf, dex, clsIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                    if (clsDesc == null) continue;

                    boolean isFlagImpl = (access & 0x600) == 0
                            && ifacesOff != 0
                            && implementsAny(buf, dex, ifacesOff, allFlagIfaces,
                                    typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                    boolean isCrm = clsDesc.equals(crmDesc);
                    if (!isFlagImpl && !isCrm && ambEnumDesc == null) continue;

                    int[] pos = {cdataOff};
                    int sf = readUleb128(dex, pos);
                    int inf = readUleb128(dex, pos);
                    int dm = readUleb128(dex, pos);
                    int vm = readUleb128(dex, pos);
                    for (int k = 0; k < sf + inf; k++) {
                        readUleb128(dex, pos);
                        readUleb128(dex, pos);
                    }
                    int mid = 0;
                    for (int k = 0; k < dm; k++) {
                        mid += readUleb128(dex, pos);
                        int mAcc = readUleb128(dex, pos);
                        readUleb128(dex, pos);
                        String[] md = readMethodNameAndDesc(
                                buf, dex, mid, methodIdsSize, methodIdsOff,
                                protoIdsSize, protoIdsOff, typeIdsSize, typeIdsOff,
                                stringIdsSize, stringIdsOff);
                        if (md == null) continue;
                        if (isCrm && crmTagDesc != null
                                && md[1].equals("(Ljava/lang/String;" + crmTagDesc + ")V")) {
                            out.crmRegisterMethod = md[0];
                        }
                        if (ambEnumDesc != null && (mAcc & 0x408) == 0
                                && md[1].endsWith(")" + ambEnumDesc)
                                && countParams(md[1]) == 1) {
                            if (out.gateClass == null || out.gateClass.equals(descriptorToClassName(clsDesc))) {
                                out.gateClass = descriptorToClassName(clsDesc);
                                gateMethodNames.add(md[0]);
                            }
                        }
                    }
                    mid = 0;
                    for (int k = 0; k < vm; k++) {
                        mid += readUleb128(dex, pos);
                        int mAcc = readUleb128(dex, pos);
                        readUleb128(dex, pos);
                        String[] md = readMethodNameAndDesc(
                                buf, dex, mid, methodIdsSize, methodIdsOff,
                                protoIdsSize, protoIdsOff, typeIdsSize, typeIdsOff,
                                stringIdsSize, stringIdsOff);
                        if (md == null) continue;
                        if (isFlagImpl && "g".equals(md[0]) && "()Ljava/lang/Object;".equals(md[1])
                                && (mAcc & 0x408) == 0) {
                            flagImpls.add(descriptorToClassName(clsDesc));
                        }
                        if (ambEnumDesc != null && (mAcc & 0x408) == 0
                                && md[1].endsWith(")" + ambEnumDesc)
                                && countParams(md[1]) == 1) {
                            if (out.gateClass == null || out.gateClass.equals(descriptorToClassName(clsDesc))) {
                                out.gateClass = descriptorToClassName(clsDesc);
                                gateMethodNames.add(md[0]);
                            }
                        }
                    }
                }
            }

            if (!flagImpls.isEmpty()) {
                List<String> sorted = new ArrayList<>(flagImpls);
                Collections.sort(sorted);
                out.flagImplClasses = String.join(",", sorted);
            }
            if (!gateMethodNames.isEmpty()) {
                List<String> sorted = new ArrayList<>(gateMethodNames);
                Collections.sort(sorted);
                out.gateMethods = String.join(",", sorted);
            }
            return out.isEmpty() ? null : out;
        } catch (Throwable t) {
            Log.w(TAG, "DexStringFinder.resolveGboardTargets failed: " + t);
            return null;
        }
    }

    private static boolean implementsAny(
            ByteBuffer buf, byte[] dex, int ifacesOff, Set<String> targets,
            int typeIdsSize, int typeIdsOff, int stringIdsSize, int stringIdsOff) {
        int cnt = buf.getInt(ifacesOff);
        for (int i = 0; i < cnt; i++) {
            int tidx = buf.getShort(ifacesOff + 4 + i * 2) & 0xFFFF;
            String desc = readTypeDescriptor(buf, dex, tidx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
            if (desc != null && targets.contains(desc)) return true;
        }
        return false;
    }

    private static void collectInvokeReturnTypes(
            ByteBuffer buf, byte[] dex, int codeOff,
            int methodIdsSize, int methodIdsOff,
            int protoIdsSize, int protoIdsOff,
            int typeIdsSize, int typeIdsOff,
            int stringIdsSize, int stringIdsOff,
            Set<String> out) {
        int insnsSize = buf.getInt(codeOff + 12);
        int insnsOff = codeOff + 16;
        int pc = 0;
        while (pc < insnsSize) {
            int off = insnsOff + pc * 2;
            int unit = buf.getShort(off) & 0xFFFF;
            int op = unit & 0xFF;
            if (op >= 0x6e && op <= 0x72 && pc + 3 <= insnsSize) {
                int mid = buf.getShort(off + 2) & 0xFFFF;
                if (mid < methodIdsSize) {
                    int mOff = methodIdsOff + mid * 8;
                    int protoIdx = buf.getShort(mOff + 2) & 0xFFFF;
                    if (protoIdx < protoIdsSize) {
                        int retIdx = buf.getInt(protoIdsOff + protoIdx * 12 + 4);
                        String retDesc = readTypeDescriptor(
                                buf, dex, retIdx, typeIdsSize, typeIdsOff, stringIdsSize, stringIdsOff);
                        if (retDesc != null && retDesc.startsWith("L") && !retDesc.startsWith("Ljava/")) {
                            out.add(retDesc);
                        }
                    }
                }
            }
            int w = dalvikInstructionWidth(buf, off, unit, op, insnsSize - pc);
            if (w <= 0) break;
            pc += w;
        }
    }

    private static int countParams(String desc) {
        int start = desc.indexOf('(');
        int end = desc.indexOf(')');
        if (start < 0 || end <= start + 1) return 0;
        int count = 0;
        for (int i = start + 1; i < end; i++) {
            char c = desc.charAt(i);
            if (c == '[') continue;
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                if (semi < 0 || semi >= end) break;
                i = semi;
            }
            count++;
        }
        return count;
    }

    private DexStringFinder() {
    }
}
