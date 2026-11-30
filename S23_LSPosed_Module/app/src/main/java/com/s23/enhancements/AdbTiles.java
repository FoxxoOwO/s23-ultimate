package com.s23.enhancements;

import android.content.Context;
import android.provider.Settings;

/** Shared state helpers for the ADB quick settings tiles. */
public final class AdbTiles {

    public static final String ADB_ENABLED = Settings.Global.ADB_ENABLED; // "adb_enabled"
    public static final String ADB_WIFI_ENABLED = "adb_wifi_enabled";

    private AdbTiles() {
    }

    public static boolean isOn(Context ctx, String key) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), key, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean set(Context ctx, String key, boolean on) {
        try {
            Settings.Global.putInt(ctx.getContentResolver(), key, on ? 1 : 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
