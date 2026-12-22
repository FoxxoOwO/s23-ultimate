package com.s23.enhancements;

import android.content.ComponentName;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;

/**
 * Forces app-theme placeholder snapshots in Recents for App Lock protected packages when
 * {@link PrefKeys#APPLOCK_HIDE_RECENTS} is enabled, preventing sensitive previews from leaking.
 */
final class AppLockRecentsHook {

    private static final String TAG = "S23Enhancer";
    private static final int SNAPSHOT_MODE_APP_THEME = 1;

    private static boolean sInstalled;
    private static volatile String sLastCsv;
    private static volatile Set<String> sCachedLocked = java.util.Collections.emptySet();

    private AppLockRecentsHook() {
    }

    static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;

        for (String clsName : new String[]{
                "com.android.server.wm.TaskSnapshotController",
                "com.android.server.wm.AbsAppSnapshotController"
        }) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                entry.hookAllMethods(cls, "getSnapshotMode", chain -> {
                    if (isLockedTarget(entry, firstArg(chain.getArgs()))) {
                        return SNAPSHOT_MODE_APP_THEME;
                    }
                    return chain.proceed();
                });
                Log.i(TAG, "Hooked " + clsName + "#getSnapshotMode for App Lock Recents privacy");
            } catch (Throwable ignored) {
            }
        }

        try {
            Class<?> arCls = cl.loadClass("com.android.server.wm.ActivityRecord");
            entry.hookAllMethods(arCls, "shouldUseAppThemeSnapshot", chain -> {
                if (isLockedTarget(entry, chain.getThisObject())) {
                    return Boolean.TRUE;
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked ActivityRecord#shouldUseAppThemeSnapshot for App Lock Recents privacy");
        } catch (Throwable ignored) {
        }
    }

    private static Object firstArg(java.util.List<Object> args) {
        return args.isEmpty() ? null : args.get(0);
    }

    private static boolean isLockedTarget(HookEntry entry, Object target) {
        if (target == null
                || !entry.isPref(PrefKeys.APPLOCK_ENABLED, false)
                || !entry.isPref(PrefKeys.APPLOCK_HIDE_RECENTS, false)) {
            return false;
        }
        String pkg = extractPackageName(target);
        if (pkg == null || pkg.isEmpty()) return false;
        return lockedPackages(entry).contains(pkg);
    }

    private static Set<String> lockedPackages(HookEntry entry) {
        String csv = entry.getStringPref(PrefKeys.APPLOCK_PACKAGES, "");
        String cur = csv == null ? "" : csv;
        if (!cur.equals(sLastCsv)) {
            sCachedLocked = AppLockPolicy.parsePackages(cur);
            sLastCsv = cur;
        }
        return sCachedLocked;
    }

    static String extractPackageName(Object obj) {
        if (obj == null) return null;
        // Check top-running Activity first so a locked Activity embedded in an unlocked host Task
        // cannot inherit the host's realActivity package name and leak a Recents snapshot.
        for (String methodName : new String[]{"getTopMostActivity", "topRunningActivity"}) {
            try {
                Method m = HookEntry.findMethod(obj.getClass(), methodName);
                if (m == null) continue;
                Object inner = m.invoke(obj);
                if (inner != null && inner != obj) {
                    String innerPkg = readPackageFromFields(inner);
                    if (innerPkg != null) return innerPkg;
                }
            } catch (Throwable ignored) {
            }
        }
        return readPackageFromFields(obj);
    }

    private static String readPackageFromFields(Object obj) {
        for (String name : new String[]{"realActivity", "origActivity", "mActivityComponent", "packageName"}) {
            try {
                Field f = HookEntry.findField(obj.getClass(), name);
                if (f == null) continue;
                Object val = f.get(obj);
                if (val instanceof ComponentName) {
                    String pkg = ((ComponentName) val).getPackageName();
                    if (pkg != null && !pkg.isEmpty()) return pkg;
                } else if (val instanceof String) {
                    String pkg = (String) val;
                    if (!pkg.isEmpty()) return pkg;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
