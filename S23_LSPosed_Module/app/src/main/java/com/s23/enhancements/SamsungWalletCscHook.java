package com.s23.enhancements;

import android.content.Context;
import android.os.Binder;
import android.provider.Settings;
import android.util.Log;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Spoofs CSC sales code / country ISO and Samsung Pay feature flags inside Samsung Wallet,
 * Payment Framework and Samsung Pass so Samsung Wallet works on unsupported CSCs (e.g. TPA)
 * without altering carrier/VoLTE behaviour in the rest of the system.
 */
public final class SamsungWalletCscHook {

    private static final String TAG = "S23Enhancer";

    public static final String PREF_ENABLED = PrefKeys.SYSTEM_SAMSUNG_WALLET_CSC;
    public static final String PREF_REGION = PrefKeys.SYSTEM_SAMSUNG_WALLET_REGION;
    public static final String DEFAULT_REGION = "EUX/CZ";
    public static final String[] REGION_CODES = {
            "EUX/CZ", "EUX/DE", "EUX/GB", "EUX/FR", "XAA/US"
    };

    private static final Set<String> TARGET_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.samsung.android.spay",
                    "com.samsung.android.spayfw",
                    "com.samsung.android.spaymini",
                    "com.samsung.android.samsungpass"
            )));

    private static final AtomicBoolean sLoggedOnce = new AtomicBoolean(false);

    static final class RegionProfile {
        final String salesCode;
        final String countryIso;
        final String countryName;

        RegionProfile(String salesCode, String countryIso, String countryName) {
            this.salesCode = salesCode;
            this.countryIso = countryIso;
            this.countryName = countryName;
        }
    }

    private SamsungWalletCscHook() {
    }

    public static boolean isTargetPackage(String pkg) {
        return pkg != null && TARGET_PACKAGES.contains(pkg);
    }

    static RegionProfile resolveRegion(String code) {
        if ("EUX/DE".equals(code)) return new RegionProfile("EUX", "DE", "GERMANY");
        if ("EUX/GB".equals(code)) return new RegionProfile("EUX", "GB", "UNITED KINGDOM");
        if ("EUX/FR".equals(code)) return new RegionProfile("EUX", "FR", "FRANCE");
        if ("XAA/US".equals(code)) return new RegionProfile("XAA", "US", "USA");
        return new RegionProfile("EUX", "CZ", "CZECHIA");
    }

    private static boolean isTargetProperty(String key) {
        return "ro.csc.sales_code".equals(key)
                || "ro.boot.sales_code".equals(key)
                || "ro.omc.sales_code".equals(key)
                || "persist.omc.sales_code".equals(key)
                || "ril.matchedcsc".equals(key)
                || "persist.audio.sales_code".equals(key)
                || "ro.csc.countryiso_code".equals(key)
                || "ro.csc.country_code".equals(key);
    }

    static String spoofedProperty(String key, RegionProfile profile) {
        if (key == null || profile == null) return null;
        if ("ro.csc.sales_code".equals(key)
                || "ro.boot.sales_code".equals(key)
                || "ro.omc.sales_code".equals(key)
                || "persist.omc.sales_code".equals(key)
                || "ril.matchedcsc".equals(key)
                || "persist.audio.sales_code".equals(key)) {
            return profile.salesCode;
        }
        if ("ro.csc.countryiso_code".equals(key)) {
            return profile.countryIso;
        }
        if ("ro.csc.country_code".equals(key)) {
            return profile.countryName;
        }
        return null;
    }

    private static boolean isEnabled(HookEntry entry) {
        Context ctx = entry.appContext();
        if (ctx == null) return false;
        long token = Binder.clearCallingIdentity();
        try {
            return Settings.Global.getInt(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PREF_ENABLED, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static RegionProfile currentRegion(HookEntry entry) {
        Context ctx = entry.appContext();
        if (ctx == null) return resolveRegion(DEFAULT_REGION);
        long token = Binder.clearCallingIdentity();
        try {
            return resolveRegion(Settings.Global.getString(ctx.getContentResolver(),
                    SettingsMirror.PREFIX + PREF_REGION));
        } catch (Throwable ignored) {
            return resolveRegion(DEFAULT_REGION);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    public static void install(HookEntry entry, ClassLoader cl, String pkg) {
        for (String propClass : new String[]{
                "android.os.SystemProperties",
                "android.os.SemSystemProperties"
        }) {
            try {
                Class<?> cls = cl.loadClass(propClass);
                entry.hookAllMethods(cls, "get", chain -> {
                    Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                    if (!(arg0 instanceof String) || !isTargetProperty((String) arg0)) {
                        return chain.proceed();
                    }
                    if (!isEnabled(entry)) return chain.proceed();
                    RegionProfile profile = currentRegion(entry);
                    String val = spoofedProperty((String) arg0, profile);
                    if (val != null) {
                        if (sLoggedOnce.compareAndSet(false, true)) {
                            Log.i(TAG, "Samsung Wallet CSC spoof active in " + pkg
                                    + " -> " + profile.salesCode + "/" + profile.countryIso);
                        }
                        return val;
                    }
                    return chain.proceed();
                });
            } catch (Throwable ignored) {
            }
        }

        try {
            Class<?> cscCls = cl.loadClass("com.samsung.android.feature.SemCscFeature");
            entry.hookAllMethods(cscCls, "getString", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if ("CscFeature_Common_SupportAllCountryIso".equals(arg0)) {
                    return isEnabled(entry) ? "TRUE" : chain.proceed();
                }
                if ("CscFeature_Common_DisableSamsungPay".equals(arg0)) {
                    return isEnabled(entry) ? "" : chain.proceed();
                }
                return chain.proceed();
            });
            entry.hookAllMethods(cscCls, "getBoolean", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if ("CscFeature_Common_SupportAllCountryIso".equals(arg0)) {
                    return isEnabled(entry) ? Boolean.TRUE : chain.proceed();
                }
                if ("CscFeature_Common_DisableSamsungPay".equals(arg0)) {
                    return isEnabled(entry) ? Boolean.FALSE : chain.proceed();
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }

        try {
            Class<?> ffCls = cl.loadClass("com.samsung.android.feature.SemFloatingFeature");
            entry.hookAllMethods(ffCls, "getBoolean", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if ("SEC_FLOATING_FEATURE_COMMON_SUPPORT_SAMSUNG_PAY".equals(arg0)
                        && isEnabled(entry)) {
                    return Boolean.TRUE;
                }
                return chain.proceed();
            });
            entry.hookAllMethods(ffCls, "getString", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if ("SEC_FLOATING_FEATURE_COMMON_SUPPORT_SAMSUNG_PAY".equals(arg0)
                        && isEnabled(entry)) {
                    return "TRUE";
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }

        Log.i(TAG, "Installed Samsung Wallet CSC hook in " + pkg);
    }
}
