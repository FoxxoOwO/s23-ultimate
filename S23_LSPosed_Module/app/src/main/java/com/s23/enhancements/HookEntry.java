package com.s23.enhancements;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.camera2.CaptureRequest;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class HookEntry extends XposedModule {

    private static final String TAG = "S23Enhancer";

    private static volatile boolean sAutoCleanLogged;

    /** Camera: allow muting the shutter sound regardless of the regional CSC restriction. */
    private static final String PREF_CAM_SHUTTER_MUTE = PrefKeys.CAMERA_SHUTTER_MUTE;

    /** Camera: expose UHD 120 fps in Slow motion (stock feature map keeps it pro_video only). */
    private static final String PREF_CAM_4K120_SLOWMO = PrefKeys.CAMERA_4K120_SLOWMO;

    /** Camera: touch AF on the front 3840×2160 60 fps video entry (stock keeps touch-af="false"). */
    private static final String PREF_CAM_FRONT_4K60 = PrefKeys.CAMERA_FRONT_4K60;

    /** Camera: skip the picture post-processing node chains (HDR fusion, AI ISP, SR, beauty...). */
    private static final String PREF_CAM_SKIP_POSTPROC = PrefKeys.CAMERA_SKIP_POSTPROC;

    /** Key of the switch injected into the Camera settings screen (Camera's own prefs). */
    private static final String CAM_UI_PREF_KEY = "s23enh_skip_postproc";

    /** Camera's selected back-camera resolution index (kept for the prefs watcher). */
    private static final String CAM_PREF_RESOLUTION = "back_camera_resolution";

    /**
     * core2 NodeChain keys that only alter pixels; a disabled chain passes its input through.
     * AI_HIGH_RES is deliberately NOT here: Samsung uses it to convert the 200 MP RAW10 sensor
     * buffer even for 12 MP photos. Disabling it lets RAW10 reach SEF, which throws
     * "not supported image format - RAW10" in PostProcessThread and crashes the camera.
     * SUPER_NIGHT and LL_HDR are also excluded: skipping them breaks the multi-frame pending
     * requests (AI_HIGHR ES_LLS / SUPER_NIGHT_HANDHELD) and leaves the camera spinning forever.
     */
    private static final java.util.Set<String> POST_PROC_CHAINS = new java.util.HashSet<>(Arrays.asList(
            "AI_ISP", "AI_ISP_ZOOM", "AI_CLEAR_ZOOM", "HIGH_RES", "FUSION_HIGH_RES",
            "SR", "UW_SR", "RAW_SR", "MACRO_RAW_SR", "TETRA_SR",
            "MF_HDR", "AEB_HDR", "HYBRID_HDR", "SS_HDR", "HIFI_LLS",
            "LOCAL_TM", "DE_FLICKER", "DE_FLICKER_HDR", "SIE", "FACE_RESTORATION",
            "BEAUTY", "SELFIE_CORRECTION"));
    private final java.util.Set<String> mLoggedSkippedChains =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Aggressive mode: save through Samsung's DRAFT_RECOVERY chain (no AI) instead of the
     * normal post-saving pipeline. Default off; mirrored from the companion app. */
    private static final String PREF_CAM_AGGRESSIVE_SKIP = PrefKeys.CAMERA_AGGRESSIVE_SKIP;

    /** Battery info: unlock the EU-regulatory rows (health, cycles, dates) in Settings. */
    private static final String PREF_BATTERY_INFO = PrefKeys.SYSTEM_BATTERY_INFO;

    /** Settings App Info: inject Package name (tap to copy) and Install/Update date rows. */
    private static final String PREF_APP_INFO_DETAILS = PrefKeys.SYSTEM_APP_INFO_DETAILS;

    /** Settings Fingerprints: keep "Improve accuracy" (R.id.update) in fingerprint option popup. */
    private static final String PREF_FP_IMPROVE_ACCURACY = PrefKeys.SYSTEM_FP_IMPROVE_ACCURACY;
    private static final ThreadLocal<Boolean> sInFpOptionMenu = new ThreadLocal<>();
    private volatile int mFpUpdateMenuId = -1;

    /** Lock screen: max ComplicationWidget grid rows (0 = Samsung default 1 row, 2-3 = expanded). */
    private static final String PREF_LOCKSCREEN_WIDGET_ROWS = PrefKeys.LOCKSCREEN_WIDGET_ROWS;
    private static final String COMPLICATION_SIZE_MANAGER_CLASS =
            "com.samsung.android.app.facewidget.complication.ComplicationWidgetSizeManager";
    private final java.util.Set<Class<?>> mHookedComplicationManagers =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private volatile boolean mComplicationHooked;
    private volatile boolean mLoggedLockscreenWidgetOverride;

    private static final CaptureRequest.Key<Boolean> KEY_DUAL_CAMERA_DISABLE =
            new CaptureRequest.Key<>("samsung.android.control.dualCameraDisable", Boolean.class);
    private static final CaptureRequest.Key<Long> KEY_SPECIAL_IMAGE_QUALITY_POLICY =
            new CaptureRequest.Key<>("samsung.android.control.specialImageQualityPolicy", Long.class);
    private static final CaptureRequest.Key<Integer> KEY_SAMSUNG_EDGE_MODE =
            new CaptureRequest.Key<>("samsung.android.edge.mode", Integer.class);
    private static final CaptureRequest.Key<Integer> KEY_SHARPNESS_STRENGTH =
            new CaptureRequest.Key<>("org.codeaurora.qcamera3.sharpness.strength", Integer.class);
    private static final CaptureRequest.Key<Integer> KEY_SHARPNESS_RANGE =
            new CaptureRequest.Key<>("org.codeaurora.qcamera3.sharpness.range", Integer.class);
    private static final CaptureRequest.Key<Integer> KEY_AI_DENOISER =
            new CaptureRequest.Key<>("samsung.android.control.enableAIDenoiser", Integer.class);
    private static final CaptureRequest.Key<Float> KEY_LTM_DYNAMIC_CONTRAST =
            new CaptureRequest.Key<>("org.quic.camera.ltmDynamicContrast.ltmDynamicContrastStrength", Float.class);
    private static final CaptureRequest.Key<Float> KEY_LTM_DARK_BOOST =
            new CaptureRequest.Key<>("org.quic.camera.ltmDynamicContrast.ltmDarkBoostStrength", Float.class);
    private static final CaptureRequest.Key<Float> KEY_LTM_BRIGHT_SUPPRESS =
            new CaptureRequest.Key<>("org.quic.camera.ltmDynamicContrast.ltmBrightSupressStrength", Float.class);

    /** Cached camera toggles (read once per hooked camera process, hot path). */
    private volatile boolean mCamLogVideo = true;
    private volatile boolean mCamLenses = true;
    private volatile boolean mCamJpeg100 = true;
    private volatile boolean mCamShutterMute = true;
    private volatile boolean mCam4k120SlowMo = true;
    private volatile boolean mCamFront4k60 = true;
    private volatile boolean mCam24Fps = false;
    private volatile boolean mCamUltraFlash = false;
    private volatile boolean mCamZoomRocker = false;
    private volatile boolean mCamPro200Mp = false;
    private volatile boolean mCamMotionExtras = false;
    private volatile boolean mCamImageTuning = false;
    private volatile int mCamSharpnessMode = CameraImageTuning.SHARPNESS_STOCK;
    private volatile int mCamSharpnessStrength = CameraImageTuning.DEFAULT_PERCENT;
    private volatile int mCamNoiseReductionMode = CameraImageTuning.STOCK;
    private volatile int mCamAiDenoiser = CameraImageTuning.STOCK;
    private volatile int mCamLtmDynamic = CameraImageTuning.DEFAULT_PERCENT;
    private volatile int mCamLtmDark = CameraImageTuning.DEFAULT_PERCENT;
    private volatile int mCamLtmBright = CameraImageTuning.DEFAULT_PERCENT;
    private volatile int mCamColorIntensity = CameraImageTuning.DEFAULT_INTENSITY;
    private volatile int mCamColorContrast;
    private volatile int mCamColorSaturation;
    private volatile int mCamColorHighlight;
    private volatile int mCamColorShadows;
    private volatile int mCamColorTemperature;
    private volatile int mCamColorTint;
    private volatile int mCamColorGrain;
    private volatile String mLastTuningLogSignature;
    private final java.util.concurrent.atomic.AtomicInteger mFilterInfoLogCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean mPro200MpLogged =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean mTelecomCallLogsHooked =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile int mForcedTagCount;
    private int mCamResolutionPatchCount;
    private volatile boolean mCamPrefsLoaded;

    /**
     * Cross-process pref channel. LSPosed remote prefs are not available in every hooked
     * process (they came back empty on One UI 9), so the companion app mirrors every toggle
     * into Settings.Global and the hooks read it from there.
     */
    private static final String GLOBAL_PREFIX = "s23enh_";

    private volatile SharedPreferences mPrefs;
    private volatile Context mAppContext;
    private volatile Context mSystemContext;
    private static final Object ABSENT_SENTINEL = new Object();
    // Cached Settings.Global mirror values (including ABSENT_SENTINEL for unset keys), invalidated by ContentObserver.
    private final java.util.concurrent.ConcurrentHashMap<String, Object> mPrefCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, Object> mIntCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, Object> mStringCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final Object mObserverLock = new Object();
    private volatile boolean mObserverRegistered;
    private volatile String mProcessName;
    private final java.util.Set<String> mInstalledHooks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicReference<XposedInterface.HookHandle> mLoadClassHookHandle =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.List<XposedInterface.HookHandle> mPathClHookHandles =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    private static volatile Method sCurrentAppMethod;
    private static volatile Method sCurrentActivityThreadMethod;
    private static volatile Method sGetApplicationMethod;
    private static volatile Method sGetSystemContextMethod;
    private static final ThreadLocal<Boolean> sInCameraRequestBuild =
            ThreadLocal.withInitial(() -> Boolean.FALSE);
    private volatile java.util.Map<String, Object> mResolutionMap;

    private static long clearIdentityIfSystemServer() {
        return Process.myUid() == Process.SYSTEM_UID ? Binder.clearCallingIdentity() : -1L;
    }

    private static void restoreIdentityIfCleared(long token) {
        if (token != -1L) {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void clearPrefCaches() {
        mPrefCache.clear();
        mIntCache.clear();
        mStringCache.clear();
        mCamPrefsLoaded = false;
    }

    void setAppContext(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        mAppContext = app != null ? app : ctx;
    }

    public HookEntry() {
        super();
        Log.i(TAG, "=== HookEntry instantiated in PID " + Process.myPid() + " ===");
    }

    boolean isPref(String key, boolean defVal) {
        String gkey = GLOBAL_PREFIX + key;
        Object cached = mPrefCache.get(gkey);
        if (cached != null) {
            return cached == ABSENT_SENTINEL ? readRemoteBoolPref(key, defVal) : (Boolean) cached;
        }
        // 1) Settings.Global mirror written by the companion app (authoritative).
        long token = clearIdentityIfSystemServer();
        try {
            Context ctx = systemContext();
            if (ctx != null) {
                ensurePrefObserver(ctx);
                int v = Settings.Global.getInt(ctx.getContentResolver(), gkey, -1);
                if (v >= 0) {
                    boolean b = v != 0;
                    if (mObserverRegistered) mPrefCache.put(gkey, b);
                    return b;
                }
                if (mObserverRegistered) mPrefCache.put(gkey, ABSENT_SENTINEL);
            }
        } catch (Throwable ignored) {
        } finally {
            restoreIdentityIfCleared(token);
        }
        return readRemoteBoolPref(key, defVal);
    }

    private boolean readRemoteBoolPref(String key, boolean defVal) {
        if (mPrefs == null) {
            try {
                mPrefs = getRemotePreferences("s23_preferences");
            } catch (Throwable ignored) {
            }
        }
        if (mPrefs != null) {
            try {
                return mPrefs.getBoolean(key, defVal);
            } catch (Throwable ignored) {
            }
        }
        return defVal;
    }

    int getIntPref(String key, int defVal) {
        String gkey = GLOBAL_PREFIX + key;
        Object cached = mIntCache.get(gkey);
        if (cached != null) {
            return cached == ABSENT_SENTINEL ? defVal : (Integer) cached;
        }
        long token = clearIdentityIfSystemServer();
        try {
            Context ctx = systemContext();
            if (ctx != null) {
                ensurePrefObserver(ctx);
                String raw = Settings.Global.getString(ctx.getContentResolver(), gkey);
                if (raw != null) {
                    try {
                        int v = Integer.parseInt(raw.trim());
                        if (mObserverRegistered) mIntCache.put(gkey, v);
                        return v;
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (mObserverRegistered) mIntCache.put(gkey, ABSENT_SENTINEL);
            }
        } catch (Throwable ignored) {
        } finally {
            restoreIdentityIfCleared(token);
        }
        return defVal;
    }

    String getStringPref(String key, String defVal) {
        String gkey = GLOBAL_PREFIX + key;
        Object cached = mStringCache.get(gkey);
        if (cached != null) {
            return cached == ABSENT_SENTINEL ? defVal : (String) cached;
        }
        long token = clearIdentityIfSystemServer();
        try {
            Context ctx = systemContext();
            if (ctx != null) {
                ensurePrefObserver(ctx);
                String v = Settings.Global.getString(ctx.getContentResolver(), gkey);
                if (v != null) {
                    if (mObserverRegistered) mStringCache.put(gkey, v);
                    return v;
                }
                if (mObserverRegistered) mStringCache.put(gkey, ABSENT_SENTINEL);
            }
        } catch (Throwable ignored) {
        } finally {
            restoreIdentityIfCleared(token);
        }
        return defVal;
    }

    /**
     * Register one ContentObserver on the Global settings URI table; on change, drop the cached
     * value for that key so the next read re-reads Settings. Best effort: if registration
     * fails the caches stay empty until a real observer is registered.
     */
    private void ensurePrefObserver(Context ctx) {
        if (mObserverRegistered || ctx == null) return;
        synchronized (mObserverLock) {
            if (mObserverRegistered) return;
            long token = clearIdentityIfSystemServer();
            try {
                Uri uri = Settings.Global.CONTENT_URI;
                ContentObserver obs = new ContentObserver(diagHandler()) {
                    @Override
                    public void onChange(boolean selfChange, Uri changedUri) {
                        if (changedUri == null) {
                            clearPrefCaches();
                            return;
                        }
                        String path = changedUri.getLastPathSegment();
                        if (path == null || "global".equals(path)) {
                            clearPrefCaches();
                            return;
                        }
                        mPrefCache.remove(path);
                        mIntCache.remove(path);
                        mStringCache.remove(path);
                        mCamPrefsLoaded = false;
                    }
                };
                ctx.getContentResolver().registerContentObserver(uri, true, obs);
                mObserverRegistered = true;
            } catch (Throwable ignored) {
                clearPrefCaches();
            } finally {
                restoreIdentityIfCleared(token);
            }
        }
    }

    /** Shared reflection helper: walk superclasses, return the accessible field or null. */
    static Field findField(Class<?> type, String name) {
        if (type == null) return null;
        Class<?> c = type;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    /** Shared reflection helper: walk superclasses, return accessible 0-arg method or null. */
    static Method findMethod(Class<?> type, String name, Class<?>... params) {
        if (type == null) return null;
        Class<?> c = type;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private String getStringPrefAppCtx(String key, String defVal) {
        return getStringPref(key, defVal);
    }

    void hookConstructors(Class<?> clazz, XposedInterface.Hooker hooker) {
        if (clazz == null) return;
        for (Constructor<?> c : clazz.getDeclaredConstructors()) {
            try {
                hook(c).intercept(hooker);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook constructor on " + clazz.getName() + ": " + t.getMessage());
            }
        }
    }

    Context appContext() {
        return systemContext();
    }

    /**
     * System context usable from any injected process, including before the app context
     * exists (onPackageReady runs before Application#onCreate).
     */
    private static void ensureActivityThreadMethods() throws Exception {
        if (sCurrentAppMethod != null) return;
        Class<?> at = Class.forName("android.app.ActivityThread");
        Method curApp = at.getMethod("currentApplication");
        curApp.setAccessible(true);
        Method curAt = at.getMethod("currentActivityThread");
        curAt.setAccessible(true);
        Method getApp = at.getMethod("getApplication");
        getApp.setAccessible(true);
        Method getSys = at.getDeclaredMethod("getSystemContext");
        getSys.setAccessible(true);
        sCurrentActivityThreadMethod = curAt;
        sGetApplicationMethod = getApp;
        sGetSystemContextMethod = getSys;
        sCurrentAppMethod = curApp;
    }

    private Context systemContext() {
        // An app context always wins over the "android" framework context so Settings
        // lookups in non-system UIDs never throw "Package android does not belong to <uid>".
        Context app = mAppContext;
        if (app != null) return app;
        try {
            ensureActivityThreadMethods();
            Object curApp = sCurrentAppMethod.invoke(null);
            if (curApp instanceof Context) {
                mAppContext = (Context) curApp;
                return mAppContext;
            }
            if (Process.myUid() != Process.SYSTEM_UID) {
                Object thread = sCurrentActivityThreadMethod.invoke(null);
                if (thread != null) {
                    try {
                        Object threadApp = sGetApplicationMethod.invoke(thread);
                        if (threadApp instanceof Context) {
                            mAppContext = (Context) threadApp;
                            return mAppContext;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                return null;
            }
            if (mSystemContext != null) return mSystemContext;
            Object thread = sCurrentActivityThreadMethod.invoke(null);
            if (thread == null) return null;
            try {
                Object threadApp = sGetApplicationMethod.invoke(thread);
                if (threadApp instanceof Context) {
                    mAppContext = (Context) threadApp;
                    return mAppContext;
                }
            } catch (Throwable ignored) {
            }
            mSystemContext = (Context) sGetSystemContextMethod.invoke(thread);
        } catch (Throwable ignored) {
        }
        return mAppContext != null ? mAppContext : mSystemContext;
    }

    void hookAllMethods(Class<?> clazz, String methodName, XposedInterface.Hooker hooker) {
        hookAllMethodsCount(clazz, methodName, hooker);
    }

    int hookAllMethodsCount(Class<?> clazz, String methodName, XposedInterface.Hooker hooker) {
        if (clazz == null) return 0;
        int count = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.isBridge() || m.isSynthetic()) continue;
            if (m.getName().equals(methodName)) {
                try {
                    hook(m).intercept(hooker);
                    count++;
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to hook method " + methodName + " on " + clazz.getName() + ": " + t.getMessage());
                }
            }
        }
        return count;
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        mProcessName = param.getProcessName();
        Log.i(TAG, "=== onModuleLoaded: process=" + mProcessName + ", isSystemServer=" + param.isSystemServer() + " ===");
    }

    private volatile Handler mDiagHandler;

    private Handler diagHandler() {
        Handler h = mDiagHandler;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            mDiagHandler = h;
        }
        return h;
    }

    /**
     * onPackageReady runs before ActivityThread.currentApplication() exists. Wait briefly for a
     * real app context: the "android" framework context cannot write Settings.Global.
     */
    private void reportHookStatus(String subsystem, boolean ok) {
        withAppContext(ctx -> HookDiagnostics.report(ctx, subsystem, ok));
    }

    /** Runs the action once a real app context exists (null context is retried for ~5 s). */
    private void withAppContext(java.util.function.Consumer<Context> action) {
        Context ctx = currentApp();
        if (ctx != null) {
            action.accept(ctx);
            return;
        }
        Handler h = diagHandler();
        h.postDelayed(new Runnable() {
            int tries;
            @Override
            public void run() {
                Context c = currentApp();
                if (c != null) {
                    action.accept(c);
                } else if (++tries < 10) {
                    h.postDelayed(this, 500);
                }
            }
        }, 300L);
    }

    /**
     * Stamps this process as started by the running module build, so the companion app can tell
     * which hooked apps still run code from the previous APK (the Apply button restarts them).
     */
    private void publishStartMarker(String pkg) {
        if ("system".equals(pkg) || "android".equals(pkg)) return;
        withAppContext(ctx -> {
            try {
                Settings.Global.putLong(ctx.getContentResolver(),
                        GLOBAL_PREFIX + "started_" + pkg, System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
        });
    }

    /** Records when this system_server (and its zygote) started, so MainActivity can clear stale
     * pending-zygote markers after any soft or full reboot. */
    private void publishSystemServerStartedAt() {
        final long startedAt = System.currentTimeMillis();
        Handler h = diagHandler();
        h.postDelayed(new Runnable() {
            int tries;
            @Override
            public void run() {
                try {
                    Context ctx = systemContext();
                    if (ctx != null) {
                        Settings.Global.putLong(ctx.getContentResolver(),
                                GLOBAL_PREFIX + "system_started_at", startedAt);
                        return;
                    }
                } catch (Throwable ignored) {
                }
                if (++tries < 15) {
                    h.postDelayed(this, 2000L);
                }
            }
        }, 2000L);
    }

    /** Reports a failure from an inner hook catch to the diagnostics channel. */
    void reportIssue(String subsystem, String where, Throwable t) {
        String detail = where + ": " + (t == null ? "unknown" : String.valueOf(t.getMessage()));
        Log.w(TAG, detail);
        reportHookError(subsystem, detail);
    }

    private void reportHookError(String subsystem, String detail) {
        Context ctx = currentApp();
        if (ctx != null) {
            HookDiagnostics.reportError(ctx, subsystem, detail);
            return;
        }
        Handler h = diagHandler();
        h.postDelayed(new Runnable() {
            int tries;
            @Override
            public void run() {
                Context c = currentApp();
                if (c != null) {
                    HookDiagnostics.reportError(c, subsystem, detail);
                } else if (++tries < 10) {
                    h.postDelayed(this, 500);
                }
            }
        }, 300L);
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        Log.i(TAG, "=== onSystemServerStarting ===");
        publishSystemServerStartedAt();
        try {
            ClassLoader cl = param.getClassLoader();
            hookSystemServer(cl);
            hookSystemServerAutoUpdateBlocker(cl);
            hookTelecomThirdPartyCallLogs(cl, true);
            DualMessengerHook.installInSystemServer(this, cl);
            ChargeWakeHook.install(this, cl);
            // WindowManager (not SystemUI) computes the insets/status bar height.
            StatusBarHeightHook.install(this, cl);
            AdbVpnHook.install(this, cl);
            ForceDozeHook.install(this, cl);
            NotificationSummaryBridge.install(this, cl);
            // SemWallpaperManagerService decides the wallpaper-on-AOD state here and only reads the
            // floating-feature flag when the process starts, so it must be forced from system_server.
            AodClockWeightHook.installFrozen(this, cl);
            AppLockRecentsHook.install(this, cl);
            AudioTweaksHook.install(this, cl);
            LowBatteryLimitHook.installInSystemServer(this, cl);
            PackageInstallerTweaksHook.install(this, cl);
            SystemNotifFilterHook.install(this, cl);
            SoftRebootBiometricsHook.installInSystemServer(this, cl);
            hookFloatingFeatures(cl);
            hookCscFeatures(cl);
            hookSystemProperties(cl);
            reportHookStatus("system_server", true);
        } catch (Throwable t) {
            Log.e(TAG, "Error in onSystemServerStarting", t);
            reportHookError("system_server", t.getMessage());
        }
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        Log.i(TAG, "=== onPackageReady: pkg=" + pkg + ", isFirst=" + param.isFirstPackage() + " ===");
        try {
            ClassLoader cl = param.getClassLoader();

            hookFloatingFeatures(cl);
            hookCscFeatures(cl);
            hookSystemProperties(cl);

            publishStartMarker(pkg);
            if ("com.sec.android.app.camera".equals(pkg)) {
                if (mInstalledHooks.add("camera")) {
                    hookCamera(cl);
                    hookCameraPro200Mp(cl);
                    hookCameraJpeg(cl);
                    hookCameraShutterSound(cl);
                    hookCameraPostProcessing(cl);
                    hookCameraImageTuning(cl);
                    hookCameraSettingsToggle(cl);
                    LowBatteryLimitHook.installInCamera(this, cl);
                    reportHookStatus("camera", true);
                }
            } else if ("com.samsung.android.incallui".equals(pkg) ||
                       "com.samsung.android.dialer".equals(pkg) ||
                       "com.samsung.android.app.telephonyui".equals(pkg) ||
                       "com.android.phone".equals(pkg)) {
                // Call recording & network mode CSC overrides are handled by hookCscFeatures().
                if (mInstalledHooks.add("telephony")) {
                    reportHookStatus("telephony", true);
                }
            } else if ("com.android.settings".equals(pkg)) {
                if (mInstalledHooks.add("settings")) {
                    hookSettings(cl);
                    AppInfoShareHook.install(this, cl);
                    AppLanguageHook.install(this, cl);
                    reportHookStatus("settings", true);
                }
            } else if ("com.android.systemui".equals(pkg)) {
                if (mProcessName == null || "com.android.systemui".equals(mProcessName)) {
                    if (mInstalledHooks.add("systemui")) {
                        hookSystemUI(cl);
                        StatusBarHeightHook.install(this, cl);
                        StatusBarHeightHook.installLive(this, cl);
                        AppLockHook.install(this, cl);
                        PdBypassHook.install(this, cl);
                        ShadeLagFixHook.install(this, cl);
                        AodClockWeightHook.install(this, cl);
                        ExtendedPowerMenuHook.install(this, cl);
                        SoftRebootBiometricsHook.installInSystemUi(this, cl);
                        reportHookStatus("systemui", true);
                    }
                } else {
                    Log.i(TAG, "Skipping SystemUI hooks in secondary process: " + mProcessName);
                }
            } else if ("com.samsung.android.app.aodservice".equals(pkg)) {
                if (mInstalledHooks.add("aodservice")) {
                    hookLockscreenWidgets(cl, pkg);
                    ChargingInfoHooks.installInAod(this, cl);
                    AodClockWeightHook.install(this, cl);
                    reportHookStatus("aod", true);
                }
            } else if ("com.samsung.android.app.dressroom".equals(pkg)) {
                if (mInstalledHooks.add("dressroom")) {
                    hookLockscreenWidgets(cl, pkg);
                    reportHookStatus("aod", true);
                }
            } else if ("com.sec.android.app.launcher".equals(pkg)) {
                if (mInstalledHooks.add("launcher")) {
                    RecentsMenuHooks.install(this, cl, pkg);
                    LauncherShareHook.install(this, cl);
                    LauncherAppLockHook.install(this, cl);
                    FinderEnterHook.install(this, cl);
                    reportHookStatus("recents", true);
                }
            } else if ("com.android.settings.intelligence".equals(pkg)) {
                if (mInstalledHooks.add("settings_search")) {
                    SettingsSearchAiBridge.install(this, cl);
                    reportHookStatus("settings_search", true);
                }
            } else if ("com.samsung.android.lool".equals(pkg)) {
                if (mInstalledHooks.add("lool")) {
                    hookAutoMemoryCleaning(cl);
                    reportHookStatus("lool_autoclean", true);
                }
            } else if ("com.samsung.android.app.notes".equals(pkg)) {
                if (mInstalledHooks.add("notes")) {
                    NotesMyFilesBridge.installNotes(this, cl);
                    reportHookStatus("notes", true);
                }
            } else if ("com.sec.android.app.myfiles".equals(pkg)) {
                if (mInstalledHooks.add("myfiles")) {
                    NotesMyFilesBridge.installMyFiles(this, cl);
                    reportHookStatus("myfiles", true);
                }
            } else if ("com.sec.android.app.samsungapps".equals(pkg)) {
                if (mInstalledHooks.add("galaxystore")) {
                    hookGalaxyStore(cl);
                    hookStoreAutoUpdateBlocker(cl, pkg);
                    reportHookStatus("galaxystore", true);
                }
            } else if ("com.android.vending".equals(pkg)) {
                if (mInstalledHooks.add("playstore")) {
                    hookStoreAutoUpdateBlocker(cl, pkg);
                    reportHookStatus("playstore", true);
                }
            } else if ("com.android.server.telecom".equals(pkg)) {
                hookTelecomThirdPartyCallLogs(cl, false);
                reportHookStatus("telecom", true);
            } else if ("com.samsung.android.app.sharelive".equals(pkg)) {
                if (mInstalledHooks.add("quickshare")) {
                    hookQuickShareTapToShare(cl);
                    reportHookStatus("quickshare", true);
                }
            } else if ("com.samsung.android.da.daagent".equals(pkg)) {
                if (mInstalledHooks.add("daagent")) {
                    DualMessengerHook.installInDaAgent(this, cl);
                    reportHookStatus("daagent", true);
                }
            } else if ("com.google.android.gms".equals(pkg)) {
                if (mProcessName == null || "com.google.android.gms".equals(mProcessName)) {
                    if (mInstalledHooks.add("gms")) {
                        hookGmsGestureExchange(cl);
                        reportHookStatus("gms_gestureexchange", true);
                    }
                }
            } else if (SamsungWalletCscHook.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("wallet:" + pkg)) {
                    SamsungWalletCscHook.install(this, cl, pkg);
                    reportHookStatus("wallet", true);
                }
            } else if (OneHandedModeHook.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("onehand") && OneHandedModeHook.install(this, cl)) {
                    reportHookStatus("onehand", true);
                }
            } else if (AndroidAutoPolicy.isTargetPackage(pkg)) {
                String procKey = mProcessName != null ? mProcessName : pkg;
                if (mInstalledHooks.add("android_auto:" + procKey)
                        && AndroidAutoHooks.install(this, cl, procKey)) {
                    reportHookStatus("android_auto", true);
                }
            } else if (GboardHooks.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("gboard") && GboardHooks.install(this, cl)) {
                    reportHookStatus("gboard", true);
                }
            } else if (GooglePhotosSpoofHook.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("photos") && GooglePhotosSpoofHook.install(this, cl)) {
                    reportHookStatus("photos", true);
                }
            } else if (GoogleMapsHooks.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("maps") && GoogleMapsHooks.install(this, cl)) {
                    reportHookStatus("maps", true);
                }
            } else if (DiscoverAdsHook.isTargetPackage(pkg)) {
                if (mInstalledHooks.add("discover") && DiscoverAdsHook.install(this, cl, mProcessName)) {
                    reportHookStatus("discover", true);
                }
            } else if (PausePointBrowserHook.isTargetPackage(pkg)) {
                if ((mProcessName == null || pkg.equals(mProcessName))
                        && mInstalledHooks.add("pause_point_browser")
                        && PausePointBrowserHook.install(this, cl, pkg)) {
                    reportHookStatus("pause_point_browser", true);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error in onPackageReady for " + pkg, t);
            reportHookError("package:" + pkg, t.getMessage());
        }
    }

    /**
     * Samsung Camera hooks:
     * Unlocks Log Video and 4K60 lens switching (all optical lenses, 60/120 fps on tele).
     */

    // ---------------------------------------------------------------- camera device features

    /** Boolean device-feature tags (stable enum constant names, unlike the obfuscated classes). */
    private static final String[] CAM_LOG_VIDEO_TAGS = {
        "SUPPORT_LOG_VIDEO", "SUPPORT_FRONT_LOG_VIDEO"
    };

    private static final String[] CAM_LENS_TAGS = {
        // Optical lens table + seamless (lens) switching while recording UHD 60 fps.
        // NOTE: only tags that are already true on a stock S23 Ultra are listed; the ones that
        // crash the bokeh pipeline on this firmware (SUPPORT_BACK_PORTRAIT_SECOND_TELE_DUAL,
        // SUPPORT_BACK_PORTRAIT_VIDEO_SEAMLESS_ZOOM, SUPPORT_PORTRAIT_SEAMLESS_ZOOM) and the
        // unsupported tele 120 fps tags are deliberately NOT forced.
        "SUPPORT_BACK_WIDE_CAMERA",
        "SUPPORT_BACK_TELE_CAMERA",
        "SUPPORT_BACK_SECOND_TELE_CAMERA",
        "SUPPORT_BACK_WIDE_PRO",
        "SUPPORT_BACK_TELE_PRO",
        "SUPPORT_BACK_SECOND_TELE_PRO",
        "SUPPORT_SEAMLESS_ZOOM",
        "SUPPORT_CAMERA_ASSISTANT_AUTO_LENS_SWITCHING",
        "SUPPORT_PRO_VIDEO_WIDE_LENS_60FPS",
        "SUPPORT_PRO_VIDEO_TELE_LENS_60FPS",
        "SUPPORT_PRO_VIDEO_SECOND_TELE_LENS_60FPS"
    };

    /**
     * Shutter sound tags. SUPPORT_SHUTTER_SOUND_MENU is what makes the "Shutter sound" row
     * appear in the camera settings; the actual mute is decided by isPlaySoundAvailable()
     * (a8.v.g) which reads setting SHUTTER_SOUND (see the hook below).
     */
    private static final String CAM_SHUTTER_MENU_TAG = "SUPPORT_SHUTTER_SOUND_MENU";

    /** 24 fps in every video mode the map already lists (stock hides the 24 fps entries
     *  in the normal Video mode UI; the map rows themselves are present but gated). */
    private static final String[] CAM_24FPS_TAGS = {
        "SUPPORT_24FPS", "SUPPORT_CAMCORDER_24FPS", "SUPPORT_VIDEO_24FPS"
    };

    /** Flash (torch) usable with the 0.6x ultra-wide lens in photo and video. */
    private static final String[] CAM_ULTRAWIDE_FLASH_TAGS = {
        // Stock already allows flash on the wide lens in photo mode; these are the extra
        // gates Samsung uses for the 0.6x lens in video / Pro video.
        "SUPPORT_FLASH_IN_WIDE_LENS_VIDEO", "SUPPORT_PRO_VIDEO_WIDE_LENS_FLASH",
        "SUPPORT_WIDE_LENS_FLASH_IN_VIDEO"
    };

    /** On-screen zoom slider (rocker) while recording video. */
    private static final String[] CAM_ZOOM_ROCKER_TAGS = {
        "SUPPORT_VIDEO_MODE_ZOOM_ROCKER"
    };

    /** Motion Photo extras Samsung gates behind floating features the S23 does not ship:
     * AUTO trim mode (OFF/AUTO/ON select menu instead of a toggle), capture-range choice,
     * shutter-sound timing/type settings and VDIS info for the motion clip. */
    private static final String[] CAM_MOTION_PHOTO_TAGS = {
        "SUPPORT_MOTION_PHOTO_AUTO_TRIM_MODE", "SUPPORT_MOTION_PHOTO_CAPTURE_MODE",
        "SUPPORT_MOTION_PHOTO_SHUTTER_SOUND_TIMING", "SUPPORT_MOTION_PHOTO_SHUTTER_SOUND_TYPE",
        "SUPPORT_MOTION_PHOTO_VDIS"
    };

    /** Zoom levels of the 3x and 10x tele lenses. */
    private static final String CAM_TELE_ZOOM_TAG = "BACK_TELE_CAMERA_ZOOM_LEVEL";
    private static final String CAM_SECOND_TELE_ZOOM_TAG = "BACK_SECOND_TELE_CAMERA_ZOOM_LEVEL";

    // ------------------------------------------------- per-resolution camcorder feature map

    /**
     * Obfuscated holders of the parsed camera-feature.xml map. One UI 9 (camera 17.x) exposes the
     * per-resolution camcorder map through e5.g.n(Le5.l) / e5.f.r1(Le5.l); older builds used
     * CameraResolutionMap#getBackCamcorderFeature. The class names are version specific, the tag
     * enum constant names (BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_...) are not, so the methods are
     * discovered by signature (one enum argument, Map result) instead of by name.
     */
    private static final String[] FEATURE_MAP_CLASS_CANDIDATES = {
        "e5.g", "e5.f", "com.sec.android.app.camera.util.CameraResolutionMap"
    };

    private static final String BACK_UHD_60 =
            "BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS";
    private static final String BACK_UHD_120 =
            "BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_120FPS";
    private static final String FRONT_UHD_120 =
            "FRONT_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_120FPS";
    private static final String BACK_WIDE_UHD_120 =
            "BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X1644_120FPS";
    private static final String FRONT_UHD_60 =
            "FRONT_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS";

    /** Keys of the "CAMCORDER_RESOLUTION_FEATURE_MAP_*" entry (CameraResolution.FEATURE_INDEX_*). */
    private static final String FEATURE_SEAMLESS_ZOOM = "seamless-zoom-support";
    private static final String FEATURE_TOUCH_AF = "touch-af";
    private static final String FEATURE_SUPPORTED_MODE = "supported-mode";
    private static final String FEATURE_VALUE = "value";
    private static final String MODE_SLOW_MOTION = "slow_motion";

    /** Returns the forced boolean for a device-feature tag, or null to leave the original value. */
    private Boolean forcedBooleanTag(String tag) {
        reloadCamPrefs();
        if (tag == null) return null;
        if (mCamLogVideo) {
            for (String t : CAM_LOG_VIDEO_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        if (mCamLenses) {
            for (String t : CAM_LENS_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        if (mCamShutterMute && CAM_SHUTTER_MENU_TAG.equals(tag)) return Boolean.TRUE;
        if (mCam24Fps) {
            for (String t : CAM_24FPS_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        if (mCamUltraFlash) {
            for (String t : CAM_ULTRAWIDE_FLASH_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        if (mCamZoomRocker) {
            for (String t : CAM_ZOOM_ROCKER_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        if (mCamMotionExtras) {
            for (String t : CAM_MOTION_PHOTO_TAGS) {
                if (t.equals(tag)) return Boolean.TRUE;
            }
        }
        return null;
    }

    /** Returns the forced float for a device-feature tag, or null to leave the original value. */
    private Float forcedFloatTag(String tag) {
        reloadCamPrefs();
        if (!mCamLenses || tag == null) return null;
        if (CAM_SECOND_TELE_ZOOM_TAG.equals(tag)) return 10.0f;
        if (CAM_TELE_ZOOM_TAG.equals(tag)) return 3.0f;
        return null;
    }

    private void logForcedTag(String tag, String orig, String value) {
        int n = mForcedTagCount++;
        if (n < 60) Log.i(TAG, "Forced camera feature " + tag + ": " + orig + " -> " + value);
    }

    private void hookCamera(ClassLoader cl) {
        Log.i(TAG, "Starting hookCamera...");

        // 1. Safe Resolution resolver to handle RESOLUTION_ strings and prevent crashes
        try {
            Class<?> resCls = cl.loadClass("com.sec.android.app.camera.interfaces.Resolution");
            hookAllMethods(resCls, "getResolution", chain -> {
                Object arg = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if (arg instanceof String && ((String) arg).startsWith("RESOLUTION_")) {
                    String s = ((String) arg).substring(11).toLowerCase(Locale.ROOT);
                    try {
                        java.util.Map<String, Object> map = mResolutionMap;
                        if (map == null) {
                            Method valuesMethod = resCls.getMethod("values");
                            Method getStringMethod = resCls.getMethod("getString");
                            Object[] values = (Object[]) valuesMethod.invoke(null);
                            java.util.HashMap<String, Object> built = new java.util.HashMap<>();
                            if (values != null) {
                                for (Object r : values) {
                                    String str = (String) getStringMethod.invoke(r);
                                    if (str != null) {
                                        built.put(str.toLowerCase(Locale.ROOT), r);
                                    }
                                }
                            }
                            mResolutionMap = built;
                            map = built;
                        }
                        Object hit = map.get(s);
                        if (hit != null) return hit;
                    } catch (Throwable ignored) {}
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }

        // 2. Camera 17+ (One UI 9) stores its device features in EnumMap<tag, value>, where the tag
        //    enum constant names are stable ("SUPPORT_LOG_VIDEO", ...) while all class names are
        //    obfuscated and change between builds (17.0.00.43 uses e5.d / e5.f / e5.g, older
        //    builds used P1.f / O1.f, ...). Hooking EnumMap.put therefore works for every version.
        mCamLogVideo = isPref(PrefKeys.CAMERA_LOG_VIDEO, true);
        mCamLenses = isPref(PrefKeys.CAMERA_4K60_LENSES, true);
        mCamJpeg100 = isPref(PrefKeys.CAMERA_JPEG_100, true);
        mCamShutterMute = isPref(PREF_CAM_SHUTTER_MUTE, true);
        mCam4k120SlowMo = isPref(PREF_CAM_4K120_SLOWMO, true);
        mCamFront4k60 = isPref(PREF_CAM_FRONT_4K60, true);
        mCam24Fps = isPref(PrefKeys.CAMERA_24FPS, false);
        mCamUltraFlash = isPref(PrefKeys.CAMERA_ULTRAWIDE_FLASH, false);
        mCamZoomRocker = isPref(PrefKeys.CAMERA_VIDEO_ZOOM_ROCKER, false);
        mCamPro200Mp = isPref(PrefKeys.CAMERA_PRO_200MP, false);
        mCamMotionExtras = isPref(PrefKeys.CAMERA_MOTION_PHOTO_EXTRAS, false);
        try {
            hookAllMethods(EnumMap.class, "put", chain -> {
                List<Object> args = chain.getArgs();
                if (args.size() >= 2) {
                    Object key = args.get(0);
                    Object value = args.get(1);
                    if (key instanceof Enum && value != null) {
                        String name = ((Enum<?>) key).name();
                        if (value instanceof Boolean) {
                            Boolean forced = forcedBooleanTag(name);
                            if (forced != null) {
                                logForcedTag(name, String.valueOf(value), String.valueOf(forced));
                                return chain.proceed(new Object[]{key, forced});
                            }
                        } else if (value instanceof Float) {
                            Float forced = forcedFloatTag(name);
                            if (forced != null) {
                                logForcedTag(name, String.valueOf(value), String.valueOf(forced));
                                return chain.proceed(new Object[]{key, forced});
                            }
                        }
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked EnumMap.put for camera device features (logVideo=" + mCamLogVideo
                    + ", 4k60=" + mCamLenses + ", pro200Mp=" + mCamPro200Mp + ")");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook EnumMap.put", t);
        }

        hookCameraResolutionMap(cl);
    }

    /**
     * Exposes 12M / 50M / 200M picture-size selection in Pro mode on Samsung Camera 17.0.00.43.
     * Swaps BACK_CAMERA_PRO_PICTURE_SIZE_TOGGLE_MENU for BACK_CAMERA_PICTURE_SIZE_MENU in quick
     * settings lists (ed.d#e/f), and passes through stored 200 MP selections in vc.e0#b() where
     * Pro mode otherwise hardcodes pictureSize=2 (50 MP).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void hookCameraPro200Mp(ClassLoader cl) {
        try {
            Class<?> edDCls = cl.loadClass("ed.d");
            Class<?> j0Enum = cl.loadClass("l9.j0");
            Object proToggle = Enum.valueOf((Class<Enum>) j0Enum, "BACK_CAMERA_PRO_PICTURE_SIZE_TOGGLE_MENU");
            Object sizeMenu = Enum.valueOf((Class<Enum>) j0Enum, "BACK_CAMERA_PICTURE_SIZE_MENU");
            int hooked = 0;
            for (String methodName : new String[]{"e", "f"}) {
                try {
                    Method m = edDCls.getDeclaredMethod(methodName);
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        Object ret = chain.proceed();
                        reloadCamPrefs();
                        if (mCamPro200Mp && ret instanceof List) {
                            List<Object> list = (List<Object>) ret;
                            int idx = list.indexOf(proToggle);
                            if (idx >= 0) {
                                try {
                                    list.set(idx, sizeMenu);
                                    return list;
                                } catch (UnsupportedOperationException uoe) {
                                    List<Object> copy = new ArrayList<>(list);
                                    copy.set(idx, sizeMenu);
                                    return copy;
                                }
                            }
                        }
                        return ret;
                    });
                    hooked++;
                } catch (Throwable inner) {
                    Log.w(TAG, "Failed to hook ed.d#" + methodName + " for Pro 200 MP: " + inner.getMessage());
                }
            }
            Log.i(TAG, "Hooked " + hooked + " ed.d methods for Pro 12M/50M/200M menu");
        } catch (Throwable t) {
            reportIssue("camera", "ed.d Pro 200 MP", t);
        }

        try {
            Class<?> vcE0Cls = cl.loadClass("vc.e0");
            Field e0FieldB = vcE0Cls.getDeclaredField("b");
            e0FieldB.setAccessible(true);
            Class<?> vcJCls = cl.loadClass("vc.j");
            Class<?> f0Enum = cl.loadClass("l9.f0");
            Object modeCustomSetting = Enum.valueOf((Class<Enum>) f0Enum, "MODE_CUSTOM_SETTING");
            Object backCamResKey = Enum.valueOf((Class<Enum>) f0Enum, "BACK_CAMERA_RESOLUTION");
            Method vcJX = vcJCls.getDeclaredMethod("x", f0Enum);
            vcJX.setAccessible(true);
            Method vcJA = vcJCls.getDeclaredMethod("A", f0Enum);
            vcJA.setAccessible(true);
            Class<?> teC0 = cl.loadClass("te.c0");
            Method teC0L = teC0.getDeclaredMethod("l", int.class);
            teC0L.setAccessible(true);
            Method teC0T = teC0.getDeclaredMethod("T", int.class);
            teC0T.setAccessible(true);
            Method teC0J = teC0.getDeclaredMethod("j", int.class, int.class);
            teC0J.setAccessible(true);

            Method e0B = vcE0Cls.getDeclaredMethod("b");
            e0B.setAccessible(true);
            hook(e0B).intercept(chain -> {
                Object ret = chain.proceed();
                reloadCamPrefs();
                if (!mCamPro200Mp || !(ret instanceof Integer)) return ret;
                try {
                    Object vcJ = e0FieldB.get(chain.getThisObject());
                    if (vcJ != null && Integer.valueOf(3).equals(vcJX.invoke(vcJ, modeCustomSetting))) {
                        int resId = (Integer) ret;
                        int retPicSize = (Integer) teC0L.invoke(null, resId);
                        if (retPicSize == 2) {
                            int storedRes = (Integer) vcJA.invoke(vcJ, backCamResKey);
                            int storedPicSize = (Integer) teC0L.invoke(null, storedRes);
                            if (storedPicSize == 3) {
                                int ratio = (Integer) teC0T.invoke(null, resId);
                                int res200 = (Integer) teC0J.invoke(null, 3, ratio);
                                if (mPro200MpLogged.compareAndSet(false, true)) {
                                    Log.i(TAG, "Pro mode resolution 50 MP (" + resId + ") -> 200 MP (" + res200 + "), ratio=" + ratio);
                                }
                                return res200;
                            }
                        }
                    }
                } catch (Throwable inner) {
                    Log.w(TAG, "vc.e0#b Pro 200 MP override failed: " + inner.getMessage());
                }
                return ret;
            });
            Log.i(TAG, "Hooked vc.e0#b for Pro 200 MP");
        } catch (Throwable t) {
            reportIssue("camera", "vc.e0 Pro 200 MP", t);
        }
    }

    /**
     * Per-resolution camcorder feature map. Stock camera-feature.xml keeps
     * BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS at seamless-zoom-support="false", and
     * Camera#isSeamlessZoomAvailable() returns exactly that flag while recording — which is why the
     * camera falls back to remosaic crop zoom and the lens buttons disappear in UHD 60 fps.
     * The 120 fps entry is likewise supported-mode="pro_video" only, so it never shows up in Slow
     * motion. Both are patched here instead of on disk (the map is what every getter reads).
     */
    private void hookCameraResolutionMap(ClassLoader cl) {
        Class<?> mapCls = null;
        for (String name : FEATURE_MAP_CLASS_CANDIDATES) {
            try {
                mapCls = cl.loadClass(name);
                Log.i(TAG, "Using camcorder feature map holder " + name);
                break;
            } catch (Throwable ignored) {
            }
        }
        if (mapCls == null) {
            Log.w(TAG, "Camcorder feature map holder not found, 4K60 lenses / 4K120 stay stock");
            return;
        }

        int count = 0;
        for (Method m : mapCls.getDeclaredMethods()) {
            Class<?>[] params = m.getParameterTypes();
            if (params.length != 1 || !params[0].isEnum()) continue;
            if (!java.util.Map.class.isAssignableFrom(m.getReturnType())) continue;
            try {
                hook(m).intercept(chain -> patchCamcorderFeature(chain, chain.proceed()));
                count++;
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook " + m.getName() + ": " + t.getMessage());
            }
        }
        Log.i(TAG, "Hooked " + count + " camcorder feature map getters on " + mapCls.getName()
                + " (4k60Lenses=" + mCamLenses + ", 4k120SlowMotion=" + mCam4k120SlowMo
                + ", front4k60Af=" + mCamFront4k60 + ")");
    }

    /**
     * The hook is installed before ActivityThread.currentApplication() exists in the camera
     * process, so the prefs read at install time always fell back to the defaults. Re-read them
     * once a context is available (the map getters run well after that).
     */
    private void loadCameraImageTuningPrefs() {
        mCamImageTuning = isPref(PrefKeys.CAMERA_IMAGE_TUNING, false);
        mCamSharpnessMode = CameraImageTuning.normalizeSharpnessMode(
                getIntPref(PrefKeys.CAMERA_SHARPNESS_MODE, CameraImageTuning.SHARPNESS_STOCK));
        mCamSharpnessStrength = CameraImageTuning.normalizePercent(
                getIntPref(PrefKeys.CAMERA_SHARPNESS_STRENGTH, CameraImageTuning.DEFAULT_PERCENT));
        mCamNoiseReductionMode = CameraImageTuning.normalizeNoiseReductionMode(
                getIntPref(PrefKeys.CAMERA_NOISE_REDUCTION_MODE, CameraImageTuning.STOCK));
        mCamAiDenoiser = CameraImageTuning.normalizeAiDenoiser(
                getIntPref(PrefKeys.CAMERA_AI_DENOISER, CameraImageTuning.STOCK));
        mCamLtmDynamic = CameraImageTuning.normalizePercent(
                getIntPref(PrefKeys.CAMERA_LTM_DYNAMIC_CONTRAST, CameraImageTuning.DEFAULT_PERCENT));
        mCamLtmDark = CameraImageTuning.normalizePercent(
                getIntPref(PrefKeys.CAMERA_LTM_DARK_BOOST, CameraImageTuning.DEFAULT_PERCENT));
        mCamLtmBright = CameraImageTuning.normalizePercent(
                getIntPref(PrefKeys.CAMERA_LTM_BRIGHT_SUPPRESS, CameraImageTuning.DEFAULT_PERCENT));
        mCamColorIntensity = CameraImageTuning.normalizeUnsignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_INTENSITY, CameraImageTuning.DEFAULT_INTENSITY));
        mCamColorContrast = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_CONTRAST, 0));
        mCamColorSaturation = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_SATURATION, 0));
        mCamColorHighlight = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_HIGHLIGHT, 0));
        mCamColorShadows = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_SHADOWS, 0));
        mCamColorTemperature = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_TEMPERATURE, 0));
        mCamColorTint = CameraImageTuning.normalizeSignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_TINT, 0));
        mCamColorGrain = CameraImageTuning.normalizeUnsignedColor(
                getIntPref(PrefKeys.CAMERA_COLOR_GRAIN, 0));
    }

    private void reloadCamPrefs() {
        if (mCamPrefsLoaded) return;
        // systemContext() returns the non-null "android" framework context before the app
        // exists, so it must NOT be used as the readiness check here.
        if (currentApp() == null) return;
        mCamLogVideo = isPref(PrefKeys.CAMERA_LOG_VIDEO, true);
        mCamLenses = isPref(PrefKeys.CAMERA_4K60_LENSES, true);
        mCamJpeg100 = isPref(PrefKeys.CAMERA_JPEG_100, true);
        mCamShutterMute = isPref(PREF_CAM_SHUTTER_MUTE, true);
        mCam4k120SlowMo = isPref(PREF_CAM_4K120_SLOWMO, true);
        mCamFront4k60 = isPref(PREF_CAM_FRONT_4K60, true);
        mCam24Fps = isPref(PrefKeys.CAMERA_24FPS, false);
        mCamUltraFlash = isPref(PrefKeys.CAMERA_ULTRAWIDE_FLASH, false);
        mCamZoomRocker = isPref(PrefKeys.CAMERA_VIDEO_ZOOM_ROCKER, false);
        mCamPro200Mp = isPref(PrefKeys.CAMERA_PRO_200MP, false);
        mCamMotionExtras = isPref(PrefKeys.CAMERA_MOTION_PHOTO_EXTRAS, false);
        loadCameraImageTuningPrefs();
        mCamPrefsLoaded = true;
        Log.i(TAG, "Camcorder prefs loaded: logVideo=" + mCamLogVideo
                + " jpeg100=" + mCamJpeg100 + " shutterMute=" + mCamShutterMute
                + " 4k60=" + mCamLenses + " 4k120=" + mCam4k120SlowMo
                + " front4k60=" + mCamFront4k60 + " 24fps=" + mCam24Fps
                + " ultraFlash=" + mCamUltraFlash + " zoomRocker=" + mCamZoomRocker
                + " pro200Mp=" + mCamPro200Mp + " motionExtras=" + mCamMotionExtras);
    }

    /**
     * Returns a copy of the per-resolution feature map with our overrides applied. The original may
     * be shared/unmodifiable, so entries are copied into a plain HashMap; callers only read from it.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object patchCamcorderFeature(XposedInterface.Chain chain, Object original) {
        if (!(original instanceof java.util.Map)) return original;
        reloadCamPrefs();
        Object arg = chain.getArgs().isEmpty() ? null : chain.getArg(0);
        if (!(arg instanceof Enum)) return original;

        String tag = ((Enum<?>) arg).name();
        boolean wantLenses = mCamLenses && BACK_UHD_60.equals(tag);
        boolean wantSlowMo = mCam4k120SlowMo
                && (BACK_UHD_120.equals(tag) || FRONT_UHD_120.equals(tag) || BACK_WIDE_UHD_120.equals(tag));
        boolean wantFrontAf = mCamFront4k60 && FRONT_UHD_60.equals(tag);
        boolean want24 = mCam24Fps && tag != null && tag.endsWith("_24FPS");
        if (!wantLenses && !wantSlowMo && !wantFrontAf && !want24) return original;

        java.util.Map src = (java.util.Map) original;
        Object modeObj = src.get(FEATURE_SUPPORTED_MODE);
        String mode = modeObj == null ? "" : modeObj.toString();
        boolean seamlessMissing = wantLenses
                && !"true".equals(String.valueOf(src.get(FEATURE_SEAMLESS_ZOOM)));
        boolean slowMoMissing = wantSlowMo && !mode.contains(MODE_SLOW_MOTION);
        boolean touchAfMissing = wantFrontAf && !"true".equals(String.valueOf(src.get(FEATURE_TOUCH_AF)));
        boolean videoModeMissing = want24 && !mode.contains("video");
        if (!seamlessMissing && !slowMoMissing && !touchAfMissing && !videoModeMissing) {
            return original;
        }

        java.util.HashMap<Object, Object> patched = new java.util.HashMap<>();
        for (Object entryObj : src.entrySet()) {
            java.util.Map.Entry entry = (java.util.Map.Entry) entryObj;
            patched.put(entry.getKey(), entry.getValue());
        }
        if (seamlessMissing) {
            patched.put(FEATURE_SEAMLESS_ZOOM, "true");
        }
        if (slowMoMissing) {
            patched.put(FEATURE_SUPPORTED_MODE, mode.isEmpty() ? MODE_SLOW_MOTION : mode + "," + MODE_SLOW_MOTION);
            patched.put(FEATURE_VALUE, "true");
        }
        if (touchAfMissing) {
            patched.put(FEATURE_TOUCH_AF, "true");
        }
        if (videoModeMissing) {
            patched.put(FEATURE_SUPPORTED_MODE, "video" + (mode.isEmpty() ? "" : "," + mode));
        }
        int n = mCamResolutionPatchCount++;
        if (n < 40) {
            Log.i(TAG, "Map query " + tag + " mode=" + mode + " -> patched=true");
        }
        return patched;
    }




    @SuppressWarnings({"unchecked", "rawtypes"})
    /**
     * 100% JPEG quality & Fallback prevention hooks
     */
    private void hookCameraJpeg(ClassLoader cl) {
        // Prevent optical fallback to digital crop (forces optical sensor 54 at 10x)
        try {
            Class<?> crbCls = CaptureRequest.Builder.class;
            hookAllMethods(crbCls, "build", chain -> {
                reloadCamPrefs();
                if (mCamLenses || mCamImageTuning) {
                    sInCameraRequestBuild.set(Boolean.TRUE);
                    try {
                        CaptureRequest.Builder b = (CaptureRequest.Builder) chain.getThisObject();
                        if (mCamLenses) {
                            b.set(KEY_DUAL_CAMERA_DISABLE, Boolean.TRUE);
                            Long curPolicy = b.get(KEY_SPECIAL_IMAGE_QUALITY_POLICY);
                            b.set(KEY_SPECIAL_IMAGE_QUALITY_POLICY, (curPolicy != null ? curPolicy : 0L) | 2L);
                        }
                        if (mCamImageTuning) applyCameraImageTuning(b);
                    } catch (Throwable t) {
                        Log.w(TAG, "Camera image tuning request apply failed: " + t);
                    } finally {
                        sInCameraRequestBuild.set(Boolean.FALSE);
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked CaptureRequest.Builder.build for dualCameraDisable & fallback prevention");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook CaptureRequest.Builder.build: " + t.getMessage());
        }

        try {
            hookAllMethods(CaptureRequest.Builder.class, "set", chain -> {
                if (Boolean.TRUE.equals(sInCameraRequestBuild.get())) {
                    return chain.proceed();
                }
                reloadCamPrefs();
                Object key = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if (key instanceof CaptureRequest.Key) {
                    String name = ((CaptureRequest.Key<?>) key).getName();
                    if (mCamLenses && "samsung.android.control.dualCameraDisable".equals(name)) {
                        return chain.proceed(new Object[]{key, Boolean.TRUE});
                    }
                    if (mCamLenses && "samsung.android.control.specialImageQualityPolicy".equals(name)) {
                        Object val = chain.getArg(1);
                        if (val instanceof Long) {
                            return chain.proceed(new Object[]{key, ((Long) val) | 2L});
                        }
                    }
                    if (mCamJpeg100 && CaptureRequest.JPEG_QUALITY.equals(key)) {
                        return chain.proceed(new Object[]{key, (byte) 100});
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}

        try {
            hookAllMethods(Bitmap.class, "compress", chain -> {
                reloadCamPrefs();
                if (mCamJpeg100) {
                    Object format = chain.getArg(0);
                    if (Bitmap.CompressFormat.JPEG.equals(format)) {
                        Object[] args = chain.getArgs().toArray();
                        args[1] = 100;
                        return chain.proceed(args);
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    /**
     * Camera 17 (One UI 9) picture pipeline: every enhancement stage is a core2 NodeChain that
     * NodeControllerComposer switches on via NodeChain#enableNodeChain(true). A disabled chain
     * forwards its input unchanged, so not enabling it leaves the raw ISP/JPEG result only.
     */
    /**
     * Settings.Global mirror read with the hooked app's own uid. systemContext() belongs to the
     * "android" package, so reading Settings through it throws SecurityException in app processes.
     */
    private boolean isPrefAppCtx(String key, boolean defVal) {
        return isPref(key, defVal);
    }

    /** Application object of the hooked process, or null outside an app process. */
    private static Context currentApp() {
        try {
            ensureActivityThreadMethods();
            Object app = sCurrentAppMethod.invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Camera-app prefs are writable by the Camera settings switch; they win over the mirror. */
    private SharedPreferences cameraPrefs(Context ctx) {
        return ctx.getSharedPreferences(ctx.getPackageName() + "_preferences", Context.MODE_PRIVATE);
    }

    /** Master switch in S23 Enhancer: unlocks the in-Camera toggle and allows skipping chains. */
    private boolean isSkipPostProcFeatureEnabled() {
        return isPrefAppCtx(PREF_CAM_SKIP_POSTPROC, false);
    }

    /**
     * Effective skip state: only active when the master switch in S23 Enhancer is enabled AND
     * the in-Camera settings switch (s23enh_skip_postproc) is turned ON (default false).
     */
    private volatile Boolean mSkipPostProcCache;
    private final java.util.concurrent.atomic.AtomicBoolean mSkipWatchersRegistered =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private final SharedPreferences.OnSharedPreferenceChangeListener mSkipPrefsListener =
            (sp, key) -> {
                if (CAM_UI_PREF_KEY.equals(key) || CAM_PREF_RESOLUTION.equals(key)) {
                    Context ctx = currentApp();
                    if (ctx != null) mSkipPostProcCache = computeSkipPostProc(ctx);
                }
            };

    private final ContentObserver mSkipMasterObserver = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            Context ctx = currentApp();
            if (ctx != null) mSkipPostProcCache = computeSkipPostProc(ctx);
        }
    };

    /** Cached effective skip state; recomputed only when a controlling preference changes. */
    private boolean isSkipPostProcEnabled() {
        Context ctx = currentApp();
        if (ctx != null) {
            ensureSkipWatchers(ctx);
            Boolean cached = mSkipPostProcCache;
            if (cached != null) return cached;
            boolean result = computeSkipPostProc(ctx);
            mSkipPostProcCache = result;
            return result;
        }
        return computeSkipPostProc(null);
    }

    private void ensureSkipWatchers(Context ctx) {
        if (!mSkipWatchersRegistered.compareAndSet(false, true)) return;
        try {
            cameraPrefs(ctx).registerOnSharedPreferenceChangeListener(mSkipPrefsListener);
        } catch (Throwable ignored) {
        }
        try {
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(GLOBAL_PREFIX + PREF_CAM_SKIP_POSTPROC),
                    false, mSkipMasterObserver);
        } catch (Throwable ignored) {
        }
    }

    /** Pure computation of the double gate (master mirror + camera switch). */
    private boolean computeSkipPostProc(Context ctx) {
        if (ctx == null || !isSkipPostProcFeatureEnabled()) return false;
        try {
            Map<String, ?> all = cameraPrefs(ctx).getAll();
            Object raw = all.get(CAM_UI_PREF_KEY);
            // Samsung's settings framework may store the value as a String.
            return raw instanceof Boolean ? (Boolean) raw
                    : raw != null && "true".equals(String.valueOf(raw));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Class<?> resolveCameraSettingsFragmentClass(ClassLoader cl) {
        try {
            Class<?> actCls = cl.loadClass("com.sec.android.app.camera.setting.CameraSettingActivity");
            Class<?> prefFragCls = cl.loadClass("androidx.preference.PreferenceFragmentCompat");
            for (Field f : actCls.getDeclaredFields()) {
                if (prefFragCls.isAssignableFrom(f.getType())) {
                    return f.getType();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            return cl.loadClass("sc.p1");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Adds a switch to the Camera settings screen when enabled in S23 Enhancer.
     * The switch is non-persistent, so the change listener stores it explicitly in Camera prefs.
     */
    private void hookCameraSettingsToggle(ClassLoader cl) {
        try {
            Class<?> fragCls = resolveCameraSettingsFragmentClass(cl);
            if (fragCls == null) {
                Log.w(TAG, "Camera settings fragment class not found");
                return;
            }
            hookAllMethods(fragCls, "onCreatePreferences", chain -> {
                Object result = chain.proceed();
                try {
                    Object fragment = chain.getThisObject();
                    Object screen = fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment);
                    if (screen != null) {
                        if (isSkipPostProcFeatureEnabled()) {
                            addSkipPostProcPref(cl, fragment, screen);
                        } else {
                            removeSkipPostProcPref(cl, screen);
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Skip-postproc switch injection failed: " + t);
                }
                return result;
            });
            // The Camera settings fragment assigns its own OnPreferenceClickListener to every row
            // after onCreatePreferences, so ours has to be re-attached later to win the field.
            hookAllMethods(fragCls, "onResume", chain -> {
                Object result = chain.proceed();
                try {
                    Object fragment = chain.getThisObject();
                    Object screen = fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment);
                    if (screen != null) {
                        if (isSkipPostProcFeatureEnabled()) {
                            addSkipPostProcPref(cl, fragment, screen);
                            attachSkipPrefListener(cl, fragment);
                        } else {
                            removeSkipPostProcPref(cl, screen);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
            Log.i(TAG, "Hooked Camera settings screen (" + fragCls.getName() + ") for skip-post-processing switch");
        } catch (Throwable t) {
            reportIssue("camera", "Camera settings screen", t);
        }
    }

    private void removeSkipPostProcPref(ClassLoader cl, Object screen) throws Throwable {
        Class<?> groupCls = cl.loadClass("androidx.preference.PreferenceGroup");
        Object pref = groupCls.getMethod("findPreference", CharSequence.class).invoke(screen, CAM_UI_PREF_KEY);
        if (pref == null) return;
        Class<?> prefCls = cl.loadClass("androidx.preference.Preference");
        Object parent = prefCls.getMethod("getParent").invoke(pref);
        if (parent != null) {
            groupCls.getMethod("removePreference", prefCls).invoke(parent, pref);
        } else {
            groupCls.getMethod("removePreference", prefCls).invoke(screen, pref);
        }
    }

    private void addSkipPostProcPref(ClassLoader cl, Object fragment, Object screen) throws Throwable {
        Class<?> groupCls = cl.loadClass("androidx.preference.PreferenceGroup");
        if (groupCls.getMethod("findPreference", CharSequence.class).invoke(screen, CAM_UI_PREF_KEY) != null) return;

        Context ctx = (Context) cl.loadClass("androidx.fragment.app.Fragment")
                .getMethod("getContext").invoke(fragment);
        if (ctx == null) return;

        boolean cs = isCzech(ctx);
        Class<?> prefCls = cl.loadClass("androidx.preference.SwitchPreferenceCompat");
        Object pref = prefCls.getConstructor(Context.class).newInstance(ctx);
        prefCls.getMethod("setKey", String.class).invoke(pref, CAM_UI_PREF_KEY);
        prefCls.getMethod("setTitle", CharSequence.class).invoke(pref,
                cs ? "P\u0159esko\u010Dit post-procesing" : "Skip post-processing");
        prefCls.getMethod("setSummary", CharSequence.class).invoke(pref,
                cs ? "Fotky p\u0159esko\u010D\u00ED redukci \u0161umu, HDR, AI ISP a dal\u0161\u00ED zpracov\u00E1n\u00ED Samsung. Projev\u00ED se okam\u017Eit\u011B u dal\u0161\u00EDch sn\u00EDmk\u016F."
                   : "Photos bypass noise reduction, HDR, AI ISP and other Samsung processing. Takes effect immediately for new photos.");
        prefCls.getMethod("setPersistent", boolean.class).invoke(pref, false);
        prefCls.getMethod("setChecked", boolean.class).invoke(pref, isSkipPostProcEnabled());

        Class<?> catCls = cl.loadClass("androidx.preference.PreferenceCategory");
        Object target = screen;
        int count = (Integer) groupCls.getMethod("getPreferenceCount").invoke(screen);
        for (int i = 0; i < count; i++) {
            Object p = groupCls.getMethod("getPreference", int.class).invoke(screen, i);
            if (catCls.isInstance(p)) { target = p; break; }
        }
        groupCls.getMethod("addPreference", cl.loadClass("androidx.preference.Preference"))
                .invoke(target, pref);
    }

    private void attachSkipPrefListener(ClassLoader cl, Object fragment) throws Throwable {
        Object screen = fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment);
        if (screen == null) return;
        Class<?> groupCls = cl.loadClass("androidx.preference.PreferenceGroup");
        Object pref = groupCls.getMethod("findPreference", CharSequence.class).invoke(screen, CAM_UI_PREF_KEY);
        if (pref == null) return;
        Context ctx = (Context) cl.loadClass("androidx.fragment.app.Fragment")
                .getMethod("getContext").invoke(fragment);
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        Class<?> prefCls = cl.loadClass("androidx.preference.Preference");
        prefCls.getMethod("setOnPreferenceClickListener",
                cl.loadClass("androidx.preference.Preference$OnPreferenceClickListener"))
                .invoke(pref, java.lang.reflect.Proxy.newProxyInstance(cl,
                        new Class<?>[]{cl.loadClass("androidx.preference.Preference$OnPreferenceClickListener")},
                        (proxy, method, args) -> {
                            String mName = method.getName();
                            if ("equals".equals(mName)) return proxy == (args != null && args.length > 0 ? args[0] : null);
                            if ("hashCode".equals(mName)) return System.identityHashCode(proxy);
                            if ("toString".equals(mName)) return "S23CamSkipPrefClick";
                            if (!"onPreferenceClick".equals(mName)) return false;
                            boolean next = !isSkipPostProcEnabled();
                            cameraPrefs(appCtx).edit().putBoolean(CAM_UI_PREF_KEY, next).apply();
                            Class<?> switchCls = cl.loadClass("androidx.preference.TwoStatePreference");
                            switchCls.getMethod("setChecked", boolean.class).invoke(pref, next);
                            Log.i(TAG, "Camera settings: skip post-processing = " + next);
                            return true;
                        }));
    }
    /** Phase 1 still-capture tags. Preview/video intents are deliberately left alone. */
    private void applyCameraImageTuning(CaptureRequest.Builder b) {
        Integer intent = b.get(CaptureRequest.CONTROL_CAPTURE_INTENT);
        int intentValue = intent == null ? -1 : intent.intValue();
        // STILL_CAPTURE=2, ZERO_SHUTTER_LAG=5, MANUAL=6. Null is kept for Samsung builders
        // that do not populate the intent; A/B logs below show which case occurs.
        if (intent != null && intentValue != 2 && intentValue != 5 && intentValue != 6) return;

        int[] edge = CameraImageTuning.edgeModes(mCamSharpnessMode);
        if (edge[0] != CameraImageTuning.LEAVE_TAG) {
            b.set(CaptureRequest.EDGE_MODE, edge[0]);
        }
        if (edge[1] != CameraImageTuning.LEAVE_TAG) {
            b.set(KEY_SAMSUNG_EDGE_MODE, edge[1]);
        }
        if (mCamSharpnessMode == CameraImageTuning.SHARPNESS_CUSTOM) {
            // HAL normalizes strength/range; 0 would be rewritten to 1.0 by camera.qcom.so,
            // so custom 0% is sent as 1/100 instead of a literal zero.
            b.set(KEY_SHARPNESS_STRENGTH, Math.max(1, mCamSharpnessStrength));
            b.set(KEY_SHARPNESS_RANGE, 100);
        }
        if (mCamNoiseReductionMode != CameraImageTuning.STOCK) {
            b.set(CaptureRequest.NOISE_REDUCTION_MODE, mCamNoiseReductionMode);
        }
        if (mCamAiDenoiser != CameraImageTuning.STOCK) {
            b.set(KEY_AI_DENOISER, mCamAiDenoiser);
        }
        if (mCamLtmDynamic != CameraImageTuning.DEFAULT_PERCENT) {
            b.set(KEY_LTM_DYNAMIC_CONTRAST, CameraImageTuning.percentToFloat(mCamLtmDynamic));
        }
        if (mCamLtmDark != CameraImageTuning.DEFAULT_PERCENT) {
            b.set(KEY_LTM_DARK_BOOST, CameraImageTuning.percentToFloat(mCamLtmDark));
        }
        if (mCamLtmBright != CameraImageTuning.DEFAULT_PERCENT) {
            b.set(KEY_LTM_BRIGHT_SUPPRESS, CameraImageTuning.percentToFloat(mCamLtmBright));
        }
        String signature = "intent=" + intentValue + " sharpMode=" + mCamSharpnessMode
                + " sharpStrength=" + mCamSharpnessStrength + " nr=" + mCamNoiseReductionMode
                + " aiDenoiser=" + mCamAiDenoiser + " ltm=" + mCamLtmDynamic + "/"
                + mCamLtmDark + "/" + mCamLtmBright;
        if (!signature.equals(mLastTuningLogSignature)) {
            mLastTuningLogSignature = signature;
            Log.i(TAG, "Camera image tuning request: " + signature);
        }
    }

    /**
     * Phase 1 COLOR_TUNE injection. Only replaces a missing/NONE/empty filter, so a stock
     * filter chosen in Camera or Pro manual colour tune is never overridden.
     */
    private void hookCameraImageTuning(ClassLoader cl) {
        String[] makers = {
                "AiHighResPhotoMaker", "AutoPhotoMaker", "DualBokehPhotoMaker",
                "MidHighResPhotoMaker", "PortraitZoomPhotoMaker", "ProLitePhotoMaker",
                "ProPhotoMaker", "SaliencyFoodPhotoMaker", "SingleBokehPhotoMaker",
                "SinglePortraitPhotoMaker"
        };
        int hooked = 0;
        for (String maker : makers) {
            try {
                Class<?> makerCls = cl.loadClass("com.samsung.android.camera.core2.maker." + maker);
                hookAllMethods(makerCls, "setFilterInfo", chain -> {
                    reloadCamPrefs();
                    Object original = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                    boolean active = mCamImageTuning && CameraImageTuning.isColorTuneActive(
                            mCamColorContrast, mCamColorSaturation, mCamColorHighlight,
                            mCamColorShadows, mCamColorTemperature, mCamColorTint, mCamColorGrain);
                    Object replacement = null;
                    String originalDesc = describeFilterInfo(original);
                    if (active && isReplaceableFilterInfo(original)) {
                        try {
                            replacement = buildColorTuneFilterInfo(cl);
                        } catch (Throwable t) {
                            Log.w(TAG, "COLOR_TUNE build failed on " + maker + ": " + t);
                        }
                    }
                    if (mFilterInfoLogCount.incrementAndGet() <= 30 || replacement != null) {
                        Log.i(TAG, "setFilterInfo " + maker + " original=" + originalDesc
                                + " tuning=" + mCamImageTuning + " active=" + active
                                + " replaced=" + (replacement != null));
                    }
                    return replacement != null
                            ? chain.proceed(new Object[]{replacement}) : chain.proceed();
                });
                hooked++;
            } catch (Throwable t) {
                Log.w(TAG, "COLOR_TUNE hook failed for " + maker + ": " + t.getMessage());
            }
        }
        Log.i(TAG, "Hooked setFilterInfo on " + hooked + "/" + makers.length + " photo makers");
        // setFilterInfo only runs when MakerPrivateKey.P is already present. With no stock
        // filter it is absent, so inject it at NodeChainConfiguration.getFilterMode(): that
        // is called while the configuration decides whether a filter chain is required,
        // and the composer later reads the same makerPrivateKeys map.
        try {
            Class<?> configCls = cl.loadClass(
                    "com.samsung.android.camera.core2.processor.container.NodeChainConfiguration");
            hookAllMethods(configCls, "getFilterMode", chain -> {
                Object result = chain.proceed();
                reloadCamPrefs();
                boolean active = mCamImageTuning && CameraImageTuning.isColorTuneActive(
                        mCamColorContrast, mCamColorSaturation, mCamColorHighlight,
                        mCamColorShadows, mCamColorTemperature, mCamColorTint, mCamColorGrain);
                String modeName = result instanceof Enum ? ((Enum<?>) result).name() : String.valueOf(result);
                if (!active || !("NONE".equals(modeName) || "COLOR_TUNE".equals(modeName))) {
                    return result;
                }
                try {
                    Object config = chain.getThisObject();
                    java.lang.reflect.Field mapField =
                            config.getClass().getDeclaredField("makerPrivateKeys");
                    mapField.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    java.util.Map<Object, Object> map =
                            (java.util.Map<Object, Object>) mapField.get(config);
                    Class<?> keyCls = cl.loadClass("com.samsung.android.camera.core2.MakerPrivateKey");
                    Object filterKey = keyCls.getField("P").get(null);
                    Object existing = map.get(filterKey);
                    if (!isReplaceableFilterInfo(existing)) return result;
                    Object replacement = buildColorTuneFilterInfo(cl);
                    map.put(filterKey, replacement);
                    if (mFilterInfoLogCount.incrementAndGet() <= 30) {
                        Log.i(TAG, "COLOR_TUNE injected into NodeChainConfiguration, original="
                                + describeFilterInfo(existing));
                    }
                    Class<?> modeCls = cl.loadClass(
                            "com.samsung.android.camera.core2.container.FilterMode");
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Object colorTune = Enum.valueOf((Class<Enum>) modeCls, "COLOR_TUNE");
                    return colorTune;
                } catch (Throwable t) {
                    Log.w(TAG, "COLOR_TUNE NodeChain injection failed: " + t);
                    return result;
                }
            });
            Log.i(TAG, "Hooked NodeChainConfiguration.getFilterMode for COLOR_TUNE injection");
        } catch (Throwable t) {
            Log.w(TAG, "COLOR_TUNE NodeChain hook failed: " + t.getMessage());
        }
    }

    private static Object readField(Object target, String name) throws Exception {
        java.lang.reflect.Field f = target.getClass().getField(name);
        return f.get(target);
    }

    private static String describeFilterInfo(Object info) {
        if (info == null) return "null";
        try {
            Object mode = readField(info, "a");
            Object param = readField(info, "f");
            return String.valueOf(mode) + "/" + String.valueOf(param);
        } catch (Throwable t) {
            return info.getClass().getSimpleName() + "(unreadable)";
        }
    }

    private static boolean isReplaceableFilterInfo(Object info) {
        if (info == null) return true;
        try {
            Object mode = readField(info, "a");
            String modeName = mode instanceof Enum ? ((Enum<?>) mode).name() : String.valueOf(mode);
            if ("NONE".equals(modeName)) return true;
            if (!"COLOR_TUNE".equals(modeName)) return false;
            Object param = readField(info, "f");
            if (param == null) return true;
            String[] accessors = {"intensity", "temperature", "tint", "contrast", "saturation",
                    "highlight", "shadows", "grainPower"};
            for (String accessor : accessors) {
                Object v = param.getClass().getMethod(accessor).invoke(param);
                if (v instanceof Number && ((Number) v).intValue() != 0) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private Object buildColorTuneFilterInfo(ClassLoader cl) throws Exception {
        String base = "com.samsung.android.camera.core2.container.";
        Class<?> modeCls = cl.loadClass(base + "FilterMode");
        Class<?> paramCls = cl.loadClass(base + "FilterParameter");
        Class<?> infoCls = cl.loadClass(base + "FilterInfo");
        Class<?> builderCls = cl.loadClass(base + "FilterInfo$Builder");
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object colorTune = Enum.valueOf((Class<Enum>) modeCls, "COLOR_TUNE");
        // Canonical FilterParameter order verified in classes2.dex:
        // intensity, temperature, tint, contrast, saturation, highlight, shadows, grainPower.
        Object param = paramCls.getConstructor(int.class, int.class, int.class, int.class,
                int.class, int.class, int.class, int.class).newInstance(
                mCamColorIntensity, mCamColorTemperature, mCamColorTint, mCamColorContrast,
                mCamColorSaturation, mCamColorHighlight, mCamColorShadows, mCamColorGrain);
        Object builder = builderCls.getConstructor(modeCls).newInstance(colorTune);
        builderCls.getField("b").set(builder, "customcolor");
        builderCls.getField("f").set(builder, param);
        return infoCls.getConstructor(builderCls).newInstance(builder);
    }

    private void hookCameraPostProcessing(ClassLoader cl) {
        try {
            Class<?> chainCls = cl.loadClass("com.samsung.android.camera.core2.node.NodeChain");
            // NodeChain$Key is public; the runtime instances are package-private anonymous subclasses,
            // so getName must be resolved on the public type or invoke() throws IllegalAccessException.
            final Method getName = cl.loadClass("com.samsung.android.camera.core2.node.NodeChain$Key")
                    .getMethod("getName");
            final Method getKey = chainCls.getMethod("getKey");
            hookAllMethods(chainCls, "enableNodeChain", chain -> {
                if (!isSkipPostProcEnabled()) return chain.proceed();
                try {
                    Object key = getKey.invoke(chain.getThisObject());
                    Object name = key == null ? null : getName.invoke(key);

                    if (name instanceof String && POST_PROC_CHAINS.contains(name)) {
                        if (mLoggedSkippedChains.add((String) name)) {
                            Log.i(TAG, "Post-processing chain skipped: " + name);
                        }
                        // Force mEnabled = false (NodeChain defaults mEnabled to true).
                        return chain.proceed(new Object[]{Boolean.FALSE});
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked NodeChain.enableNodeChain for post-processing skip");
            hookDraftRecoverySave(cl);
        } catch (Throwable t) {
            reportIssue("camera", "NodeChain post-processing hook", t);
        }
    }

    /**
     * Aggressive mode (#5): bypass the normal PostSaving module chain and let Samsung's own
     * DRAFT_RECOVERY node chain (decode/filter/watermark/encode/SEF, no AI) produce the JPEG.
     * Enabled only when the companion app's aggressive-skip preference is on.
     */
    private void hookDraftRecoverySave(ClassLoader cl) {
        try {
            Class<?> groupCls = cl.loadClass(
                    "com.samsung.android.camera.core2.processor.postSaving.PostSavingStateManagerGroup");
            final Method recovery = groupCls.getDeclaredMethod("recovery", int.class);
            recovery.setAccessible(true);
            hookAllMethods(groupCls, "runComplete", chain -> {
                if (!isSkipPostProcEnabled()
                        || !isPrefAppCtx(PREF_CAM_AGGRESSIVE_SKIP, false)) {
                    return chain.proceed();
                }
                try {
                    int sequence = (Integer) chain.getArg(0);
                    recovery.invoke(chain.getThisObject(), sequence);
                    Log.i(TAG, "Aggressive skip: DRAFT_RECOVERY save for ppSequenceId " + sequence);
                    // Do not run the normal PostSaving module chain.
                    return false;
                } catch (Throwable t) {
                    reportIssue("camera", "DRAFT_RECOVERY forced save", t);
                    return chain.proceed();
                }
            });
            Log.i(TAG, "Hooked PostSavingStateManagerGroup#runComplete for DRAFT_RECOVERY test");
        } catch (Throwable t) {
            reportIssue("camera", "DRAFT_RECOVERY hook", t);
        }
    }

    /**
     * System Server hooks (FLAG_SECURE -> screenshot bypass)
     */
    private void hookSystemServer(ClassLoader cl) {
        try {
            Class<?> windowStateClass = cl.loadClass("com.android.server.wm.WindowState");
            hookAllMethods(windowStateClass, "isSecureLocked", chain -> {
                if (isPref(PrefKeys.SYSTEM_DISABLE_FLAG_SECURE, true)) {
                    return false;
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}

        try {
            Class<?> scBuilder = cl.loadClass("android.view.SurfaceControl$Builder");
            hookAllMethods(scBuilder, "setSecure", chain -> {
                if (isPref(PrefKeys.SYSTEM_DISABLE_FLAG_SECURE, true)) {
                    return chain.proceed(new Object[]{false});
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    /**
     * System Properties hooks (telemetry disable, 100% JPEG quality)
     */
    private void hookSystemProperties(ClassLoader cl) {
        if (!mInstalledHooks.add("sysprops")) return;
        try {
            Class<?> spCls = cl.loadClass("android.os.SystemProperties");
            hookAllMethods(spCls, "get", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if (("profiler.force_disable_err_rpt".equals(key) || "profiler.force_disable_ulog".equals(key))
                            && isPref(PrefKeys.SYSTEM_DISABLE_TELEMETRY, true)) {
                        return "1";
                    }
                    if ("ro.media.enc.jpeg.quality".equals(key) && isPref(PrefKeys.CAMERA_JPEG_100, true)) {
                        return "100";
                    }
                }
                return chain.proceed();
            });

            hookAllMethods(spCls, "getInt", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if (("profiler.force_disable_err_rpt".equals(key) || "profiler.force_disable_ulog".equals(key))
                            && isPref(PrefKeys.SYSTEM_DISABLE_TELEMETRY, true)) {
                        return 1;
                    }
                    if ("ro.media.enc.jpeg.quality".equals(key) && isPref(PrefKeys.CAMERA_JPEG_100, true)) {
                        return 100;
                    }
                }
                return chain.proceed();
            });

            hookAllMethods(spCls, "getBoolean", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if (("profiler.force_disable_err_rpt".equals(key) || "profiler.force_disable_ulog".equals(key))
                            && isPref(PrefKeys.SYSTEM_DISABLE_TELEMETRY, true)) {
                        return true;
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    private void hookAutoMemoryCleaning(ClassLoader cl) {
        try {
            Class<?> repoCls = cl.loadClass("ki.b");
            for (Method m : repoCls.getDeclaredMethods()) {
                if (m.isBridge() || m.isSynthetic()) continue;
                if ("c".equals(m.getName()) && m.getParameterCount() == 0
                        && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                    hook(m).intercept(chain -> {
                        if (isPref(PrefKeys.SYSTEM_DISABLE_AUTO_MEMORY_CLEANING, false)) {
                            logAutoCleanBlocked();
                            return false;
                        }
                        return chain.proceed();
                    });
                } else if ("e".equals(m.getName()) && m.getParameterCount() == 0
                        && m.getReturnType() == void.class) {
                    hook(m).intercept(chain -> {
                        if (isPref(PrefKeys.SYSTEM_DISABLE_AUTO_MEMORY_CLEANING, false)) {
                            logAutoCleanBlocked();
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
            Log.i(TAG, "Hooked ki.b auto-clean gates");
        } catch (Throwable ignored) {}
    }

    private void logAutoCleanBlocked() {
        Log.i(TAG, "Blocked lool auto-memory-cleaning");
    }

    /**
     * Floating feature hook for EAD (Adaptive Color Tone / eyes comfort)
     */
    private void hookFloatingFeatures(ClassLoader cl) {
        if (!mInstalledHooks.add("ff")) return;
        try {
            Class<?> ffCls = cl.loadClass("com.samsung.android.feature.SemFloatingFeature");
            hookAllMethods(ffCls, "getBoolean", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if (key.contains("ENVIRONMENT_ADAPTIVE") || key.contains("ADAPTIVE_COLOR_TONE")) {
                        if (isPref(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE, true)) return true;
                    }
                }
                return chain.proceed();
            });

            hookAllMethods(ffCls, "getString", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if (key.contains("ENVIRONMENT_ADAPTIVE") || key.contains("ADAPTIVE_COLOR_TONE")) {
                        if (isPref(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE, true)) return "TRUE";
                    }
                }
                return chain.proceed();
            });

            hookAllMethods(ffCls, "getInt", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if (key != null) {
                    if ("SEC_FLOATING_FEATURE_LCD_SUPPORT_BLUE_FILTER_ADAPTIVE_MODE".equals(key)) {
                        if (isPref(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE, true)) return 1;
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    /**
     * CSC Features hook
     */
    private void hookCscFeatures(ClassLoader cl) {
        if (!mInstalledHooks.add("csc")) return;
        try {
            Class<?> cscCls = cl.loadClass("com.samsung.android.feature.SemCscFeature");
            hookAllMethods(cscCls, "getString", chain -> {
                Object arg0 = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                String key = arg0 instanceof String ? (String) arg0 : null;
                if ("CscFeature_VoiceCall_ConfigRecording".equals(key) && isPref(PrefKeys.TELEPHONY_CALL_RECORDING, true)) {
                    return "RecordingAllowed";
                }
                if ("CscFeature_Common_SupportAllCountryIso".equals(key)
                        && isPref(PrefKeys.CSC_ALL_COUNTRY_ISO, true)) {
                    return "TRUE";
                }
                if (key != null && isPref(PrefKeys.NETWORK_MODE_UNLOCK, false)) {
                    Object base = chain.proceed();
                    String patched = CcFeatureUnlock.unlockValue(key, base);
                    return patched != null ? patched : base;
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    /**
     * Battery info hooks - expose the "EU regulatory" battery details that Samsung ships only
     * on newer models: battery health (BSOH), cycle count, first-use date, manufacture date
     * and the rated/typical capacity block.
     *
     * Gate: BatteryInfoUtils.isAvailableBatteryRegulatory(Context) returns false on the S23
     * (Rune.FEATURE_BATTERY_INFO_EU_REGULATORY* are all false and the battery IC check
     * BatteryManager.semGetValueAsBoolean(106) is false), so every controller extending
     * BatteryRegulatoryPreferenceController is GONE.
     *
     * Data sources (private EFS/sysfs nodes, read by the controllers themselves):
     *   /efs/FactoryApp/batt_discharge_level  -> cycles (value / 100)
     *   /efs/FactoryApp/batt_beginning_date   -> first use date (yyyymmdd)
     *   /efs/FactoryApp/HwParamBattQR         -> manufacture date
     *   /sys/class/power_supply/battery/fg_asoc -> BSOH percentage
     * The node reads fail for an unprivileged uid, so the controllers simply show nothing -
     * the rows are still listed, which is what "as on newer models" means visually.
     */
    private void hookBatteryInfo(ClassLoader cl) {
        // 1. The single gate used by every regulatory controller.
        try {
            Class<?> utils = cl.loadClass(
                    "com.samsung.android.settings.deviceinfo.batteryinfo.BatteryInfoUtils");
            hookAllMethods(utils, "isAvailableBatteryRegulatory", chain ->
                    isPref(PREF_BATTERY_INFO, true) ? Boolean.TRUE : chain.proceed());
            Log.i(TAG, "Battery info: hooked isAvailableBatteryRegulatory()");
        } catch (Throwable t) {
            Log.w(TAG, "Battery info: BatteryInfoUtils not found: " + t.getMessage());
        }

        // 2. Safety net: the base class and each concrete controller.
        String base = "com.samsung.android.settings.deviceinfo.batteryinfo.";
        String[] classes = new String[]{
                base + "BatteryRegulatoryPreferenceController",
                base + "BatteryHealthPreferenceController",
                base + "BatteryInfoCapacityPreferenceController",
                base + "BatteryInfoCapacityTypicalDescPreferenceController",
                base + "SecBatteryCycleCountPreferenceController",
                base + "SecBatteryFirstUseDatePreferenceController",
                base + "SecBatteryManufactureDatePreferenceController"
        };
        int hooked = 0;
        for (String name : classes) {
            try {
                Class<?> cls = cl.loadClass(name);
                hookAllMethods(cls, "getAvailabilityStatus", chain ->
                        isPref(PREF_BATTERY_INFO, true) ? 0 : chain.proceed());
                hookAllMethods(cls, "supportBatteryCapacity", chain ->
                        isPref(PREF_BATTERY_INFO, true) ? Boolean.TRUE : chain.proceed());
                hooked++;
            } catch (Throwable ignored) {
            }
        }
        Log.i(TAG, "Battery info: unlocked " + hooked + " battery-info controllers");
    }

    /**
     * Camera shutter sound mute.
     *
     * Camera 17 gates the sound in two places:
     *  1. SUPPORT_SHUTTER_SOUND_MENU - makes the "Shutter sound" preference visible
     *     (forced through the EnumMap.put hook in hookCamera).
     *  2. CameraAudioManager (a8.v) sets mForceShutterSound on resume:
     *       Settings.System.getInt(resolver, "csc_pref_camera_forced_shuttersound_key", 0) == 1
     *       || IS_COUNTRY_JAPAN || IS_COUNTRY_KOREA
     *     and isPlaySoundAvailable() then returns false when the SHUTTER_SOUND setting is 0.
     *     Forcing mForceShutterSound to false (or the CSC setting to 0) enables the mute.
     */
    private void hookCameraShutterSound(ClassLoader cl) {
        // Install unconditionally and evaluate mCamShutterMute dynamically: at onPackageReady time
        // in the camera UID, Settings.Global cannot be read yet (fallback defVal would always win).
        // B. Intercept the CSC shutter-sound flag at the Settings.System level for the
        //    camera process only (this hook is installed in the camera ClassLoader scope).
        try {
            Class<?> settingsSystem = cl.loadClass("android.provider.Settings$System");
            for (Method m : settingsSystem.getDeclaredMethods()) {
                if (!"getInt".equals(m.getName())) continue;
                Class<?>[] t = m.getParameterTypes();
                if (t.length != 3 || t[0] != android.content.ContentResolver.class
                        || t[1] != String.class || t[2] != int.class) continue;
                hook(m).intercept(chain -> {
                    Object key = chain.getArg(1);
                    if (key instanceof String
                            && "csc_pref_camera_forced_shuttersound_key".equals(key)) {
                        reloadCamPrefs();
                        if (mCamShutterMute) {
                            Log.i(TAG, "Shutter sound: CSC force flag -> 0");
                            return 0;
                        }
                    }
                    return chain.proceed();
                });
            }
            Log.i(TAG, "Hooked Settings.System.getInt for shutter sound CSC flag");
        } catch (Throwable t) {
            Log.w(TAG, "Shutter sound: Settings.System hook failed: " + t.getMessage());
        }

        // C. Belt and braces: force the field on CameraAudioManager whatever the gate did.
        String[] audioManagers = new String[]{"a8.v", "com.sec.android.app.camera.CameraAudioManager"};
        for (String name : audioManagers) {
            try {
                Class<?> cls = cl.loadClass(name);
                hookAllMethods(cls, "onResume", chain -> {
                    Object r = chain.proceed();
                    reloadCamPrefs();
                    if (!mCamShutterMute) return r;
                    try {
                        for (Field f : cls.getDeclaredFields()) {
                            if (!f.getType().equals(boolean.class)) continue;
                            String fn = f.getName();
                            if (!"p".equals(fn) && !fn.toLowerCase(Locale.ROOT).contains("forceshutter")) continue;
                            f.setAccessible(true);
                            f.setBoolean(chain.getThisObject(), false);
                        }
                    } catch (Throwable ignored) {
                    }
                    return r;
                });
                Log.i(TAG, "Shutter sound: cleared force flag in " + name);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Restores the "swipe from the bottom corner to open the assistant" gesture.
     *
     * SystemUI gates it in NavBarHelper.updateAssistantAvailability():
     *     mAssistantAvailable = assistantComponent != null
     *         && mAssistantTouchGestureEnabled            (Settings.Secure assist_touch_gesture_enabled)
     *         && !mLongPressHomeEnabled                    (assist_long_press_home_enabled)
     *         && (BasicRune.SUPPORT_AI_AGENT
     *             ? (getNavigationBarSPluginFlags() & FLAG_NAVSTAR_ASSISTANT_ENABLED) == 0
     *             : true);
     * CornerGestureHandler.updateIsEnabled() then only attaches its input monitor when
     * mAssistantAvailable is true, and its onTouchEvent additionally checks
     * QuickStepContract.isAssistantGestureDisabled(sysUiFlags).
     *
     * On the S23 the assistant component resolves fine and the touch gesture is enabled, but
     * the chain still ends with mAssistantAvailable=false, so the corner handler never gets
     * an InputMonitor. We force the three gates open and also force allowGesture on the
     * handler itself.
     */
    /**
     * Samsung Settings hooks:
     * 1. Unlocks EAD (Adaptive Color Tone) in Settings > Display.
     * 2. Unlocks AMOLED Cinema (0), AMOLED Photo (1), and Basic (2) in Settings > Display > Screen Mode.
     * 3. Unlocks 30 minutes, 1 hour, and Never (Nikdy) in Settings > Display > Screen Timeout.
     * 4. Enables custom Time to take action (Accessibility UI timeout).
     */
    private void hookSettings(ClassLoader cl) {
        // 0. Battery info details (health / cycles / dates / capacity)
        hookBatteryInfo(cl);
        hookEad(cl);
        hookUnlockFonts(cl);
        hookScreenModes(cl);
        hookScreenTimeout(cl);
        hookAccessibilityTimeout(cl);
        hookOutdoorModeSettings(cl);
        hookWifiPasswords(cl);
        hookAppInfoDetails(cl);
        hookFingerprintImproveAccuracy(cl);
        hookAiNetworkGuardVisibility(cl);
        SettingsHomeRowHook.install(this, cl);
    }

    /** Ensures AI Network Guard stays visible in Intelligent Wi-Fi Connectivity Labs. */
    private void hookAiNetworkGuardVisibility(ClassLoader cl) {
        try {
            Class<?> semWifiCls = cl.loadClass("com.samsung.android.wifi.SemWifiManager");
            hookAllMethods(semWifiCls, "getNetworkRestrictionSupported", chain -> Boolean.TRUE);
        } catch (Throwable ignored) {
        }
    }

    /** EAD (Adaptive Color Tone) */
    private void hookEad(ClassLoader cl) {
    try {
        Class<?> eadCls = cl.loadClass("com.samsung.android.settings.display.controller.SecEADPreferenceController");
        hookAllMethods(eadCls, "getAvailabilityStatus", chain -> {
            if (isPref(PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE, true)) {
                return 0; // AVAILABLE
            }
            return chain.proceed();
        });
        Log.i(TAG, "Hooked SecEADPreferenceController in Settings");
    } catch (Throwable t) {
        Log.w(TAG, "Failed to hook SecEADPreferenceController: " + t.getMessage());
    }
    }

    /** Unrestricted fonts */
    private void hookUnlockFonts(ClassLoader cl) {
    try {
        Class<?> fontUtils = cl.loadClass("com.samsung.android.settings.display.SecDisplayUtils");
        hookAllMethods(fontUtils, "isInvalidFont", chain -> {
            if (isPref(PrefKeys.DISPLAY_UNLOCK_FONTS, true)) return false;
            return chain.proceed();
        });
    } catch (Throwable ignored) {}
    }

    /** Display Screen Modes: Inject Cinema AMOLED (0), Photo AMOLED (1), Basic (2) into NewModePreview */
    private void hookScreenModes(ClassLoader cl) {
    try {
        Class<?> adapterCls = cl.loadClass("com.samsung.android.settings.display.NewModePreview$ScreenModeAdapter");
        for (Constructor<?> ctor : adapterCls.getDeclaredConstructors()) {
            try {
                hook(ctor).intercept(chain -> {
                    if (!isPref(PrefKeys.DISPLAY_SCREEN_MODE, true)) return chain.proceed();
                    try {
                        Context ctx = null;
                        Object screenModeItems = null;
                        for (Object arg : chain.getArgs()) {
                            if (arg instanceof Context) {
                                ctx = (Context) arg;
                            } else if (arg != null && arg.getClass().getName().contains("ScreenModeItems")) {
                                screenModeItems = arg;
                            }
                        }

                        if (ctx != null && screenModeItems != null) {
                            Field fDb = screenModeItems.getClass().getDeclaredField("mDBValue");
                            fDb.setAccessible(true);
                            List dbValues = (List) fDb.get(screenModeItems);

                            Field fName = screenModeItems.getClass().getDeclaredField("mNameStringId");
                            fName.setAccessible(true);
                            List nameIds = (List) fName.get(screenModeItems);

                            int resCinema = ctx.getResources().getIdentifier("sec_screen_mode_premium_movie", "string", ctx.getPackageName());
                            if (resCinema == 0) {
                                resCinema = ctx.getResources().getIdentifier("sec_screen_mode_movie", "string", ctx.getPackageName());
                            }

                            int resPhoto = ctx.getResources().getIdentifier("sec_screen_mode_amoled_photo", "string", ctx.getPackageName());
                            if (resPhoto == 0) {
                                resPhoto = ctx.getResources().getIdentifier("sec_screen_mode_photo", "string", ctx.getPackageName());
                            }

                            int resBasic = ctx.getResources().getIdentifier("sec_screen_mode_basic", "string", ctx.getPackageName());

                            if (resCinema != 0 && !dbValues.contains(0)) {
                                nameIds.add(resCinema);
                                dbValues.add(0);
                            }
                            if (resPhoto != 0 && !dbValues.contains(1)) {
                                nameIds.add(resPhoto);
                                dbValues.add(1);
                            }
                            if (resBasic != 0 && !dbValues.contains(2)) {
                                nameIds.add(resBasic);
                                dbValues.add(2);
                            }
                            Log.i(TAG, "Successfully injected AMOLED Cinema (0), Photo (1), and Basic (2) into ScreenModeItems");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Error injecting display modes into ScreenModeAdapter", t);
                    }
                    return chain.proceed();
                });
                Log.i(TAG, "Hooked NewModePreview$ScreenModeAdapter constructor");
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook ScreenModeAdapter constructor: " + t.getMessage());
            }
        }
    } catch (Throwable t) {
        Log.w(TAG, "Failed to load ScreenModeAdapter: " + t.getMessage());
    }
    }

    /** Screen Off Timeout: Add 30 minutes, 1 hour, and Never (Nikdy) */
    private void hookScreenTimeout(ClassLoader cl) {
    try {
        Class<?> displayUtils = cl.loadClass("com.samsung.android.settings.display.SecDisplayUtils");
        hookAllMethods(displayUtils, "getScreenTimeoutEntryandValue", chain -> {
            if (!isPref(PrefKeys.DISPLAY_SCREEN_TIMEOUT, true)) return chain.proceed();
            Object rawRes = chain.proceed();
            if (!(rawRes instanceof CharSequence[])) return rawRes;
            CharSequence[] original = (CharSequence[]) rawRes;

            try {
                int type = ((Number) chain.getArg(2)).intValue();
                Context ctx = (Context) chain.getArg(0);
                boolean isCs = isCzech(ctx);

                List<CharSequence> list = new ArrayList<>(Arrays.asList(original));

                if (type == 1) { // Entries
                    boolean hasNever = false;
                    for (CharSequence cs : list) {
                        String s = cs.toString().toLowerCase(Locale.ROOT);
                        if (s.contains("nikdy") || s.contains("never")) {
                            hasNever = true;
                            break;
                        }
                    }
                    if (!hasNever) {
                        list.add(isCs ? "30 minut" : "30 minutes");
                        list.add(isCs ? "1 hodina" : "1 hour");
                        list.add(isCs ? "Nikdy" : "Never");
                    }
                } else if (type == 2) { // Values
                    boolean hasMax = false;
                    for (CharSequence cs : list) {
                        if ("2147483647".equals(cs.toString())) {
                            hasMax = true;
                            break;
                        }
                    }
                    if (!hasMax) {
                        list.add("1800000"); // 30m
                        list.add("3600000"); // 1h
                        list.add("2147483647"); // Never
                    }
                }
                return list.toArray(new CharSequence[0]);
            } catch (Throwable t) {
                Log.w(TAG, "Error modifying screen timeout entries/values", t);
                return original;
            }
        });

        hookAllMethods(displayUtils, "getTimeoutDescription", chain -> {
            if (!isPref(PrefKeys.DISPLAY_SCREEN_TIMEOUT, true)) return chain.proceed();
            try {
                long timeout = -1L;
                boolean hasTimeout = false;
                Context descCtx = null;
                for (Object a : chain.getArgs()) {
                    if (a instanceof Number && !hasTimeout) {
                        timeout = ((Number) a).longValue();
                        hasTimeout = true;
                    } else if (a instanceof Context && descCtx == null) {
                        descCtx = (Context) a;
                    }
                }
                if (hasTimeout && (timeout >= 2147483640L || timeout < 0)) {
                    return isCzech(descCtx) ? "Nikdy" : "Never";
                }
            } catch (Throwable ignored) {}
            return chain.proceed();
        });
        Log.i(TAG, "Hooked SecDisplayUtils screen timeout methods");
    } catch (Throwable t) {
        Log.w(TAG, "Failed to hook SecDisplayUtils: " + t.getMessage());
    }
    }

    /** Accessibility interactive UI timeout: Support custom timeout values in Settings */
    private void hookAccessibilityTimeout(ClassLoader cl) {
    try {
        Class<?> a11yFragmentCls = cl.loadClass("com.samsung.android.settings.accessibility.dexterity.SecAccessibilityControlTimeoutPreferenceFragment");
        hookAllMethods(a11yFragmentCls, "onCreatePreferences", chain -> {
            if (!isPref(PrefKeys.DISPLAY_ACTION_TIMEOUT, true)) return chain.proceed();
            Object result = chain.proceed();
            try {
                Object fragment = chain.getThisObject();
                Method getPrefScreenMethod = fragment.getClass().getMethod("getPreferenceScreen");
                Object prefScreen = getPrefScreenMethod.invoke(fragment);
                Method getContextMethod = fragment.getClass().getMethod("getContext");
                Context ctx = (Context) getContextMethod.invoke(fragment);

                if (prefScreen != null && ctx != null) {
                    int currentVal = Settings.Secure.getInt(ctx.getContentResolver(), "accessibility_interactive_ui_timeout_ms", 0);
                    if (currentVal > 0 && currentVal != 10000 && currentVal != 30000 && currentVal != 60000 && currentVal != 120000) {
                        // Current value is custom! Add preference for it
                        Class<?> prefCls = cl.loadClass("com.samsung.android.settings.accessibility.base.widget.AccessibilitySelectorWithWidgetPreference");
                        Constructor<?> prefCtor = prefCls.getConstructor(Context.class);
                        Object customPref = prefCtor.newInstance(ctx);

                        Method setKey = prefCls.getMethod("setKey", String.class);
                        setKey.invoke(customPref, "accessibility_control_timeout_custom_" + currentVal);

                        Class<?> utilCls = cl.loadClass("com.samsung.android.settings.accessibility.dexterity.SecAccessibilityTimeoutUtil");
                        Method getTitle = utilCls.getMethod("getTimeoutTitle", Context.class, int.class);
                        CharSequence title = (CharSequence) getTitle.invoke(null, ctx, currentVal);

                        Method setTitle = prefCls.getMethod("setTitle", CharSequence.class);
                        setTitle.invoke(customPref, title);

                        Method setChecked = prefCls.getMethod("setChecked", boolean.class);
                        setChecked.invoke(customPref, true);

                        Method addPref = prefScreen.getClass().getMethod("addPreference", cl.loadClass("androidx.preference.Preference"));
                        addPref.invoke(prefScreen, customPref);
                        Log.i(TAG, "Added custom accessibility timeout preference: " + title);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error adding custom accessibility timeout preference", t);
            }
            return result;
        });
        Log.i(TAG, "Hooked SecAccessibilityControlTimeoutPreferenceFragment");
    } catch (Throwable t) {
        Log.w(TAG, "Failed to hook SecAccessibilityControlTimeoutPreferenceFragment: " + t.getMessage());
    }
    }

    /** Outdoor Mode in Settings > Display */
    private void hookOutdoorModeSettings(ClassLoader cl) {
    try {
        Class<?> outdoorCls = cl.loadClass("com.samsung.android.settings.display.controller.SecOutDoorModePreferenceController");
        hookAllMethods(outdoorCls, "isAvailable", chain -> {
            if (isPref(PrefKeys.DISPLAY_OUTDOOR_MODE, true)) {
                return true;
            }
            return chain.proceed();
        });
        hookAllMethods(outdoorCls, "getAvailabilityStatus", chain -> {
            if (isPref(PrefKeys.DISPLAY_OUTDOOR_MODE, true)) {
                return 0; // AVAILABLE
            }
            return chain.proceed();
        });
        Log.i(TAG, "Hooked SecOutDoorModePreferenceController in Settings");
    } catch (Throwable t) {
        Log.w(TAG, "Failed to hook SecOutDoorModePreferenceController: " + t.getMessage());
    }

    try {
        Class<?> runeCls = cl.loadClass("com.samsung.android.settings.Rune");
        hookAllMethods(runeCls, "supportOutdoorMode", chain -> {
            if (isPref(PrefKeys.DISPLAY_OUTDOOR_MODE, true)) {
                return true;
            }
            return chain.proceed();
        });
        Log.i(TAG, "Hooked Rune.supportOutdoorMode in Settings");
    } catch (Throwable ignored) {}

    try {
        Class<?> cpCls = android.content.ContentProvider.class;
        hookAllMethods(cpCls, "call", chain -> {
            List<Object> args = chain.getArgs();
            String m0 = args.size() > 0 && args.get(0) != null ? args.get(0).toString() : "";
            String m1 = args.size() > 1 && args.get(1) != null ? args.get(1).toString() : "";
            if ("set_outdoor_mode".equals(m0) || "set_outdoor_mode".equals(m1)) {
                android.content.ContentProvider cp = (android.content.ContentProvider) chain.getThisObject();
                if (cp == null) return chain.proceed();
                String callingPkg = cp.getCallingPackage();
                int callingUid = android.os.Binder.getCallingUid();
                if (!"com.s23.enhancements".equals(callingPkg)
                        && callingUid != Process.SYSTEM_UID
                        && callingUid != 0) {
                    Log.w(TAG, "Blocked unauthorized set_outdoor_mode from pkg=" + callingPkg + " uid=" + callingUid);
                    return chain.proceed();
                }
                String valStr = "set_outdoor_mode".equals(m0)
                    ? (args.size() > 1 && args.get(1) != null ? args.get(1).toString() : "0")
                    : (args.size() > 2 && args.get(2) != null ? args.get(2).toString() : "0");
                int val = "1".equals(valStr) ? 1 : 0;
                Context ctx = cp.getContext();
                if (ctx != null) {
                    Settings.System.putInt(ctx.getContentResolver(), "display_outdoor_mode", val);
                    Log.i(TAG, "ContentProvider.call: set display_outdoor_mode to " + val + " (UID 1000)");
                    android.os.Bundle res = new android.os.Bundle();
                    res.putBoolean("success", true);
                    res.putInt("value", val);
                    return res;
                }
            }
            return chain.proceed();
        });
        Log.i(TAG, "Hooked ContentProvider.call in Settings");
    } catch (Throwable t) {
        Log.w(TAG, "Failed to hook ContentProvider.call: " + t.getMessage());
    }
    }

    /** Wi-Fi passwords: skip the lock-screen verification gate and reveal saved password */
    private void hookWifiPasswords(ClassLoader cl) {
    try {
        Class<?> wifiUtils = cl.loadClass("com.android.settings.wifi.WifiUtils");
        hookAllMethods(wifiUtils, "isSupportVerifyingForPassword", chain -> {
            if (isPref(PrefKeys.SYSTEM_SHOW_WIFI_PASSWORDS, true)) {
                return false;
            }
            return chain.proceed();
        });
        Log.i(TAG, "Hooked WifiUtils.isSupportVerifyingForPassword");
    } catch (Throwable ignored) {}

    try {
        Class<?> detailsCls = cl.loadClass("com.samsung.android.settings.wifi.details.WifiDetailPreferenceController");
        hookAllMethods(detailsCls, "displayPreference", chain -> {
            Object result = chain.proceed();
            if (!isPref(PrefKeys.SYSTEM_SHOW_WIFI_PASSWORDS, true)) return result;
            try {
                Object self = chain.getThisObject();

                Field pv = detailsCls.getDeclaredField("mPasswordView");
                pv.setAccessible(true);
                Object view = pv.get(self);
                if (view instanceof android.widget.EditText) {
                    ((android.widget.EditText) view).setInputType(
                            android.text.InputType.TYPE_CLASS_TEXT
                                    | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                }

                Field pb = detailsCls.getDeclaredField("mPasswordShowButton");
                pb.setAccessible(true);
                Object btn = pb.get(self);
                if (btn instanceof View) {
                    ((View) btn).setVisibility(View.GONE);
                }
                Log.i(TAG, "Wi-Fi password revealed in network details");
            } catch (Throwable t) {
                Log.w(TAG, "Could not reveal Wi-Fi password: " + t.getMessage());
            }
            return result;
        });
        Log.i(TAG, "Hooked WifiDetailPreferenceController (password reveal)");
    } catch (Throwable ignored) {}
    }

    /**
     * Settings -> Security and privacy -> Fingerprints: keeps "Improve accuracy" (R.id.update)
     * in each fingerprint's popup menu (stock Settings hides it when DEVICE_INITIAL_SDK_INT < 36).
     */
    private void hookFingerprintImproveAccuracy(ClassLoader cl) {
        try {
            Class<?> fpSettingsCls = cl.loadClass(
                    "com.samsung.android.settings.biometrics.fingerprint.FingerprintSettings");
            Class<?> menuBuilderCls = cl.loadClass("androidx.appcompat.view.menu.MenuBuilder");

            hookAllMethods(fpSettingsCls, "onPreferenceTreeClick", chain -> {
                if (mFpUpdateMenuId <= 0) {
                    Object ctxObj = invokeMethod(chain.getThisObject(), "getContext");
                    if (ctxObj instanceof Context) {
                        resolveFpUpdateMenuId((Context) ctxObj);
                    }
                }
                sInFpOptionMenu.set(Boolean.TRUE);
                try {
                    return chain.proceed();
                } finally {
                    sInFpOptionMenu.remove();
                }
            });

            Method removeItem = menuBuilderCls.getDeclaredMethod("removeItem", int.class);
            hook(removeItem).intercept(chain -> {
                if (Boolean.TRUE.equals(sInFpOptionMenu.get())
                        && isPref(PREF_FP_IMPROVE_ACCURACY, true)
                        && !chain.getArgs().isEmpty()
                        && chain.getArg(0) instanceof Integer) {
                    int id = (Integer) chain.getArg(0);
                    Object mCtxObj = getFieldValue(chain.getThisObject(), "mContext");
                    Context ctx = mCtxObj instanceof Context ? (Context) mCtxObj : null;
                    int updateId = mFpUpdateMenuId;
                    if (updateId <= 0 && ctx != null) {
                        updateId = resolveFpUpdateMenuId(ctx);
                    }
                    boolean isUpdateItem = (updateId > 0 && id == updateId);
                    if (!isUpdateItem && ctx != null) {
                        try {
                            isUpdateItem = "update".equals(ctx.getResources().getResourceEntryName(id));
                        } catch (Throwable ignored) {
                        }
                    }
                    if (isUpdateItem) {
                        Log.i(TAG, "Unlocked Fingerprint Improve accuracy option (kept menu id=0x"
                                + Integer.toHexString(id) + ")");
                        return null;
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked FingerprintSettings + MenuBuilder for Improve accuracy");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook FingerprintSettings Improve accuracy: " + t.getMessage());
        }
    }

    private int resolveFpUpdateMenuId(Context ctx) {
        if (ctx == null) return 0;
        int resolved = ctx.getResources().getIdentifier("update", "id", ctx.getPackageName());
        if (resolved == 0) {
            resolved = ctx.getResources().getIdentifier("update", "id", "com.android.settings");
        }
        if (resolved > 0) {
            mFpUpdateMenuId = resolved;
        }
        return resolved;
    }

    /**
     * Settings App Info: injects Package name (tap to copy) and Install/Update date rows
     * right below App version in AppInfoDashboardFragment.
     */
    private void hookAppInfoDetails(ClassLoader cl) {
        try {
            Class<?> verCls = cl.loadClass("com.android.settings.applications.appinfo.AppVersionPreferenceController");
            hookAllMethods(verCls, "updateState", chain -> {
                Object res = chain.proceed();
                Object self = chain.getThisObject();
                Object pref = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                if (self == null || pref == null) return res;

                try {
                    Object parentFrag = getFieldValue(self, "mParent");
                    Object pkgInfoObj = getFieldValue(parentFrag, "mPackageInfo");
                    Object parentGroup = invokeMethod(pref, "getParent");
                    Object ctxObj = invokeMethod(pref, "getContext");
                    if (parentGroup == null || !(ctxObj instanceof Context)) return res;

                    Context ctx = (Context) ctxObj;
                    Method findPref = parentGroup.getClass().getMethod("findPreference", CharSequence.class);
                    Object pkgPref = findPref.invoke(parentGroup, "s23_appinfo_package_name");
                    Object datePref = findPref.invoke(parentGroup, "s23_appinfo_install_date");

                    if (!isPref(PREF_APP_INFO_DETAILS, true)
                            || !(pkgInfoObj instanceof android.content.pm.PackageInfo)) {
                        setPrefVisible(pkgPref, false);
                        setPrefVisible(datePref, false);
                        return res;
                    }

                    android.content.pm.PackageInfo pkgInfo = (android.content.pm.PackageInfo) pkgInfoObj;
                    String pkgName = pkgInfo.packageName;
                    if (pkgName == null || pkgName.isEmpty()) return res;

                    int baseOrder = 0;
                    Object ordObj = invokeMethod(pref, "getOrder");
                    if (ordObj instanceof Integer) baseOrder = (Integer) ordObj;
                    boolean isCs = isCzech(ctx);

                    Method addPref = parentGroup.getClass().getMethod("addPreference", cl.loadClass("androidx.preference.Preference"));

                    boolean createdPkgPref = false;
                    if (pkgPref == null) {
                        pkgPref = newSettingsPreference(cl, pref, ctx);
                        if (pkgPref != null) {
                            invokeArg(pkgPref, "setKey", String.class, "s23_appinfo_package_name");
                            invokeArg(pkgPref, "setPersistent", boolean.class, false);
                            invokeArg(pkgPref, "setIconSpaceReserved", boolean.class, false);
                            invokeArg(pkgPref, "setOrder", int.class, baseOrder + 1);
                            invokeArg(pkgPref, "setSelectable", boolean.class, true);
                            addPref.invoke(parentGroup, pkgPref);
                            createdPkgPref = true;
                        }
                    }
                    boolean pkgChanged = createdPkgPref;
                    if (pkgPref != null) {
                        Object prevSummary = invokeMethod(pkgPref, "getSummary");
                        if (!pkgName.equals(prevSummary != null ? prevSummary.toString() : null)) {
                            pkgChanged = true;
                        }
                        invokeArg(pkgPref, "setTitle", CharSequence.class,
                                isCs ? "N\u00E1zev bal\u00ED\u010Dku" : "Package name");
                        invokeArg(pkgPref, "setSummary", CharSequence.class, pkgName);
                        setPrefVisible(pkgPref, true);

                        if (pkgChanged) {
                            try {
                                Class<?> listenerCls = cl.loadClass("androidx.preference.Preference$OnPreferenceClickListener");
                                Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                                        cl,
                                        new Class<?>[]{listenerCls},
                                        (pObj, method, args) -> {
                                            String mName = method.getName();
                                            if ("equals".equals(mName)) return pObj == (args != null && args.length > 0 ? args[0] : null);
                                            if ("hashCode".equals(mName)) return System.identityHashCode(pObj);
                                            if ("toString".equals(mName)) return "S23AppInfoPkgCopy";
                                            if ("onPreferenceClick".equals(mName)) {
                                                try {
                                                    android.content.ClipboardManager cm =
                                                            (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                                                    if (cm != null) {
                                                        boolean toastCs = isCzech(ctx);
                                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("package", pkgName));
                                                        android.widget.Toast.makeText(
                                                                ctx,
                                                                toastCs ? "N\u00E1zev bal\u00ED\u010Dku zkop\u00EDrov\u00E1n" : "Package name copied",
                                                                android.widget.Toast.LENGTH_SHORT).show();
                                                    }
                                                } catch (Throwable ignored) {
                                                }
                                                return Boolean.TRUE;
                                            }
                                            return null;
                                        });
                                pkgPref.getClass().getMethod("setOnPreferenceClickListener", listenerCls)
                                        .invoke(pkgPref, proxy);
                            } catch (Throwable ignored) {
                            }
                        }
                    }

                    if (datePref == null) {
                        datePref = newSettingsPreference(cl, pref, ctx);
                        if (datePref != null) {
                            invokeArg(datePref, "setKey", String.class, "s23_appinfo_install_date");
                            invokeArg(datePref, "setPersistent", boolean.class, false);
                            invokeArg(datePref, "setIconSpaceReserved", boolean.class, false);
                            invokeArg(datePref, "setOrder", int.class, baseOrder + 2);
                            invokeArg(datePref, "setSelectable", boolean.class, false);
                            addPref.invoke(parentGroup, datePref);
                        }
                    }
                    if (datePref != null) {
                        String installStr = formatAppTimestamp(ctx, pkgInfo.firstInstallTime);
                        StringBuilder summary = new StringBuilder(installStr);
                        if (pkgInfo.lastUpdateTime > pkgInfo.firstInstallTime + 60_000L) {
                            summary.append('\n')
                                   .append(isCs ? "Aktualizov\u00E1no: " : "Updated: ")
                                   .append(formatAppTimestamp(ctx, pkgInfo.lastUpdateTime));
                        }
                        invokeArg(datePref, "setTitle", CharSequence.class,
                                isCs ? "Datum instalace" : "Install date");
                        invokeArg(datePref, "setSummary", CharSequence.class, summary.toString());
                        setPrefVisible(datePref, true);
                    }
                    if (pkgChanged) {
                        Log.i(TAG, "Injected App Info details for " + pkgName);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "AppInfo details inject failed: " + t.getMessage());
                }
                return res;
            });
            Log.i(TAG, "Hooked AppVersionPreferenceController for App Info details");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook AppVersionPreferenceController: " + t.getMessage());
        }
    }

    private static Object newSettingsPreference(ClassLoader cl, Object template, Context ctx) {
        try {
            return cl.loadClass("androidx.preference.Preference")
                    .getConstructor(Context.class).newInstance(ctx);
        } catch (Throwable ignored) {
        }
        try {
            return template.getClass().getConstructor(Context.class).newInstance(ctx);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String formatAppTimestamp(Context ctx, long timeMs) {
        if (timeMs <= 0L) return "-";
        java.util.Date d = new java.util.Date(timeMs);
        return android.text.format.DateFormat.getMediumDateFormat(ctx).format(d)
                + " " + android.text.format.DateFormat.getTimeFormat(ctx).format(d);
    }

    static boolean isCzech(Context ctx) {
        if (ctx != null) {
            try {
                Locale loc = ctx.getResources().getConfiguration().getLocales().get(0);
                if (loc != null) {
                    return "cs".equalsIgnoreCase(loc.getLanguage());
                }
            } catch (Throwable ignored) {
            }
        }
        return "cs".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    private static Object getFieldValue(Object target, String name) {
        if (target == null) return null;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static Object invokeMethod(Object target, String name) {
        if (target == null) return null;
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void invokeArg(Object target, String name, Class<?> argType, Object arg) {
        if (target == null) return;
        try {
            target.getClass().getMethod(name, argType).invoke(target, arg);
        } catch (Throwable ignored) {
        }
    }

    private static void setPrefVisible(Object pref, boolean visible) {
        if (pref != null) {
            invokeArg(pref, "setVisible", boolean.class, visible);
        }
    }

    /**
     * Samsung SystemUI hooks:
     * Unlocks Outdoor Mode switch in Quick Settings Brightness Detail dialog.
     */
    private void hookSystemUI(ClassLoader cl) {
        Log.i(TAG, "Starting hookSystemUI...");
        try {
            Class<?> adapterCls = cl.loadClass("com.android.systemui.settings.brightness.BrightnessDetailAdapter");
            hookAllMethods(adapterCls, "createDetailView", chain -> {
                View detailView = (View) chain.proceed();
                if (detailView instanceof ViewGroup && isPref(PrefKeys.DISPLAY_OUTDOOR_MODE, true)) {
                    try {
                        Context ctx = (Context) chain.getArg(0);
                        ViewGroup root = (ViewGroup) detailView;

                        if (root.findViewWithTag("s23_outdoor_mode_switch") == null) {
                            // Add divider view
                            View divider = new View(ctx);
                            divider.setTag("s23_outdoor_mode_divider");
                            int divHeight = (int) (1 * ctx.getResources().getDisplayMetrics().density);
                            if (divHeight < 1) divHeight = 1;
                            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, divHeight
                            );
                            int margin8 = (int) (8 * ctx.getResources().getDisplayMetrics().density);
                            divLp.setMargins(0, margin8, 0, margin8);
                            divider.setLayoutParams(divLp);
                            divider.setBackgroundColor(0x1fffffff);
                            root.addView(divider);

                            // Inflate switch preference using SecQSSwitchPreference.inflateSwitch(ctx, root)
                            Class<?> prefCls = cl.loadClass("com.android.systemui.qs.SecQSSwitchPreference");
                            Method inflateMethod = prefCls.getMethod("inflateSwitch", Context.class, ViewGroup.class);
                            View switchPref = (View) inflateMethod.invoke(null, ctx, root);
                            switchPref.setTag("s23_outdoor_mode_switch");

                            // Find TextViews and switch inside
                            List<TextView> textViews = new ArrayList<>();
                            findViews(switchPref, TextView.class, textViews);
                            TextView titleView = !textViews.isEmpty() ? textViews.get(0) : null;
                            TextView summaryView = textViews.size() > 1 ? textViews.get(1) : null;

                            List<CompoundButton> switches = new ArrayList<>();
                            findViews(switchPref, CompoundButton.class, switches);
                            final CompoundButton switchWidget = !switches.isEmpty() ? switches.get(0) : null;

                            int titleRes = ctx.getResources().getIdentifier("sec_brightness_outdoor_mode_title", "string", ctx.getPackageName());
                            int summaryRes = ctx.getResources().getIdentifier("sec_brightness_outdoor_mode_summary", "string", ctx.getPackageName());
                            boolean isCs = isCzech(ctx);
                            String title = titleRes != 0 ? ctx.getString(titleRes) : (isCs ? "Venkovní režim" : "Outdoor mode");
                            String summary = summaryRes != 0 ? ctx.getString(summaryRes) : (isCs ? "Zvýšit jas obrazovky pro venkovní použití. Režim se po 15 minutách automaticky vypne." : "Increase screen brightness for outdoor viewing. After 15 minutes, Outdoor mode will turn off.");

                            if (titleView != null) {
                                titleView.setText(title);
                            }
                            if (summaryView != null) {
                                summaryView.setText(summary);
                                summaryView.setVisibility(View.VISIBLE);
                            }

                            if (switchWidget != null) {
                                final boolean[] syncing = new boolean[]{false};
                                int curVal = Settings.System.getInt(ctx.getContentResolver(), "display_outdoor_mode", 0);
                                syncing[0] = true;
                                switchWidget.setChecked(curVal == 1);
                                syncing[0] = false;

                                switchWidget.setOnCheckedChangeListener((btn, isChecked) -> {
                                    if (syncing[0]) return;
                                    Settings.System.putInt(ctx.getContentResolver(), "display_outdoor_mode", isChecked ? 1 : 0);
                                });

                                switchPref.setOnClickListener(v -> switchWidget.toggle());

                                // Keep switch state synced with Settings.System only while attached
                                // (re-registered on every attach because BrightnessDetailAdapter reuses convertView).
                                final Context appCtx = ctx.getApplicationContext() != null
                                        ? ctx.getApplicationContext() : ctx;
                                final android.database.ContentObserver observer = new android.database.ContentObserver(diagHandler()) {
                                    @Override
                                    public void onChange(boolean selfChange) {
                                        try {
                                            int updated = Settings.System.getInt(appCtx.getContentResolver(), "display_outdoor_mode", 0);
                                            boolean want = updated == 1;
                                            if (switchWidget.isChecked() != want) {
                                                syncing[0] = true;
                                                switchWidget.setChecked(want);
                                                syncing[0] = false;
                                            }
                                        } catch (Throwable ignored) {}
                                    }
                                };
                                final boolean[] registered = new boolean[]{false};
                                switchPref.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                                    @Override
                                    public void onViewAttachedToWindow(View v) {
                                        try {
                                            int updated = Settings.System.getInt(appCtx.getContentResolver(), "display_outdoor_mode", 0);
                                            syncing[0] = true;
                                            switchWidget.setChecked(updated == 1);
                                            syncing[0] = false;
                                            if (!registered[0]) {
                                                appCtx.getContentResolver().registerContentObserver(
                                                        Settings.System.getUriFor("display_outdoor_mode"),
                                                        false,
                                                        observer);
                                                registered[0] = true;
                                            }
                                        } catch (Throwable ignored) {}
                                    }

                                    @Override
                                    public void onViewDetachedFromWindow(View v) {
                                        if (registered[0]) {
                                            try {
                                                appCtx.getContentResolver().unregisterContentObserver(observer);
                                            } catch (Throwable ignored) {}
                                            registered[0] = false;
                                        }
                                    }
                                });
                            }
                            Log.i(TAG, "Successfully injected Outdoor Mode switch into BrightnessDetailView");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Error injecting outdoor mode into BrightnessDetailView", t);
                    }
                }
                return detailView;
            });
            Log.i(TAG, "Hooked BrightnessDetailAdapter in SystemUI");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook BrightnessDetailAdapter: " + t.getMessage());
        }

        SystemUiHooks.install(this, cl);
        ChargingInfoHooks.installInSystemUI(this, cl);
        hookLockscreenWidgets(cl, "com.android.systemui");
    }

    /**
     * Expands the One UI lock screen ComplicationWidget grid past Samsung's 1-row phone limit
     * by intercepting {@code ComplicationWidgetSizeManager#getRow()} across direct and plugin
     * ClassLoaders (SystemUI, AODService, and Wallpaper & Style DressRoom).
     */
    private void hookLockscreenWidgets(ClassLoader cl, String pkg) {
        try {
            Class<?> cls = cl.loadClass(COMPLICATION_SIZE_MANAGER_CLASS);
            hookComplicationSizeManager(cls, pkg + ":direct");
        } catch (Throwable ignored) {
        }

        if ("com.android.systemui".equals(pkg) || "com.samsung.android.app.dressroom".equals(pkg)) {
            if (mComplicationHooked) return;
            try {
                for (Constructor<?> ctor : dalvik.system.PathClassLoader.class.getDeclaredConstructors()) {
                    mPathClHookHandles.add(hook(ctor).intercept(chain -> {
                        if (mComplicationHooked) return chain.proceed();
                        Object res = chain.proceed();
                        Object thisObj = chain.getThisObject();
                        if (thisObj instanceof ClassLoader) {
                            String arg0 = (!chain.getArgs().isEmpty() && chain.getArg(0) instanceof String)
                                    ? (String) chain.getArg(0) : "";
                            String desc = thisObj.toString();
                            if (arg0.contains("aodservice") || (desc != null && desc.contains("aodservice"))) {
                                try {
                                    Class<?> cls = ((ClassLoader) thisObj).loadClass(COMPLICATION_SIZE_MANAGER_CLASS);
                                    hookComplicationSizeManager(cls, pkg + ":pathcl");
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                        return res;
                    }));
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook PathClassLoader ctors in " + pkg + ": " + t.getMessage());
            }

            try {
                Method loadClassMethod = ClassLoader.class.getDeclaredMethod("loadClass", String.class, boolean.class);
                mLoadClassHookHandle.set(hook(loadClassMethod).intercept(chain -> {
                    if (mComplicationHooked) return chain.proceed();
                    Object res = chain.proceed();
                    if (!chain.getArgs().isEmpty()
                            && COMPLICATION_SIZE_MANAGER_CLASS.equals(chain.getArg(0))
                            && res instanceof Class<?>) {
                        hookComplicationSizeManager((Class<?>) res, pkg + ":loadClass");
                    }
                    return res;
                }));
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook ClassLoader.loadClass in " + pkg + ": " + t.getMessage());
            }
        }
    }

    private void hookComplicationSizeManager(Class<?> cls, String source) {
        if (cls == null) return;
        synchronized (mHookedComplicationManagers) {
            if (!mHookedComplicationManagers.add(cls)) return;
        }
        mComplicationHooked = true;
        XposedInterface.HookHandle lc = mLoadClassHookHandle.getAndSet(null);
        if (lc != null) {
            try { lc.unhook(); } catch (Throwable ignored) {}
        }
        for (XposedInterface.HookHandle h : mPathClHookHandles) {
            try { h.unhook(); } catch (Throwable ignored) {}
        }
        mPathClHookHandles.clear();
        hookAllMethods(cls, "getRow", chain -> {
            Object orig = chain.proceed();
            if (orig instanceof Integer && ((Integer) orig) == 1) {
                int want = getIntPref(PREF_LOCKSCREEN_WIDGET_ROWS, 0);
                if (want >= 2 && want <= 4) {
                    if (!mLoggedLockscreenWidgetOverride) {
                        mLoggedLockscreenWidgetOverride = true;
                        Log.i(TAG, "Lockscreen widget rows override (" + source + "): 1 -> " + want);
                    }
                    return want;
                }
            }
            return orig;
        });
        hookAllMethods(cls, "isBiggerSize", chain -> {
            Object orig = chain.proceed();
            if (orig instanceof Boolean && !((Boolean) orig)) {
                int want = getIntPref(PREF_LOCKSCREEN_WIDGET_ROWS, 0);
                if (want >= 2 && want <= 4) {
                    return true;
                }
            }
            return orig;
        });
        Log.i(TAG, "Hooked ComplicationWidgetSizeManager#getRow+isBiggerSize (" + source + ") in PID " + Process.myPid());
    }

    /**
     * Galaxy Store ad blocker: disables Samsung Mobile Ad Service (MAS) loaders & consent prompts,
     * returns empty lists for CPT/SAP ad inventory/data groups, and suppresses full-screen ad/noti
     * popup dialogs under com.sec.android.app.samsungapps.notipopup.
     */
    private void hookGalaxyStore(ClassLoader cl) {
        int masHooked = 0;
        int adDataHooked = 0;
        int popupHooked = 0;

        try {
            Class<?> masServiceCls = cl.loadClass("com.samsung.android.mas.ads.MobileAdService");
            for (String m : new String[]{"initialize", "showConsentPopup", "showConsentPopupWithoutAppClosed"}) {
                hookAllMethods(masServiceCls, m, chain ->
                        isPrefAppCtx(PrefKeys.GALAXY_STORE_NO_ADS, false) ? null : chain.proceed());
            }
            hookAllMethods(masServiceCls, "isInitialized", chain ->
                    isPrefAppCtx(PrefKeys.GALAXY_STORE_NO_ADS, false) ? Boolean.FALSE : chain.proceed());
            masHooked++;
        } catch (Throwable t) {
            Log.w(TAG, "Galaxy Store: MobileAdService hook failed: " + t.getMessage());
        }

        for (String loaderName : new String[]{
                "com.samsung.android.mas.ads.GenericAdLoader",
                "com.samsung.android.mas.ads.MultiAdLoader"}) {
            try {
                Class<?> loaderCls = cl.loadClass(loaderName);
                hookAllMethods(loaderCls, "loadAd", chain ->
                        isPrefAppCtx(PrefKeys.GALAXY_STORE_NO_ADS, false) ? null : chain.proceed());
                masHooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Galaxy Store: " + loaderName + " hook failed: " + t.getMessage());
            }
        }

        for (String groupName : new String[]{
                "com.sec.android.app.samsungapps.curate.ad.AdDataGroup",
                "com.sec.android.app.samsungapps.curate.ad.AdDataGroupParent",
                "com.sec.android.app.samsungapps.curate.ad.AdInventoryGroup",
                "com.sec.android.app.samsungapps.curate.ad.AdInventoryGroupSAP"}) {
            try {
                Class<?> groupCls = cl.loadClass(groupName);
                hookAllMethods(groupCls, "getItemList", chain ->
                        isPrefAppCtx(PrefKeys.GALAXY_STORE_NO_ADS, false) ? new ArrayList<>() : chain.proceed());
                adDataHooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Galaxy Store: " + groupName + " hook failed: " + t.getMessage());
            }
        }

        try {
            hookAllMethods(android.app.Dialog.class, "show", chain -> {
                Object dlg = chain.getThisObject();
                if (dlg != null
                        && dlg.getClass().getName().startsWith("com.sec.android.app.samsungapps.notipopup.")
                        && isPrefAppCtx(PrefKeys.GALAXY_STORE_NO_ADS, false)) {
                    Log.i(TAG, "Galaxy Store: blocked popup dialog " + dlg.getClass().getName());
                    return null;
                }
                return chain.proceed();
            });
            popupHooked = 1;
        } catch (Throwable t) {
            Log.w(TAG, "Galaxy Store: Dialog.show hook failed: " + t.getMessage());
        }

        Log.i(TAG, "Hooked Galaxy Store ad blockers (MAS=" + masHooked
                + ", adData=" + adDataHooked + ", popups=" + popupHooked + ")");
    }

    /**
     * Store-side hook for Play Store and Galaxy Store: blocks background PackageInstaller
     * createSession calls for user-selected packages while allowing foreground manual updates.
     */
    private void hookStoreAutoUpdateBlocker(ClassLoader cl, String storePkg) {
        try {
            Class<?> piCls = cl.loadClass("android.content.pm.PackageInstaller");
            Class<?> spCls = cl.loadClass("android.content.pm.PackageInstaller$SessionParams");
            Method createSession = piCls.getDeclaredMethod("createSession", spCls);
            createSession.setAccessible(true);
            hook(createSession).intercept(chain -> {
                if (!chain.getArgs().isEmpty()
                        && isPrefAppCtx(AutoUpdateBlockPolicy.PREF_ENABLED, false)) {
                    String csv = getStringPrefAppCtx(AutoUpdateBlockPolicy.PREF_PACKAGES, "");
                    String targetPkg = extractSessionPackageName(chain.getArg(0));
                    boolean fg = isAppInForeground(currentApp(), storePkg);
                    if (AutoUpdateBlockPolicy.shouldBlock(true, csv, storePkg, targetPkg, fg)) {
                        Log.i(TAG, "Blocked background auto-update for " + targetPkg + " from " + storePkg);
                        throw new java.io.IOException("Auto-update blocked by S23 Enhancer for " + targetPkg);
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked PackageInstaller#createSession for auto-update blocking in " + storePkg);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook PackageInstaller#createSession in " + storePkg + ": " + t.getMessage());
        }
    }

    /**
     * System-server safety net: intercepts PackageInstallerService#createSession when an
     * auto-update store creates a background install session for a blocked target package.
     */
    private void hookSystemServerAutoUpdateBlocker(ClassLoader cl) {
        try {
            Class<?> pisCls = cl.loadClass("com.android.server.pm.PackageInstallerService");
            Class<?> spCls = cl.loadClass("android.content.pm.PackageInstaller$SessionParams");
            int hooked = 0;
            for (Method m : pisCls.getDeclaredMethods()) {
                if (!"createSession".equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                int spIdx = -1;
                int installerIdx = -1;
                for (int i = 0; i < p.length; i++) {
                    if (spIdx < 0 && spCls.isAssignableFrom(p[i])) {
                        spIdx = i;
                    } else if (spIdx >= 0 && installerIdx < 0 && p[i] == String.class) {
                        installerIdx = i;
                        break;
                    }
                }
                if (spIdx < 0 || installerIdx < 0) continue;
                final int finalSpIdx = spIdx;
                final int finalInstallerIdx = installerIdx;
                m.setAccessible(true);
                hook(m).intercept(chain -> {
                    List<Object> args = chain.getArgs();
                    if (args.size() > Math.max(finalSpIdx, finalInstallerIdx)
                            && isPref(AutoUpdateBlockPolicy.PREF_ENABLED, false)) {
                        Object paramsObj = args.get(finalSpIdx);
                        Object installerObj = args.get(finalInstallerIdx);
                        String installerPkg = installerObj instanceof String ? (String) installerObj : null;
                        String targetPkg = extractSessionPackageName(paramsObj);
                        String csv = getStringPref(AutoUpdateBlockPolicy.PREF_PACKAGES, "");
                        long token = clearIdentityIfSystemServer();
                        boolean fg;
                        try {
                            fg = isAppInForeground(systemContext(), installerPkg);
                        } finally {
                            restoreIdentityIfCleared(token);
                        }
                        if (AutoUpdateBlockPolicy.shouldBlock(true, csv, installerPkg, targetPkg, fg)) {
                            Log.i(TAG, "System-server blocked background auto-update for "
                                    + targetPkg + " from " + installerPkg);
                            throw new SecurityException("Auto-update blocked by S23 Enhancer for " + targetPkg);
                        }
                    }
                    return chain.proceed();
                });
                hooked++;
            }
            Log.i(TAG, "Hooked " + hooked + " PackageInstallerService#createSession methods");

            // Also intercept PackageInstallerSession#commit so sessions created with null
            // appPackageName (resolved only from APK during commit) cannot bypass blocking.
            try {
                Class<?> sessionCls = cl.loadClass("com.android.server.pm.PackageInstallerSession");
                hookAllMethods(sessionCls, "commit", chain -> {
                    if (isPref(AutoUpdateBlockPolicy.PREF_ENABLED, false)) {
                        Object session = chain.getThisObject();
                        if (session != null) {
                            String installerPkg = readInstallerPkg(session);
                            String targetPkg = readSessionPackageName(session);
                            String csv = getStringPref(AutoUpdateBlockPolicy.PREF_PACKAGES, "");
                            long token = clearIdentityIfSystemServer();
                            boolean fg;
                            try {
                                fg = isAppInForeground(systemContext(), installerPkg);
                            } finally {
                                restoreIdentityIfCleared(token);
                            }
                            if (AutoUpdateBlockPolicy.shouldBlock(true, csv, installerPkg, targetPkg, fg)) {
                                Log.i(TAG, "System-server blocked background commit for "
                                        + targetPkg + " from " + installerPkg);
                                throw new SecurityException("Auto-update blocked by S23 Enhancer for " + targetPkg);
                            }
                        }
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                Log.w(TAG, "Failed to hook PackageInstallerSession#commit: " + t.getMessage());
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook PackageInstallerService#createSession: " + t.getMessage());
        }
    }

    private static String readInstallerPkg(Object session) {
        try {
            Method getInstallSource = findMethod(session.getClass(), "getInstallSource");
            if (getInstallSource != null) {
                Object src = getInstallSource.invoke(session);
                if (src != null) {
                    Field f = findField(src.getClass(), "mInstallerPackageName");
                    if (f != null) {
                        Object v = f.get(src);
                        if (v instanceof String) return (String) v;
                    }
                }
            }
            Field f = findField(session.getClass(), "mInstallSource");
            if (f != null) {
                Object src = f.get(session);
                if (src != null) {
                    Field pf = findField(src.getClass(), "mInstallerPackageName");
                    if (pf != null) {
                        Object v = pf.get(src);
                        if (v instanceof String) return (String) v;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String readSessionPackageName(Object session) {
        try {
            Field f = findField(session.getClass(), "mPackageName");
            if (f != null) {
                Object v = f.get(session);
                if (v instanceof String && !((String) v).isEmpty()) return (String) v;
            }
            Field pf = findField(session.getClass(), "params");
            if (pf != null) {
                return extractSessionPackageName(pf.get(session));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String extractSessionPackageName(Object sessionParams) {
        if (sessionParams == null) return null;
        try {
            Field f = sessionParams.getClass().getDeclaredField("appPackageName");
            f.setAccessible(true);
            Object v = f.get(sessionParams);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isAppInForeground(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return false;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                return false;
            }
            android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<android.app.ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return false;
            for (android.app.ActivityManager.RunningAppProcessInfo proc : procs) {
                if (proc.importance > android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                    continue;
                }
                if (pkg.equals(proc.processName)) {
                    return true;
                }
                if (proc.pkgList != null) {
                    for (String p : proc.pkgList) {
                        if (pkg.equals(p)) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Enables logging self-managed VoIP calls (WhatsApp, Teams, Telegram, Meet, etc.) into the
     * system CallLog and Samsung Phone timeline by overriding Telecom's call-log eligibility and
     * Samsung's allowed self-managed PhoneAccount filter.
     */
    private void hookTelecomThirdPartyCallLogs(ClassLoader cl, boolean silentIfMissing) {
        Class<?> callCls;
        Method callIsManaged;
        try {
            Class<?> clmCls = cl.loadClass("com.android.server.telecom.CallLogManager");
            callCls = cl.loadClass("com.android.server.telecom.Call");
            callIsManaged = callCls.getDeclaredMethod("isManaged");
            callIsManaged.setAccessible(true);
            if (!mTelecomCallLogsHooked.compareAndSet(false, true)) {
                return;
            }
            int hooked = 0;

            try {
                Method shouldLogVoip = clmCls.getDeclaredMethod("shouldLogVoipCall", callCls);
                shouldLogVoip.setAccessible(true);
                hook(shouldLogVoip).intercept(chain -> {
                    Object ret = chain.proceed();
                    if (Boolean.TRUE.equals(ret)) return ret;
                    if (isPref(PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS, false)
                            && !chain.getArgs().isEmpty()
                            && chain.getArg(0) != null) {
                        try {
                            if (Boolean.FALSE.equals(callIsManaged.invoke(chain.getArg(0)))) {
                                return Boolean.TRUE;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    return ret;
                });
                hooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Telecom: shouldLogVoipCall hook failed: " + t.getMessage());
            }

            try {
                Class<?> sclmCls = cl.loadClass(
                        "com.samsung.server.telecom.basiccall.calllog.SamsungCallLogManager");
                hookAllMethods(sclmCls, "shouldCallSelfManagedLogged", chain -> {
                    if (isPref(PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS, false)
                            && chain.getArgs().size() >= 2
                            && Boolean.TRUE.equals(chain.getArg(1))) {
                        return Boolean.TRUE;
                    }
                    return chain.proceed();
                });
                hooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Telecom: SamsungCallLogManager hook failed: " + t.getMessage());
            }

            try {
                Class<?> adapterCls = cl.loadClass(
                        "com.android.server.telecom.CallLogIntegrationAdapterImpl");
                hookAllMethods(adapterCls, "isCallLogPrefEnabledForPackage", chain -> {
                    if (isPref(PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS, false)) {
                        return Boolean.TRUE;
                    }
                    return chain.proceed();
                });
                hooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Telecom: CallLogIntegrationAdapterImpl hook failed: " + t.getMessage());
            }

            try {
                Class<?> allowedCls = cl.loadClass(
                        "com.samsung.server.telecom.model.ocp.phoneaccount.allowed.SamsungAllowedPhoneAccountManagerAdapterImpl");
                hookAllMethods(allowedCls, "isAllowedPhoneAccount", chain -> {
                    if (isPref(PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS, false)
                            && chain.getArgs().size() >= 2
                            && chain.getArg(1) instanceof android.telecom.PhoneAccount) {
                        android.telecom.PhoneAccount pa = (android.telecom.PhoneAccount) chain.getArg(1);
                        if ((pa.getCapabilities() & android.telecom.PhoneAccount.CAPABILITY_SELF_MANAGED) != 0) {
                            return Boolean.TRUE;
                        }
                    }
                    return chain.proceed();
                });
                hooked++;
            } catch (Throwable t) {
                Log.w(TAG, "Telecom: SamsungAllowedPhoneAccountManagerAdapterImpl hook failed: " + t.getMessage());
            }

            Log.i(TAG, "Hooked Telecom third-party call logs (" + hooked + "/4 targets)");
        } catch (Throwable t) {
            if (!silentIfMissing) {
                Log.w(TAG, "Failed to hook Telecom third-party call logs: " + t.getMessage());
            }
        }
    }

    /**
     * Quick Share (com.samsung.android.app.sharelive 13.9.x):
     * FEATURE_TAP_TO_SHARE (ie.d.G) checks SEP >= 180500 (One UI 9.5). On One UI 9 (180000),
     * force the enum constant's support flag to true when enabled.
     */
    private void hookQuickShareTapToShare(ClassLoader cl) {
        try {
            Class<?> featureEnum = Class.forName("ie.d", false, cl);
            Constructor<?> ctor = featureEnum.getDeclaredConstructor(
                    String.class, int.class, boolean.class);
            hook(ctor).intercept(chain -> {
                if (isPref(PrefKeys.QUICKSHARE_TAP_TO_SHARE, false)
                        && chain.getArgs().size() >= 3
                        && "FEATURE_TAP_TO_SHARE".equals(chain.getArg(0))) {
                    Log.i(TAG, "QuickShare: forcing FEATURE_TAP_TO_SHARE=true (was "
                            + chain.getArg(2) + ")");
                    return chain.proceed(new Object[]{
                            chain.getArg(0), chain.getArg(1), Boolean.TRUE});
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked Quick Share Tap to Share (ie.d)");
        } catch (Throwable t) {
            reportIssue("quickshare", "ie.d.<init>", t);
        }
    }

    /**
     * Google Play Services (com.google.android.gms 26.48.x):
     * GestureExchange SamsungAppUtils (cudx#a(Context)) checks Quick Share >= 1395000000.
     * Verify exact helper signature before hooking so future GMS updates cannot mismatch.
     */
    private void hookGmsGestureExchange(ClassLoader cl) {
        try {
            Class<?> utilsCls = Class.forName("cudx", false, cl);
            Method checkMethod = utilsCls.getDeclaredMethod("a", Context.class);
            if (!Modifier.isStatic(checkMethod.getModifiers())
                    || checkMethod.getReturnType() != boolean.class) {
                Log.w(TAG, "GMS GestureExchange: cudx#a signature mismatch, skipping");
                return;
            }
            boolean hasValidator = false;
            for (Method m : utilsCls.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != boolean.class) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 7
                        && p[1] == Context.class
                        && p[2] == String.class
                        && p[3] == long.class
                        && p[4] == List.class
                        && p[5] == String.class
                        && p[6] == Long.class) {
                    hasValidator = true;
                    break;
                }
            }
            if (!hasValidator) {
                Log.w(TAG, "GMS GestureExchange: cudx validator signature mismatch, skipping");
                return;
            }
            hook(checkMethod).intercept(chain -> {
                if (isPref(PrefKeys.QUICKSHARE_TAP_TO_SHARE, false)) {
                    return Boolean.TRUE;
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked GMS GestureExchange SamsungAppUtils (cudx#a)");
        } catch (ClassNotFoundException e) {
            reportIssue("gms_gestureexchange", "cudx missing", e);
        } catch (Throwable t) {
            reportIssue("gms_gestureexchange", "cudx#a", t);
        }
    }

    private <T extends View> void findViews(View root, Class<T> clazz, List<T> results) {
        if (clazz.isInstance(root)) {
            results.add(clazz.cast(root));
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                findViews(vg.getChildAt(i), clazz, results);
            }
        }
    }
}
