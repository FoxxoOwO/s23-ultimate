package com.s23.enhancements;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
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
    private static final String KEY = "s23enh_share_apk";
    private static volatile String sPackage;
    private static volatile Object sFallbackRow;

    private AppInfoShareHook() {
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
                    Object activity = chain.getThisObject().getClass().getMethod("getActivity").invoke(chain.getThisObject());
                    if (activity instanceof android.app.Activity) {
                        addNavItem((android.app.Activity) activity);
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
        prefCls.getMethod("setTitle", CharSequence.class).invoke(pref, label(ctx));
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
        sFallbackRow = pref;
        Log.i(TAG, "Added Share APK row for " + pkg);
    }

    /** Samsung R8-renames Preference$OnPreferenceClickListener (e.g. to Preference$a), so find
     * the listener interface by its onPreferenceClick(Preference):boolean shape. */
    private static final int NAV_ID = 0x53534852;

    /** Open / Uninstall / Force stop live in a BottomNavigationView, not in the preference list.
     * Insert Share as the second item so the order is Open | Share | Uninstall | (Archive). */
    private static void addNavItem(android.app.Activity activity) {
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
                    hideFallback();
                    return;
                }
            }
            Object item = menu.getClass().getMethod(
                    "add", int.class, int.class, int.class, CharSequence.class)
                    .invoke(menu, 0, NAV_ID, 0, label(activity));
            // MenuBuilder sorts by order; put the new item directly after Open.
            try {
                java.util.List<Object> items = (java.util.List<Object>) itemsField.get(menu);
                items.remove(item);
                items.add(1, item);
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
                Context ours = activity.createPackageContext("com.s23.enhancements", 0);
                android.graphics.drawable.Drawable icon = ours.getDrawable(R.drawable.ic_share);
                item.getClass().getMethod("setIcon", android.graphics.drawable.Drawable.class)
                        .invoke(item, icon);
            } catch (Throwable ignored) {
            }
            Class<?> listenerCls = Class.forName("android.view.MenuItem$OnMenuItemClickListener",
                    false, MenuItem.class.getClassLoader());
            Object listener = Proxy.newProxyInstance(listenerCls.getClassLoader(),
                    new Class[]{listenerCls}, (proxy, method, args) -> {
                        if ("onMenuItemClick".equals(method.getName())) {
                            share(activity, sPackage);
                            return Boolean.TRUE;
                        }
                        return Boolean.FALSE;
                    });
            item.getClass().getMethod("setOnMenuItemClickListener", listenerCls)
                    .invoke(item, listener);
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
            if ("s23enh_share_button".equals(row.getChildAt(i).getTag())) return true;
        }
        Button button = new Button(ctx);
        button.setText(label(ctx));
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
        Object pref = sFallbackRow;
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

    private static String label(Context ctx) {
        try {
            Context ours = ctx.createPackageContext("com.s23.enhancements", 0);
            return ours.getString(R.string.title_share_apk);
        } catch (Throwable t) {
            return "Share APK";
        }
    }

    /** Used by the launcher long-press hook as well. */
    public static void shareApk(Context ctx, String pkg) {
        share(ctx, pkg);
    }

    private static void share(Context ctx, String pkg) {
        Handler main = new Handler(Looper.getMainLooper());
        // The provider copies every split of the APK (tens of MB). Doing that on the caller's
        // UI thread froze Settings/launcher long enough to risk an ANR, so prepare off-thread.
        new Thread(() -> {
            final ArrayList<String> values;
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_PACKAGE, pkg);
                Bundle result = ctx.getContentResolver().call(LocalSummaryProvider.URI,
                        LocalSummaryProvider.METHOD_SHARE_APK, null, extras);
                values = result == null ? null
                        : result.getStringArrayList(LocalSummaryProvider.RES_URIS);
            } catch (Throwable t) {
                Log.w(TAG, "APK share failed: " + t);
                main.post(() -> Toast.makeText(ctx, "APK share failed", Toast.LENGTH_SHORT).show());
                return;
            }
            if (values == null || values.isEmpty()) {
                main.post(() -> Toast.makeText(ctx, "APK prepare failed", Toast.LENGTH_SHORT).show());
                return;
            }
            Intent intent;
            if (values.size() == 1) {
                intent = new Intent(Intent.ACTION_SEND)
                        .putExtra(Intent.EXTRA_STREAM, Uri.parse(values.get(0)));
            } else {
                ArrayList<Uri> uris = new ArrayList<>();
                for (String value : values) uris.add(Uri.parse(value));
                intent = new Intent(Intent.ACTION_SEND_MULTIPLE)
                        .putExtra(Intent.EXTRA_STREAM, uris);
            }
            intent.setType("application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            final Intent chooser = Intent.createChooser(intent, label(ctx));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            main.post(() -> {
                try {
                    ctx.startActivity(chooser);
                } catch (Throwable t) {
                    Log.w(TAG, "APK share failed: " + t);
                    Toast.makeText(ctx, "APK share failed", Toast.LENGTH_SHORT).show();
                }
            });
        }, "s23enh-apk-share").start();
    }
}
