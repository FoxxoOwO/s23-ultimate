package com.s23.enhancements;

import android.content.Context;
import android.provider.Settings;

/**
 * Bridge between the companion app preferences and the LSPosed hooks. Hooks read
 * Settings.Global["s23enh_<key>"] because LSPosed remote preferences are empty on One UI 9.
 */
public final class SettingsMirror {

    public static final String PREFIX = "s23enh_";

    private SettingsMirror() {
    }

    public static boolean putBoolean(Context ctx, String key, boolean value) {
        try {
            Settings.Global.putInt(ctx.getContentResolver(), PREFIX + key, value ? 1 : 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean putInt(Context ctx, String key, int value) {
        try {
            Settings.Global.putInt(ctx.getContentResolver(), PREFIX + key, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean putString(Context ctx, String key, String value) {
        try {
            Settings.Global.putString(ctx.getContentResolver(), PREFIX + key,
                    value == null ? "" : value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Remove stale mirror rows (Settings.Global has no explicit delete helper). */
    public static void delete(Context ctx, String... keys) {
        try {
            for (String key : keys) {
                // Some callers pass fully-qualified keys (s23enh_*), others the bare pref key.
                String full = key.startsWith(PREFIX) ? key : PREFIX + key;
                ctx.getContentResolver().delete(Settings.Global.getUriFor(full), null, null);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean canWrite(Context ctx) {
        return PermissionGuard.hasWriteSecureSettings(ctx);
    }
}
