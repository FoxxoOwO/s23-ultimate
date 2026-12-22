package com.s23.enhancements;

import android.content.Context;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.SigningInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LSPosed hooks targeting Android Auto ({@code com.google.android.projection.gearhead}) directly,
 * leaving {@code com.google.android.gms} untouched so Play Integrity / Google Wallet stay intact.
 *
 * <ol>
 *   <li>Installer / allowlist bypass: reports sideloaded packages as installed by Google Play.</li>
 *   <li>Keyboard unlock: clears NO_KEYBOARD flags and reports parked state inside Gearhead.</li>
 *   <li>Restriction bypass: removes tap/content limits and driving-distraction lockouts.</li>
 * </ol>
 */
public final class AndroidAutoHooks {

    private static final String TAG = "S23Enhancer";
    private static final Set<String> INSTALLED_KEYS =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final AtomicBoolean OBSERVER_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_INSTALLER = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_UX = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_SENSOR = new AtomicBoolean(false);

    private static volatile boolean sAllowAllApps;
    private static volatile boolean sUnlockKeyboard;
    private static volatile boolean sBypassRestrictions;
    private static volatile boolean sPrefsLoaded;

    private static volatile Field sSensorTypeField;
    private static volatile Field sByteValuesField;
    private static volatile Field sIntValuesField;
    private static volatile Field sFloatValuesField;
    private static volatile boolean sSensorFieldsResolved;

    private AndroidAutoHooks() {
    }

    public static boolean install(HookEntry entry, ClassLoader cl, String processKey) {
        String key = processKey != null ? processKey : AndroidAutoPolicy.TARGET_PACKAGE;
        if (!INSTALLED_KEYS.add(key)) return true;

        ensurePrefs(entry);
        int hooked = 0;

        hooked += installInstallerBypass(entry);
        hooked += installUxRestrictionsBypass(entry, cl);
        hooked += installConstraintManagerBypass(entry, cl);
        hooked += installCarSensorBypass(entry, cl);

        Log.i(TAG, "AndroidAutoHooks installed in " + key + " (groups=" + hooked + ")");
        return hooked > 0;
    }

    private static void ensurePrefs(HookEntry entry) {
        Context ctx = entry.appContext();
        if (ctx != null && OBSERVER_REGISTERED.compareAndSet(false, true)) {
            if (!refreshPrefs(ctx)) {
                OBSERVER_REGISTERED.set(false);
                return;
            }
            Handler handler = new Handler(Looper.getMainLooper());
            ContentObserver observer = new ContentObserver(handler) {
                @Override
                public void onChange(boolean selfChange) {
                    refreshPrefs(ctx);
                }
            };
            String[] keys = {
                    AndroidAutoPolicy.PREF_ALLOW_ALL_APPS,
                    AndroidAutoPolicy.PREF_UNLOCK_KEYBOARD,
                    AndroidAutoPolicy.PREF_BYPASS_RESTRICTIONS
            };
            long token = Binder.clearCallingIdentity();
            try {
                for (String k : keys) {
                    Uri uri = Settings.Global.getUriFor(SettingsMirror.PREFIX + k);
                    if (uri != null) {
                        ctx.getContentResolver().registerContentObserver(uri, false, observer);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "AndroidAutoHooks observer registration failed: " + t);
                OBSERVER_REGISTERED.set(false);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        } else if (!sPrefsLoaded && ctx != null) {
            refreshPrefs(ctx);
        }
    }

    private static boolean refreshPrefs(Context ctx) {
        long token = Binder.clearCallingIdentity();
        try {
            boolean a = readBool(ctx, AndroidAutoPolicy.PREF_ALLOW_ALL_APPS);
            boolean u = readBool(ctx, AndroidAutoPolicy.PREF_UNLOCK_KEYBOARD);
            boolean b = readBool(ctx, AndroidAutoPolicy.PREF_BYPASS_RESTRICTIONS);
            sAllowAllApps = a;
            sUnlockKeyboard = u;
            sBypassRestrictions = b;
            sPrefsLoaded = true;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AndroidAutoHooks refreshPrefs failed: " + t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean readBool(Context ctx, String key) {
        return Settings.Global.getInt(
                ctx.getContentResolver(), SettingsMirror.PREFIX + key, 0) != 0;
    }

    private static boolean allowAllApps(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded
                ? sAllowAllApps
                : entry.isPref(AndroidAutoPolicy.PREF_ALLOW_ALL_APPS, false);
    }

    private static boolean unlockKeyboard(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded
                ? sUnlockKeyboard
                : entry.isPref(AndroidAutoPolicy.PREF_UNLOCK_KEYBOARD, false);
    }

    private static boolean bypassRestrictions(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded
                ? sBypassRestrictions
                : entry.isPref(AndroidAutoPolicy.PREF_BYPASS_RESTRICTIONS, false);
    }

    // ---------------------------------------------------------------- 1. Installer / allowlist bypass

    private static int installInstallerBypass(HookEntry entry) {
        try {
            Class<?> pmCls = Class.forName("android.app.ApplicationPackageManager");
            Method getInstaller = HookEntry.findMethod(pmCls, "getInstallerPackageName", String.class);
            if (getInstaller != null) {
                entry.hook(getInstaller).intercept(chain -> {
                    Object res = chain.proceed();
                    if (!allowAllApps(entry)) return res;
                    String pkg = chain.getArgs().size() > 0 && chain.getArg(0) instanceof String
                            ? (String) chain.getArg(0) : null;
                    String current = res instanceof String ? (String) res : null;
                    if (AndroidAutoPolicy.shouldSpoofInstaller(current, pkg)) {
                        if (LOGGED_INSTALLER.compareAndSet(false, true)) {
                            Log.i(TAG, "AndroidAutoHooks: spoofing installer for " + pkg);
                        }
                        return AndroidAutoPolicy.PLAY_STORE_PACKAGE;
                    }
                    return res;
                });
            }

            Method getSourceInfo = HookEntry.findMethod(pmCls, "getInstallSourceInfo", String.class);
            if (getSourceInfo != null) {
                entry.hook(getSourceInfo).intercept(chain -> {
                    Object res = chain.proceed();
                    if (!allowAllApps(entry) || !(res instanceof InstallSourceInfo)) return res;
                    String pkg = chain.getArgs().size() > 0 && chain.getArg(0) instanceof String
                            ? (String) chain.getArg(0) : null;
                    InstallSourceInfo info = (InstallSourceInfo) res;
                    if (!AndroidAutoPolicy.shouldSpoofInstaller(info.getInstallingPackageName(), pkg)) {
                        return res;
                    }
                    InstallSourceInfo spoofed = spoofInstallSourceInfo(info);
                    return spoofed != null ? spoofed : res;
                });
            }
            return 1;
        } catch (Throwable t) {
            Log.w(TAG, "AndroidAutoHooks installer bypass failed: " + t);
            return 0;
        }
    }

    private static InstallSourceInfo spoofInstallSourceInfo(InstallSourceInfo orig) {
        String store = AndroidAutoPolicy.PLAY_STORE_PACKAGE;
        SigningInfo signing = orig.getInitiatingPackageSigningInfo();
        String originating = orig.getOriginatingPackageName();
        int source = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? PackageInstaller.PACKAGE_SOURCE_STORE : 0;

        for (Constructor<?> ctor : InstallSourceInfo.class.getDeclaredConstructors()) {
            try {
                Class<?>[] p = ctor.getParameterTypes();
                ctor.setAccessible(true);
                if (p.length == 5
                        && p[0] == String.class
                        && p[1] == SigningInfo.class
                        && p[2] == String.class
                        && p[3] == String.class
                        && p[4] == int.class) {
                    return (InstallSourceInfo) ctor.newInstance(store, signing, originating, store, source);
                }
                if (p.length == 4
                        && p[0] == String.class
                        && p[1] == SigningInfo.class
                        && p[2] == String.class
                        && p[3] == String.class) {
                    return (InstallSourceInfo) ctor.newInstance(store, signing, originating, store);
                }
                if (p.length == 6
                        && p[0] == String.class
                        && p[1] == SigningInfo.class
                        && p[2] == String.class
                        && p[3] == String.class
                        && p[4] == String.class
                        && p[5] == int.class) {
                    return (InstallSourceInfo) ctor.newInstance(
                            store, signing, originating, store, null, source);
                }
            } catch (Throwable ignored) {
            }
        }

        // Fallback: mutate backing fields directly if platform constructor signature changed.
        try {
            setStringField(orig, "mInitiatingPackageName", store);
            setStringField(orig, "mInstallingPackageName", store);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Field f = InstallSourceInfo.class.getDeclaredField("mPackageSource");
                f.setAccessible(true);
                f.setInt(orig, source);
            }
            return orig;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setStringField(Object target, String name, String value) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 2 & 3. UX restrictions & tap limit

    private static int installUxRestrictionsBypass(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> uxCls = cl.loadClass("android.car.drivingstate.CarUxRestrictions");
            entry.hookAllMethods(uxCls, "isRequiresDistractionOptimization", chain -> {
                if (unlockKeyboard(entry) || bypassRestrictions(entry)) {
                    if (LOGGED_UX.compareAndSet(false, true)) {
                        Log.i(TAG, "AndroidAutoHooks: bypassing CarUxRestrictions");
                    }
                    return Boolean.FALSE;
                }
                return chain.proceed();
            });
            entry.hookAllMethods(uxCls, "getActiveRestrictions", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)) return res;
                return AndroidAutoPolicy.filterUxRestrictions(
                        (Integer) res, unlockKeyboard(entry), bypassRestrictions(entry));
            });
            entry.hookAllMethods(uxCls, "getMaxRestrictedStringLength", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)) return res;
                return AndroidAutoPolicy.filterContentLimit((Integer) res, bypassRestrictions(entry));
            });
            entry.hookAllMethods(uxCls, "getMaxCumulativeContentItems", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)) return res;
                return AndroidAutoPolicy.filterContentLimit((Integer) res, bypassRestrictions(entry));
            });
            entry.hookAllMethods(uxCls, "getMaxContentDepth", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)) return res;
                return AndroidAutoPolicy.filterContentLimit((Integer) res, bypassRestrictions(entry));
            });
            return 1;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "AndroidAutoHooks CarUxRestrictions hook failed: " + t);
            return 0;
        }
    }

    private static int installConstraintManagerBypass(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> cmCls = cl.loadClass("androidx.car.app.constraints.ConstraintManager");
            entry.hookAllMethods(cmCls, "getContentLimit", chain -> {
                Object res = chain.proceed();
                if (!(res instanceof Integer)) return res;
                return AndroidAutoPolicy.filterContentLimit((Integer) res, bypassRestrictions(entry));
            });
            entry.hookAllMethods(cmCls, "isAppDrivenRefreshEnabled", chain -> {
                if (bypassRestrictions(entry)) return Boolean.TRUE;
                return chain.proceed();
            });
            return 1;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "AndroidAutoHooks ConstraintManager hook failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- CarSensorEvent parked/driving spoof

    private static int installCarSensorBypass(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> eventCls = cl.loadClass("com.google.android.gms.car.CarSensorEvent");
            resolveSensorFields(eventCls);
            int hookedCtors = 0;
            for (Constructor<?> ctor : eventCls.getDeclaredConstructors()) {
                try {
                    entry.hook(ctor).intercept(chain -> {
                        Object res = chain.proceed();
                        boolean kb = unlockKeyboard(entry);
                        boolean bypass = bypassRestrictions(entry);
                        if (kb || bypass) {
                            sanitizeSensorEvent(chain.getThisObject(), kb, bypass);
                        }
                        return res;
                    });
                    hookedCtors++;
                } catch (Throwable ignored) {
                }
            }
            return hookedCtors > 0 ? 1 : 0;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "AndroidAutoHooks CarSensorEvent hook failed: " + t);
            return 0;
        }
    }

    private static void resolveSensorFields(Class<?> eventCls) {
        if (sSensorFieldsResolved) return;
        synchronized (AndroidAutoHooks.class) {
            if (sSensorFieldsResolved) return;
            sSensorTypeField = findField(eventCls, "sensorType");
            sByteValuesField = findField(eventCls, "byteValues");
            sIntValuesField = findField(eventCls, "intValues");
            sFloatValuesField = findField(eventCls, "floatValues");
            sSensorFieldsResolved = true;
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static void sanitizeSensorEvent(Object event, boolean unlockKb, boolean bypass) {
        if (event == null || sSensorTypeField == null) return;
        try {
            int type = sSensorTypeField.getInt(event);
            if (type == AndroidAutoPolicy.SENSOR_TYPE_DRIVING_STATUS) {
                boolean changed = false;
                if (sByteValuesField != null) {
                    byte[] bytes = (byte[]) sByteValuesField.get(event);
                    if (bytes != null && bytes.length > 0) {
                        bytes[0] = (byte) AndroidAutoPolicy.filterDrivingStatus(
                                bytes[0] & 0xFF, unlockKb, bypass);
                        changed = true;
                    }
                }
                if (sIntValuesField != null) {
                    int[] ints = (int[]) sIntValuesField.get(event);
                    if (ints != null && ints.length > 0) {
                        ints[0] = AndroidAutoPolicy.filterDrivingStatus(ints[0], unlockKb, bypass);
                        changed = true;
                    }
                }
                if (changed && LOGGED_SENSOR.compareAndSet(false, true)) {
                    Log.i(TAG, "AndroidAutoHooks: filtered DRIVING_STATUS sensor event");
                }
            } else if (type == AndroidAutoPolicy.SENSOR_TYPE_PARKING_BRAKE
                    && AndroidAutoPolicy.shouldSpoofParked(unlockKb, bypass)) {
                if (sByteValuesField != null) {
                    byte[] bytes = (byte[]) sByteValuesField.get(event);
                    if (bytes != null && bytes.length > 0) bytes[0] = 1;
                }
                if (sIntValuesField != null) {
                    int[] ints = (int[]) sIntValuesField.get(event);
                    if (ints != null && ints.length > 0) ints[0] = 1;
                }
            } else if (type == AndroidAutoPolicy.SENSOR_TYPE_SPEED
                    && AndroidAutoPolicy.shouldSpoofParked(unlockKb, bypass)) {
                if (sFloatValuesField != null) {
                    float[] floats = (float[]) sFloatValuesField.get(event);
                    if (floats != null && floats.length > 0) floats[0] = 0f;
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
