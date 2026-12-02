package com.s23.enhancements;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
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

    public static ContentObserver registerObserver(Context ctx, String key, Runnable onChanged) {
        if (ctx == null || key == null || onChanged == null) return null;
        ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                onChanged.run();
            }
        };
        try {
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(key), false, observer);
            return observer;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void unregisterObserver(Context ctx, ContentObserver observer) {
        if (ctx == null || observer == null) return;
        try {
            ctx.getContentResolver().unregisterContentObserver(observer);
        } catch (Throwable ignored) {
        }
    }
}
