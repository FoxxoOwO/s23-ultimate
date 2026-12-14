package com.s23.enhancements;

import com.s23.enhancements.ui.MainActivity;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ModuleLogicTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void testIsNewerVersion() {
        assertTrue(AppUpdater.isNewerVersion("v2.8", "2.7"));
        assertTrue(AppUpdater.isNewerVersion("v3.0", "2.9.9"));
        assertTrue(AppUpdater.isNewerVersion("2.7.1", "2.7"));
        assertFalse(AppUpdater.isNewerVersion("v2.7", "2.7"));
        assertFalse(AppUpdater.isNewerVersion("v2.6", "2.7"));
        assertFalse(AppUpdater.isNewerVersion("v2.7-beta", "2.7"));
        assertTrue(AppUpdater.isNewerVersion("v2.8-rc1", "2.7"));
    }

    @Test
    public void testIsAllowedDownloadUrl() {
        assertTrue(AppUpdater.isAllowedDownloadUrl("https://github.com/FoxxoOwO/s23-ultimate/releases/download/v2.7/S23.apk"));
        assertTrue(AppUpdater.isAllowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/foo.apk"));
        assertTrue(AppUpdater.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/foo.apk"));
        assertTrue(AppUpdater.isAllowedDownloadUrl("https://api.github.com/repos/FoxxoOwO/s23-ultimate/releases/latest"));

        assertFalse(AppUpdater.isAllowedDownloadUrl("http://github.com/FoxxoOwO/s23-ultimate/foo.apk"));
        assertFalse(AppUpdater.isAllowedDownloadUrl("https://evil.example.com/S23.apk"));
        assertFalse(AppUpdater.isAllowedDownloadUrl("file:///data/local/tmp/foo.apk"));
        assertFalse(AppUpdater.isAllowedDownloadUrl(""));
        assertFalse(AppUpdater.isAllowedDownloadUrl(null));
    }

    @Test
    public void testUpdateIntegrityHelpers() throws Exception {
        assertTrue(AppUpdater.digestsEqual("ABC123", "abc123"));
        assertTrue(AppUpdater.digestsEqual(" abc123 ", "ABC123"));
        assertFalse(AppUpdater.digestsEqual("abc123", "abc124"));
        assertFalse(AppUpdater.digestsEqual(null, "abc123"));
        assertFalse(AppUpdater.digestsEqual("abc123", ""));
        assertFalse(AppUpdater.digestsEqual(null, null));

        File file = tmp.newFile("payload.bin");
        try (FileWriter w = new FileWriter(file)) {
            w.write("abc");
        }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                AppUpdater.sha256Hex(file));
    }

    @Test
    public void testSettingsImportValidation() throws Exception {
        Set<String> booleans = new HashSet<>(Arrays.asList("pref_camera_log_video", "pref_app_auto_update"));
        Set<String> ints = new HashSet<>(Arrays.asList("pref_sb_edge_dp"));
        Set<String> strings = new HashSet<>(Arrays.asList("pref_sb_hidden_icons"));

        Map<String, Object> input = new LinkedHashMap<>();
        input.put("pref_camera_log_video", true);
        input.put("pref_sb_edge_dp", 4);
        input.put("pref_sb_hidden_icons", "wifi,clock");
        input.put(SettingsImportValidator.KEY_LAST_UPDATE_CHECK, 12345L);
        Map<String, Object> ok = SettingsImportValidator.validate(input, booleans, ints, strings);
        assertEquals(Boolean.TRUE, ok.get("pref_camera_log_video"));
        assertEquals(4, ok.get("pref_sb_edge_dp"));
        assertEquals("wifi,clock", ok.get("pref_sb_hidden_icons"));
        assertEquals(12345L, ok.get(SettingsImportValidator.KEY_LAST_UPDATE_CHECK));

        assertThrows(IllegalArgumentException.class, () -> SettingsImportValidator.validate(
                Map.of("pref_unknown", true), booleans, ints, strings));
        assertThrows(IllegalArgumentException.class, () -> SettingsImportValidator.validate(
                Map.of("pref_sb_edge_dp", "4"), booleans, ints, strings));
        assertThrows(IllegalArgumentException.class, () -> SettingsImportValidator.validate(
                Map.of("pref_camera_log_video", "true"), booleans, ints, strings));
        assertThrows(IllegalArgumentException.class, () -> SettingsImportValidator.validate(
                Map.of("pref_sb_edge_dp", 1.5), booleans, ints, strings));
    }

    @Test
    public void testFormatSpeed() {
        assertEquals("0 B/s", SystemUiHooks.formatSpeed(0L, false));
        assertEquals("512 B/s", SystemUiHooks.formatSpeed(512L, false));
        assertEquals("512B", SystemUiHooks.formatSpeed(512L, true));
        assertEquals("2.5 KB/s", SystemUiHooks.formatSpeed(2560L, false));
        assertEquals("2.5K", SystemUiHooks.formatSpeed(2560L, true));
        assertEquals("250 KB/s", SystemUiHooks.formatSpeed(250L * 1024L, false));
        assertEquals("2.4 MB/s", SystemUiHooks.formatSpeed((long) (2.4 * 1024 * 1024), false));
        assertEquals("2.4M", SystemUiHooks.formatSpeed((long) (2.4 * 1024 * 1024), true));
    }

    @Test
    public void testIsValidPackageName() {
        assertTrue(RecentsMenuHooks.isValidPackageName("com.whatsapp"));
        assertTrue(RecentsMenuHooks.isValidPackageName("org.telegram.messenger"));

        assertFalse(RecentsMenuHooks.isValidPackageName(null));
        assertFalse(RecentsMenuHooks.isValidPackageName(""));
        assertFalse(RecentsMenuHooks.isValidPackageName("com.foo..bar"));
        assertFalse(RecentsMenuHooks.isValidPackageName("com.foo'; rm -rf /"));
        assertFalse(RecentsMenuHooks.isValidPackageName("android"));
        assertFalse(RecentsMenuHooks.isValidPackageName("com.android.systemui"));
        assertFalse(RecentsMenuHooks.isValidPackageName("com.sec.android.app.launcher"));
        assertFalse(RecentsMenuHooks.isValidPackageName("com.s23.enhancements"));
    }

    @Test
    public void testSummaryBackendValues() {
        assertEquals(4, SummaryBackend.VALUES.length);
        assertTrue(Arrays.asList(SummaryBackend.VALUES).contains(SummaryBackend.SAMSUNG));
        assertTrue(Arrays.asList(SummaryBackend.VALUES).contains(SummaryBackend.BIXBY));
        assertTrue(Arrays.asList(SummaryBackend.VALUES).contains(SummaryBackend.LOCAL));
        assertTrue(Arrays.asList(SummaryBackend.VALUES).contains(SummaryBackend.AI_API));
    }

    @Test
    public void testAiApiKeysSurviveImportValidation() {
        Set<String> strings = new HashSet<>(Arrays.asList(
                AiApiClient.KEY_DIALECT, AiApiClient.KEY_URL, AiApiClient.KEY_MODEL,
                AiApiClient.KEY_API_KEY, AiApiClient.KEY_PROMPT));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(AiApiClient.KEY_DIALECT, "gemini");
        raw.put(AiApiClient.KEY_URL, "https://example.invalid/v1");
        raw.put(AiApiClient.KEY_MODEL, "gemini-3-flash");
        raw.put(AiApiClient.KEY_API_KEY, "secret-value");
        raw.put(AiApiClient.KEY_PROMPT, "Summarize");

        Map<String, Object> result = SettingsImportValidator.validate(
                raw, new HashSet<String>(), new HashSet<String>(), strings);
        assertEquals(5, result.size());
        assertEquals("secret-value", result.get(AiApiClient.KEY_API_KEY));

        raw.put("pref_not_a_real_key", "x");
        assertThrows(IllegalArgumentException.class,
                () -> SettingsImportValidator.validate(
                        raw, new HashSet<String>(), new HashSet<String>(), strings));
    }

    @Test
    public void testMalformedJsonIsReportedAsInvalidSettingsFile() {
        // JVM tests stub org.json, so test the translation itself rather than a real parse.
        IllegalArgumentException e = SettingsImportValidator.invalidJson(
                new org.json.JSONException("bad json"));
        assertTrue(e.getMessage().contains("Invalid settings file"));
    }

    @Test
    public void testDiagnosticsAggregatePerProcess() {
        assertTrue(HookDiagnostics.matches(
                HookDiagnostics.PREFIX + "camera_1234", HookDiagnostics.PREFIX + "camera"));
        assertTrue(HookDiagnostics.matches(
                HookDiagnostics.PREFIX + "camera", HookDiagnostics.PREFIX + "camera"));
        assertFalse(HookDiagnostics.matches(
                HookDiagnostics.PREFIX + "camera_abc", HookDiagnostics.PREFIX + "camera"));

        Map<String, String> all = new LinkedHashMap<>();
        all.put(HookDiagnostics.PREFIX + "aod_101", "1");
        all.put(HookDiagnostics.PREFIX + "aod_202", "2"); // failure must not be masked
        assertEquals(2, HookDiagnostics.status(all, "aod"));
        all.put(HookDiagnostics.PREFIX + "errors_101", "2");
        all.put(HookDiagnostics.PREFIX + "errors_202", "3");
        assertEquals(5, HookDiagnostics.errors(all));
        all.put(HookDiagnostics.PREFIX + "last_error_101", "aod: boom");
        assertTrue(HookDiagnostics.lastErrors(all).contains("aod: boom"));
    }

    @Test
    public void testDiagnosticsPidParsing() {
        assertEquals(1234, HookDiagnostics.pidFrom(HookDiagnostics.PREFIX + "camera_1234"));
        assertEquals(-1, HookDiagnostics.pidFrom(HookDiagnostics.PREFIX + "camera"));
        assertEquals(-1, HookDiagnostics.pidFrom(HookDiagnostics.PREFIX + "camera_abc"));
        assertEquals(-1, HookDiagnostics.pidFrom(HookDiagnostics.PREFIX + "camera_"));
    }

    @Test
    public void testShareApkPrefValidationAndHelpers() {
        Set<String> booleans = new HashSet<>(Arrays.asList(AppInfoShareHook.PREF));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(AppInfoShareHook.PREF, false);
        Map<String, Object> ok = SettingsImportValidator.validate(
                raw, booleans, new HashSet<String>(), new HashSet<String>());
        assertEquals(Boolean.FALSE, ok.get(AppInfoShareHook.PREF));

        assertEquals(0, AppInfoShareHook.clampNavInsertIndex(0));
        assertEquals(1, AppInfoShareHook.clampNavInsertIndex(1));
        assertEquals(1, AppInfoShareHook.clampNavInsertIndex(3));

        assertFalse(LocalSummaryProvider.uidMatchesPackage(null, "com.android.settings", 1000));
        assertFalse(LocalSummaryProvider.uidMatchesPackage(null, null, 1000));
    }

    @Test
    public void testPrepareShareFileSingleAndApks() throws Exception {
        File srcDir = tmp.newFolder("src");
        File outDir = tmp.newFolder("out");
        File base = new File(srcDir, "base.apk");
        File split1 = new File(srcDir, "split_config.arm64_v8a.apk");
        File split2 = new File(srcDir, "split_config.xxhdpi.apk");
        byte[] baseBytes = "BASE_APK_BYTES".getBytes(StandardCharsets.UTF_8);
        byte[] split1Bytes = "SPLIT_ARM64".getBytes(StandardCharsets.UTF_8);
        byte[] split2Bytes = "SPLIT_XXHDPI".getBytes(StandardCharsets.UTF_8);
        Files.write(base.toPath(), baseBytes);
        Files.write(split1.toPath(), split1Bytes);
        Files.write(split2.toPath(), split2Bytes);

        File single = LocalSummaryProvider.prepareShareFile(
                outDir, "com.example.single", base, null);
        assertEquals("com.example.single.apk", single.getName());
        assertTrue(Arrays.equals(baseBytes, Files.readAllBytes(single.toPath())));

        File bundle = LocalSummaryProvider.prepareShareFile(
                outDir, "com.example.split", base, new File[]{split1, split2});
        assertEquals("com.example.split.apks", bundle.getName());
        try (ZipFile zip = new ZipFile(bundle)) {
            assertEntryEquals(zip, "base.apk", baseBytes);
            assertEntryEquals(zip, "split_config.arm64_v8a.apk", split1Bytes);
            assertEntryEquals(zip, "split_config.xxhdpi.apk", split2Bytes);
        }
    }

    private static void assertEntryEquals(ZipFile zip, String name, byte[] expected)
            throws Exception {
        ZipEntry entry = zip.getEntry(name);
        assertTrue("Missing zip entry " + name, entry != null);
        assertEquals(ZipEntry.STORED, entry.getMethod());
        try (InputStream in = zip.getInputStream(entry)) {
            assertTrue(Arrays.equals(expected, in.readAllBytes()));
        }
    }

    @Test
    public void testSamsungWalletCscHookLogic() {
        assertTrue(SamsungWalletCscHook.isTargetPackage("com.samsung.android.spay"));
        assertTrue(SamsungWalletCscHook.isTargetPackage("com.samsung.android.spayfw"));
        assertTrue(SamsungWalletCscHook.isTargetPackage("com.samsung.android.spaymini"));
        assertTrue(SamsungWalletCscHook.isTargetPackage("com.samsung.android.samsungpass"));
        assertFalse(SamsungWalletCscHook.isTargetPackage("com.android.settings"));
        assertFalse(SamsungWalletCscHook.isTargetPackage(null));

        SamsungWalletCscHook.RegionProfile cz = SamsungWalletCscHook.resolveRegion("EUX/CZ");
        assertEquals("EUX", cz.salesCode);
        assertEquals("CZ", cz.countryIso);
        assertEquals("CZECHIA", cz.countryName);

        SamsungWalletCscHook.RegionProfile us = SamsungWalletCscHook.resolveRegion("XAA/US");
        assertEquals("XAA", us.salesCode);
        assertEquals("US", us.countryIso);
        assertEquals("USA", us.countryName);

        SamsungWalletCscHook.RegionProfile fallback = SamsungWalletCscHook.resolveRegion("UNKNOWN");
        assertEquals("EUX", fallback.salesCode);
        assertEquals("CZ", fallback.countryIso);

        SamsungWalletCscHook.RegionProfile nullFallback = SamsungWalletCscHook.resolveRegion(null);
        assertEquals("EUX", nullFallback.salesCode);
        assertEquals("CZ", nullFallback.countryIso);

        assertEquals("EUX", SamsungWalletCscHook.spoofedProperty("ro.csc.sales_code", cz));
        assertEquals("EUX", SamsungWalletCscHook.spoofedProperty("ro.boot.sales_code", cz));
        assertEquals("CZ", SamsungWalletCscHook.spoofedProperty("ro.csc.countryiso_code", cz));
        assertEquals("CZECHIA", SamsungWalletCscHook.spoofedProperty("ro.csc.country_code", cz));
        assertEquals(null, SamsungWalletCscHook.spoofedProperty("ro.product.model", cz));

        Set<String> booleans = new HashSet<>(Arrays.asList(SamsungWalletCscHook.PREF_ENABLED));
        Set<String> strings = new HashSet<>(Arrays.asList(SamsungWalletCscHook.PREF_REGION));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(SamsungWalletCscHook.PREF_ENABLED, true);
        raw.put(SamsungWalletCscHook.PREF_REGION, "EUX/DE");
        Map<String, Object> validated = SettingsImportValidator.validate(
                raw, booleans, new HashSet<String>(), strings);
        assertEquals(Boolean.TRUE, validated.get(SamsungWalletCscHook.PREF_ENABLED));
        assertEquals("EUX/DE", validated.get(SamsungWalletCscHook.PREF_REGION));
    }

    @Test
    public void testAuditFixesLogic() {
        // AiApiClient endpoint URL policy: HTTPS anywhere, HTTP only for loopback.
        assertTrue(AiApiClient.isAllowedEndpointUrl("https://generativelanguage.googleapis.com/v1beta"));
        assertTrue(AiApiClient.isAllowedEndpointUrl("http://localhost:11434/v1/chat/completions"));
        assertTrue(AiApiClient.isAllowedEndpointUrl("http://127.0.0.1:1234/v1/chat/completions"));
        assertFalse(AiApiClient.isAllowedEndpointUrl("http://api.openai.com/v1/chat/completions"));
        assertFalse(AiApiClient.isAllowedEndpointUrl("ftp://example.com"));
        assertFalse(AiApiClient.isAllowedEndpointUrl(""));
        assertFalse(AiApiClient.isAllowedEndpointUrl(null));

        // AiApiClient error classification must catch every non-summary message.
        assertTrue(AiApiClient.isErrorOutput(null));
        assertTrue(AiApiClient.isErrorOutput(""));
        assertTrue(AiApiClient.isErrorOutput("AI API key not configured"));
        assertTrue(AiApiClient.isErrorOutput("AI API URL not configured"));
        assertTrue(AiApiClient.isErrorOutput("AI API error: HTTP 503"));
        assertFalse(AiApiClient.isErrorOutput("Normal summary sentence."));

        // KEY_ADB_VPN must default to false to match the UI switch.
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_ADB_VPN));
    }

    @Test
    public void testAppLockPolicy() {
        // Empty / invalid CSV inputs and self-exclusion.
        assertTrue(AppLockPolicy.parsePackages(null).isEmpty());
        assertTrue(AppLockPolicy.parsePackages(" , ").isEmpty());
        Set<String> parsed = AppLockPolicy.parsePackages(
                "com.example.bank, com.s23.enhancements , com.example.mail ");
        assertEquals(new HashSet<>(Arrays.asList("com.example.bank", "com.example.mail")), parsed);

        AppLockPolicy policy = new AppLockPolicy();
        policy.updateConfig(false, AppLockPolicy.MODE_UNTIL_SCREEN_OFF, parsed);
        assertEquals(null, policy.onForegroundPackage("com.example.bank", 1000L));

        // MODE_UNTIL_SCREEN_OFF: prompt -> debounce -> unlock -> switch away -> return without re-prompt -> screen off resets.
        policy.updateConfig(true, AppLockPolicy.MODE_UNTIL_SCREEN_OFF, parsed);
        String nonce1 = policy.onForegroundPackage("com.example.bank", 2000L);
        assertTrue(nonce1 != null && !nonce1.isEmpty());
        assertEquals(null, policy.onForegroundPackage("com.example.bank", 2500L)); // 1500 ms debounce
        String nonce1Retry = policy.onForegroundPackage("com.example.bank", 4000L);
        assertTrue(nonce1Retry != null && !nonce1Retry.equals(nonce1));

        // Invalid & stale nonces rejected; valid nonce accepted once (no replay).
        assertFalse(policy.onUnlocked("com.example.bank", nonce1));
        assertFalse(policy.onUnlocked("com.example.mail", nonce1Retry));
        assertTrue(policy.onUnlocked("com.example.bank", nonce1Retry));
        assertFalse(policy.onUnlocked("com.example.bank", nonce1Retry));

        // Transient packages (e.g. own lock prompt, SystemUI, biometric dialog) must not lock or disrupt state.
        assertEquals(null, policy.onForegroundPackage("com.s23.enhancements", 4100L));
        assertEquals(null, policy.onForegroundPackage("com.android.systemui", 4200L));
        assertEquals(null, policy.onForegroundPackage("com.other.launcher", 5000L));
        assertEquals(null, policy.onForegroundPackage("com.example.bank", 6000L));

        // Screen off clears all unlocked sessions.
        policy.onScreenOff();
        String nonce2 = policy.onForegroundPackage("com.example.bank", 7000L);
        assertTrue(nonce2 != null && policy.onUnlocked("com.example.bank", nonce2));

        // MODE_ON_LEAVE: transient packages preserve session, real switch re-locks previous app.
        policy.updateConfig(true, AppLockPolicy.MODE_ON_LEAVE, parsed);
        assertEquals(null, policy.onForegroundPackage("com.samsung.android.biometrics.app.setting", 7500L));
        assertEquals(null, policy.onForegroundPackage("com.example.bank", 8000L));
        assertEquals(null, policy.onForegroundPackage("com.other.launcher", 9000L));
        String nonce3 = policy.onForegroundPackage("com.example.bank", 10000L);
        assertTrue(nonce3 != null);

        // UI defaults and import validator accept all App Lock keys.
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_APPLOCK_ENABLED));
        assertFalse(AppLockHook.isUsableAppContext(null));
        Set<String> booleans = new HashSet<>(Arrays.asList(AppLockPolicy.PREF_ENABLED));
        Set<String> ints = new HashSet<>(Arrays.asList(AppLockPolicy.PREF_MODE));
        Set<String> strings = new HashSet<>(Arrays.asList(AppLockPolicy.PREF_PACKAGES));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(AppLockPolicy.PREF_ENABLED, true);
        raw.put(AppLockPolicy.PREF_MODE, AppLockPolicy.MODE_ON_LEAVE);
        raw.put(AppLockPolicy.PREF_PACKAGES, "com.example.bank,com.example.mail");
        Map<String, Object> validated = SettingsImportValidator.validate(raw, booleans, ints, strings);
        assertEquals(Boolean.TRUE, validated.get(AppLockPolicy.PREF_ENABLED));
        assertEquals(AppLockPolicy.MODE_ON_LEAVE, validated.get(AppLockPolicy.PREF_MODE));
        assertEquals("com.example.bank,com.example.mail", validated.get(AppLockPolicy.PREF_PACKAGES));
    }

    @Test
    public void testOneHandedModeHook() {
        assertTrue(OneHandedModeHook.isTargetPackage("com.sec.android.easyonehand"));
        assertFalse(OneHandedModeHook.isTargetPackage("com.android.systemui"));
        assertFalse(OneHandedModeHook.isTargetPackage(null));

        assertTrue(OneHandedModeHook.shouldReplaceBackground(
                "com.sec.android.easyonehand.EOHBackgroundView", true));
        assertFalse(OneHandedModeHook.shouldReplaceBackground(
                "com.sec.android.easyonehand.EOHBackgroundView", false));
        assertFalse(OneHandedModeHook.shouldReplaceBackground(
                "android.widget.FrameLayout", true));
        assertFalse(OneHandedModeHook.shouldReplaceBackground(null, true));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_DISPLAY_ONEHAND_BLACK_BG));
        Set<String> booleans = new HashSet<>(Arrays.asList(OneHandedModeHook.PREF_BLACK_BG));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(OneHandedModeHook.PREF_BLACK_BG, true);
        Map<String, Object> validated = SettingsImportValidator.validate(
                raw, booleans, new HashSet<String>(), new HashSet<String>());
        assertEquals(Boolean.TRUE, validated.get(OneHandedModeHook.PREF_BLACK_BG));
    }

    @Test
    public void testPatchedAppRestarter() {
        assertTrue(PatchedAppRestarter.isValidPackageName("com.sec.android.app.camera"));
        assertTrue(PatchedAppRestarter.isValidPackageName("com.example.app_1"));
        assertFalse(PatchedAppRestarter.isValidPackageName(null));
        assertFalse(PatchedAppRestarter.isValidPackageName(""));
        assertFalse(PatchedAppRestarter.isValidPackageName("system"));
        assertFalse(PatchedAppRestarter.isValidPackageName("com.a;rm -rf /"));
        assertFalse(PatchedAppRestarter.isValidPackageName("com..foo"));
        assertFalse(PatchedAppRestarter.isValidPackageName(".com.foo"));
        assertFalse(PatchedAppRestarter.isValidPackageName("com.foo."));

        PatchedAppRestarter.Plan plan = PatchedAppRestarter.buildPlan(new String[]{
                "system",
                "android",
                "com.android.phone",
                "com.s23.enhancements",
                "bad;pkg",
                null,
                "com.sec.android.app.camera",
                "com.android.settings",
                "com.sec.android.app.camera",
                "com.sec.android.easyonehand",
                "com.samsung.android.app.aodservice",
                "com.android.systemui"
        });
        assertTrue(plan.restartSystemUi);
        assertEquals(Arrays.asList("com.sec.android.app.camera", "com.android.settings"),
                plan.forceStopPackages);
        assertEquals(Arrays.asList("com.sec.android.easyonehand", "com.samsung.android.app.aodservice"),
                plan.serviceKillPackages);
        assertEquals(5, plan.totalCount());

        String script = PatchedAppRestarter.buildRootShellScript(plan);
        assertTrue(script.contains("am force-stop com.sec.android.app.camera"));
        assertTrue(script.contains("am force-stop com.android.settings"));
        assertTrue(script.contains("killall com.sec.android.easyonehand"));
        assertTrue(script.contains("killall com.samsung.android.app.aodservice"));
        assertFalse(script.contains("system\n"));
        assertFalse(script.contains("android\n"));
        assertFalse(script.contains("com.android.phone"));
        assertFalse(script.contains("com.android.systemui"));
        assertFalse(script.contains("bad;pkg"));
    }

    @Test
    public void testPdBypassPolicy() {
        assertFalse(PdBypassPolicy.isDirectPowerActive(0, 0));
        assertFalse(PdBypassPolicy.isDirectPowerActive(
                PdBypassPolicy.BATTERY_MISC_EVENT_DIRECT_POWER_MODE, 0));
        assertFalse(PdBypassPolicy.isDirectPowerActive(0x10000, 1));
        assertTrue(PdBypassPolicy.isDirectPowerActive(
                PdBypassPolicy.BATTERY_MISC_EVENT_DIRECT_POWER_MODE, 1));
        assertTrue(PdBypassPolicy.isDirectPowerActive(
                0x10000 | PdBypassPolicy.BATTERY_MISC_EVENT_DIRECT_POWER_MODE, 2));

        assertFalse(PdBypassPolicy.shouldShowNotification(false, true));
        assertFalse(PdBypassPolicy.shouldShowNotification(true, false));
        assertTrue(PdBypassPolicy.shouldShowNotification(true, true));

        assertFalse(PdBypassPolicy.shouldReassertPassThrough(false, 0));
        assertFalse(PdBypassPolicy.shouldReassertPassThrough(true, 1));
        assertTrue(PdBypassPolicy.shouldReassertPassThrough(true, 0));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_BATTERY_PD_BYPASS));
        Set<String> booleans = new HashSet<>(Arrays.asList(PdBypassPolicy.PREF_ENABLED));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(PdBypassPolicy.PREF_ENABLED, true);
        Map<String, Object> validated = SettingsImportValidator.validate(
                raw, booleans, new HashSet<String>(), new HashSet<String>());
        assertEquals(Boolean.TRUE, validated.get(PdBypassPolicy.PREF_ENABLED));
    }

    @Test
    public void testAptxHdCapabilityToken() {
        assertEquals("aptx_hd", AptxHdUnlock.capWithAptxHd(""));
        assertEquals("aptx_hd", AptxHdUnlock.capWithAptxHd(null));
        assertEquals("sbc-aptx-aptx_hd", AptxHdUnlock.capWithAptxHd("sbc-aptx"));
        assertEquals("sbc-aptx-aptx_hd", AptxHdUnlock.capWithAptxHd("sbc-aptx-aptx_hd"));
        assertEquals("sbc-aptx", AptxHdUnlock.capWithoutAptxHd("sbc-aptx-aptx_hd"));
        assertEquals("sbc-aptx", AptxHdUnlock.capWithoutAptxHd("aptx_hd-sbc-aptx"));
        assertEquals("", AptxHdUnlock.capWithoutAptxHd("aptx_hd"));
        assertEquals("", AptxHdUnlock.capWithoutAptxHd(null));
    }

    @Test
    public void testCallerAllowed() {
        LocalSummaryProvider.CallerLookup none = pkg -> false;
        assertTrue(LocalSummaryProvider.callerAllowed("anything", 10101, 10101, none));
        assertTrue(LocalSummaryProvider.callerAllowed("anything", 1000, 10101, none));
        assertFalse(LocalSummaryProvider.callerAllowed("anything", 10103, 10101, none));

        LocalSummaryProvider.CallerLookup myFiles =
                pkg -> "com.sec.android.app.myfiles".equals(pkg);
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_GET_SCS, 10103, 10101, myFiles));
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_SUMMARIZE_AI, 10103, 10101, myFiles));
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_AI_COMPLETE, 10103, 10101, myFiles));
        assertTrue(LocalSummaryProvider.callerAllowed("summarize", 10103, 10101, myFiles));
        assertTrue(LocalSummaryProvider.callerAllowed("status", 10103, 10101, myFiles));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_PUT_SCS, 10103, 10101, myFiles));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_ADD_APPLOCK, 10103, 10101, myFiles));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_SHARE_APK, 10103, 10101, myFiles));

        LocalSummaryProvider.CallerLookup notes =
                pkg -> "com.samsung.android.app.notes".equals(pkg);
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_PUT_SCS, 10105, 10101, notes));
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_GET_SCS, 10105, 10101, notes));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_SUMMARIZE_AI, 10105, 10101, notes));

        LocalSummaryProvider.CallerLookup launcher =
                pkg -> "com.sec.android.app.launcher".equals(pkg);
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_SHARE_APK, 10104, 10101, launcher));
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_ADD_APPLOCK, 10104, 10101, launcher));
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_REMOVE_APPLOCK_NONCE, 10104, 10101, launcher));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_GET_SCS, 10104, 10101, launcher));
        assertFalse(LocalSummaryProvider.callerAllowed(
                "other_method", 10104, 10101, launcher));
        assertFalse(LocalSummaryProvider.callerAllowed(null, 10104, 10101, launcher));

        LocalSummaryProvider.CallerLookup intelligence =
                pkg -> "com.android.settings.intelligence".equals(pkg);
        assertTrue(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_AI_COMPLETE, 10144, 10101, intelligence));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_SUMMARIZE_AI, 10144, 10101, intelligence));
        assertFalse(LocalSummaryProvider.callerAllowed(
                LocalSummaryProvider.METHOD_GET_SCS, 10144, 10101, intelligence));
    }

    @Test
    public void testIdentityStale() {
        long now = 10_000_000L;
        assertTrue(NotesMyFilesBridge.identityStale(false, now, now));
        assertTrue(NotesMyFilesBridge.identityStale(true, 0, now));
        assertFalse(NotesMyFilesBridge.identityStale(true, now - 29 * 60_000L, now));
        assertFalse(NotesMyFilesBridge.identityStale(true, now - 30 * 60_000L, now));
        assertTrue(NotesMyFilesBridge.identityStale(true, now - 30 * 60_000L - 1, now));
    }

    @Test
    public void testPsmRefreshRateMapping() {
        assertEquals(0, PsmRefreshRate.effectiveRate(0));
        assertEquals(0, PsmRefreshRate.effectiveRate(-1));
        assertEquals(0, PsmRefreshRate.effectiveRate(60));
        assertEquals(96, PsmRefreshRate.effectiveRate(90));
        assertEquals(96, PsmRefreshRate.effectiveRate(96));
        assertEquals(120, PsmRefreshRate.effectiveRate(120));
        assertEquals(0, PsmRefreshRate.effectiveRate(144));
    }

    @Test
    public void testPrefKeysAreUniqueAndPrefixed() throws Exception {
        Set<String> values = new HashSet<>();
        for (Field f : PrefKeys.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            String v = (String) f.get(null);
            assertTrue(f.getName(), v.startsWith("pref_"));
            assertTrue("duplicate " + v, values.add(v));
        }
        assertEquals(123, values.size());
        assertTrue(values.contains(PrefKeys.SB_LONG_PREFIX));
        assertTrue(values.contains(PrefKeys.SB_TAP_PREFIX));
    }

    @Test
    public void testNoRawPrefLiteralsOutsidePrefKeys() throws Exception {
        File root = locateSourceRoot();
        Assume.assumeTrue("source tree not reachable from " + System.getProperty("user.dir"),
                root != null);
        Pattern literal = Pattern.compile("\"(pref_[a-z0-9_]*)\"");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root.toPath())) {
            for (Path path : (Iterable<Path>) paths.filter(p ->
                    p.toString().endsWith(".java")
                            && !p.getFileName().toString().equals("PrefKeys.java"))::iterator) {
                List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher m = literal.matcher(lines.get(i));
                    while (m.find()) {
                        offenders.add(root.toPath().relativize(path) + ":" + (i + 1)
                                + " " + m.group(1));
                    }
                }
            }
        }
        assertTrue("raw pref literals: " + offenders, offenders.isEmpty());
    }

    @Test
    public void testEveryPreferenceHasRestartRequirement() throws Exception {
        Set<String> declared = new HashSet<>();
        for (Field f : PrefKeys.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            declared.add((String) f.get(null));
        }
        List<String> missing = new ArrayList<>();
        for (String key : declared) {
            if (!RestartRequirements.allKeys().contains(key)) missing.add(key);
        }
        assertTrue("missing restart requirements: " + missing, missing.isEmpty());
        assertEquals(RestartRequirements.Kind.ZYGOTE,
                RestartRequirements.forKey(PrefKeys.AOD_CLOCK_WALLPAPER).kind);
        assertEquals(RestartRequirements.Kind.ZYGOTE,
                RestartRequirements.forKey(PrefKeys.SYSTEM_VULKAN_RENDERER).kind);
        assertEquals(RestartRequirements.Kind.PACKAGES,
                RestartRequirements.forKey(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE).kind);
        assertTrue(RestartRequirements.forKey(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE).packages
                .contains("com.android.settings"));
        assertEquals(RestartRequirements.Kind.PACKAGES,
                RestartRequirements.forKey(PrefKeys.SYSTEM_BATTERY_INFO).kind);
        assertEquals(RestartRequirements.Kind.PACKAGES,
                RestartRequirements.forKey(PrefKeys.CAMERA_MOTION_PHOTO_EXTRAS).kind);
        assertEquals(RestartRequirements.Kind.ZYGOTE,
                RestartRequirements.forKey(PrefKeys.APTX_HD).kind);
        assertEquals(RestartRequirements.Kind.LIVE,
                RestartRequirements.forKey(PrefKeys.ADB_VPN).kind);
        assertEquals(RestartRequirements.Kind.PACKAGES,
                RestartRequirements.forKey(PrefKeys.CAMERA_LOG_VIDEO).kind);
        assertTrue(RestartRequirements.forKey(PrefKeys.CAMERA_LOG_VIDEO).packages
                .contains("com.sec.android.app.camera"));
        assertEquals(RestartRequirements.Kind.LIVE,
                RestartRequirements.forKey(PrefKeys.SB_HEIGHT_DP).kind);
    }

    @Test
    public void ccFeatureUnlockRoundTripsTheOmcEncoding() throws Exception {
        String json = "{\"customer\":[{\"feature\":{\"CarrierFeature_RIL_SupportVolte\":\"TRUE\"}}]}";
        byte[] enc = CcFeatureUnlock.encode(json.getBytes("UTF-8"));
        assertEquals('\u002f', (char) (enc[0] & 0xff));
        assertEquals(json, new String(CcFeatureUnlock.decode(enc), "UTF-8"));
        RestartRequirements.Target netMode =
                RestartRequirements.forKey(PrefKeys.NETWORK_MODE_UNLOCK);
        assertEquals(RestartRequirements.Kind.PACKAGES, netMode.kind);
        assertTrue(netMode.packages.contains("com.android.settings"));
    }

    @Test
    public void testShadeLagFixPolicy() {
        assertEquals(2, ShadeLagFixPolicy.effectiveStepX(2, ShadeLagFixPolicy.LEGACY_STEP_X, false));
        assertEquals(10, ShadeLagFixPolicy.effectiveStepX(2, ShadeLagFixPolicy.LEGACY_STEP_X, true));
        assertEquals(14, ShadeLagFixPolicy.effectiveStepX(14, ShadeLagFixPolicy.LEGACY_STEP_X, true));

        assertEquals(30, ShadeLagFixPolicy.WAVE_FPS_CAP);
        assertTrue(ShadeLagFixPolicy.shouldRedrawWave(1_000_000L, 0L, ShadeLagFixPolicy.WAVE_FPS_CAP));
        assertTrue(ShadeLagFixPolicy.shouldRedrawWave(1_000_000L, 2_000_000L, ShadeLagFixPolicy.WAVE_FPS_CAP));
        assertFalse(ShadeLagFixPolicy.shouldRedrawWave(10_000_000L, 2_000_000L, ShadeLagFixPolicy.WAVE_FPS_CAP));
        assertFalse(ShadeLagFixPolicy.shouldRedrawWave(18_000_000L, 2_000_000L, ShadeLagFixPolicy.WAVE_FPS_CAP));
        assertTrue(ShadeLagFixPolicy.shouldRedrawWave(40_000_000L, 2_000_000L, ShadeLagFixPolicy.WAVE_FPS_CAP));
        assertEquals(240L, ShadeLagFixPolicy.scaledDuration(400L, ShadeLagFixPolicy.QS_ANIM_DURATION_SCALE));
        assertEquals(1L, ShadeLagFixPolicy.scaledDuration(1L, ShadeLagFixPolicy.QS_ANIM_DURATION_SCALE));
        assertEquals(0L, ShadeLagFixPolicy.scaledDuration(0L, ShadeLagFixPolicy.QS_ANIM_DURATION_SCALE));

        assertTrue(ShadeLagFixPolicy.isCacheableTileUri("content", null));
        assertFalse(ShadeLagFixPolicy.isCacheableTileUri("content", "10@"));
        assertFalse(ShadeLagFixPolicy.isCacheableTileUri("file", null));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_SHADE_LAG_FIX));
        Set<String> booleans = new HashSet<>(Arrays.asList(ShadeLagFixPolicy.PREF_ENABLED));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(ShadeLagFixPolicy.PREF_ENABLED, true);
        Map<String, Object> validated = SettingsImportValidator.validate(
                raw, booleans, new HashSet<String>(), new HashSet<String>());
        assertEquals(Boolean.TRUE, validated.get(ShadeLagFixPolicy.PREF_ENABLED));
    }

    @Test
    public void testAutoUpdateBlockPolicy() {
        String csv = " com.whatsapp , com.spotify.music , , ";
        // Disabled -> never blocks.
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(false, csv, "com.android.vending", "com.whatsapp", false));
        // Foreground store -> allows manual user-initiated updates.
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.android.vending", "com.whatsapp", true));
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.sec.android.app.samsungapps", "com.spotify.music", true));
        // Background Play Store / Galaxy Store -> blocks selected targets.
        assertTrue(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.android.vending", "com.whatsapp", false));
        assertTrue(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.sec.android.app.samsungapps", "com.spotify.music", false));
        // Background store -> allows unselected targets.
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.android.vending", "org.mozilla.firefox", false));
        // Non-store installers -> never blocked.
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.android.packageinstaller", "com.whatsapp", false));
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "shell", "com.whatsapp", false));
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, null, "com.whatsapp", false));
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, csv, "com.android.vending", null, false));
        // Empty CSV -> never blocks.
        assertEquals(0, AutoUpdateBlockPolicy.parsePackages("  , , ").size());
        assertFalse(AutoUpdateBlockPolicy.shouldBlock(true, "", "com.android.vending", "com.whatsapp", false));
    }

    @Test
    public void testDualMessengerPolicy() {
        assertFalse(DualMessengerHook.isCandidatePackage(null, 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("", 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.spotify.music", 10234, false));
        assertFalse(DualMessengerHook.isCandidatePackage("com.spotify.music", 1000, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.samsung.android.da.daagent", 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.android.chrome", 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.android.settings", 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.sec.android.app.launcher", 10234, true));
        assertFalse(DualMessengerHook.isCandidatePackage("com.s23.enhancements", 10234, true));
        assertTrue(DualMessengerHook.isCandidatePackage("com.spotify.music", 10234, true));

        String[] merged = DualMessengerHook.mergeWhitelists(
                new String[]{"com.whatsapp", "org.telegram.messenger"},
                Arrays.asList("com.spotify.music", "com.whatsapp"),
                Arrays.asList("com.zed", "com.alpha", "com.whatsapp"));
        assertEquals(Arrays.asList(
                "com.whatsapp",
                "org.telegram.messenger",
                "com.spotify.music",
                "com.alpha",
                "com.zed"),
                Arrays.asList(merged));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_SYSTEM_DUAL_MESSENGER_ALL_APPS));
    }

    @Test
    public void testZygoteRestartHelpers() {
        assertFalse(PatchedAppRestarter.isZygotePendingActive(0L, 1000L));
        assertTrue(PatchedAppRestarter.isZygotePendingActive(1L, 0L));
        assertFalse(PatchedAppRestarter.isZygotePendingActive(1L, 5000L));
        assertTrue(PatchedAppRestarter.isZygotePendingActive(2000L, 1000L));
        assertFalse(PatchedAppRestarter.isZygotePendingActive(2000L, 2500L));
        assertFalse(PatchedAppRestarter.isZygotePendingActive(2000L, 2000L));

        String script = PatchedAppRestarter.buildZygoteRestartScript("k1", "k2", "k3", 12345L);
        assertTrue(script.contains("settings put global k1 0"));
        assertTrue(script.contains("settings put global k2 ''"));
        assertTrue(script.contains("settings put global k3 12345"));
        assertTrue(script.indexOf("sleep 1") < script.indexOf("setprop ctl.restart zygote"));
        assertTrue(script.indexOf("settings put global k1 0") < script.indexOf("sleep 1"));
        assertTrue(script.indexOf("settings put global k2 ''") < script.indexOf("sleep 1"));
        assertTrue(script.indexOf("settings put global k3 12345") < script.indexOf("sleep 1"));
        assertTrue(script.contains("vendor.samsung.hardware.hyper-default"));
        assertTrue(script.contains("perfsdkserver"));
        assertTrue(script.contains("perf-hal-2-3"));
        assertTrue(script.contains("surfaceflinger"));
        assertTrue(script.contains("/dev/freezer/frozen/freezer.state"));

        assertFalse(PatchedAppRestarter.isSystemServerOutdated(0L, 2000L, 0L));
        assertFalse(PatchedAppRestarter.isSystemServerOutdated(1000L, 0L, 0L));
        assertFalse(PatchedAppRestarter.isSystemServerOutdated(1000L, 2000L, 2000L));
        assertTrue(PatchedAppRestarter.isSystemServerOutdated(1000L, 2000L, 500L));
        assertFalse(PatchedAppRestarter.isSystemServerOutdated(2500L, 2000L, 500L));
    }

    @Test
    public void testRemoveNonces() {
        long now = 1_700_000_000_000L;
        String nonce = AppLockPolicy.mintRemoveNonce("com.example.mail", now);
        assertNotNull(nonce);
        assertFalse(AppLockPolicy.consumeRemoveNonce("com.example.bank", nonce, now));
        assertFalse(AppLockPolicy.consumeRemoveNonce("com.example.mail", nonce, now)); // single-use
        String fresh = AppLockPolicy.mintRemoveNonce("com.example.mail", now);
        assertNotNull(fresh);
        assertFalse(AppLockPolicy.consumeRemoveNonce("com.example.mail", null, now));
        assertFalse(AppLockPolicy.consumeRemoveNonce(null, fresh, now));
        assertTrue(AppLockPolicy.consumeRemoveNonce("com.example.mail", fresh, now));
        String stale = AppLockPolicy.mintRemoveNonce("com.example.mail", now);
        assertNotNull(stale);
        assertFalse(AppLockPolicy.consumeRemoveNonce("com.example.mail", stale, now + 120_000L));
        assertEquals(null, AppLockPolicy.mintRemoveNonce("android", now));
        assertEquals(null, AppLockPolicy.mintRemoveNonce(null, now));
    }

    @Test
    public void testOtaAndDatePolicy() {
        String disableCmd = OtaDatePolicy.buildOtaCommand(true);
        assertTrue(disableCmd.contains("for p in"));
        assertTrue(disableCmd.contains("pm path \"$p\""));
        assertTrue(disableCmd.contains("com.samsung.android.app.updatecenter"));
        assertTrue(disableCmd.contains("com.sec.android.soagent"));
        assertTrue(disableCmd.contains("com.wssyncmldm"));
        assertTrue(OtaDatePolicy.buildOtaCommand(false).contains("pm enable --user 0 \"$p\""));
        assertFalse(OtaDatePolicy.buildOtaCommand(false).contains("disable-user"));
        assertEquals("settings put system date_format 'dd/MM/yyyy'",
                OtaDatePolicy.buildDateFormatCommand("dd/MM/yyyy"));
        assertEquals("settings delete system date_format",
                OtaDatePolicy.buildDateFormatCommand(""));
        assertTrue(OtaDatePolicy.isKnownDateFormat("MM/dd/yyyy"));
        assertFalse(OtaDatePolicy.isKnownDateFormat("yyyy-dd-MM"));
        assertFalse(OtaDatePolicy.isKnownDateFormat(null));
        assertThrows(IllegalArgumentException.class,
                () -> OtaDatePolicy.buildDateFormatCommand("yyyy-dd-MM"));
        assertThrows(IllegalArgumentException.class,
                () -> OtaDatePolicy.buildDateFormatCommand("dd/MM/yyyy'; id #"));
        // The store blockers and the OTA switch share one package list.
        assertTrue(AutoUpdateBlockPolicy.STORE_INSTALLERS
                .contains("com.samsung.android.app.updatecenter"));
        assertTrue(AutoUpdateBlockPolicy.STORE_INSTALLERS
                .contains("com.wssyncmldm"));
    }

    @Test
    public void testDiagnosticsStaleKeys() {
        long now = 1_700_000_000_000L;
        Map<String, String> all = new LinkedHashMap<>();
        all.put(HookDiagnostics.PREFIX + "updated_at_101", String.valueOf(now - 10L * 24 * 3600 * 1000));
        all.put(HookDiagnostics.PREFIX + "camera_101", "1");
        all.put(HookDiagnostics.PREFIX + "updated_at_202", String.valueOf(now));
        all.put(HookDiagnostics.PREFIX + "camera_202", "1");
        all.put(HookDiagnostics.PREFIX + "camera", "1"); // no PID: kept
        all.put(HookDiagnostics.PREFIX + "updated_at_303", "not-a-number"); // kept
        all.put(HookDiagnostics.PREFIX + "camera_303", "1");
        Set<String> stale = HookDiagnostics.staleKeys(all, now, 7L * 24 * 3600 * 1000);
        assertTrue(stale.contains(HookDiagnostics.PREFIX + "updated_at_101"));
        assertTrue(stale.contains(HookDiagnostics.PREFIX + "camera_101"));
        assertFalse(stale.contains(HookDiagnostics.PREFIX + "camera_202"));
        assertFalse(stale.contains(HookDiagnostics.PREFIX + "camera"));
        assertFalse(stale.contains(HookDiagnostics.PREFIX + "camera_303"));
        assertEquals(2, stale.size());
    }

    @Test
    public void testBoundedReadAndPrefsCount() throws Exception {
        assertEquals(123, java.util.Arrays.stream(PrefKeys.class.getDeclaredFields())
                .filter(f -> java.lang.reflect.Modifier.isStatic(f.getModifiers())
                        && f.getType() == String.class).count());
        java.io.InputStream big = new java.io.ByteArrayInputStream(
                new byte[OtaDatePolicy.OTA_PACKAGES.length + 3]);
        boolean thrown = false;
        try {
            AppUpdater.readBounded(big, 1024);
        } catch (IllegalStateException expected) {
            thrown = true;
        }
        assertFalse(thrown); // small input still reads fine
        boolean tooBig = false;
        try {
            AppUpdater.readBounded(new java.io.ByteArrayInputStream(new byte[2048]), 1024);
        } catch (IllegalStateException expected) {
            tooBig = true;
        }
        assertTrue(tooBig);
    }

    @Test
    public void testExtendedPowerMenuAndChargeLimit() {
        assertEquals(0, ChargeLimitController.normalizeLimit(0));
        assertEquals(0, ChargeLimitController.normalizeLimit(-5));
        assertEquals(50, ChargeLimitController.normalizeLimit(40));
        assertEquals(50, ChargeLimitController.normalizeLimit(50));
        assertEquals(85, ChargeLimitController.normalizeLimit(85));
        assertEquals(99, ChargeLimitController.normalizeLimit(99));
        assertEquals(99, ChargeLimitController.normalizeLimit(100));

        long now = 1_700_000_000_000L;
        assertEquals(PowerMenuActionReceiver.CMD_SOFT_REBOOT,
                PowerMenuActionReceiver.validateCommand(
                        PowerMenuActionReceiver.CMD_SOFT_REBOOT + ":" + now, now + 1000L));
        assertEquals(PowerMenuActionReceiver.CMD_RECOVERY,
                PowerMenuActionReceiver.validateCommand(
                        PowerMenuActionReceiver.CMD_RECOVERY + ":" + now, now));
        assertEquals(PowerMenuActionReceiver.CMD_DOWNLOAD,
                PowerMenuActionReceiver.validateCommand(
                        PowerMenuActionReceiver.CMD_DOWNLOAD + ":" + now, now - 1000L));
        assertEquals(null, PowerMenuActionReceiver.validateCommand(
                PowerMenuActionReceiver.CMD_SOFT_REBOOT + ":" + (now - 20_000L), now));
        assertEquals(null, PowerMenuActionReceiver.validateCommand(
                "unknown:" + now, now));
        assertEquals(null, PowerMenuActionReceiver.validateCommand("malformed", now));
        assertEquals(null, PowerMenuActionReceiver.validateCommand(null, now));

        assertTrue(PowerMenuActionReceiver.buildShellCommand(
                PowerMenuActionReceiver.CMD_SOFT_REBOOT, 12345L)
                .contains("setprop ctl.restart zygote"));
        assertTrue(PowerMenuActionReceiver.buildShellCommand(
                PowerMenuActionReceiver.CMD_RECOVERY, 12345L)
                .contains("recovery"));
        assertTrue(PowerMenuActionReceiver.buildShellCommand(
                PowerMenuActionReceiver.CMD_DOWNLOAD, 12345L)
                .contains("download"));
        assertEquals(null, PowerMenuActionReceiver.buildShellCommand("invalid", 12345L));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_SYSTEM_EXTENDED_POWER_MENU));
    }

    @Test
    public void testChargeWakeAndAppLanguagePolicy() {
        assertTrue(ChargeWakeHook.isPlugWakeCall(3, "other"));
        assertTrue(ChargeWakeHook.isPlugWakeCall(0, "android.server.power:PLUGGED:true"));
        assertTrue(ChargeWakeHook.isPlugWakeCall(0, "android.server.power:PLUGGED:false"));
        assertFalse(ChargeWakeHook.isPlugWakeCall(1, "power_button"));
        assertFalse(ChargeWakeHook.isPlugWakeCall(2, null));

        assertFalse(AppLanguageHook.shouldFallbackToSystemLocales(
                "GET_SUPPORTED_LANGUAGE_FROM_LOCAL_CONFIG", 5));
        assertTrue(AppLanguageHook.shouldFallbackToSystemLocales(
                "GET_SUPPORTED_LANGUAGE_FROM_LOCAL_CONFIG", 1));
        assertTrue(AppLanguageHook.shouldFallbackToSystemLocales(
                "GET_SUPPORTED_LANGUAGE_FROM_ASSET", 3));
        assertTrue(AppLanguageHook.shouldFallbackToSystemLocales(
                "NO_SUPPORTED_LANGUAGE_IN_APP", 0));
        assertTrue(AppLanguageHook.shouldFallbackToSystemLocales(null, 0));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_BATTERY_NO_WAKE_ON_CHARGE));
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_SYSTEM_APP_LANGUAGE_ALL_APPS));
    }

    @Test
    public void testAllPrefKeysCoveredByExportImportAndRestartTargets() throws Exception {
        Set<String> bools = MainActivity.exportableBooleanKeys();
        Set<String> ints = MainActivity.exportableIntKeys();
        Set<String> strings = MainActivity.exportableStringKeys();
        Set<String> internalOnly = new HashSet<>(Arrays.asList(
                PrefKeys.AI_API_KEY,
                PrefKeys.AI_TEST_RESULT,
                PrefKeys.APP_LAST_UPDATE_CHECK_MS,
                PrefKeys.PERMISSIONS_WARNED,
                PrefKeys.SB_LONG_PREFIX,
                PrefKeys.SB_TAP_PREFIX));

        List<String> uncovered = new ArrayList<>();
        for (Field f : PrefKeys.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            String k = (String) f.get(null);
            if (!bools.contains(k) && !ints.contains(k) && !strings.contains(k)
                    && !internalOnly.contains(k)) {
                uncovered.add(f.getName() + " (" + k + ")");
            }
        }
        assertTrue("uncovered PrefKeys: " + uncovered, uncovered.isEmpty());

        Map<String, Object> exported = new LinkedHashMap<>();
        for (String k : bools) exported.put(k, Boolean.TRUE);
        for (String k : ints) exported.put(k, 0);
        for (String k : strings) exported.put(k, "");

        Map<String, Object> validated = SettingsImportValidator.validate(
                exported, bools, ints, strings);
        assertEquals(exported.size(), validated.size());
        assertEquals(exported.keySet(), validated.keySet());

        Map<String, Object> badDate = new LinkedHashMap<>();
        badDate.put(PrefKeys.SYSTEM_DATE_FORMAT, "yyyy/MM/dd'; id #");
        assertThrows(IllegalArgumentException.class,
                () -> SettingsImportValidator.validate(badDate, bools, ints, strings));

        Map<String, Object> badBackend = new LinkedHashMap<>();
        badBackend.put(PrefKeys.SUMMARY_BACKEND, "evil_backend");
        assertThrows(IllegalArgumentException.class,
                () -> SettingsImportValidator.validate(badBackend, bools, ints, strings));

        Map<String, Object> badRegion = new LinkedHashMap<>();
        badRegion.put(PrefKeys.SYSTEM_SAMSUNG_WALLET_REGION, "XX/YY");
        assertThrows(IllegalArgumentException.class,
                () -> SettingsImportValidator.validate(badRegion, bools, ints, strings));

        Map<String, Object> bigInt = new LinkedHashMap<>();
        bigInt.put(PrefKeys.BATTERY_CHARGE_LIMIT, 1L + Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class,
                () -> SettingsImportValidator.validate(bigInt, bools, ints, strings));

        RestartRequirements.Target qsTarget = RestartRequirements.forKey(PrefKeys.QUICKSHARE_TAP_TO_SHARE);
        assertEquals(RestartRequirements.Kind.PACKAGES, qsTarget.kind);
        assertTrue(qsTarget.packages.contains("com.samsung.android.app.sharelive"));

        RestartRequirements.Target mfTarget = RestartRequirements.forKey(PrefKeys.MYFILES_CLOUD_SUMMARY);
        assertEquals(RestartRequirements.Kind.PACKAGES, mfTarget.kind);
        assertTrue(mfTarget.packages.contains("com.sec.android.app.myfiles"));

        assertEquals(RestartRequirements.Kind.ZYGOTE,
                RestartRequirements.forKey(PrefKeys.AOD_CLOCK_WEIGHT).kind);
        assertEquals(RestartRequirements.Kind.ZYGOTE,
                RestartRequirements.forKey(PrefKeys.AOD_CLOCK_WALLPAPER).kind);

        for (String displayKey : Arrays.asList(
                PrefKeys.DISPLAY_ACTION_TIMEOUT,
                PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE,
                PrefKeys.DISPLAY_SCREEN_MODE,
                PrefKeys.DISPLAY_SCREEN_TIMEOUT,
                PrefKeys.DISPLAY_UNLOCK_FONTS)) {
            RestartRequirements.Target t = RestartRequirements.forKey(displayKey);
            assertEquals(RestartRequirements.Kind.PACKAGES, t.kind);
            assertTrue(displayKey, t.packages.contains("com.android.settings"));
            assertFalse(displayKey, t.packages.contains(PatchedAppRestarter.SYSTEMUI_PACKAGE));
        }
    }

    @Test
    public void testAdbEndpointHelper() {
        assertEquals(5555, AdbEndpointHelper.parseTcpPort("5555"));
        assertEquals(5555, AdbEndpointHelper.parseTcpPort(" 5555 "));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort(null));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort(""));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort("-1"));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort("0"));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort("65536"));
        assertEquals(-1, AdbEndpointHelper.parseTcpPort("abc"));

        List<AdbEndpointHelper.InterfaceIpv4> candidates = Arrays.asList(
                new AdbEndpointHelper.InterfaceIpv4("lo", "127.0.0.1"),
                new AdbEndpointHelper.InterfaceIpv4("wlan0", "169.254.1.2"),
                new AdbEndpointHelper.InterfaceIpv4("eth0", "198.51.100.5"),
                new AdbEndpointHelper.InterfaceIpv4("wlan0", "172.16.5.42"),
                new AdbEndpointHelper.InterfaceIpv4("tun0", "192.0.2.10")
        );
        assertEquals("192.0.2.10", AdbEndpointHelper.selectBestIpv4(candidates));
        assertEquals("172.16.5.42", AdbEndpointHelper.selectBestIpv4(Arrays.asList(
                new AdbEndpointHelper.InterfaceIpv4("rmnet_data0", "10.0.0.5"),
                new AdbEndpointHelper.InterfaceIpv4("eth0", "198.51.100.5"),
                new AdbEndpointHelper.InterfaceIpv4("wlan0", "172.16.5.42")
        )));
        assertNull(AdbEndpointHelper.selectBestIpv4(Arrays.asList(
                new AdbEndpointHelper.InterfaceIpv4("lo", "127.0.0.1"),
                new AdbEndpointHelper.InterfaceIpv4("wlan0", "169.254.1.2"),
                new AdbEndpointHelper.InterfaceIpv4("tun0", "::1")
        )));

        assertEquals("192.0.2.10:5555", AdbEndpointHelper.formatEndpoint("192.0.2.10", 5555));
        assertNull(AdbEndpointHelper.formatEndpoint("127.0.0.1", 5555));
        assertNull(AdbEndpointHelper.formatEndpoint("192.0.2.10", -1));
        assertNull(AdbEndpointHelper.formatEndpoint(null, 5555));
    }

    @Test
    public void testAppLockPackageHelpers() {
        assertTrue(AppLockPolicy.canLockPackage("com.vivaldi.browser"));
        assertFalse(AppLockPolicy.canLockPackage(null));
        assertFalse(AppLockPolicy.canLockPackage(""));
        assertFalse(AppLockPolicy.canLockPackage("com.s23.enhancements"));
        assertFalse(AppLockPolicy.canLockPackage("com.android.systemui"));
        assertFalse(AppLockPolicy.canLockPackage("com.sec.android.app.launcher"));
        assertFalse(AppLockPolicy.parsePackages("com.vivaldi.browser,com.sec.android.app.launcher")
                .contains("com.sec.android.app.launcher"));

        String added = AppLockPolicy.addPackage("", "com.vivaldi.browser");
        assertEquals("com.vivaldi.browser", added);
        added = AppLockPolicy.addPackage(added, "com.whatsapp");
        assertEquals("com.vivaldi.browser,com.whatsapp", added);
        assertEquals(added, AppLockPolicy.addPackage(added, "com.android.systemui"));
        assertEquals(added, AppLockPolicy.addPackage(added, "com.sec.android.app.launcher"));

        String removed = AppLockPolicy.removePackage(added, "com.vivaldi.browser");
        assertEquals("com.whatsapp", removed);
        assertEquals("", AppLockPolicy.removePackage(removed, "com.whatsapp"));

        assertEquals("a.b,c.d", AppLockPolicy.formatPackages(new HashSet<>(Arrays.asList(
                "c.d", "com.s23.enhancements", "com.sec.android.app.launcher", "a.b", " "))));
    }

    @Test
    public void testAppLockUserIsolationAndOnLeave() {
        AppLockPolicy policy = new AppLockPolicy();
        policy.updateConfig(true, AppLockPolicy.MODE_ON_LEAVE,
                new HashSet<>(Arrays.asList("com.whatsapp", "org.thoughtcrime.securesms")));

        String n0 = policy.onForegroundPackage(0, "com.whatsapp", 1000L);
        assertNotNull(n0);
        assertFalse(policy.onUnlocked(10, "com.whatsapp", n0)); // wrong userId rejected
        assertTrue(policy.onUnlocked(0, "com.whatsapp", n0));
        assertNull(policy.onForegroundPackage(0, "com.whatsapp", 1200L)); // unlocked in user 0

        // User 10 / Dual Messenger remains locked independently
        String n10 = policy.onForegroundPackage(10, "com.whatsapp", 2000L);
        assertNotNull(n10);
        assertTrue(policy.onUnlocked(10, "com.whatsapp", n10));

        // MODE_ON_LEAVE re-locks after moving to launcher
        assertNull(policy.onForegroundPackage(0, "com.sec.android.app.launcher", 3000L));
        assertNotNull(policy.onForegroundPackage(0, "com.whatsapp", 4000L));
    }

    @Test
    public void testShellExecHelpersAndProcess() throws Exception {
        assertEquals("'hello'\\''world'", ShellExec.quoteArg("hello'world"));
        assertEquals("''", ShellExec.quoteArg(null));
        assertTrue(ShellExec.isSafeToken("/vendor/etc/floating_feature.xml"));
        assertFalse(ShellExec.isSafeToken("foo;id"));
        assertFalse(ShellExec.isSafeToken(""));

        String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        ShellExec.Result res = ShellExec.runCapture(new String[]{javaBin, "-version"}, null, 10_000L);
        assertEquals(0, res.exitCode);
        assertTrue(res.output != null && !res.output.isEmpty());
    }

    @Test
    public void testGboardRamblerScriptHardening() {
        for (boolean enable : new boolean[]{true, false}) {
            String script = GboardRambler.script(enable);
            assertTrue(script.contains("mktemp -d /data/local/tmp/s23enh.XXXXXX"));
            assertTrue(script.contains("chmod 700 \"$TMPDIR\""));
            assertTrue(script.contains("trap 'rm -rf \"$TMPDIR\"' EXIT"));
            assertFalse(script.contains("/data/local/tmp/s23enh_gboard_"));
        }
    }

    @Test
    public void testAiApiEndpointValidation() {
        assertTrue(AiApiClient.isAllowedEndpointUrl(AiApiClient.DEFAULT_GEMINI_URL));
        assertTrue(AiApiClient.isAllowedEndpointUrl("http://localhost:11434/v1/chat/completions"));
        assertTrue(AiApiClient.isAllowedEndpointUrl("http://127.0.0.1:8080/v1"));
        assertFalse(AiApiClient.isAllowedEndpointUrl("http://example.com/v1/chat"));
        assertFalse(AiApiClient.isAllowedEndpointUrl("file:///etc/passwd"));
        assertFalse(AiApiClient.isAllowedEndpointUrl(""));
        assertFalse(AiApiClient.isAllowedEndpointUrl(null));
    }

    @Test
    public void testAptxHdIsAppliedState() {
        assertTrue(AptxHdUnlock.isAppliedState(true, "", false));
        assertTrue(AptxHdUnlock.isAppliedState(true, null, false));
        assertFalse(AptxHdUnlock.isAppliedState(true, "1234", false));
        assertTrue(AptxHdUnlock.isAppliedState(true, "1234", true));
        assertFalse(AptxHdUnlock.isAppliedState(false, "", true));
    }

    @Test
    public void testSoftRebootPerfFix() {
        assertFalse(SoftRebootPerfFix.isServiceStale(2574L, 3200L, false));
        assertTrue(SoftRebootPerfFix.isServiceStale(3000L, 3200L, true));
        assertTrue(SoftRebootPerfFix.isServiceStale(23492L, 175320L, false));
        assertFalse(SoftRebootPerfFix.isServiceStale(176000L, 175320L, true));
        assertFalse(SoftRebootPerfFix.isServiceStale(-1L, 175320L, true));
        assertFalse(SoftRebootPerfFix.isServiceStale(1000L, 0L, true));

        String autoScript = SoftRebootPerfFix.buildAutoHealScript();
        assertTrue(autoScript.contains("pidof zygote64"));
        assertTrue(autoScript.contains("perfsdkserver"));
        assertTrue(autoScript.contains("/dev/freezer/frozen/freezer.state"));
        for (String[] pair : SoftRebootPerfFix.PERF_HAL_SERVICES) {
            assertTrue(autoScript.contains(pair[0]));
        }

        String forceScript = SoftRebootPerfFix.buildForceHealScript();
        for (String[] pair : SoftRebootPerfFix.PERF_HAL_SERVICES) {
            assertTrue(forceScript.contains(pair[0]));
        }
        for (String path : SoftRebootPerfFix.FREEZER_PATHS) {
            assertTrue(forceScript.contains(path));
        }

        assertTrue(MainActivity.defaultFor(PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX));
        assertEquals(RestartRequirements.Kind.LIVE,
                RestartRequirements.forKey(PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX).kind);
    }

    @Test
    public void testAppLockTimeoutMode() {
        assertEquals(1, AppLockPolicy.normalizeTimeoutMinutes(1));
        assertEquals(5, AppLockPolicy.normalizeTimeoutMinutes(5));
        assertEquals(15, AppLockPolicy.normalizeTimeoutMinutes(15));
        assertEquals(5, AppLockPolicy.normalizeTimeoutMinutes(99));

        AppLockPolicy policy = new AppLockPolicy();
        policy.updateConfig(true, AppLockPolicy.MODE_TIMEOUT,
                new HashSet<>(Arrays.asList("com.whatsapp")), 5);

        String nonce = policy.onForegroundPackage(0, "com.whatsapp", 1000L);
        assertNotNull(nonce);
        assertTrue(policy.onUnlocked(0, "com.whatsapp", nonce, 1000L));
        // Leave app at t=2000 (stamps leave timestamp)
        assertNull(policy.onForegroundPackage(0, "com.sec.android.app.launcher", 2000L));
        // Still within 5 min grace window
        assertNull(policy.onForegroundPackage(0, "com.whatsapp", 2000L + 299_000L));
        // Leave again and return after >= 5 min -> re-locked
        assertNull(policy.onForegroundPackage(0, "com.sec.android.app.launcher", 2000L + 299_500L));
        assertNotNull(policy.onForegroundPackage(0, "com.whatsapp", 2000L + 299_500L + 300_000L));
        policy.onScreenOff();
        assertNotNull(policy.onForegroundPackage(0, "com.whatsapp", 1_000_000L));
    }

    @Test
    public void testPdBypassAutoApps() {
        Set<String> parsed = PdBypassPolicy.parseAutoApps(" com.pubg.imobile , badpkg, com.miHoYo.GenshinImpact ");
        assertEquals(2, parsed.size());
        assertTrue(parsed.contains("com.pubg.imobile"));
        assertTrue(parsed.contains("com.miHoYo.GenshinImpact"));
        assertFalse(PdBypassPolicy.shouldBypassBeActive(false, false));
        assertTrue(PdBypassPolicy.shouldBypassBeActive(false, true));
        assertTrue(PdBypassPolicy.shouldBypassBeActive(true, false));
    }

    @Test
    public void testSoftRebootPerfDiagnosticsParser() {
        SoftRebootPerfFix.Diagnostics ok = SoftRebootPerfFix.parseDiagnostics(
                "ZYGOTE=18305|175320\n"
                        + "HAL=vendor.samsung.hardware.hyper-default|hyper|6735|175325|0\n"
                        + "HAL=perfsdkserver|perfsdkserver|6733|175330|0\n"
                        + "FREEZER=/dev/freezer/frozen/freezer.state=THAWED\n"
                        + "CPU=policy0:556800:2016000:2016000\n"
                        + "HYPER_LOCK=18300|alive|[CPUMinFreq 1248000]\n");
        assertEquals(2, ok.totalHals);
        assertEquals(0, ok.staleHals);
        assertEquals(0, ok.deadHyperLocks);
        assertFalse(ok.hasIssues());
        assertTrue(ok.summary.contains("2/2"));

        SoftRebootPerfFix.Diagnostics bad = SoftRebootPerfFix.parseDiagnostics(
                "ZYGOTE=18305|175320\n"
                        + "HAL=vendor.samsung.hardware.hyper-default|hyper|6735|23492|1\n"
                        + "HAL=perfsdkserver|perfsdkserver|6733|175330|0\n"
                        + "HYPER_LOCK=9841|dead|[CPUMaxFreq 2342400]\n");
        assertEquals(1, bad.staleHals);
        assertEquals(1, bad.deadHyperLocks);
        assertTrue(bad.hasIssues());
        assertTrue(bad.detail.contains("DEAD"));
    }

    @Test
    public void testAudioLowBatteryAndInstallerPolicies() {
        for (int step = AudioTweaksPolicy.MIN_STEP_INDEX;
             step <= AudioTweaksPolicy.MAX_STEP_INDEX; step++) {
            assertEquals(step, AudioTweaksPolicy.normalizeStepSize(step));
            assertEquals(step, AudioTweaksPolicy.stepIndexForVolumeSteps(step));
            assertEquals("sound_assistant;media_volume_step_index=" + step,
                    AudioTweaksPolicy.audioServiceConfigParam(step));
        }
        assertEquals(AudioTweaksPolicy.DEFAULT_STEP_INDEX, AudioTweaksPolicy.stepIndexForVolumeSteps(0));
        assertEquals(AudioTweaksPolicy.DEFAULT_STEP_INDEX, AudioTweaksPolicy.stepIndexForVolumeSteps(-5));
        assertEquals(AudioTweaksPolicy.DEFAULT_STEP_INDEX, AudioTweaksPolicy.stepIndexForVolumeSteps(12));
        // Legacy total-step values migrate cleanly to 1..9
        int[] legacy = {150, 75, 50, 38, 30, 25, 22, 19, 17};
        for (int i = 0; i < legacy.length; i++) {
            assertEquals(i + 1, AudioTweaksPolicy.stepIndexForVolumeSteps(legacy[i]));
        }
        assertEquals("sound_assistant;media_volume_step_index=3",
                AudioTweaksPolicy.audioServiceConfigParam(50));

        assertFalse(MainActivity.defaultFor(MainActivity.KEY_CAMERA_24FPS));
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_CAMERA_ULTRAWIDE_FLASH));
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_CAMERA_VIDEO_ZOOM_ROCKER));
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_LOCKSCREEN_AOD_CLOCK));
        assertFalse(MainActivity.defaultFor(MainActivity.KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER));

        Set<String> intKeys = new HashSet<>(Arrays.asList(
                PrefKeys.SYSTEM_VOLUME_STEPS, PrefKeys.APPLOCK_TIMEOUT_MINUTES));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put(PrefKeys.SYSTEM_VOLUME_STEPS, 150);
        raw.put(PrefKeys.APPLOCK_TIMEOUT_MINUTES, 99);
        Map<String, Object> validated = SettingsImportValidator.validate(
                raw, new HashSet<String>(), intKeys, new HashSet<String>());
        assertEquals(1, validated.get(PrefKeys.SYSTEM_VOLUME_STEPS));
        assertEquals(5, validated.get(PrefKeys.APPLOCK_TIMEOUT_MINUTES));

        raw.put(PrefKeys.SYSTEM_VOLUME_STEPS, 0);
        raw.put(PrefKeys.APPLOCK_TIMEOUT_MINUTES, 15);
        validated = SettingsImportValidator.validate(
                raw, new HashSet<String>(), intKeys, new HashSet<String>());
        assertEquals(10, validated.get(PrefKeys.SYSTEM_VOLUME_STEPS));
        assertEquals(15, validated.get(PrefKeys.APPLOCK_TIMEOUT_MINUTES));

        assertTrue(LowBatteryLimitHook.shouldSuppressBrightnessCap(true, 4, 0.25f));
        assertFalse(LowBatteryLimitHook.shouldSuppressBrightnessCap(true, 15, 0.25f));
        assertFalse(LowBatteryLimitHook.shouldSuppressBrightnessCap(false, 4, 0.25f));
        assertTrue(LowBatteryLimitHook.shouldSuppressAutoBrightnessLimit(true, 5, 50));
        assertFalse(LowBatteryLimitHook.shouldSuppressAutoBrightnessLimit(true, 10, 50));

        int patched = PackageInstallerTweaksHook.applyInstallFlags(0, true);
        assertEquals(PackageInstallerTweaksHook.INSTALL_ALLOW_DOWNGRADE
                | PackageInstallerTweaksHook.INSTALL_REQUEST_DOWNGRADE
                | PackageInstallerTweaksHook.INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK, patched);
        assertEquals(0x2, PackageInstallerTweaksHook.applyInstallFlags(0x2, false));
    }

    @Test
    public void testSystemNotifFilterAndSoftRebootBiometrics() {
        Set<String> cats = SystemNotifFilterPolicy.parseCategories("adb,vpn,bogus");
        assertEquals(2, cats.size());
        assertEquals("adb,vpn", SystemNotifFilterPolicy.formatCategories(cats));
        assertTrue(SystemNotifFilterPolicy.shouldSuppress(
                cats, "android", null, "DEVELOPER", "USB debugging connected", ""));
        assertTrue(SystemNotifFilterPolicy.shouldSuppress(
                cats, "com.android.systemui", "vpn", "VPN", "VPN active", ""));
        assertFalse(SystemNotifFilterPolicy.shouldSuppress(
                cats, "com.example.app", null, "DEVELOPER", "USB debugging connected", ""));

        Set<String> all = SystemNotifFilterPolicy.parseCategories("adb,bg_apps,charging,vpn,keyboard");
        assertTrue(SystemNotifFilterPolicy.shouldSuppress(
                all, "android", null, "FOREGROUND_SERVICE", "App running", ""));
        assertTrue(SystemNotifFilterPolicy.shouldSuppress(
                all, "com.android.systemui", null, "BAT", "Slow charging", ""));
        assertTrue(SystemNotifFilterPolicy.shouldSuppress(
                all, "android", "select_input_method", "VIRTUAL_KEYBOARD", "Select keyboard", ""));

        int flags = SoftRebootBiometricsPolicy.STRONG_AUTH_REQUIRED_AFTER_BOOT | 0x4;
        assertEquals(flags, SoftRebootBiometricsPolicy.stripBootStrongAuthIfUnlocked(flags, true, false));
        assertEquals(flags, SoftRebootBiometricsPolicy.stripBootStrongAuthIfUnlocked(flags, false, true));
        assertEquals(0x4, SoftRebootBiometricsPolicy.stripBootStrongAuthIfUnlocked(flags, true, true));
    }

    /** Walks up from the Gradle test working directory to the {@code src/main/java} tree. */
    private static File locateSourceRoot() {
        File dir = new File(System.getProperty("user.dir"));
        while (dir != null) {
            File candidate = new File(dir, "src/main/java/com/s23/enhancements");
            if (candidate.isDirectory()) return candidate;
            dir = dir.getParentFile();
        }
        return null;
    }
}
