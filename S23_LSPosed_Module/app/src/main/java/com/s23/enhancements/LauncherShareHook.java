package com.s23.enhancements;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Adds "Share APK" as the last action in Samsung Home's long-press popup (HoneySpace). */
public final class LauncherShareHook {

    private static final String TAG = "S23Enhancer";
    private static final String TAG_VIEW = "s23enh_launcher_share";
    private static final String LAUNCHER_PKG = "com.sec.android.app.launcher";
    private static final long LABEL_CACHE_TTL_MS = 30_000L;
    private static final Object CACHE_LOCK = new Object();
    private static volatile Map<String, String> sLabelCache = new HashMap<>();
    private static volatile long sLabelCacheAt;
    private static final java.util.concurrent.atomic.AtomicBoolean sLabelRefreshing =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private LauncherShareHook() {
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> view = cl.loadClass("com.honeyspace.ui.common.quickoption.GlobalOptionView");
            entry.hookAllMethods(view, "updateGlobalOptionLayoutSize", chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    Field field = HookEntry.findField(self.getClass(), "globalOptionContainer");
                    if (field == null) return result;
                    ViewGroup container = (ViewGroup) field.get(self);
                    if (container == null) return result;
                    Context ctx = container.getContext();
                    if (!AppInfoShareHook.isEnabled(ctx)) return result;
                    Field popupField = HookEntry.findField(self.getClass(), "popup");
                    Object popup = popupField != null ? popupField.get(self) : null;
                    String pkg = resolvePackage(self, popup, container, ctx);
                    if (pkg == null || pkg.isEmpty()) return result;
                    addAction(container, ctx, pkg, popup);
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

    static String resolvePackage(Object globalOptionView, Object popup,
            ViewGroup container, Context ctx) {
        String pkg = packageFromTarget(globalOptionView);
        if (pkg != null) return pkg;
        pkg = packageFromTarget(popup);
        if (pkg != null) return pkg;
        return packageFromTitle(container, ctx);
    }

    private static String packageFromTarget(Object target) {
        if (target == null) return null;
        Class<?> walk = target.getClass();
        while (walk != null && walk != Object.class) {
            for (Field f : walk.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(target);
                    if (val == null) continue;
                    if (val instanceof ComponentName) {
                        String pkg = ((ComponentName) val).getPackageName();
                        if (isUsablePackage(pkg)) return pkg;
                    } else if (val instanceof Intent) {
                        ComponentName cn = ((Intent) val).getComponent();
                        if (cn != null && isUsablePackage(cn.getPackageName())) {
                            return cn.getPackageName();
                        }
                    } else if (val instanceof String) {
                        String fname = f.getName();
                        if (("packageName".equals(fname) || "mPackageName".equals(fname))
                                && isUsablePackage((String) val)) {
                            return (String) val;
                        }
                    } else if (!(val instanceof Context) && !(val instanceof View)) {
                        String fromMethod = packageFromComponentGetter(val);
                        if (fromMethod != null) return fromMethod;
                    }
                } catch (Throwable ignored) {
                }
            }
            walk = walk.getSuperclass();
        }
        return null;
    }

    private static String packageFromComponentGetter(Object obj) {
        for (String methodName : new String[]{"getComponentName", "getComponent"}) {
            Method m = findMethod(obj.getClass(), methodName);
            if (m != null && m.getParameterCount() == 0
                    && ComponentName.class.isAssignableFrom(m.getReturnType())) {
                try {
                    m.setAccessible(true);
                    ComponentName cn = (ComponentName) m.invoke(obj);
                    if (cn != null && isUsablePackage(cn.getPackageName())) {
                        return cn.getPackageName();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean isUsablePackage(String pkg) {
        return pkg != null && !pkg.isEmpty() && !LAUNCHER_PKG.equals(pkg);
    }

    private static String packageFromTitle(ViewGroup container, Context ctx) {
        try {
            int id = ctx.getResources().getIdentifier(
                    "quickoption_title_text", "id", LAUNCHER_PKG);
            if (id == 0) return null;
            View title = container.getRootView().findViewById(id);
            if (!(title instanceof TextView)) return null;
            String label = String.valueOf(((TextView) title).getText());
            if (label.isEmpty()) return null;
            return cachedLauncherLabels(ctx).get(label);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Map<String, String> cachedLauncherLabels(Context ctx) {
        long now = SystemClock.elapsedRealtime();
        Map<String, String> cached = sLabelCache;
        if (cached.isEmpty() || now - sLabelCacheAt >= LABEL_CACHE_TTL_MS) {
            refreshLauncherLabelsAsync(ctx);
        }
        return cached;
    }

    private static void refreshLauncherLabelsAsync(Context ctx) {
        if (ctx == null || !sLabelRefreshing.compareAndSet(false, true)) return;
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        new Thread(() -> {
            try {
                Map<String, String> fresh = new HashMap<>();
                PackageManager pm = appCtx.getPackageManager();
                Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                    if (info.activityInfo == null) continue;
                    String pkg = info.activityInfo.packageName;
                    if (!isUsablePackage(pkg)) continue;
                    String appLabel = String.valueOf(info.loadLabel(pm));
                    if (!appLabel.isEmpty() && !fresh.containsKey(appLabel)) {
                        fresh.put(appLabel, pkg);
                    }
                }
                synchronized (CACHE_LOCK) {
                    sLabelCache = fresh;
                    sLabelCacheAt = SystemClock.elapsedRealtime();
                }
            } catch (Throwable ignored) {
            } finally {
                sLabelRefreshing.set(false);
            }
        }, "s23enh-launcher-labels").start();
    }

    private static Method findMethod(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name)) return m;
            }
            c = c.getSuperclass();
        }
        return null;
    }

    static void dismissPopup(Object popup) {
        if (popup == null) return;
        for (String name : new String[]{"close", "dismiss"}) {
            Method m = findZeroArgMethod(popup.getClass(), name);
            if (m != null) {
                try {
                    m.setAccessible(true);
                    m.invoke(popup);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Method findZeroArgMethod(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 0) return m;
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static void addAction(ViewGroup container, Context ctx, String pkg, Object popup) {
        if (popup == null) return;
        for (int i = 0; i < container.getChildCount(); i++) {
            View existing = container.getChildAt(i);
            if (TAG_VIEW.equals(existing.getTag())) {
                existing.setOnClickListener(v -> {
                    dismissPopup(popup);
                    AppInfoShareHook.shareApk(ctx, pkg);
                });
                return;
            }
        }
        try {
            Class<?> layoutClass = Class.forName("com.honeyspace.ui.common.R$layout",
                    false, popup.getClass().getClassLoader());
            int layoutId = layoutClass.getField("global_option_item").getInt(null);
            Method inflate = findMethod(popup.getClass(), "inflateAndAdd");
            if (inflate == null) return;
            inflate.setAccessible(true);
            View item = (View) inflate.invoke(popup, layoutId, container);
            item.setTag(TAG_VIEW);

            int labelId = ctx.getResources().getIdentifier(
                    "global_option_label", "id", LAUNCHER_PKG);
            View labelView = item.findViewById(labelId);
            if (labelView instanceof TextView) {
                ((TextView) labelView).setText(AppInfoShareHook.shareLabel(ctx));
            }
            int iconId = ctx.getResources().getIdentifier(
                    "global_option_icon", "id", LAUNCHER_PKG);
            View iconView = item.findViewById(iconId);
            if (iconView instanceof ImageView) {
                Drawable icon = AppInfoShareHook.shareIcon(ctx);
                if (icon != null) {
                    ((ImageView) iconView).setImageDrawable(icon);
                }
            }
            item.setOnClickListener(v -> {
                dismissPopup(popup);
                AppInfoShareHook.shareApk(ctx, pkg);
            });
            Log.i(TAG, "Added launcher Share APK action for " + pkg);
        } catch (Throwable t) {
            Log.w(TAG, "Launcher inflate action failed: " + t);
        }
    }
}
