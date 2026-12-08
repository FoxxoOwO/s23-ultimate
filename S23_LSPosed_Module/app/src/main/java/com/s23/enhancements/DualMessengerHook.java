package com.s23.enhancements;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Allows any installed launchable application to appear in Samsung Dual Messenger instead of
 * limiting it to Samsung's hardcoded messenger allowlist.
 *
 * Installed in both {@code system_server} ({@code DualAppManagerService#getAllWhitelistedPackages})
 * and {@code com.samsung.android.da.daagent} ({@code SemDualAppManager#getAllWhitelistedPackages})
 * so enabling it works immediately on Dual Messenger restart and system-wide after a reboot.
 */
public final class DualMessengerHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.SYSTEM_DUAL_MESSENGER_ALL_APPS;

    private static final int FIRST_APPLICATION_UID = 10000;
    private static final long CACHE_TTL_MS = 3000L;

    /**
     * Packages cloned internally by DualAppManagerService or core system/UI packages that
     * should not be offered as user-cloneable apps in Dual Messenger.
     */
    private static final Set<String> EXCLUDED_PACKAGES = new HashSet<>(Arrays.asList(
            "android",
            "android.auto_generated_rro_product__",
            "com.sec.android.provider.badge",
            "com.android.chrome",
            "com.android.credentialmanager",
            "com.android.providers.downloads",
            "com.facebook.appmanager",
            "com.google.android.overlay.gmsconfig.geotz",
            "com.google.android.overlay.modules.modulemetadata.forframework",
            "com.google.android.overlay.modules.permissioncontroller",
            "com.google.android.overlay.modules.permissioncontroller.forframework",
            "com.google.android.packageinstaller",
            "com.google.android.gms",
            "com.google.android.permissioncontroller",
            "com.samsung.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.google.android.apps.restore",
            "com.google.android.gsf",
            "com.android.intentresolver",
            "com.android.keychain",
            "com.android.nfc",
            "com.samsung.android.packageinstaller",
            "com.android.phone",
            "com.android.settings",
            "com.android.providers.settings",
            "com.android.server.telecom",
            "com.google.android.webview",
            "com.samsung.android.da.daagent",
            "com.android.systemui",
            "com.sec.android.app.launcher",
            "com.s23.enhancements"
    ));

    private static volatile String[] sCached;
    private static volatile long sCachedAtMs;
    private static final AtomicBoolean sLoggedSystemServer = new AtomicBoolean(false);
    private static final AtomicBoolean sLoggedDaAgent = new AtomicBoolean(false);

    private DualMessengerHook() {
    }

    static boolean isCandidatePackage(String pkg, int uid, boolean enabled) {
        if (pkg == null || pkg.isEmpty() || !enabled || uid < FIRST_APPLICATION_UID) {
            return false;
        }
        return !EXCLUDED_PACKAGES.contains(pkg);
    }

    static String[] mergeWhitelists(
            String[] base,
            Collection<String> installedDual,
            Collection<String> extraLaunchable) {
        Set<String> merged = new LinkedHashSet<>();
        if (base != null) {
            for (String pkg : base) {
                if (pkg != null && !pkg.isEmpty()) {
                    merged.add(pkg);
                }
            }
        }
        if (installedDual != null) {
            for (String pkg : installedDual) {
                if (pkg != null && !pkg.isEmpty()) {
                    merged.add(pkg);
                }
            }
        }
        if (extraLaunchable != null && !extraLaunchable.isEmpty()) {
            List<String> sorted = new ArrayList<>(extraLaunchable.size());
            for (String pkg : extraLaunchable) {
                if (pkg != null && !pkg.isEmpty()) {
                    sorted.add(pkg);
                }
            }
            Collections.sort(sorted, String.CASE_INSENSITIVE_ORDER);
            merged.addAll(sorted);
        }
        return merged.toArray(new String[0]);
    }

    public static void installInSystemServer(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> svcClass = cl.loadClass("com.android.server.DualAppManagerService");
            int hooked = 0;
            for (Method m : svcClass.getDeclaredMethods()) {
                if (!"getAllWhitelistedPackages".equals(m.getName()) || m.getParameterCount() != 0) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object orig = chain.proceed();
                    long token = Binder.clearCallingIdentity();
                    try {
                        if (!entry.isPref(PREF, false)) {
                            return orig;
                        }
                        long now = SystemClock.elapsedRealtime();
                        String[] cached = sCached;
                        if (cached != null && now - sCachedAtMs < CACHE_TTL_MS) {
                            return cached;
                        }
                        Context ctx = getStaticField(svcClass, "mContext", Context.class);
                        if (ctx == null) {
                            ctx = entry.appContext();
                        }
                        if (ctx == null) {
                            return orig;
                        }
                        Collection<String> installedDual = readInstalledDualKeys(svcClass);
                        Collection<String> extra = queryLaunchablePackages(ctx, true);
                        if (extra.isEmpty() && installedDual.isEmpty()) {
                            return orig;
                        }
                        String[] base = orig instanceof String[] ? (String[]) orig : null;
                        String[] merged = mergeWhitelists(base, installedDual, extra);
                        sCached = merged;
                        sCachedAtMs = now;
                        if (sLoggedSystemServer.compareAndSet(false, true)) {
                            Log.i(TAG, "DualMessengerHook active in system_server: total="
                                    + merged.length + " extra=" + extra.size());
                        }
                        return merged;
                    } catch (Throwable t) {
                        Log.w(TAG, "DualMessengerHook system_server error: " + t.getMessage());
                        return orig;
                    } finally {
                        Binder.restoreCallingIdentity(token);
                    }
                });
                hooked++;
            }
            Log.i(TAG, "Hooked DualAppManagerService#getAllWhitelistedPackages (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook DualAppManagerService: " + t.getMessage());
        }
    }

    public static void installInDaAgent(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> mgrClass = cl.loadClass("com.samsung.android.app.SemDualAppManager");
            int hooked = 0;
            for (Method m : mgrClass.getDeclaredMethods()) {
                if (!"getAllWhitelistedPackages".equals(m.getName()) || m.getParameterCount() != 0) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object orig = chain.proceed();
                    try {
                        if (!entry.isPref(PREF, false)) {
                            return orig;
                        }
                        long now = SystemClock.elapsedRealtime();
                        String[] cached = sCached;
                        if (cached != null && now - sCachedAtMs < CACHE_TTL_MS) {
                            return cached;
                        }
                        Context ctx = entry.appContext();
                        if (ctx == null) {
                            return orig;
                        }
                        Collection<String> extra = queryLaunchablePackages(ctx, false);
                        if (extra.isEmpty()) {
                            return orig;
                        }
                        String[] base = orig instanceof String[] ? (String[]) orig : null;
                        String[] merged = mergeWhitelists(base, null, extra);
                        sCached = merged;
                        sCachedAtMs = now;
                        if (sLoggedDaAgent.compareAndSet(false, true)) {
                            Log.i(TAG, "DualMessengerHook active in DAAgent: total="
                                    + merged.length + " extra=" + extra.size());
                        }
                        return merged;
                    } catch (Throwable t) {
                        Log.w(TAG, "DualMessengerHook DAAgent error: " + t.getMessage());
                        return orig;
                    }
                });
                hooked++;
            }
            Log.i(TAG, "Hooked SemDualAppManager#getAllWhitelistedPackages in DAAgent ("
                    + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook SemDualAppManager in DAAgent: " + t.getMessage());
        }
    }

    private static Collection<String> readInstalledDualKeys(Class<?> svcClass) {
        Map<?, ?> map = getStaticField(svcClass, "mInstalledWhitelistedPkgMap", Map.class);
        if (map == null || map.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> keys = new ArrayList<>(map.size());
        for (Object key : map.keySet()) {
            if (key instanceof String && !((String) key).isEmpty()) {
                keys.add((String) key);
            }
        }
        return keys;
    }

    @SuppressWarnings("unchecked")
    private static List<String> queryLaunchablePackages(Context ctx, boolean ownerUserReflection) {
        PackageManager pm = ctx.getPackageManager();
        if (pm == null) {
            return Collections.emptyList();
        }
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolved = null;
        if (ownerUserReflection) {
            try {
                Method m = pm.getClass().getMethod("queryIntentActivitiesAsUser",
                        Intent.class, int.class, int.class);
                Object res = m.invoke(pm, launcher, PackageManager.MATCH_ALL, 0);
                if (res instanceof List<?>) {
                    resolved = (List<ResolveInfo>) res;
                }
            } catch (Throwable ignored) {
            }
        }
        if (resolved == null) {
            try {
                resolved = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL);
            } catch (Throwable t) {
                Log.w(TAG, "queryIntentActivities failed: " + t.getMessage());
                return Collections.emptyList();
            }
        }
        if (resolved == null || resolved.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> pkgs = new LinkedHashSet<>(resolved.size());
        for (ResolveInfo ri : resolved) {
            if (ri == null) continue;
            ActivityInfo actInfo = ri.activityInfo;
            if (actInfo == null) continue;
            ApplicationInfo appInfo = actInfo.applicationInfo;
            String pkg = actInfo.packageName;
            boolean enabled = appInfo != null && appInfo.enabled;
            int uid = appInfo != null ? appInfo.uid : -1;
            if (isCandidatePackage(pkg, uid, enabled)) {
                pkgs.add(pkg);
            }
        }
        return new ArrayList<>(pkgs);
    }

    private static <T> T getStaticField(Class<?> cls, String name, Class<T> type) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            Object val = f.get(null);
            return type.isInstance(val) ? type.cast(val) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
