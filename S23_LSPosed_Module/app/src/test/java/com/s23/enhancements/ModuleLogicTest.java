package com.s23.enhancements;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
}
