package com.s23.enhancements;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** Adds "Share APK" as the last action in Samsung Home's long-press popup (HoneySpace). */
public final class LauncherShareHook {

    private static final String TAG = "S23Enhancer";
    private static final String TAG_VIEW = "s23enh_launcher_share";

    private LauncherShareHook() {
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> view = cl.loadClass("com.honeyspace.ui.common.quickoption.GlobalOptionView");
            entry.hookAllMethods(view, "updateGlobalOptionLayoutSize", chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    java.lang.reflect.Field field = findField(self.getClass(),
                            "globalOptionContainer");
                    if (field == null) return result;
                    field.setAccessible(true);
                    ViewGroup container = (ViewGroup) field.get(self);
                    if (container == null) return result;
                    Context ctx = container.getContext();
                    String pkg = packageFromTitle(container, ctx);
                    if (pkg == null || pkg.isEmpty()) return result;
                    java.lang.reflect.Field popupField = findField(self.getClass(), "popup");
                    popupField.setAccessible(true);
                    addAction(container, ctx, pkg, popupField.get(self));
                } catch (Throwable t) {
                    Log.w(TAG, "Launcher share action failed: " + t);
                }
                return result;
            });
            Log.i(TAG, "Hooked launcher GlobalOptionView for APK sharing");
        } catch (Throwable t) {
            Log.w(TAG, "Launcher share hook failed: " + t);
        }
    }

    private static String packageFromTitle(ViewGroup container, Context ctx) {
        try {
            int id = ctx.getResources().getIdentifier(
                    "quickoption_title_text", "id", "com.sec.android.app.launcher");
            if (id == 0) return null;
            View title = container.getRootView().findViewById(id);
            if (!(title instanceof TextView)) return null;
            String label = String.valueOf(((TextView) title).getText());
            PackageManager pm = ctx.getPackageManager();
            for (ApplicationInfo info : pm.getInstalledApplications(0)) {
                if (label.equals(String.valueOf(pm.getApplicationLabel(info)))) {
                    return info.packageName;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static java.lang.reflect.Field findField(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static java.lang.reflect.Method findMethod(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name)) return m;
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static String label(Context ctx) {
        try {
            Context ours = ctx.createPackageContext("com.s23.enhancements", 0);
            return ours.getString(R.string.title_share_apk);
        } catch (Throwable t) {
            return "Share";
        }
    }

    private static void addAction(ViewGroup container, Context ctx, String pkg, Object popup) {
        for (int i = 0; i < container.getChildCount(); i++) {
            if (TAG_VIEW.equals(container.getChildAt(i).getTag())) return;
        }
        try {
            Class<?> layoutClass = Class.forName("com.honeyspace.ui.common.R$layout",
                    false, popup.getClass().getClassLoader());
            int layoutId = layoutClass.getField("global_option_item").getInt(null);
            java.lang.reflect.Method inflate = findMethod(popup.getClass(), "inflateAndAdd");
            if (inflate == null) return;
            inflate.setAccessible(true);
            View item = (View) inflate.invoke(popup, layoutId, container);
            item.setTag(TAG_VIEW);

            int labelId = ctx.getResources().getIdentifier(
                    "global_option_label", "id", "com.sec.android.app.launcher");
            View labelView = item.findViewById(labelId);
            if (labelView instanceof TextView) {
                ((TextView) labelView).setText(label(ctx));
            }
            int iconId = ctx.getResources().getIdentifier(
                    "global_option_icon", "id", "com.sec.android.app.launcher");
            View iconView = item.findViewById(iconId);
            if (iconView instanceof ImageView) {
                Context ours = ctx.createPackageContext("com.s23.enhancements", 0);
                ((ImageView) iconView).setImageDrawable(ours.getDrawable(R.drawable.ic_share));
            }
            item.setOnClickListener(v -> AppInfoShareHook.shareApk(ctx, pkg));
            Log.i(TAG, "Added launcher Share APK action for " + pkg);
        } catch (Throwable t) {
            Log.w(TAG, "Launcher inflate action failed: " + t);
        }
    }
}
