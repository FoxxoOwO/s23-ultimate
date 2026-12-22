package com.s23.enhancements;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;

/** Adds a "Share APK" row at the bottom of Android Settings -> Apps -> <app> -> App details.
 *
 * The row is created with the Settings app's own Preference classes, while the APK bytes and
 * content URIs come from our ContentProvider (which owns the FileProvider and cache directory).
 */
public final class AppInfoShareHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.SYSTEM_SHARE_APK;
    private static final String KEY = "s23enh_share_apk";
    private static volatile String sPackage;
    private static volatile java.lang.ref.WeakReference<Object> sFallbackRow =
            new java.lang.ref.WeakReference<>(null);

    private AppInfoShareHook() {
    }

    public static boolean isEnabled(Context ctx) {
        if (ctx == null) return true;
        try {
            return Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PREF, 1) != 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> fragment = cl.loadClass(
                    "com.android.settings.applications.appinfo.AppInfoDashboardFragment");
            entry.hookAllMethods(fragment, "onCreatePreferences", chain -> {
                Object result = chain.proceed();
                try {
                    addRow(chain.getThisObject());
                } catch (Throwable t) {
                    Log.w(TAG, "AppInfo share row failed: " + t, t);
                }
                return result;
            });
            entry.hookAllMethods(fragment, "onResume", chain -> {
                Object result = chain.proceed();
                try {
                    Object frag = chain.getThisObject();
                    Context ctx = (Context) frag.getClass().getMethod("getContext").invoke(frag);
                    if (!isEnabled(ctx)) return result;
                    String pkg = stringField(frag, "mPackageName");
                    if (pkg != null && !pkg.isEmpty()) {
                        sPackage = pkg;
                    } else {
                        pkg = sPackage;
                    }
                    if (pkg == null || pkg.isEmpty()) return result;
                    Object screen = frag.getClass().getMethod("getPreferenceScreen").invoke(frag);
                    if (screen != null) {
                        sFallbackRow = new java.lang.ref.WeakReference<>(screen.getClass()
                                .getMethod("findPreference", CharSequence.class)
                                .invoke(screen, KEY));
                    }
                    Object activity = frag.getClass().getMethod("getActivity").invoke(frag);
                    if (activity instanceof android.app.Activity) {
                        addNavItem((android.app.Activity) activity, pkg);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "onResume share injection failed: " + t);
                }
                return result;
            });
            Log.i(TAG, "Hooked AppInfoDashboardFragment for APK sharing");
        } catch (Throwable t) {
            Log.w(TAG, "AppInfo share hook failed: " + t);
        }

        // Put the button directly into the row that holds Open / Uninstall / Force stop.
        try {
            Class<?> layoutPref = cl.loadClass("com.android.settingslib.widget.LayoutPreference");
            entry.hookAllMethods(layoutPref, "onBindViewHolder", chain -> {
                Object result = chain.proceed();
                try {
                    Object holder = chain.getArg(0);
                    View view = (View) holder.getClass().getField("itemView").get(holder);
                    Context ctx = (Context) chain.getThisObject().getClass()
                            .getMethod("getContext").invoke(chain.getThisObject());
                    if (!isEnabled(ctx)) return result;
                    String pkg = sPackage;
                    if (view != null && ctx != null && pkg != null
                            && injectButton(view, ctx, pkg)) {
                        hideFallback();
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
            Log.i(TAG, "Hooked LayoutPreference for inline Share button");
        } catch (Throwable t) {
            Log.w(TAG, "LayoutPreference share hook failed: " + t);
        }
    }

    private static void addRow(Object fragment) throws Exception {
        Context ctx = (Context) fragment.getClass().getMethod("getContext").invoke(fragment);
        if (!isEnabled(ctx)) return;
        Object screen = fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment);
        if (ctx == null || screen == null) return;
        String pkg = stringField(fragment, "mPackageName");
        if (pkg == null || pkg.isEmpty()) return;

        // Use the Settings app's own loader: our module also ships SESL androidx.preference.
        ClassLoader settingsCl = screen.getClass().getClassLoader();
        Class<?> prefCls = Class.forName("androidx.preference.Preference", true, settingsCl);
        if (screen.getClass().getMethod("findPreference", CharSequence.class)
                .invoke(screen, KEY) != null) return;

        Object pref = prefCls.getConstructor(Context.class).newInstance(ctx);
        prefCls.getMethod("setKey", String.class).invoke(pref, KEY);
        prefCls.getMethod("setTitle", CharSequence.class).invoke(pref, shareLabel(ctx));
        prefCls.getMethod("setOrder", int.class).invoke(pref, 9999);

        Class<?> listenerCls = clickListener(prefCls);
        Object listener = Proxy.newProxyInstance(listenerCls.getClassLoader(),
                new Class[]{listenerCls}, (proxy, method, args) -> {
                    if (method.getReturnType() == boolean.class
                            && method.getParameterCount() == 1) {
                        share(ctx, pkg);
                        return Boolean.TRUE;
                    }
                    return null;
                });
        prefCls.getMethod("setOnPreferenceClickListener", listenerCls).invoke(pref, listener);
        screen.getClass().getMethod("addPreference", prefCls).invoke(screen, pref);
        sPackage = pkg;
        sFallbackRow = new java.lang.ref.WeakReference<>(pref);
        Log.i(TAG, "Added Share APK row for " + pkg);
    }

    /** Samsung R8-renames Preference$OnPreferenceClickListener (e.g. to Preference$a), so find
     * the listener interface by its onPreferenceClick(Preference):boolean shape. */
    private static final int NAV_ID = 0x53534852;

    /** Open / Uninstall / Force stop live in a BottomNavigationView, not in the preference list.
     * Insert Share as the second item so the order is Open | Share | Uninstall | (Archive). */
    private static void addNavItem(android.app.Activity activity, String pkg) {
        if (!isEnabled(activity) || pkg == null || pkg.isEmpty()) return;
        View decor = activity.getWindow().getDecorView();
        View nav = findNav(decor);
        if (nav == null) {
            Log.w(TAG, "Bottom navigation view not found");
            return;
        }
        try {
            java.lang.reflect.Field menuField = findField(nav.getClass(), "menu");
            if (menuField == null) throw new NoSuchMethodException("menu field");
            menuField.setAccessible(true);
            Object menu = menuField.get(nav);
            java.lang.reflect.Field itemsField = findField(menu.getClass(), "mItems");
            itemsField.setAccessible(true);
            java.util.List<?> menuItems = (java.util.List<?>) itemsField.get(menu);
            for (Object existing : menuItems) {
                Object id = existing.getClass().getMethod("getItemId").invoke(existing);
                if (id instanceof Integer && (Integer) id == NAV_ID) {
                    bindMenuClickListener(existing, activity, pkg);
                    hideFallback();
                    return;
                }
            }
            Object item = menu.getClass().getMethod(
                    "add", int.class, int.class, int.class, CharSequence.class)
                    .invoke(menu, 0, NAV_ID, 0, shareLabel(activity));
            // MenuBuilder sorts by order; put the new item directly after Open.
            try {
                @SuppressWarnings("unchecked")
                java.util.List<Object> items = (java.util.List<Object>) itemsField.get(menu);
                items.remove(item);
                items.add(clampNavInsertIndex(items.size()), item);
            } catch (Throwable ignored) {
            }
            try {
                item.getClass().getMethod("setShowAsAction", int.class).invoke(item, 2);
            } catch (Throwable ignored) {
            }
            // Keep the item out of the overflow submenu - it is shown directly in the bar.
            try {
                java.lang.reflect.Field nonAction = findField(menu.getClass(), "mNonActionItems");
                if (nonAction != null) {
                    nonAction.setAccessible(true);
                    java.util.List<?> list = (java.util.List<?>) nonAction.get(menu);
                    if (list != null) list.remove(item);
                }
            } catch (Throwable ignored) {
            }
            try {
                Drawable icon = shareIcon(activity);
                if (icon != null) {
                    item.getClass().getMethod("setIcon", Drawable.class)
                            .invoke(item, icon);
                }
            } catch (Throwable ignored) {
            }
            bindMenuClickListener(item, activity, pkg);
            try {
                java.lang.reflect.Field menuViewField = findField(nav.getClass(), "menuView");
                menuViewField.setAccessible(true);
                Object menuView = menuViewField.get(nav);
                java.lang.reflect.Field maxCount = findField(menuView.getClass(), "mMaxItemCount");
                if (maxCount != null) {
                    maxCount.setAccessible(true);
                    maxCount.setInt(menuView, 5);
                    java.lang.reflect.Field collapsed = findField(menuView.getClass(), "collapsedMaxItemCount");
                    if (collapsed != null) {
                        collapsed.setAccessible(true);
                        collapsed.setInt(menuView, 5);
                    }
                    Log.i(TAG, "Navigation maxItemCount=5");
                } else {
                    Log.w(TAG, "Navigation maxItemCount field not found");
                }
                for (String name : new String[]{"mVisibleItemCount", "mViewVisibleItemCount"}) {
                    java.lang.reflect.Field f = findField(menuView.getClass(), name);
                    if (f != null) {
                        f.setAccessible(true);
                        f.setInt(menuView, 5);
                    }
                }
                java.lang.reflect.Method update = findMethod(menuView.getClass(), "update");
                if (update != null) {
                    update.setAccessible(true);
                    update.invoke(menuView);
                }
            } catch (Throwable ignored) {
            }
            hideFallback();
            Log.i(TAG, "Added Share APK to app details navigation bar");
        } catch (Throwable t) {
            Log.w(TAG, "Nav share item failed: " + t);
        }
    }

    static int clampNavInsertIndex(int size) {
        return size <= 0 ? 0 : 1;
    }

    private static void bindMenuClickListener(Object item, android.app.Activity activity, String pkg)
            throws Exception {
        Class<?> listenerCls = Class.forName("android.view.MenuItem$OnMenuItemClickListener",
                false, MenuItem.class.getClassLoader());
        Object listener = Proxy.newProxyInstance(listenerCls.getClassLoader(),
                new Class[]{listenerCls}, (proxy, method, args) -> {
                    if ("onMenuItemClick".equals(method.getName())) {
                        share(activity, pkg);
                        return Boolean.TRUE;
                    }
                    return Boolean.FALSE;
                });
        item.getClass().getMethod("setOnMenuItemClickListener", listenerCls)
                .invoke(item, listener);
    }

    private static java.lang.reflect.Field findField(Class<?> type, String name) {
        return HookEntry.findField(type, name);
    }

    private static java.lang.reflect.Method findMethod(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 0) return m;
            }
            c = c.getSuperclass();
        }
        for (java.lang.reflect.Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 0) return m;
        }
        return null;
    }

    private static View findNav(View view) {
        if (view instanceof ViewGroup) {
            String name = view.getClass().getName();
            if (name.contains("BottomNavigation") || name.contains("NavigationBar")) return view;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findNav(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean injectButton(View root, Context ctx, String pkg) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup row = findButtonRow((ViewGroup) root);
        if (row == null) return false;
        for (int i = 0; i < row.getChildCount(); i++) {
            View existing = row.getChildAt(i);
            if ("s23enh_share_button".equals(existing.getTag())) {
                existing.setOnClickListener(v -> share(ctx, pkg));
                return true;
            }
        }
        Button button = new Button(ctx);
        button.setText(shareLabel(ctx));
        button.setTag("s23enh_share_button");
        button.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        button.setOnClickListener(v -> share(ctx, pkg));
        // Open | Share APK | Uninstall | Force stop
        row.addView(button, 1);
        Log.i(TAG, "Inlined Share button for " + pkg);
        return true;
    }

    private static ViewGroup findButtonRow(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) child;
                if (row.getOrientation() == LinearLayout.HORIZONTAL
                        && row.getChildCount() >= 3 && row.getChildCount() <= 4) {
                    boolean allButtons = true;
                    for (int j = 0; j < row.getChildCount(); j++) {
                        View c = row.getChildAt(j);
                        if (!(c instanceof android.widget.TextView) || !c.isClickable()) {
                            allButtons = false;
                            break;
                        }
                    }
                    if (allButtons) return row;
                }
            }
            if (child instanceof ViewGroup) {
                ViewGroup found = findButtonRow((ViewGroup) child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void hideFallback() {
        Object pref = sFallbackRow.get();
        if (pref == null) return;
        try {
            pref.getClass().getMethod("setVisible", boolean.class).invoke(pref, false);
        } catch (Throwable ignored) {
        }
    }

    private static Class<?> clickListener(Class<?> prefCls) throws Exception {
        for (Class<?> candidate : prefCls.getDeclaredClasses()) {
            if (!candidate.isInterface()) continue;
            for (Method method : candidate.getDeclaredMethods()) {
                if (method.getReturnType() == boolean.class
                        && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isAssignableFrom(prefCls)) {
                    return candidate;
                }
            }
        }
        ClassLoader cl = prefCls.getClassLoader();
        for (String name : new String[]{"androidx.preference.Preference$OnPreferenceClickListener",
                "androidx.preference.Preference$a"}) {
            try {
                return Class.forName(name, false, cl);
            } catch (Throwable ignored) {
            }
        }
        throw new ClassNotFoundException("Preference click listener");
    }

    private static String stringField(Object object, String name) throws Exception {
        Class<?> c = object.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return (String) f.get(object);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    static String shareLabel(Context ctx) {
        return HookEntry.isCzech(ctx) ? "Sdílet" : "Share";
    }

    static Drawable shareIcon(Context ctx) {
        try {
            Context ours = ctx.createPackageContext("com.s23.enhancements", 0);
            int id = ours.getResources().getIdentifier(
                    "ic_share", "drawable", "com.s23.enhancements");
            return ours.getDrawable(id != 0 ? id : R.drawable.ic_share);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Used by the launcher long-press hook as well. */
    public static void shareApk(Context ctx, String pkg) {
        share(ctx, pkg);
    }

    private static void share(Context ctx, String pkg) {
        Context rawApp = ctx.getApplicationContext();
        final Context appCtx = rawApp != null ? rawApp : ctx;
        Handler main = new Handler(Looper.getMainLooper());
        String shareFailed = HookEntry.isCzech(appCtx) ? "Sdílení APK selhalo" : "APK share failed";
        String prepareFailed = HookEntry.isCzech(appCtx)
                ? "Příprava APK selhala" : "APK prepare failed";
        String title = shareLabel(appCtx);
        // The provider copies every split of the APK (tens of MB). Doing that on the caller's
        // UI thread froze Settings/launcher long enough to risk an ANR, so prepare off-thread.
        new Thread(() -> {
            final ArrayList<String> values;
            final String mime;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                Bundle result = appCtx.getContentResolver().call(LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_SHARE_APK, null, extras);
                values = result == null ? null
                        : result.getStringArrayList(LocalSummaryProvider.RES_URIS);
                String resMime = result == null ? null
                        : result.getString(LocalSummaryProvider.RES_MIME);
                mime = (resMime == null || resMime.isEmpty())
                        ? LocalSummaryProvider.MIME_APK
                        : resMime;
            } catch (Throwable t) {
                Log.w(TAG, "APK share failed: " + t);
                main.post(() -> Toast.makeText(appCtx, shareFailed, Toast.LENGTH_SHORT).show());
                return;
            }
            if (values == null || values.isEmpty()) {
                main.post(() -> Toast.makeText(appCtx, prepareFailed, Toast.LENGTH_SHORT).show());
                return;
            }
            Uri uri = Uri.parse(values.get(0));
            ClipData clip = ClipData.newRawUri(title, uri);
            Intent intent = new Intent(Intent.ACTION_SEND)
                    .putExtra(Intent.EXTRA_STREAM, uri);
            intent.setClipData(clip);
            intent.setType(mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            final Intent chooser = Intent.createChooser(intent, title);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            main.post(() -> {
                try {
                    appCtx.startActivity(chooser);
                } catch (Throwable t) {
                    Log.w(TAG, "APK share failed: " + t);
                    Toast.makeText(appCtx, shareFailed, Toast.LENGTH_SHORT).show();
                }
            });
        }, "s23enh-apk-share").start();
    }
}
