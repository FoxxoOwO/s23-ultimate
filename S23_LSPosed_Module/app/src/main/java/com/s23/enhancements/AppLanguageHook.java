package com.s23.enhancements;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unlocks Android's per-app Language selector in Settings &gt; Apps &gt; App info for all
 * installed apps, falling back to system-supported locales when an app does not declare a
 * {@code LocaleConfig} or non-system asset locales.
 */
public final class AppLanguageHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.SYSTEM_APP_LANGUAGE_ALL_APPS;

    private static final String APP_LOCALE_UTIL_CLASS =
            "com.android.settings.applications.AppLocaleUtil";
    private static final String APP_LOCALE_COLLECTOR_CLASS =
            "com.android.internal.app.AppLocaleCollector";
    private static final String APP_LOCALE_RESULT_CLASS =
            "com.android.internal.app.AppLocaleStore$AppLocaleResult";
    private static final String LOCALE_STATUS_CLASS =
            "com.android.internal.app.AppLocaleStore$AppLocaleResult$LocaleStatus";
    private static final String LOCALE_PICKER_CLASS =
            "com.android.internal.app.LocalePicker";

    private static final AtomicBoolean sLoggedFallback = new AtomicBoolean(false);

    private AppLanguageHook() {
    }

    static boolean shouldFallbackToSystemLocales(String statusName, int supportedCount) {
        if (supportedCount <= 1) {
            return true;
        }
        return !"GET_SUPPORTED_LANGUAGE_FROM_LOCAL_CONFIG".equals(statusName);
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        hookCanDisplayLocaleUi(entry, cl);
        hookCollectorSupportedLocales(entry, cl);
    }

    private static void hookCanDisplayLocaleUi(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> utilCls = cl.loadClass(APP_LOCALE_UTIL_CLASS);
            int hooked = 0;
            for (Method m : utilCls.getDeclaredMethods()) {
                if (!"canDisplayLocaleUi".equals(m.getName()) || m.getParameterCount() != 3) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    try {
                        if (entry.isPref(PREF, false)) {
                            Object arg1 = chain.getArg(1);
                            if (arg1 instanceof ApplicationInfo) {
                                String pkg = ((ApplicationInfo) arg1).packageName;
                                if (pkg != null && !pkg.isEmpty()) {
                                    return Boolean.TRUE;
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                });
                hooked++;
            }
            Log.i(TAG, "Hooked AppLocaleUtil#canDisplayLocaleUi (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook AppLocaleUtil: " + t.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static void hookCollectorSupportedLocales(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> collectorCls = cl.loadClass(APP_LOCALE_COLLECTOR_CLASS);
            int hooked = 0;
            for (Method m : collectorCls.getDeclaredMethods()) {
                if (!"getAppSupportedLocales".equals(m.getName()) || m.getParameterCount() != 0) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object orig = chain.proceed();
                    try {
                        if (!entry.isPref(PREF, false)) {
                            return orig;
                        }
                        String statusName = readStatusName(orig);
                        Set<Locale> origLocales = readSupportedLocales(orig);
                        int origCount = origLocales != null ? origLocales.size() : 0;
                        if (orig != null && !shouldFallbackToSystemLocales(statusName, origCount)) {
                            return orig;
                        }
                        Context ctx = readContext(chain.getThisObject(), entry);
                        if (ctx == null) {
                            return orig;
                        }
                        HashSet<Locale> merged = buildMergedLocales(ctx, cl, origLocales);
                        if (merged.isEmpty()) {
                            return orig;
                        }
                        Object replacement = createResult(cl, merged);
                        if (replacement != null) {
                            if (sLoggedFallback.compareAndSet(false, true)) {
                                Log.i(TAG, "AppLanguageHook supplied " + merged.size()
                                        + " system locales (origStatus=" + statusName
                                        + ", origCount=" + origCount + ")");
                            }
                            return replacement;
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "AppLanguageHook collector error: " + t.getMessage());
                    }
                    return orig;
                });
                hooked++;
            }
            Log.i(TAG, "Hooked AppLocaleCollector#getAppSupportedLocales (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook AppLocaleCollector: " + t.getMessage());
        }
    }

    private static String readStatusName(Object result) {
        if (result == null) return null;
        try {
            Field f = result.getClass().getDeclaredField("mLocaleStatus");
            f.setAccessible(true);
            Object val = f.get(result);
            return val instanceof Enum<?> ? ((Enum<?>) val).name() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Locale> readSupportedLocales(Object result) {
        if (result == null) return null;
        try {
            Field f = result.getClass().getDeclaredField("mAppSupportedLocales");
            f.setAccessible(true);
            Object val = f.get(result);
            return val instanceof Set<?> ? (Set<Locale>) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Context readContext(Object collector, HookEntry entry) {
        if (collector != null) {
            try {
                Field f = collector.getClass().getDeclaredField("mContext");
                f.setAccessible(true);
                Object val = f.get(collector);
                if (val instanceof Context) {
                    return (Context) val;
                }
            } catch (Throwable ignored) {
            }
        }
        return entry != null ? entry.appContext() : null;
    }

    private static HashSet<Locale> buildMergedLocales(
            Context ctx, ClassLoader cl, Set<Locale> origLocales) throws Throwable {
        HashSet<Locale> merged = new HashSet<>();
        if (origLocales != null) {
            merged.addAll(origLocales);
        }
        Class<?> pickerCls = cl.loadClass(LOCALE_PICKER_CLASS);
        Method getSupported = pickerCls.getMethod("getSupportedLocales", Context.class);
        Object rawTags = getSupported.invoke(null, ctx);
        if (rawTags instanceof String[]) {
            for (String tag : (String[]) rawTags) {
                if (tag != null && !tag.isEmpty()) {
                    merged.add(Locale.forLanguageTag(tag));
                }
            }
        }
        return merged;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object createResult(ClassLoader cl, HashSet<Locale> merged) throws Throwable {
        Class<?> resultCls = cl.loadClass(APP_LOCALE_RESULT_CLASS);
        Class<? extends Enum> statusCls = (Class<? extends Enum>) cl.loadClass(LOCALE_STATUS_CLASS);
        Object statusVal = Enum.valueOf(statusCls, "GET_SUPPORTED_LANGUAGE_FROM_ASSET");
        Constructor<?> ctor = resultCls.getConstructor(statusCls, HashSet.class);
        return ctor.newInstance(statusVal, merged);
    }
}
