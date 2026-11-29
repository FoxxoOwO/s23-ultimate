package com.s23.enhancements;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.provider.Settings;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

/** Device smoke tests for the SharedPreferences -> Settings.Global bridge. */
public class SettingsMirrorInstrumentationTest {

    private static final String KEY = "pref_test_smoke";

    @Test
    public void booleanMirrorRoundTrip() {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String globalKey = SettingsMirror.PREFIX + KEY;

        if (!SettingsMirror.canWrite(ctx)) {
            // Stock emulator without WRITE_SECURE_SETTINGS: the failure path must be safe.
            assertFalse(SettingsMirror.putBoolean(ctx, KEY, true));
            return;
        }

        assertTrue(SettingsMirror.putBoolean(ctx, KEY, true));
        assertEquals(1, Settings.Global.getInt(ctx.getContentResolver(), globalKey, -1));
        assertTrue(SettingsMirror.putBoolean(ctx, KEY, false));
        assertEquals(0, Settings.Global.getInt(ctx.getContentResolver(), globalKey, -1));
        assertTrue(SettingsMirror.putString(ctx, KEY, "value"));
        assertEquals("value", Settings.Global.getString(ctx.getContentResolver(), globalKey));
    }

    @Test
    public void permissionDiagnosticsNeverThrow() {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertNotNull(PermissionGuard.adbCommands(ctx.getPackageName()));
        // Both checks must be safe on a device where the shell permissions were never granted.
        PermissionGuard.allGranted(ctx);
    }
}
