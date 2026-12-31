package com.s23.enhancements;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Spoofs Google Photos ({@code com.google.android.apps.photos}) as a 1st-gen Google Pixel XL
 * ({@code marlin}) for unlimited original-quality backups, without touching
 * {@code com.google.android.gms}.
 *
 * <p>Read once at Photos process start; toggling the preference requires restarting Photos via
 * Apply ({@link RestartRequirements}).
 */
public final class GooglePhotosSpoofHook {

    private static final String TAG = "S23Enhancer";

    public static final String TARGET_PACKAGE = "com.google.android.apps.photos";
    public static final String PREF_ENABLED = PrefKeys.PHOTOS_PIXEL_XL_SPOOF;

    public static final String SPOOF_BRAND = "google";
    public static final String SPOOF_MANUFACTURER = "Google";
    public static final String SPOOF_DEVICE = "marlin";
    public static final String SPOOF_PRODUCT = "marlin";
    public static final String SPOOF_MODEL = "Pixel XL";
    public static final String SPOOF_FINGERPRINT =
            "google/marlin/marlin:10/QP1A.191005.007.A3/5972272:user/release-keys";

    private static final Set<String> ENABLED_FEATURES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.google.android.apps.photos.NEXUS_PRELOAD",
                    "com.google.android.apps.photos.nexus_preload",
                    "com.google.android.feature.PIXEL_EXPERIENCE",
                    "com.google.android.apps.photos.PIXEL_PRELOAD",
                    "com.google.android.apps.photos.PIXEL_2016_PRELOAD",
                    "com.google.android.feature.GOOGLE_BUILD",
                    "com.google.android.feature.GOOGLE_EXPERIENCE"
            )));

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean APPLIED = new AtomicBoolean(false);
    private static volatile boolean sActive;

    private GooglePhotosSpoofHook() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    /**
     * Pure-JVM decision for {@code hasSystemFeature(name)} inside Google Photos when Pixel XL
     * spoof is active. Returns {@code Boolean.TRUE} to force on, {@code Boolean.FALSE} to hide
     * newer Pixel generation flags, or {@code null} to defer to the real platform answer.
     */
    public static Boolean spoofedFeatureState(String featureName) {
        if (featureName == null || featureName.isEmpty()) return null;
        if (ENABLED_FEATURES.contains(featureName)) return Boolean.TRUE;
        if (featureName.startsWith("com.google.android.feature.PIXEL_20")
                || featureName.startsWith("com.google.android.apps.photos.PIXEL_20")) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static boolean isEnabled(HookEntry entry, Context ctx) {
        if (ctx != null) {
            long token = Binder.clearCallingIdentity();
            try {
                int v = Settings.Global.getInt(
                        ctx.getContentResolver(), SettingsMirror.PREFIX + PREF_ENABLED, -1);
                if (v >= 0) return v != 0;
            } catch (Throwable ignored) {
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
        return entry.isPref(PREF_ENABLED, false);
    }

    private static void maybeActivate(HookEntry entry, Context ctx) {
        if (ctx == null || APPLIED.get()) return;
        if (!isEnabled(entry, ctx)) return;
        if (APPLIED.compareAndSet(false, true)) {
            sActive = true;
            applyBuildProps();
            Log.i(TAG, "GooglePhotosSpoofHook active: Build.MODEL=" + Build.MODEL
                    + " Build.DEVICE=" + Build.DEVICE
                    + " Build.FINGERPRINT=" + Build.FINGERPRINT);
        }
    }

    public static boolean install(HookEntry entry, ClassLoader cl) {
        if (!INSTALLED.compareAndSet(false, true)) return true;

        hookSystemFeatures(entry, cl);
        maybeActivate(entry, entry.appContext());

        try {
            Method attach = HookEntry.findMethod(Application.class, "attach", Context.class);
            if (attach != null) {
                entry.hook(attach).intercept(chain -> {
                    Object res = chain.proceed();
                    if (!APPLIED.get()
                            && chain.getArgs().size() > 0
                            && chain.getArg(0) instanceof Context) {
                        maybeActivate(entry, (Context) chain.getArg(0));
                    }
                    return res;
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "GooglePhotosSpoofHook Application.attach hook failed: " + t);
        }
        return true;
    }

    private static void applyBuildProps() {
        setStaticString(Build.class, "BRAND", SPOOF_BRAND);
        setStaticString(Build.class, "MANUFACTURER", SPOOF_MANUFACTURER);
        setStaticString(Build.class, "DEVICE", SPOOF_DEVICE);
        setStaticString(Build.class, "PRODUCT", SPOOF_PRODUCT);
        setStaticString(Build.class, "MODEL", SPOOF_MODEL);
        setStaticString(Build.class, "FINGERPRINT", SPOOF_FINGERPRINT);
    }

    @SuppressLint("SoonBlockedPrivateApi")
    private static void setStaticString(Class<?> cls, String fieldName, String value) {
        Throwable e1 = null;
        Throwable e2 = null;
        Throwable e3 = null;
        try {
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);

            // 1) sun.misc.Unsafe.putObject (bypasses ART final-field write checks on Android 16/17).
            try {
                Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
                Field uf = unsafeCls.getDeclaredField("theUnsafe");
                uf.setAccessible(true);
                Object unsafe = uf.get(null);
                Object base = cls;
                long off = -1L;
                // a) HotSpot/JVM staticFieldBase + staticFieldOffset
                try {
                    base = unsafeCls.getMethod("staticFieldBase", Field.class).invoke(unsafe, f);
                    off = (Long) unsafeCls.getMethod("staticFieldOffset", Field.class).invoke(unsafe, f);
                } catch (Throwable ignored) {
                    base = cls;
                }
                // b) Android ART Field.getOffset()
                if (off < 0L) {
                    try {
                        Method getOffset = Field.class.getDeclaredMethod("getOffset");
                        getOffset.setAccessible(true);
                        off = ((Number) getOffset.invoke(f)).longValue();
                    } catch (Throwable ignored) {
                    }
                }
                // c) Android ART Field.offset
                if (off < 0L) {
                    try {
                        Field offsetField = Field.class.getDeclaredField("offset");
                        offsetField.setAccessible(true);
                        off = ((Number) offsetField.get(f)).longValue();
                    } catch (Throwable ignored) {
                    }
                }
                // d) Fallback to Unsafe.objectFieldOffset(f)
                if (off < 0L) {
                    off = (Long) unsafeCls.getMethod("objectFieldOffset", Field.class).invoke(unsafe, f);
                }
                unsafeCls.getMethod("putObject", Object.class, long.class, Object.class)
                        .invoke(unsafe, base, off, value);
                if (value.equals(f.get(null))) return;
                e1 = new IllegalStateException("putObject readback mismatch");
            } catch (Throwable t) {
                e1 = t;
            }

            // 2) Clear Modifier.FINAL via Field.accessFlags + Field.set(null, value).
            try {
                Field af = Field.class.getDeclaredField("accessFlags");
                af.setAccessible(true);
                af.setInt(f, f.getModifiers() & ~Modifier.FINAL);
                f.set(null, value);
                if (value.equals(f.get(null))) return;
                e2 = new IllegalStateException("Field.set readback mismatch");
            } catch (Throwable t) {
                e2 = t;
            }

            // 3) Fallback to XposedHelpers.setStaticObjectField if present on classpath.
            try {
                Class<?> xh = Class.forName("de.robv.android.xposed.XposedHelpers");
                Method setStatic = xh.getMethod(
                        "setStaticObjectField", Class.class, String.class, Object.class);
                setStatic.invoke(null, cls, fieldName, value);
                if (value.equals(f.get(null))) return;
                e3 = new IllegalStateException("XposedHelpers readback mismatch");
            } catch (Throwable t) {
                e3 = t;
            }

            Object seen = f.get(null);
            Log.w(TAG, "GooglePhotosSpoofHook failed to set Build." + fieldName
                    + " (seen=" + seen + "): e1=" + e1 + " | e2=" + e2 + " | e3=" + e3);
        } catch (Throwable t) {
            Log.w(TAG, "GooglePhotosSpoofHook failed to set Build." + fieldName + ": " + t);
        }
    }

    private static void hookSystemFeatures(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> pmCls = cl != null
                    ? cl.loadClass("android.app.ApplicationPackageManager")
                    : Class.forName("android.app.ApplicationPackageManager");
            io.github.libxposed.api.XposedInterface.Hooker hooker = chain -> {
                if (!sActive) return chain.proceed();
                if (chain.getArgs().size() > 0 && chain.getArg(0) instanceof String) {
                    Boolean forced = spoofedFeatureState((String) chain.getArg(0));
                    if (forced != null) return forced;
                }
                return chain.proceed();
            };
            Method m1 = HookEntry.findMethod(pmCls, "hasSystemFeature", String.class);
            if (m1 != null) entry.hook(m1).intercept(hooker);
            Method m2 = HookEntry.findMethod(pmCls, "hasSystemFeature", String.class, int.class);
            if (m2 != null) entry.hook(m2).intercept(hooker);
        } catch (Throwable t) {
            Log.w(TAG, "GooglePhotosSpoofHook hasSystemFeature hook failed: " + t);
        }
    }
}
