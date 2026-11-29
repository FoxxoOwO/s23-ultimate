package com.s23.enhancements;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

/** Device smoke tests for the updater's integrity helpers (no network access). */
public class AppUpdaterInstrumentationTest {

    @Test
    public void installedApkSignatureMatchesInstalledApp() {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String expected = AppUpdater.installedSignatureSha256(ctx);
        String actual = AppUpdater.apkSignatureSha256(ctx, ctx.getApplicationInfo().sourceDir);

        assertNotNull(expected);
        assertEquals(64, expected.length());
        assertEquals(expected, actual);
    }

    @Test
    public void updaterHelpersWorkOnDevice() {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertNotNull(ctx.getPackageManager().getPackageInstaller());
        assertTrue(AppUpdater.digestsEqual("AABB", "aabb"));
        assertFalse(AppUpdater.digestsEqual(null, "aabb"));
        assertTrue(AppUpdater.isAllowedDownloadUrl(
                "https://github.com/FoxxoOwO/s23-ultimate/releases/download/v3.1/S23.apk"));
        assertFalse(AppUpdater.isAllowedDownloadUrl("http://evil.example.com/update.apk"));
    }
}
