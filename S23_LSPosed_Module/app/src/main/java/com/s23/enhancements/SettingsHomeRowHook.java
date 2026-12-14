package com.s23.enhancements;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Adds a "S23 Enhancer" row to the Samsung Settings home list, directly above
 * "Warranty and care" (order -620000), so it lands between the Samsung account card
 * and the warranty row on devices both with and without the Buds Unite rows.
 */
public final class SettingsHomeRowHook {

    private static final String TAG = "S23Enhancer";
    private static final String KEY = "s23enh_top_level_row";
    private static final String INSET_KEY = "s23enh_top_level_row_inset";
    private static final String HOST = "com.android.settings";
    private static final String MODULE = "com.s23.enhancements";
    private static final String ACTIVITY = "com.s23.enhancements.ui.MainActivity";
    private static final int ORDER = -690000;

    private SettingsHomeRowHook() {
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> topLevel = cl.loadClass("com.android.settings.homepage.TopLevelSettings");
            entry.hookAllMethods(topLevel, "onResume", chain -> {
                Object result = chain.proceed();
                try {
                    Object frag = chain.getThisObject();
                    Context ctx = (Context) frag.getClass().getMethod("getContext").invoke(frag);
                    sync(frag, ctx);
                } catch (Throwable t) {
                    Log.w(TAG, "Settings home row failed: " + t, t);
                }
                return result;
            });
            Log.i(TAG, "Hooked TopLevelSettings.onResume for the S23 Enhancer home row");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook TopLevelSettings: " + t.getMessage());
        }
    }

    static boolean isEnabled(Context ctx) {
        if (ctx == null) return false;
        try {
            return Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PrefKeys.SYSTEM_SETTINGS_HOME_ROW, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Adds/removes the row; re-shows it if GoodSettings kept a hidden copy. */
    private static void sync(Object frag, Context ctx) throws Exception {
        Object screen = frag.getClass().getMethod("getPreferenceScreen").invoke(frag);
        if (ctx == null || screen == null) return;
        ClassLoader hostLoader = screen.getClass().getClassLoader();
        Class<?> prefCls = Class.forName("androidx.preference.Preference", true, hostLoader);
        Method find = screen.getClass().getMethod("findPreference", CharSequence.class);
        Object existing = find.invoke(screen, KEY);

        if (!isEnabled(ctx)) {
            removeRow(screen, prefCls, existing, KEY);
            Object inset = find.invoke(screen, INSET_KEY);
            removeRow(screen, prefCls, inset, INSET_KEY);
            return;
        }
        if (existing != null) {
            prefCls.getMethod("setVisible", boolean.class).invoke(existing, true);
            int order = orderOf(screen, prefCls, find);
            applyOrder(prefCls, existing, order);
            ensureInset(screen, prefCls, find, hostLoader, ctx, order + 1);
            return;
        }

        Object row = Class.forName("com.android.settings.widget.HomepagePreference", true, hostLoader)
                .getConstructor(Context.class).newInstance(ctx);
        prefCls.getMethod("setKey", String.class).invoke(row, KEY);
        prefCls.getMethod("setTitle", CharSequence.class).invoke(row, "S23 Enhancer");
        prefCls.getMethod("setIcon", Drawable.class).invoke(row, icon(ctx));
        prefCls.getMethod("setIntent", Intent.class).invoke(row, new Intent()
                .setClassName(MODULE, ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        // HomepagePreference.setOrder() ignores the call once GoodSettings is supported, so set
        // both: setOrderByGoodSettings records the order it then applies.
        int order = orderOf(screen, prefCls, find);
        applyOrder(prefCls, row, order);
        screen.getClass().getMethod("addPreference", prefCls).invoke(screen, row);
        ensureInset(screen, prefCls, find, hostLoader, ctx, order + 1);
        Log.i(TAG, "Added S23 Enhancer row to Settings home");
    }

    /** An inset category right below the row splits it into its own card. */
    private static void ensureInset(Object screen, Class<?> prefCls, Method find,
                                    ClassLoader hostLoader, Context ctx, int order) throws Exception {
        Object inset = find.invoke(screen, INSET_KEY);
        if (inset == null) {
            Class<?> insetCls = Class.forName(
                    "com.samsung.android.settings.widget.SecInsetCategoryPreference",
                    true, hostLoader);
            try {
                inset = insetCls.getConstructor(Context.class).newInstance(ctx);
            } catch (NoSuchMethodException e) {
                inset = insetCls.getConstructor(Context.class, android.util.AttributeSet.class)
                        .newInstance(ctx, null);
            }
            prefCls.getMethod("setKey", String.class).invoke(inset, INSET_KEY);
            applyOrder(prefCls, inset, order);
            screen.getClass().getMethod("addPreference", prefCls).invoke(screen, inset);
        } else {
            applyOrder(prefCls, inset, order);
        }
    }

    private static void removeRow(Object screen, Class<?> prefCls, Object row, String key) {
        if (row == null) return;
        try {
            Object parent = prefCls.getMethod("getParent").invoke(row);
            if (parent != null) {
                parent.getClass().getMethod("removePreference", prefCls).invoke(parent, row);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            screen.getClass().getMethod("removePreferenceRecursively", CharSequence.class)
                    .invoke(screen, key);
        } catch (Throwable ignored) {
            try {
                screen.getClass().getMethod("removePreference", prefCls).invoke(screen, row);
            } catch (Throwable ignored2) {
            }
        }
    }

    /** Right above "Warranty and care", whose live order GoodSettings may have rewritten. */
    private static int orderOf(Object screen, Class<?> prefCls, Method find) throws Exception {
        Object warranty = find.invoke(screen, "top_level_warranty_care");
        if (warranty != null) {
            int order = (Integer) prefCls.getMethod("getOrder").invoke(warranty);
            return order - 2;
        }
        return ORDER;
    }

    private static void applyOrder(Class<?> prefCls, Object row, int order) throws Exception {
        try {
            prefCls.getMethod("setOrderByGoodSettings", int.class).invoke(row, order);
        } catch (NoSuchMethodException ignored) {
        }
        prefCls.getMethod("setOrder", int.class).invoke(row, order);
    }

    private static Drawable icon(Context ctx) {
        try {
            return ctx.getPackageManager().getApplicationIcon(MODULE);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }
}
