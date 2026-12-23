package com.s23.enhancements;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.URLUtil;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Version-resilient LSPosed runtime hooks inside Google Maps ({@code com.google.android.apps.maps})
 * implementing the Android-SDK-level subset of {@code bearinmindcat/morphe-patches} and
 * {@code a092devs/Nexfusion-Patches}, without DexKit, APK modification, or hooking
 * {@code com.google.android.gms}.
 *
 * <ol>
 *   <li>120 Hz refresh rate: lifts Maps' 60 Hz window/surface cap to the display's max mode.</li>
 *   <li>Black theme (partial): forces pure {@code #000000} on window chrome and dark neutral
 *       view backgrounds in night mode (full resource/tile remapping still requires Morphe).</li>
 *   <li>Remove telemetry (runtime): disables Firebase Analytics collection &amp; event logging.</li>
 *   <li>Enable speedometer &amp; speed limits: overrides speedometer/speed-limit SharedPrefs flags.</li>
 *   <li>Force zoom buttons: overrides zoom button SharedPrefs flags.</li>
 *   <li>Hide ads: blocks ad beacon URLs, collapses sponsored RecyclerView rows (restoring recycled
 *       holders), and no-ops known ad/promoted-pin controllers when present.</li>
 * </ol>
 */
public final class GoogleMapsHooks {

    private static final String TAG = "S23Enhancer";

    public static final String TARGET_PACKAGE = "com.google.android.apps.maps";
    public static final String PREF_HIGH_REFRESH = PrefKeys.MAPS_HIGH_REFRESH_RATE;
    public static final String PREF_BLACK_THEME = PrefKeys.MAPS_BLACK_THEME;
    public static final String PREF_REMOVE_TELEMETRY = PrefKeys.MAPS_REMOVE_TELEMETRY;
    public static final String PREF_ENABLE_SPEEDOMETER = PrefKeys.MAPS_ENABLE_SPEEDOMETER;
    public static final String PREF_FORCE_ZOOM_BUTTONS = PrefKeys.MAPS_FORCE_ZOOM_BUTTONS;
    public static final String PREF_HIDE_ADS = PrefKeys.MAPS_HIDE_ADS;
    public static final String PREF_POWER_SAVING_MODE = PrefKeys.MAPS_POWER_SAVING_MODE;
    public static final String PREF_SPEEDING_CHIME = PrefKeys.MAPS_SPEEDING_CHIME;
    public static final int CHIME_OFF = 0;
    public static final int CHIME_AT_LIMIT = 1;
    public static final int CHIME_RED = 2;
    public static final int CHIME_FAR = 3;
    private static final long CHIME_COOLDOWN_MS = 20_000L;
    private static final int CHIME_SAMPLE_RATE = 44_100;
    private static final Object CHIME_LOCK = new Object();
    public static final String MIN_MODE_ACTIVITY = "com.google.android.apps.gmm.features.minmode.MinModeActivity";

    // Deliberately omits displayConfig.isSpeedometerMphLabelEnabled so metric regions stay in km/h.
    private static final Set<String> SPEEDOMETER_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "speedometer_enabled",
                    "speed_limits_enabled",
                    "speed_limits_ever_shown",
                    "show_speedometer",
                    "driving_mode_speedometer",
                    "isSpeedometerEligible",
                    "speedometerSettingEnabled",
                    "speedLimitSettingEnabled",
                    "allowShowSpeedLimitAndWatermark",
                    "displayConfig.isSpeedometerClickable"
            )));

    private static final Set<String> POWER_SAVING_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "min_mode_device_config_enabled",
                    "min_mode_navigation_enabled"
            )));

    private static final Map<View, int[]> ORIG_AD_STATE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Class<?>, Field> ITEM_VIEW_FIELDS = new ConcurrentHashMap<>();
    private static volatile Field sBaseItemViewField;

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean OBSERVER_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_REFRESH = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_TELEMETRY = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_BLACK = new AtomicBoolean(false);
    private static final AtomicBoolean DISABLING_FA = new AtomicBoolean(false);
    private static final Set<View> BLACK_LISTENER_DECORS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<String> BLACK_CHROME_IDS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "bottom_nav",
                    "explore_tab_home_title_card",
                    "search_omnibox_text_box",
                    "mod_search_omnibox_layout"
            )));
    private static final AtomicBoolean LOGGED_SPEEDOMETER = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_ZOOM_BUTTONS = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_HIDE_ADS = new AtomicBoolean(false);
    private static final AtomicBoolean DYNAMIC_HOOKS_STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean DYNAMIC_HOOKS_INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean SPEED_PREFS_HOOKED = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_NAV_ADS = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_PROMOTED_PIN = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_SPEED_STATE = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_ZOOM_VM = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_ZOOM_OVERLAY = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_POWER_SAVING = new AtomicBoolean(false);
    private static final AtomicBoolean ZOOM_PINCH_ACTIVE = new AtomicBoolean(false);
    private static final Map<Activity, View> ZOOM_OVERLAYS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Set<Object> SPEED_PREF_KEY_OBJECTS =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Set<Object> POWER_SAVING_KEY_OBJECTS =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final String DEX_CACHE_PREFS = "s23enh_gmaps_dex_cache";

    private static volatile boolean sHighRefresh;
    private static volatile boolean sBlackTheme;
    private static volatile boolean sRemoveTelemetry;
    private static volatile boolean sEnableSpeedometer;
    private static volatile boolean sForceZoomButtons;
    private static volatile boolean sHideAds;
    private static volatile boolean sPowerSavingMode;
    private static volatile boolean sInMinMode;
    private static volatile int sSpeedingChimeMode;
    private static volatile boolean sChimeOver;
    private static volatile long sChimedAtMs;
    private static volatile Context sAppContext;
    private static volatile boolean sPrefsLoaded;
    private static final java.util.concurrent.ExecutorService CHIME_AUDIO =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread th = new Thread(r, "s23enh-chime");
                th.setDaemon(true);
                return th;
            });

    private static volatile float sCachedMaxHz = 0f;
    private static volatile int sCachedMaxModeId = 0;

    private GoogleMapsHooks() {
    }

    public static boolean isTargetPackage(String pkg) {
        return TARGET_PACKAGE.equals(pkg);
    }

    /** Pure-JVM check: lifts Maps' ~60 Hz cap while leaving power-saving 30 Hz requests intact. */
    public static boolean shouldBumpRefreshRate(float requestedHz, float maxHz) {
        if (maxHz <= 61f) return false;
        if (requestedHz == 0f) return true;
        return requestedHz >= 36f && requestedHz < maxHz - 1f;
    }

    /** Pure-JVM check: true for opaque dark neutral greys (e.g. {@code #121212}, {@code #202124}). */
    public static boolean isDarkNeutral(int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a < 200) return false;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        if (r == 0 && g == 0 && b == 0) return false;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max <= 64 && (max - min) <= 20;
    }

    /** Pure-JVM check: true for Nexfusion Google Maps speedometer & speed-limit SharedPrefs keys. */
    public static boolean isSpeedometerPrefKey(String key) {
        return key != null && SPEEDOMETER_KEYS.contains(key);
    }

    /** Pure-JVM check: true for Google Maps MinMode / power saving internal settings keys. */
    public static boolean isPowerSavingPrefKey(String key) {
        return key != null && POWER_SAVING_KEYS.contains(key);
    }

    /** Pure-JVM check: true for Nexfusion Google Maps zoom-button SharedPrefs keys. */
    public static boolean isZoomButtonsPrefKey(String key) {
        if (key == null || key.isEmpty()) return false;
        return "allowZoomButtonsEnabled".equals(key)
                || key.toLowerCase(Locale.ROOT).contains("zoom_button");
    }

    /** Pure-JVM check: true for unambiguous Google Maps ad beacon URLs (omits {@code &ved=}). */
    public static boolean isAdUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("/adview")
                || lower.contains("adview?avs=")
                || lower.contains("pagead")
                || lower.contains("googleads");
    }

    /** Pure-JVM check: true for exact/prefixed ad badge labels in English or Czech. */
    public static boolean isAdLabel(String text) {
        if (text == null) return false;
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return false;
        return "ad".equals(t)
                || "sponsored".equals(t)
                || "reklama".equals(t)
                || "sponzorováno".equals(t)
                || "sponzorovano".equals(t)
                || t.startsWith("ad ·")
                || t.startsWith("sponsored ·")
                || t.startsWith("reklama ·")
                || t.startsWith("sponzorováno ·")
                || t.startsWith("sponzorovano ·");
    }

    /** Pure-JVM check: avoids matching unrelated strings like "Address" or "Add photo". */
    public static boolean isAdDescOrTag(String desc, String tag) {
        if (desc != null && !desc.isEmpty()) {
            String d = desc.trim().toLowerCase(Locale.ROOT);
            if ("ad".equals(d)
                    || d.startsWith("ad ")
                    || d.startsWith("ad ·")
                    || d.contains("sponsored")
                    || d.contains("sponzorováno")
                    || d.contains("sponzorovano")
                    || "reklama".equals(d)
                    || d.startsWith("reklama ")
                    || d.startsWith("reklama ·")) {
                return true;
            }
        }
        if (tag != null && !tag.isEmpty()) {
            String tg = tag.toLowerCase(Locale.ROOT);
            if (tg.contains("sponsored") || tg.contains("ad_view")) {
                return true;
            }
        }
        return false;
    }

    public static boolean install(HookEntry entry, ClassLoader cl) {
        if (!INSTALLED.compareAndSet(false, true)) return true;

        ensurePrefs(entry);
        int groups = 0;
        groups += installWindowHooks(entry);
        groups += installSurfaceFrameRateHook(entry);
        groups += installTelemetryHook(entry, cl);
        groups += installSharedPrefsHooks(entry);
        groups += installHideAdsHooks(entry, cl);
        Log.i(TAG, "GoogleMapsHooks installed (groups=" + groups + ")");
        return groups > 0;
    }

    private static void ensurePrefs(HookEntry entry) {
        ensurePrefs(entry.appContext());
    }

    private static void ensurePrefs(Context ctx) {
        if (ctx == null) return;
        sAppContext = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (OBSERVER_REGISTERED.compareAndSet(false, true)) {
            boolean ok = refreshPrefs(ctx);
            if (!ok) {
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
                    PREF_HIGH_REFRESH, PREF_BLACK_THEME, PREF_REMOVE_TELEMETRY,
                    PREF_ENABLE_SPEEDOMETER, PREF_FORCE_ZOOM_BUTTONS, PREF_HIDE_ADS,
                    PREF_POWER_SAVING_MODE, PREF_SPEEDING_CHIME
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
                Log.w(TAG, "GoogleMapsHooks observer failed: " + t);
                OBSERVER_REGISTERED.set(false);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        } else if (!sPrefsLoaded) {
            refreshPrefs(ctx);
        }
    }

    private static boolean refreshPrefs(Context ctx) {
        long token = Binder.clearCallingIdentity();
        try {
            boolean hr = readBool(ctx, PREF_HIGH_REFRESH);
            boolean bt = readBool(ctx, PREF_BLACK_THEME);
            boolean rt = readBool(ctx, PREF_REMOVE_TELEMETRY);
            boolean sp = readBool(ctx, PREF_ENABLE_SPEEDOMETER);
            boolean zb = readBool(ctx, PREF_FORCE_ZOOM_BUTTONS);
            boolean ha = readBool(ctx, PREF_HIDE_ADS);
            boolean ps = readBool(ctx, PREF_POWER_SAVING_MODE);
            int chime = Settings.Global.getInt(
                    ctx.getContentResolver(), SettingsMirror.PREFIX + PREF_SPEEDING_CHIME, CHIME_OFF);
            if (chime < CHIME_OFF || chime > CHIME_FAR) chime = CHIME_OFF;
            sHighRefresh = hr;
            sBlackTheme = bt;
            sRemoveTelemetry = rt;
            sEnableSpeedometer = sp;
            sForceZoomButtons = zb;
            sHideAds = ha;
            sPowerSavingMode = ps;
            sSpeedingChimeMode = chime;
            if (chime == CHIME_OFF) sChimeOver = false;
            boolean first = !sPrefsLoaded;
            sPrefsLoaded = true;
            if (first) {
                Log.i(TAG, "GoogleMapsHooks prefs loaded: refresh=" + hr
                        + " black=" + bt + " telemetry=" + rt
                        + " speedometer=" + sp + " zoom=" + zb + " hideAds=" + ha
                        + " powerSaving=" + ps + " chime=" + chime);
            }
            updateZoomOverlaysVisibility(zb, ps);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks refreshPrefs failed: " + t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean readBool(Context ctx, String key) {
        return Settings.Global.getInt(
                ctx.getContentResolver(), SettingsMirror.PREFIX + key, 0) != 0;
    }

    private static boolean highRefresh(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sHighRefresh : entry.isPref(PREF_HIGH_REFRESH, false);
    }

    private static boolean blackTheme(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sBlackTheme : entry.isPref(PREF_BLACK_THEME, false);
    }

    private static boolean removeTelemetry(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sRemoveTelemetry : entry.isPref(PREF_REMOVE_TELEMETRY, false);
    }

    private static boolean enableSpeedometer(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sEnableSpeedometer : entry.isPref(PREF_ENABLE_SPEEDOMETER, false);
    }

    private static boolean forceZoomButtons(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sForceZoomButtons : entry.isPref(PREF_FORCE_ZOOM_BUTTONS, false);
    }

    private static boolean hideAds(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sHideAds : entry.isPref(PREF_HIDE_ADS, false);
    }

    private static boolean powerSaving(HookEntry entry) {
        if (!sPrefsLoaded) ensurePrefs(entry);
        return sPrefsLoaded ? sPowerSavingMode : entry.isPref(PREF_POWER_SAVING_MODE, false);
    }

    // ---------------------------------------------------------------- Display max refresh cache

    private static void resolveMaxDisplayMode(Context ctx) {
        if (ctx == null || sCachedMaxHz > 0f) return;
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            Display display = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (display == null) return;
            float bestHz = 0f;
            int bestId = 0;
            for (Display.Mode mode : display.getSupportedModes()) {
                float hz = mode.getRefreshRate();
                if (hz > bestHz) {
                    bestHz = hz;
                    bestId = mode.getModeId();
                }
            }
            if (bestHz > 0f) {
                sCachedMaxHz = bestHz;
                sCachedMaxModeId = bestId;
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 1 & 2. Window, refresh & black theme

    private static int installWindowHooks(HookEntry entry) {
        int ok = 0;
        try {
            Method appOnCreate = HookEntry.findMethod(Application.class, "onCreate");
            if (appOnCreate != null) {
                entry.hook(appOnCreate).intercept(chain -> {
                    Object res = chain.proceed();
                    if (chain.getThisObject() instanceof Application) {
                        Application app = (Application) chain.getThisObject();
                        ensurePrefs(app);
                        ClassLoader appCl = app.getClassLoader() != null
                                ? app.getClassLoader() : GoogleMapsHooks.class.getClassLoader();
                        ensureDynamicHooks(entry, appCl, app);
                    }
                    return res;
                });
                ok = 1;
            }
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks Application.onCreate hook failed: " + t);
        }
        try {
            io.github.libxposed.api.XposedInterface.Hooker pipHooker = chain -> {
                Object res = chain.proceed();
                if (chain.getThisObject() instanceof Activity
                        && chain.getArgs().size() > 0
                        && chain.getArg(0) instanceof Boolean) {
                    Activity act = (Activity) chain.getThisObject();
                    boolean inPip = (Boolean) chain.getArg(0);
                    View overlay = ZOOM_OVERLAYS.get(act);
                    if (overlay != null) {
                        boolean want = !inPip && (forceZoomButtons(entry) || powerSaving(entry));
                        overlay.setVisibility(want ? View.VISIBLE : View.GONE);
                    }
                }
                return res;
            };
            Method pip1 = HookEntry.findMethod(Activity.class, "onPictureInPictureModeChanged", boolean.class);
            if (pip1 != null) entry.hook(pip1).intercept(pipHooker);
            Method pip2 = HookEntry.findMethod(
                    Activity.class, "onPictureInPictureModeChanged", boolean.class, Configuration.class);
            if (pip2 != null) entry.hook(pip2).intercept(pipHooker);
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks PiP hook failed: " + t);
        }
        try {
            Method setAttrs = HookEntry.findMethod(
                    Window.class, "setAttributes", WindowManager.LayoutParams.class);
            if (setAttrs != null) {
                entry.hook(setAttrs).intercept(chain -> {
                    if (highRefresh(entry) && !sInMinMode
                            && chain.getThisObject() instanceof Window
                            && chain.getArgs().size() > 0
                            && chain.getArg(0) instanceof WindowManager.LayoutParams) {
                        Window w = (Window) chain.getThisObject();
                        resolveMaxDisplayMode(w.getContext());
                        float maxHz = sCachedMaxHz;
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) chain.getArg(0);
                        if (shouldBumpRefreshRate(lp.preferredRefreshRate, maxHz)) {
                            lp.preferredRefreshRate = maxHz;
                            if (sCachedMaxModeId > 0) {
                                lp.preferredDisplayModeId = sCachedMaxModeId;
                            }
                            if (LOGGED_REFRESH.compareAndSet(false, true)) {
                                Log.i(TAG, "GoogleMapsHooks: lifted window refresh cap to " + maxHz + " Hz");
                            }
                        }
                    }
                    return chain.proceed();
                });
                ok = 1;
            }
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks Window.setAttributes hook failed: " + t);
        }

        try {
            Method onResume = HookEntry.findMethod(Activity.class, "onResume");
            if (onResume != null) {
                entry.hook(onResume).intercept(chain -> {
                    Object res = chain.proceed();
                    if (!(chain.getThisObject() instanceof Activity)) return res;
                    Activity act = (Activity) chain.getThisObject();
                    Window w = act.getWindow();
                    if (w == null) return res;
                    if (!sPrefsLoaded) ensurePrefs(act);
                    ensureDynamicHooks(entry, clFor(act), act);
                    // Keep MinModeActivity below 120 Hz for real OLED power savings.
                    boolean isMinMode = act.getClass().getName().endsWith("MinModeActivity");
                    sInMinMode = isMinMode;
                    if (highRefresh(entry) && !isMinMode) {
                        resolveMaxDisplayMode(act);
                        if (sCachedMaxHz > 61f) {
                            WindowManager.LayoutParams lp = w.getAttributes();
                            if (shouldBumpRefreshRate(lp.preferredRefreshRate, sCachedMaxHz)) {
                                lp.preferredRefreshRate = sCachedMaxHz;
                                if (sCachedMaxModeId > 0) {
                                    lp.preferredDisplayModeId = sCachedMaxModeId;
                                }
                                w.setAttributes(lp);
                                if (LOGGED_REFRESH.compareAndSet(false, true)) {
                                    Log.i(TAG, "GoogleMapsHooks: lifted window refresh cap to " + sCachedMaxHz + " Hz");
                                }
                            }
                        }
                    }
                    if (blackTheme(entry) && isNightMode(act)) {
                        applyBlackChrome(entry, w);
                    }
                    ensureZoomOverlay(entry, act);
                    return res;
                });
                ok = 1;
            }
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks Activity.onResume hook failed: " + t);
        }
        return ok;
    }

    private static int installSurfaceFrameRateHook(HookEntry entry) {
        int ok = 0;
        try {
            io.github.libxposed.api.XposedInterface.Hooker frameRateHooker = chain -> {
                if (highRefresh(entry) && !sInMinMode && chain.getArgs().size() > 0 && chain.getArg(0) instanceof Float) {
                    if (sCachedMaxHz <= 0f) {
                        resolveMaxDisplayMode(entry.appContext());
                    }
                    float requested = (Float) chain.getArg(0);
                    float maxHz = sCachedMaxHz;
                    if (requested >= 36f && shouldBumpRefreshRate(requested, maxHz)) {
                        Object[] args = chain.getArgs().toArray();
                        args[0] = maxHz;
                        return chain.proceed(args);
                    }
                }
                return chain.proceed();
            };
            Method m2 = HookEntry.findMethod(Surface.class, "setFrameRate", float.class, int.class);
            if (m2 != null) {
                entry.hook(m2).intercept(frameRateHooker);
                ok = 1;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Method m3 = HookEntry.findMethod(
                        Surface.class, "setFrameRate", float.class, int.class, int.class);
                if (m3 != null) {
                    entry.hook(m3).intercept(frameRateHooker);
                    ok = 1;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks Surface.setFrameRate hook failed: " + t);
        }
        return ok;
    }

    private static boolean isNightMode(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static void applyBlackChrome(HookEntry entry, Window window) {
        try {
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.setNavigationBarColor(Color.BLACK);
            window.setStatusBarColor(Color.BLACK);
            View decor = window.getDecorView();
            if (decor != null) {
                final long[] lastRunMs = {0L};
                Runnable pass = () -> {
                    if (!blackTheme(entry)) return;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastRunMs[0] < 400L) return;
                    lastRunMs[0] = now;
                    int count = darkenNeutralTree(decor, 0);
                    if (count > 0 && LOGGED_BLACK.compareAndSet(false, true)) {
                        Log.i(TAG, "GoogleMapsHooks: darkened " + count + " chrome surface(s)");
                    }
                };
                if (BLACK_LISTENER_DECORS.add(decor)) {
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(pass::run);
                }
                decor.post(pass);
                decor.postDelayed(pass, 450L);
            }
        } catch (Throwable ignored) {
        }
    }

    private static int darkenNeutralTree(View view, int depth) {
        if (view == null || depth > 22) return 0;
        String cls = view.getClass().getName();
        if (cls.contains("MapView")
                || cls.contains("SurfaceView")
                || cls.contains("TextureView")
                || cls.contains("GLSurfaceView")) {
            return 0;
        }
        int darkened = 0;
        if (isBlackChromeViewId(view)) {
            Drawable bg = view.getBackground();
            if (bg instanceof GradientDrawable) {
                Drawable m = bg.mutate();
                ((GradientDrawable) m).setColor(Color.BLACK);
                view.invalidate();
                darkened++;
            } else if (bg instanceof ColorDrawable && isDarkNeutral(((ColorDrawable) bg).getColor())) {
                view.setBackgroundColor(Color.BLACK);
                darkened++;
            } else if (bg != null && bg.getOpacity() != android.graphics.PixelFormat.TRANSPARENT) {
                view.setBackgroundTintList(ColorStateList.valueOf(Color.BLACK));
                darkened++;
            }
        } else {
            Drawable bg = view.getBackground();
            if (bg instanceof ColorDrawable && isDarkNeutral(((ColorDrawable) bg).getColor())) {
                view.setBackgroundColor(Color.BLACK);
                darkened++;
            } else if (bg instanceof GradientDrawable) {
                ColorStateList csl = ((GradientDrawable) bg).getColor();
                if (csl != null && isDarkNeutral(csl.getDefaultColor())) {
                    Drawable m = bg.mutate();
                    ((GradientDrawable) m).setColor(Color.BLACK);
                    view.invalidate();
                    darkened++;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                darkened += darkenNeutralTree(vg.getChildAt(i), depth + 1);
            }
        }
        return darkened;
    }

    private static boolean isBlackChromeViewId(View view) {
        int id = view.getId();
        if (id == View.NO_ID) return false;
        try {
            String entryName = view.getResources().getResourceEntryName(id);
            return BLACK_CHROME_IDS.contains(entryName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 3. Runtime Firebase telemetry block

    private static int installTelemetryHook(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> faCls = cl.loadClass("com.google.firebase.analytics.FirebaseAnalytics");
            Method setEnabled = HookEntry.findMethod(faCls, "setAnalyticsCollectionEnabled", boolean.class);
            entry.hookAllMethods(faCls, "getInstance", chain -> {
                Object inst = chain.proceed();
                if (inst != null && removeTelemetry(entry) && setEnabled != null
                        && DISABLING_FA.compareAndSet(false, true)) {
                    try {
                        setEnabled.invoke(inst, Boolean.FALSE);
                        if (LOGGED_TELEMETRY.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: disabled FirebaseAnalytics on getInstance");
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        DISABLING_FA.set(false);
                    }
                }
                return inst;
            });
            entry.hookAllMethods(faCls, "setAnalyticsCollectionEnabled", chain -> {
                if (removeTelemetry(entry)) {
                    if (LOGGED_TELEMETRY.compareAndSet(false, true)) {
                        Log.i(TAG, "GoogleMapsHooks: blocked FirebaseAnalytics collection");
                    }
                    Object[] args = chain.getArgs().toArray();
                    if (args.length > 0 && args[0] instanceof Boolean) {
                        args[0] = Boolean.FALSE;
                        return chain.proceed(args);
                    }
                    return null;
                }
                return chain.proceed();
            });
            entry.hookAllMethods(faCls, "logEvent", chain -> {
                if (removeTelemetry(entry)) return null;
                return chain.proceed();
            });
            entry.hookAllMethods(faCls, "setUserProperty", chain -> {
                if (removeTelemetry(entry)) return null;
                return chain.proceed();
            });
            return 1;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks telemetry hook failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- 4 & 5. Speedometer & zoom buttons

    private static int installSharedPrefsHooks(HookEntry entry) {
        try {
            Class<?> spImpl = Class.forName("android.app.SharedPreferencesImpl");
            entry.hookAllMethods(spImpl, "getBoolean", chain -> {
                if (chain.getArgs().size() > 0 && chain.getArg(0) instanceof String) {
                    String key = (String) chain.getArg(0);
                    if (isSpeedometerPrefKey(key) && enableSpeedometer(entry)) {
                        if (LOGGED_SPEEDOMETER.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: forced speedometer flag " + key);
                        }
                        return Boolean.TRUE;
                    }
                    if (isZoomButtonsPrefKey(key) && forceZoomButtons(entry)) {
                        if (LOGGED_ZOOM_BUTTONS.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: forced zoom button flag " + key);
                        }
                        return Boolean.TRUE;
                    }
                }
                return chain.proceed();
            });
            return 1;
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks SharedPreferencesImpl hook failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- 6. Hide ads (Nexfusion port)

    private static int installHideAdsHooks(HookEntry entry, ClassLoader cl) {
        int ok = 0;

        // 6a. Suppress ad impression beacon URLs
        try {
            entry.hookAllMethods(URLUtil.class, "isNetworkUrl", chain -> {
                if (hideAds(entry)
                        && chain.getArgs().size() > 0
                        && chain.getArg(0) instanceof String
                        && isAdUrl((String) chain.getArg(0))) {
                    if (LOGGED_HIDE_ADS.compareAndSet(false, true)) {
                        Log.i(TAG, "GoogleMapsHooks: blocked ad beacon URL");
                    }
                    return Boolean.FALSE;
                }
                return chain.proceed();
            });
            ok = 1;
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks URLUtil.isNetworkUrl hook failed: " + t);
        }

        // 6b. Collapse sponsored RecyclerView rows and restore recycled holders
        try {
            Class<?> holderCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView$ViewHolder");
            sBaseItemViewField = HookEntry.findField(holderCls, "itemView");
        } catch (Throwable ignored) {
        }
        try {
            Class<?> adapterCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView$Adapter");
            entry.hookAllMethods(adapterCls, "onBindViewHolder", chain -> {
                Object res = chain.proceed();
                if (chain.getArgs().size() == 0) return res;
                Object holder = chain.getArg(0);
                if (holder == null) return res;
                View itemView = extractItemView(holder);
                if (itemView == null) return res;
                if (hideAds(entry) && isAdView(itemView, 0)) {
                    collapseAdView(itemView);
                } else {
                    restoreAdView(itemView);
                }
                return res;
            });
            ok = 1;
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks RecyclerView ad filter failed: " + t);
        }

        // 6c. Navigation ad label controller (when unobfuscated class is present)
        for (String name : new String[]{
                "com.google.android.apps.gmm.navigation.ui.NavigationAdsLabelController",
                "NavigationAdsLabelController"
        }) {
            ok |= hookMatchingNoOpMethods(entry, cl, name, m -> {
                String lower = m.getName().toLowerCase(Locale.ROOT);
                return lower.contains("onnavigationuistatechanged") || lower.contains("draw");
            });
        }

        // 6d. Ad view impression / search ad ping senders
        for (String name : new String[]{
                "com.google.android.apps.gmm.shared.ad.AdViewImpressionSender",
                "com.google.android.apps.gmm.search.ads.SearchAdPingSender"
        }) {
            ok |= hookMatchingNoOpMethods(entry, cl, name, m -> true);
        }

        // 6e. Promoted pin ad requests
        for (String name : new String[]{
                "com.google.android.apps.gmm.shared.ad.PromotedPinAdsRequest",
                "com.google.android.apps.gmm.search.ads.PromotedPinAdsRequest"
        }) {
            ok |= hookMatchingNoOpMethods(entry, cl, name, m -> m.getReturnType() == Void.TYPE);
        }

        return ok;
    }

    // ---------------------------------------------------------------- 7. Dynamic bytecode hooks (DexStringFinder)

    private static ClassLoader clFor(Activity act) {
        ClassLoader cl = act.getClassLoader();
        return cl != null ? cl : GoogleMapsHooks.class.getClassLoader();
    }

    private static void ensureDynamicHooks(HookEntry entry, ClassLoader cl, Context ctx) {
        if (ctx == null || DYNAMIC_HOOKS_INSTALLED.get()) return;
        Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (!DYNAMIC_HOOKS_STARTED.compareAndSet(false, true)) return;

        final String sourceDir = appCtx.getApplicationInfo().sourceDir;
        if (sourceDir == null || sourceDir.isEmpty()) {
            DYNAMIC_HOOKS_STARTED.set(false);
            return;
        }
        final String sig = appVersionSignature(appCtx);
        try {
            SharedPreferences sp = appCtx.getSharedPreferences(DEX_CACHE_PREFS, Context.MODE_PRIVATE);
            if (sig != null && sig.equals(sp.getString("sig", null))) {
                DexStringFinder.MapsTargets cached =
                        DexStringFinder.MapsTargets.deserialize(sp.getString("data", null));
                if (cached != null) {
                    installDynamicTargets(entry, cl, cached);
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks dex cache read failed: " + t);
        }

        // First run for this Maps version: scan APK off the main thread, cache, and install.
        Thread t = new Thread(() -> {
            try {
                long t0 = SystemClock.uptimeMillis();
                DexStringFinder.MapsTargets targets = DexStringFinder.resolveMapsTargets(sourceDir);
                long dt = SystemClock.uptimeMillis() - t0;
                Log.i(TAG, "GoogleMapsHooks: scanned Maps DEX in " + dt + " ms");
                if (sig != null) {
                    try {
                        appCtx.getSharedPreferences(DEX_CACHE_PREFS, Context.MODE_PRIVATE)
                                .edit()
                                .putString("sig", sig)
                                .putString("data", targets.serialize())
                                .apply();
                    } catch (Throwable ignored) {
                    }
                }
                installDynamicTargets(entry, cl, targets);
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks dynamic scan failed: " + ex);
                DYNAMIC_HOOKS_STARTED.set(false);
            }
        }, "s23enh-maps-dex");
        t.setDaemon(true);
        t.start();
    }

    private static String appVersionSignature(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(TARGET_PACKAGE, 0);
            long vc = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            return vc + ":" + pi.lastUpdateTime;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void installDynamicTargets(
            HookEntry entry, ClassLoader cl, DexStringFinder.MapsTargets t) {
        if (!DYNAMIC_HOOKS_INSTALLED.compareAndSet(false, true)) return;
        int installed = 0;

        // 7a. Hide ads: NavigationAdsLabelController.onNavigationUiStateChanged
        if (t.navAdsClass != null && t.navAdsMethod != null) {
            try {
                Class<?> cls = cl.loadClass(t.navAdsClass);
                int n = 0;
                for (Method m : cls.getDeclaredMethods()) {
                    if (m.getName().equals(t.navAdsMethod) && m.getReturnType() == Void.TYPE) {
                        entry.hook(m).intercept(chain -> {
                            if (hideAds(entry)) {
                                if (LOGGED_NAV_ADS.compareAndSet(false, true)) {
                                    Log.i(TAG, "GoogleMapsHooks: blocked NavigationAdsLabelController");
                                }
                                return null;
                            }
                            return chain.proceed();
                        });
                        n++;
                    }
                }
                if (n > 0) installed++;
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks navAds hook failed: " + ex);
            }
        }

        // 7b. Hide ads: strip ListPromotedPinAds descriptor from gRPC service set (keep BlockAdDomain!)
        if (t.promotedPinClass != null && t.promotedPinMethod != null) {
            try {
                Class<?> cls = cl.loadClass(t.promotedPinClass);
                Method m = cls.getDeclaredMethod(t.promotedPinMethod, Class.class);
                entry.hook(m).intercept(chain -> {
                    Object res = chain.proceed();
                    if (hideAds(entry) && res instanceof Set) {
                        Set<?> set = (Set<?>) res;
                        boolean removed = false;
                        java.util.Iterator<?> it = set.iterator();
                        while (it.hasNext()) {
                            Object item = it.next();
                            if (item != null && String.valueOf(item).contains("ListPromotedPinAds")) {
                                it.remove();
                                removed = true;
                            }
                        }
                        if (removed && LOGGED_PROMOTED_PIN.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: stripped ListPromotedPinAds RPC");
                        }
                    }
                    return res;
                });
                installed++;
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks promotedPin hook failed: " + ex);
            }
        }

        // 7c. Speedometer: skip requestHideSpeedLimitAndWatermark(Object)
        if (t.hideSpeedLimitClass != null && t.hideSpeedLimitMethod != null) {
            try {
                Class<?> cls = cl.loadClass(t.hideSpeedLimitClass);
                Method m = cls.getDeclaredMethod(t.hideSpeedLimitMethod, Object.class);
                if (m.getReturnType() == Void.TYPE) {
                    entry.hook(m).intercept(chain -> {
                        if (enableSpeedometer(entry)) {
                            if (LOGGED_SPEED_STATE.compareAndSet(false, true)) {
                                Log.i(TAG, "GoogleMapsHooks: blocked requestHideSpeedLimitAndWatermark");
                            }
                            return null;
                        }
                        return chain.proceed();
                    });
                    installed++;
                }
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks hideSpeedLimit hook failed: " + ex);
            }
        }

        // 7d. Speedometer: SpeedLimitState.<init>(..., Z, Z, Z) + Lazij prefs + setter wrapper
        if (t.speedStateClass != null
                && t.speedLimitSettingField != null
                && t.speedometerSettingField != null) {
            try {
                final Class<?> stateCls = cl.loadClass(t.speedStateClass);
                final Field fLimit = HookEntry.findField(stateCls, t.speedLimitSettingField);
                final Field fSpeedo = HookEntry.findField(stateCls, t.speedometerSettingField);
                final Field fEligible = t.speedEligibleField != null
                        ? HookEntry.findField(stateCls, t.speedEligibleField) : null;
                final Class<?> prefsHolderCls = t.speedPrefsClass != null
                        ? cl.loadClass(t.speedPrefsClass) : null;
                // Deliberately do NOT touch displayConfig.isSpeedometerMphLabelEnabled so km/h stays intact.
                for (Constructor<?> ctor : stateCls.getDeclaredConstructors()) {
                    Class<?>[] pts = ctor.getParameterTypes();
                    if (pts.length == 9
                            && pts[6] == boolean.class
                            && pts[7] == boolean.class
                            && pts[8] == boolean.class) {
                        entry.hook(ctor).intercept(chain -> {
                            Object prefsArg = chain.getArg(0);
                            if (prefsArg != null && prefsHolderCls != null) {
                                ensureSpeedPrefsInterfaceHook(entry, prefsArg.getClass(), prefsHolderCls);
                            }
                            Object res;
                            if (enableSpeedometer(entry)) {
                                Object[] args = chain.getArgs().toArray();
                                args[7] = Boolean.TRUE; // isSpeedometerEligible
                                res = chain.proceed(args);
                                Object self = chain.getThisObject();
                                if (self != null) {
                                    if (fLimit != null) fLimit.setBoolean(self, true);
                                    if (fSpeedo != null) fSpeedo.setBoolean(self, true);
                                    if (fEligible != null) fEligible.setBoolean(self, true);
                                }
                                if (LOGGED_SPEED_STATE.compareAndSet(false, true)) {
                                    Log.i(TAG, "GoogleMapsHooks: forced SpeedLimitState eligible + enabled");
                                }
                            } else {
                                res = chain.proceed();
                            }
                            return res;
                        });
                        installed++;
                        break;
                    }
                }

                // Guard Lavnw.r(Z)V and Lavnw.s(Z)V against overwriting p/q back to false.
                if (t.speedWrapperClass != null) {
                    Class<?> wrapCls = cl.loadClass(t.speedWrapperClass);
                    Field wrapTarget = null;
                    for (Field f : wrapCls.getDeclaredFields()) {
                        if (!Modifier.isStatic(f.getModifiers()) && f.getType() == Object.class) {
                            f.setAccessible(true);
                            wrapTarget = f;
                            break;
                        }
                    }
                    final Field fWrapTarget = wrapTarget;
                    if (fWrapTarget != null) {
                        for (String mName : new String[]{t.speedLimitSetterMethod, t.speedometerSetterMethod}) {
                            if (mName == null) continue;
                            try {
                                Method sm = wrapCls.getDeclaredMethod(mName, boolean.class);
                                entry.hook(sm).intercept(chain -> {
                                    if (enableSpeedometer(entry) && chain.getThisObject() != null) {
                                        Object inner = fWrapTarget.get(chain.getThisObject());
                                        if (stateCls.isInstance(inner)) {
                                            Object[] args = chain.getArgs().toArray();
                                            args[0] = Boolean.TRUE;
                                            return chain.proceed(args);
                                        }
                                    }
                                    return chain.proceed();
                                });
                                installed++;
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks SpeedLimitState hook failed: " + ex);
            }
        }

        // 7e. Zoom buttons: MapButtonsController (rjt) + ZoomButtons ViewModel (rlu)
        if (t.mapButtonsCtrlClass != null
                && t.zoomVmClass != null
                && t.mapButtonsVmField != null) {
            try {
                final Class<?> ctrlCls = cl.loadClass(t.mapButtonsCtrlClass);
                final Class<?> vmCls = cl.loadClass(t.zoomVmClass);
                final Field fVm = HookEntry.findField(ctrlCls, t.mapButtonsVmField);
                final Field fShow = t.zoomVmShowField != null
                        ? HookEntry.findField(vmCls, t.zoomVmShowField) : null;
                final Field fEnabled = t.zoomVmEnabledField != null
                        ? HookEntry.findField(vmCls, t.zoomVmEnabledField) : null;

                if (t.mapButtonsCheckMethod != null) {
                    Method checkM = ctrlCls.getDeclaredMethod(t.mapButtonsCheckMethod);
                    if (checkM.getReturnType() == boolean.class) {
                        entry.hook(checkM).intercept(chain -> {
                            if (forceZoomButtons(entry)) {
                                if (LOGGED_ZOOM_VM.compareAndSet(false, true)) {
                                    Log.i(TAG, "GoogleMapsHooks: forced zoom buttons check=true");
                                }
                                return Boolean.TRUE;
                            }
                            return chain.proceed();
                        });
                        installed++;
                    }
                }
                if (t.zoomVmVisibleMethod != null) {
                    Method visM = vmCls.getDeclaredMethod(t.zoomVmVisibleMethod);
                    if (visM.getReturnType() == boolean.class) {
                        entry.hook(visM).intercept(chain -> {
                            if (forceZoomButtons(entry)) {
                                if (LOGGED_ZOOM_VM.compareAndSet(false, true)) {
                                    Log.i(TAG, "GoogleMapsHooks: forced zoom buttons visible=true");
                                }
                                return Boolean.TRUE;
                            }
                            return chain.proceed();
                        });
                        installed++;
                    }
                }
                for (String mName : new String[]{t.mapButtonsUpdateMethod, t.mapButtonsRefreshMethod}) {
                    if (mName == null) continue;
                    try {
                        Method updM = ctrlCls.getDeclaredMethod(mName);
                        if (updM.getReturnType() == Void.TYPE) {
                            entry.hook(updM).intercept(chain -> {
                                if (forceZoomButtons(entry) && fVm != null && chain.getThisObject() != null) {
                                    Object vm = fVm.get(chain.getThisObject());
                                    if (vm != null) {
                                        if (fShow != null) fShow.setBoolean(vm, true);
                                        if (fEnabled != null) fEnabled.setBoolean(vm, true);
                                    }
                                }
                                return chain.proceed();
                            });
                            installed++;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks ZoomButtons hook failed: " + ex);
            }
        }

        // 7f. Power saving mode (MinMode): unlock SystemUI resource gate, version check & avoid missing provider
        if (t.minModeEnabledClass != null && t.minModeEnabledMethod != null) {
            try {
                final Class<?> mmCls = cl.loadClass(t.minModeEnabledClass);
                final Class<?> prefsHolderCls = t.speedPrefsClass != null
                        ? cl.loadClass(t.speedPrefsClass) : null;
                Method m = mmCls.getDeclaredMethod(t.minModeEnabledMethod);
                if (m.getReturnType() == boolean.class) {
                    entry.hook(m).intercept(chain -> {
                        if (prefsHolderCls != null && chain.getThisObject() != null) {
                            hookPrefsFromObjectFields(entry, chain.getThisObject(), prefsHolderCls);
                        }
                        if (powerSaving(entry)) {
                            if (LOGGED_POWER_SAVING.compareAndSet(false, true)) {
                                Log.i(TAG, "GoogleMapsHooks: unlocked MinMode / Power saving mode");
                            }
                            return Boolean.TRUE;
                        }
                        return chain.proceed();
                    });
                    installed++;
                }
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks MinMode gate hook failed: " + ex);
            }
        }
        if (t.minModeCtlClass != null) {
            try {
                Class<?> ctlCls = cl.loadClass(t.minModeCtlClass);
                if (t.minModeVersionMethod != null) {
                    Method vm = ctlCls.getDeclaredMethod(t.minModeVersionMethod);
                    if (vm.getReturnType() == int.class) {
                        entry.hook(vm).intercept(chain -> {
                            if (powerSaving(entry)) {
                                return 1;
                            }
                            return chain.proceed();
                        });
                        installed++;
                    }
                }
                if (t.minModeToggleMethod != null) {
                    Method tm = ctlCls.getDeclaredMethod(t.minModeToggleMethod, boolean.class);
                    if (tm.getReturnType() == Void.TYPE) {
                        entry.hook(tm).intercept(chain -> {
                            if (powerSaving(entry)) {
                                return null;
                            }
                            return chain.proceed();
                        });
                        installed++;
                    }
                }
            } catch (Throwable ex) {
                Log.w(TAG, "GoogleMapsHooks MinMode controller hook failed: " + ex);
            }
        }

        // Speeding chime: hook Lavnw.t(F)V (speed setter) and Lavnw.u(ILciex;)V (limit setter).
        installed += installSpeedingChimeHooks(entry, cl, t);

        Log.i(TAG, "GoogleMapsHooks: dynamic dex hooks installed=" + installed
                + " navAds=" + t.navAdsClass + "." + t.navAdsMethod
                + " pin=" + t.promotedPinClass + "." + t.promotedPinMethod
                + " hideSpd=" + t.hideSpeedLimitClass + "." + t.hideSpeedLimitMethod
                + " spdState=" + t.speedStateClass + "(" + t.speedLimitSettingField + ","
                + t.speedometerSettingField + "," + t.speedEligibleField + ")"
                + " wrap=" + t.speedWrapperClass + "(" + t.speedLimitSetterMethod + ","
                + t.speedometerSetterMethod + ")"
                + " chime=" + t.chimeSpeedMethod + "/" + t.chimeLimitMethod
                + " zoom=" + t.mapButtonsCtrlClass + "." + t.mapButtonsCheckMethod
                + "/" + t.zoomVmClass + "." + t.zoomVmVisibleMethod
                + " minMode=" + t.minModeEnabledClass + "." + t.minModeEnabledMethod
                + "/" + t.minModeCtlClass + "." + t.minModeVersionMethod);
    }

    /** Pure-JVM margin above the speed limit for a given chime mode and unit. */
    public static int speedingChimeMargin(int mode, boolean kmh) {
        switch (mode) {
            case CHIME_AT_LIMIT: return 1;
            case CHIME_FAR: return kmh ? 20 : 10;
            default: return kmh ? 10 : 5; // CHIME_RED: where Maps turns speedometer red
        }
    }

    /**
     * Pure-JVM hysteresis/cooldown check for the speeding chime.
     * Returns {@code true} only when crossing above {@code limit + margin} after the cooldown.
     */
    public static boolean shouldTriggerSpeedingChime(
            int mode, int speed, int limit, boolean kmh,
            boolean wasOver, long nowMs, long lastChimeMs) {
        if (mode == CHIME_OFF || speed < 0 || limit <= 0) return false;
        return !wasOver
                && speed >= limit + speedingChimeMargin(mode, kmh)
                && (lastChimeMs == 0L || nowMs - lastChimeMs >= CHIME_COOLDOWN_MS);
    }

    private static int installSpeedingChimeHooks(
            HookEntry entry, ClassLoader cl, DexStringFinder.MapsTargets t) {
        if (t.speedWrapperClass == null || t.speedStateClass == null
                || t.chimeSpeedMethod == null || t.chimeWrapperField == null
                || t.chimeSpeedField == null || t.chimeLimitField == null
                || t.chimeUnitsField == null || t.chimeKmhClass == null
                || t.chimeKmhField == null) {
            return 0;
        }
        try {
            Class<?> wrapCls = cl.loadClass(t.speedWrapperClass);
            Class<?> stateCls = cl.loadClass(t.speedStateClass);
            Class<?> kmhCls = cl.loadClass(t.chimeKmhClass);

            Field wrapField = HookEntry.findField(wrapCls, t.chimeWrapperField);
            Field speedField = HookEntry.findField(stateCls, t.chimeSpeedField);
            Field limitField = HookEntry.findField(stateCls, t.chimeLimitField);
            Field unitsField = HookEntry.findField(stateCls, t.chimeUnitsField);
            Field kmhConstField = HookEntry.findField(kmhCls, t.chimeKmhField);
            if (wrapField == null || speedField == null || limitField == null
                    || unitsField == null || kmhConstField == null) {
                return 0;
            }
            Object kmhConst = kmhConstField.get(null);

            io.github.libxposed.api.XposedInterface.Hooker chimeHook = chain -> {
                Object res = chain.proceed();
                if (!sPrefsLoaded) ensurePrefs(entry);
                int mode = sSpeedingChimeMode;
                if (mode == CHIME_OFF) {
                    synchronized (CHIME_LOCK) {
                        sChimeOver = false;
                    }
                    return res;
                }
                Object wrapper = chain.getThisObject();
                if (wrapper == null) return res;
                boolean shouldPlay = false;
                int speedLog = 0;
                int limitLog = 0;
                boolean kmhLog = true;
                try {
                    Object state = wrapField.get(wrapper);
                    if (state == null || !stateCls.isInstance(state)) return res;
                    int speed = speedField.getInt(state);
                    int limit = limitField.getInt(state);
                    if (speed < 0 || limit <= 0) {
                        synchronized (CHIME_LOCK) {
                            sChimeOver = false;
                        }
                        return res;
                    }
                    boolean kmh = unitsField.get(state) == kmhConst;
                    long now = SystemClock.elapsedRealtime();
                    synchronized (CHIME_LOCK) {
                        if (shouldTriggerSpeedingChime(mode, speed, limit, kmh, sChimeOver, now, sChimedAtMs)) {
                            sChimeOver = true;
                            sChimedAtMs = now;
                            shouldPlay = true;
                            speedLog = speed;
                            limitLog = limit;
                            kmhLog = kmh;
                        } else if (sChimeOver && speed <= limit) {
                            sChimeOver = false;
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (shouldPlay) {
                    Log.i(TAG, "GoogleMapsHooks: speeding chime "
                            + speedLog + " in " + limitLog + (kmhLog ? " km/h" : " mph"));
                    playSpeedingChime();
                }
                return res;
            };

            int hooked = 0;
            Method speedMethod = HookEntry.findMethod(wrapCls, t.chimeSpeedMethod, float.class);
            if (speedMethod != null) {
                entry.hook(speedMethod).intercept(chimeHook);
                hooked++;
            }
            if (t.chimeLimitMethod != null) {
                Class<?> unitsCls = unitsField.getType();
                Method limitMethod = HookEntry.findMethod(wrapCls, t.chimeLimitMethod, int.class, unitsCls);
                if (limitMethod != null) {
                    entry.hook(limitMethod).intercept(chimeHook);
                    hooked++;
                }
            }
            return hooked;
        } catch (Throwable ex) {
            Log.w(TAG, "GoogleMapsHooks speeding chime hook failed: " + ex);
            return 0;
        }
    }

    /** Synthesizes a soft two-note bell chime ("ding-ding") on the navigation guidance stream. */
    private static void playSpeedingChime() {
        final Context ctx = sAppContext;
        if (ctx == null) return;
        CHIME_AUDIO.execute(() -> {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFocusRequest focus = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .build();
            AudioTrack track = null;
            boolean focusGranted = false;
            try {
                if (am != null) {
                    focusGranted = am.requestAudioFocus(focus)
                            == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                }
                short[] pcm = synthesizeChime(new float[]{988f, 1319f}, 150, 30);
                track = new AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(new AudioFormat.Builder()
                                .setSampleRate(CHIME_SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                    return;
                }
                int written = track.write(pcm, 0, pcm.length);
                if (written <= 0) {
                    return;
                }
                track.play();
                long deadline = SystemClock.elapsedRealtime() + 1500L;
                while (track.getPlaybackHeadPosition() < pcm.length
                        && SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(25L);
                }
                Thread.sleep(250L);
                try {
                    track.stop();
                } catch (Throwable ignored) {
                }
            } catch (Throwable tw) {
                Log.w(TAG, "GoogleMapsHooks speeding chime play failed: " + tw);
            } finally {
                if (track != null) track.release();
                if (am != null && focusGranted) am.abandonAudioFocusRequest(focus);
            }
        });
    }

    private static short[] synthesizeChime(float[] notes, int noteMs, int gapMs) {
        int note = CHIME_SAMPLE_RATE * noteMs / 1000;
        int gap = CHIME_SAMPLE_RATE * gapMs / 1000;
        int rise = CHIME_SAMPLE_RATE * 6 / 1000;
        short[] out = new short[notes.length * (note + gap)];
        for (int n = 0; n < notes.length; n++) {
            int base = n * (note + gap);
            double w = 2.0 * Math.PI * notes[n] / CHIME_SAMPLE_RATE;
            for (int i = 0; i < note; i++) {
                double env = (i < rise ? i / (double) rise : 1.0) * Math.exp(-4.0 * i / note);
                double s = Math.sin(w * i) + 0.25 * Math.sin(2.0 * w * i);
                out[base + i] = (short) (s / 1.25 * env * 0.7 * Short.MAX_VALUE);
            }
        }
        return out;
    }

    private static void hookPrefsFromObjectFields(
            HookEntry entry, Object owner, Class<?> prefsHolderCls) {
        if (SPEED_PREFS_HOOKED.get()) return;
        for (Field f : owner.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            if (f.getType() == Context.class || f.getType() == Boolean.class) continue;
            try {
                f.setAccessible(true);
                Object val = f.get(owner);
                if (val != null) {
                    ensureSpeedPrefsInterfaceHook(entry, val.getClass(), prefsHolderCls);
                    if (SPEED_PREFS_HOOKED.get()) return;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Hooks Google Maps' internal boolean-settings getter ({@code Lazij.W(Lazir, boolean)}) once
     * the concrete implementation class is observed at runtime, so speedometer and MinMode
     * settings report {@code true} even in Maps' own Settings UI.
     */
    private static void ensureSpeedPrefsInterfaceHook(
            HookEntry entry, Class<?> implCls, Class<?> prefsHolderCls) {
        if (!SPEED_PREFS_HOOKED.compareAndSet(false, true)) return;
        try {
            Method getter = null;
            Class<?> keyType = null;
            for (Method m : implCls.getDeclaredMethods()) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2
                        && pts[1] == boolean.class
                        && m.getReturnType() == boolean.class
                        && !pts[0].isPrimitive()
                        && pts[0] != String.class) {
                    int found = collectMatchingPrefKeyObjects(prefsHolderCls, pts[0]);
                    if (found > 0) {
                        getter = m;
                        keyType = pts[0];
                        break;
                    }
                }
            }
            if (getter == null || keyType == null) {
                SPEED_PREFS_HOOKED.set(false);
                return;
            }
            entry.hook(getter).intercept(chain -> {
                if (chain.getArgs().size() > 0) {
                    Object key = chain.getArg(0);
                    if (enableSpeedometer(entry) && SPEED_PREF_KEY_OBJECTS.contains(key)) {
                        if (LOGGED_SPEEDOMETER.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: forced Maps internal speedometer setting=true");
                        }
                        return Boolean.TRUE;
                    }
                    if (powerSaving(entry) && POWER_SAVING_KEY_OBJECTS.contains(key)) {
                        if (LOGGED_POWER_SAVING.compareAndSet(false, true)) {
                            Log.i(TAG, "GoogleMapsHooks: forced Maps internal MinMode setting=true");
                        }
                        return Boolean.TRUE;
                    }
                }
                return chain.proceed();
            });
            Log.i(TAG, "GoogleMapsHooks: hooked internal prefs "
                    + implCls.getName() + "." + getter.getName()
                    + " (speedKeys=" + SPEED_PREF_KEY_OBJECTS.size()
                    + ", powerKeys=" + POWER_SAVING_KEY_OBJECTS.size() + ")");
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks internal prefs hook failed: " + t);
            SPEED_PREFS_HOOKED.set(false);
        }
    }

    private static int collectMatchingPrefKeyObjects(Class<?> holderCls, Class<?> keyType) {
        int found = 0;
        for (Field f : holderCls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            if (!keyType.isAssignableFrom(f.getType())) continue;
            try {
                f.setAccessible(true);
                Object val = f.get(null);
                if (val == null) continue;
                String s = extractKeyName(val);
                if (s != null) {
                    if (isSpeedometerPrefKey(s)) {
                        SPEED_PREF_KEY_OBJECTS.add(val);
                        found++;
                    } else if (isPowerSavingPrefKey(s)) {
                        POWER_SAVING_KEY_OBJECTS.add(val);
                        found++;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return found;
    }

    private static String extractKeyName(Object keyObj) {
        Class<?> c = keyObj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                try {
                    f.setAccessible(true);
                    Object s = f.get(keyObj);
                    if (s instanceof String
                            && (isSpeedometerPrefKey((String) s) || isPowerSavingPrefKey((String) s))) {
                        return (String) s;
                    }
                } catch (Throwable ignored) {
                }
            }
            c = c.getSuperclass();
        }
        String ts = keyObj.toString();
        return (isSpeedometerPrefKey(ts) || isPowerSavingPrefKey(ts)) ? ts : null;
    }

    // ---------------------------------------------------------------- 8. Phone floating zoom buttons overlay

    private static void ensureZoomOverlay(HookEntry entry, Activity act) {
        if (act == null || act.isFinishing()) return;
        String cls = act.getClass().getName();
        if (!cls.endsWith("MapsActivity")) return;

        boolean wantZoom = forceZoomButtons(entry);
        boolean wantPower = powerSaving(entry);
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && act.isInPictureInPictureMode();
        boolean wantAny = !inPip && (wantZoom || wantPower);
        View existing = ZOOM_OVERLAYS.get(act);
        if (existing != null) {
            existing.setVisibility(wantAny ? View.VISIBLE : View.GONE);
            applyOverlayState(existing, act, blackTheme(entry), wantZoom, wantPower);
            return;
        }
        if (!wantZoom && !wantPower) return;

        Window w = act.getWindow();
        if (w == null) return;
        View content = w.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) return;
        FrameLayout root = (FrameLayout) content;

        LinearLayout container = new LinearLayout(act);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);
        container.setTag("s23enh_maps_overlay");

        LinearLayout pill = new LinearLayout(act);
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setElevation(dp(act, 6));
        pill.setTag("s23enh_zoom_pill");

        TextView plusBtn = createZoomButton(act, "+", "Zoom in", v -> dispatchPinchZoom(act, true));
        View divider = new View(act);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(act, 24), dp(act, 1));
        divLp.gravity = Gravity.CENTER_HORIZONTAL;
        divider.setLayoutParams(divLp);
        divider.setTag("divider");
        TextView minusBtn = createZoomButton(act, "\u2212", "Zoom out", v -> dispatchPinchZoom(act, false));

        pill.addView(plusBtn);
        pill.addView(divider);
        pill.addView(minusBtn);
        container.addView(pill);

        TextView powerBtn = createZoomButton(act, "\u26A1", "Power saving mode", v -> launchMinMode(act));
        powerBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        powerBtn.setElevation(dp(act, 6));
        powerBtn.setTag("s23enh_power_btn");
        LinearLayout.LayoutParams powerLp = new LinearLayout.LayoutParams(dp(act, 44), dp(act, 44));
        powerLp.topMargin = dp(act, 10);
        powerBtn.setLayoutParams(powerLp);
        container.addView(powerBtn);

        applyOverlayState(container, act, blackTheme(entry), wantZoom, wantPower);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        lp.setMarginStart(dp(act, 12));
        // Nudge slightly up so it clears both the Explore watermark and the nav speed limit sign.
        lp.bottomMargin = dp(act, 36);
        root.addView(container, lp);
        ZOOM_OVERLAYS.put(act, container);
        if (LOGGED_ZOOM_OVERLAY.compareAndSet(false, true)) {
            Log.i(TAG, "GoogleMapsHooks: attached left-edge overlay (zoom=" + wantZoom
                    + ", power=" + wantPower + ")");
        }
    }

    private static void launchMinMode(Activity act) {
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(TARGET_PACKAGE, MIN_MODE_ACTIVITY));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            act.startActivity(intent);
            Log.i(TAG, "GoogleMapsHooks: launched MinModeActivity");
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks: failed to launch MinModeActivity: " + t);
        }
    }

    private static void updateZoomOverlaysVisibility(boolean showZoom, boolean showPower) {
        MAIN_HANDLER.post(() -> {
            synchronized (ZOOM_OVERLAYS) {
                for (Map.Entry<Activity, View> e : ZOOM_OVERLAYS.entrySet()) {
                    Activity act = e.getKey();
                    View v = e.getValue();
                    if (v != null && act != null) {
                        v.setVisibility((showZoom || showPower) ? View.VISIBLE : View.GONE);
                        applyOverlayState(v, act, sBlackTheme, showZoom, showPower);
                    }
                }
            }
        });
    }

    private static void applyOverlayState(
            View container, Context ctx, boolean amoled, boolean showZoom, boolean showPower) {
        View pill = container.findViewWithTag("s23enh_zoom_pill");
        if (pill != null) {
            pill.setVisibility(showZoom ? View.VISIBLE : View.GONE);
            styleZoomOverlay(pill, ctx, amoled);
        }
        View powerBtn = container.findViewWithTag("s23enh_power_btn");
        if (powerBtn != null) {
            powerBtn.setVisibility(showPower ? View.VISIBLE : View.GONE);
            ViewGroup.LayoutParams rawLp = powerBtn.getLayoutParams();
            if (rawLp instanceof LinearLayout.LayoutParams) {
                ((LinearLayout.LayoutParams) rawLp).topMargin = showZoom ? dp(ctx, 10) : 0;
                powerBtn.setLayoutParams(rawLp);
            }
            styleZoomOverlay(powerBtn, ctx, amoled);
        }
    }

    private static TextView createZoomButton(
            Context ctx, String label, String desc, View.OnClickListener onClick) {
        TextView tv = new TextView(ctx);
        int size = dp(ctx, 44);
        tv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        tv.setGravity(Gravity.CENTER);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        tv.setIncludeFontPadding(false);
        tv.setContentDescription(desc);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(v -> {
            v.setAlpha(0.5f);
            v.animate().alpha(1f).setDuration(140).start();
            onClick.onClick(v);
        });
        return tv;
    }

    private static void styleZoomOverlay(View pill, Context ctx, boolean amoled) {
        boolean dark = isNightMode(ctx);
        int bgColor;
        int strokeColor;
        int fgColor;
        int divColor;
        if (dark) {
            bgColor = amoled ? 0xE6000000 : 0xE6202124;
            strokeColor = amoled ? 0x44FFFFFF : 0x33FFFFFF;
            fgColor = 0xFFF1F3F4;
            divColor = 0x33FFFFFF;
        } else {
            bgColor = 0xEBFFFFFF;
            strokeColor = 0x22000000;
            fgColor = 0xFF202124;
            divColor = 0x22000000;
        }
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(ctx, 22));
        gd.setStroke(dp(ctx, 1), strokeColor);
        pill.setBackground(gd);

        if (pill instanceof TextView) {
            ((TextView) pill).setTextColor(fgColor);
        } else if (pill instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) pill;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child instanceof TextView) {
                    ((TextView) child).setTextColor(fgColor);
                } else if ("divider".equals(child.getTag())) {
                    child.setBackgroundColor(divColor);
                }
            }
        }
    }

    private static void dispatchPinchZoom(Activity act, boolean zoomIn) {
        if (act == null || act.isFinishing()) return;
        Window w = act.getWindow();
        if (w == null) return;
        View target = findMapTouchTarget(w.getDecorView());
        if (target == null || target.getWidth() < 200 || target.getHeight() < 200) {
            target = w.getDecorView();
        }
        if (target == null || target.getWidth() < 200 || target.getHeight() < 200) return;
        if (!ZOOM_PINCH_ACTIVE.compareAndSet(false, true)) return;

        final View mapView = target;
        final float cx = mapView.getWidth() * 0.5f;
        final float cy = mapView.getHeight() * 0.45f;
        final float maxAllowed = Math.max(40f, Math.min(cx - 16f, (mapView.getHeight() * 0.35f) - 16f));
        final float minSpan = Math.min(dp(act, 72), maxAllowed * 0.45f);
        final float maxSpan = Math.min(dp(act, 148), maxAllowed);
        final float startSpan = zoomIn ? minSpan : maxSpan;
        final float endSpan = zoomIn ? maxSpan : minSpan;
        final int steps = 8;
        final long stepMs = 16L;
        final long downTime = SystemClock.uptimeMillis();

        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1] = new MotionEvent.PointerProperties();
        props[1].id = 1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;

        // Step 0: first finger down
        dispatchOnePointer(mapView, downTime, downTime, MotionEvent.ACTION_DOWN,
                props[0], cx - startSpan, cy - startSpan * 0.2f);
        // Step 1: second finger down
        MAIN_HANDLER.postDelayed(() -> {
            if (!act.isFinishing()) {
                dispatchTwoPointers(mapView, downTime, downTime + stepMs,
                        MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        props, cx, cy, startSpan);
            }
        }, stepMs);
        // Steps 2..steps+1: smooth pinch move
        for (int i = 1; i <= steps; i++) {
            final int step = i;
            final float frac = (float) step / steps;
            // Smoothstep easing
            final float eased = frac * frac * (3f - 2f * frac);
            final float span = startSpan + (endSpan - startSpan) * eased;
            final long delay = stepMs * (step + 1);
            MAIN_HANDLER.postDelayed(() -> {
                if (!act.isFinishing()) {
                    dispatchTwoPointers(mapView, downTime, downTime + delay,
                            MotionEvent.ACTION_MOVE, props, cx, cy, span);
                }
            }, delay);
        }
        // Lift second finger, then first finger
        final long up2Delay = stepMs * (steps + 2);
        final long up1Delay = stepMs * (steps + 3);
        MAIN_HANDLER.postDelayed(() -> {
            if (!act.isFinishing()) {
                dispatchTwoPointers(mapView, downTime, downTime + up2Delay,
                        MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        props, cx, cy, endSpan);
            }
        }, up2Delay);
        MAIN_HANDLER.postDelayed(() -> {
            try {
                if (!act.isFinishing()) {
                    dispatchOnePointer(mapView, downTime, downTime + up1Delay, MotionEvent.ACTION_UP,
                            props[0], cx - endSpan, cy - endSpan * 0.2f);
                }
            } finally {
                ZOOM_PINCH_ACTIVE.set(false);
            }
        }, up1Delay);
    }

    private static void dispatchOnePointer(
            View target, long downTime, long eventTime, int action,
            MotionEvent.PointerProperties prop, float x, float y) {
        try {
            MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
            pc.x = x;
            pc.y = y;
            pc.pressure = 1f;
            pc.size = 1f;
            MotionEvent ev = MotionEvent.obtain(
                    downTime, eventTime, action, 1,
                    new MotionEvent.PointerProperties[]{prop},
                    new MotionEvent.PointerCoords[]{pc},
                    0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
            target.dispatchTouchEvent(ev);
            ev.recycle();
        } catch (Throwable ignored) {
        }
    }

    private static void dispatchTwoPointers(
            View target, long downTime, long eventTime, int action,
            MotionEvent.PointerProperties[] props, float cx, float cy, float halfSpan) {
        try {
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
            coords[0] = new MotionEvent.PointerCoords();
            coords[0].x = cx - halfSpan;
            coords[0].y = cy - halfSpan * 0.2f;
            coords[0].pressure = 1f;
            coords[0].size = 1f;
            coords[1] = new MotionEvent.PointerCoords();
            coords[1].x = cx + halfSpan;
            coords[1].y = cy + halfSpan * 0.2f;
            coords[1].pressure = 1f;
            coords[1].size = 1f;
            MotionEvent ev = MotionEvent.obtain(
                    downTime, eventTime, action, 2, props, coords,
                    0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
            target.dispatchTouchEvent(ev);
            ev.recycle();
        } catch (Throwable ignored) {
        }
    }

    private static View findMapTouchTarget(View root) {
        View found = findLargestMapView(root);
        // Raw SurfaceView/TextureView often rely on their parent MapView/FrameLayout for touch gestures.
        if (found != null && !(found instanceof ViewGroup) && found.getParent() instanceof View) {
            View parent = (View) found.getParent();
            if (parent.getWidth() >= 200 && parent.getHeight() >= 200) {
                return parent;
            }
        }
        return found;
    }

    private static View findLargestMapView(View root) {
        if (root == null) return null;
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            View best = null;
            int bestArea = 0;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View c = vg.getChildAt(i);
                String cls = c.getClass().getName();
                if ((c instanceof SurfaceView || c instanceof TextureView || cls.contains("MapView"))
                        && c.getVisibility() == View.VISIBLE) {
                    int area = c.getWidth() * c.getHeight();
                    if (area > bestArea) {
                        bestArea = area;
                        best = c;
                    }
                }
                View sub = findLargestMapView(c);
                if (sub != null) {
                    int subArea = sub.getWidth() * sub.getHeight();
                    if (subArea > bestArea) {
                        bestArea = subArea;
                        best = sub;
                    }
                }
            }
            return best;
        }
        return null;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private interface MethodPredicate {
        boolean test(Method m);
    }

    private static int hookMatchingNoOpMethods(
            HookEntry entry, ClassLoader cl, String className, MethodPredicate predicate) {
        try {
            Class<?> cls = cl.loadClass(className);
            int hooked = 0;
            for (Method m : cls.getDeclaredMethods()) {
                Class<?> ret = m.getReturnType();
                if (ret.isPrimitive() && ret != Void.TYPE) continue;
                if (!predicate.test(m)) continue;
                entry.hook(m).intercept(chain -> {
                    if (hideAds(entry)) return null;
                    return chain.proceed();
                });
                hooked++;
            }
            if (hooked > 0) {
                Log.i(TAG, "GoogleMapsHooks: hooked " + hooked + " ad method(s) on " + className);
                return 1;
            }
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable t) {
            Log.w(TAG, "GoogleMapsHooks ad hook failed on " + className + ": " + t);
        }
        return 0;
    }

    private static View extractItemView(Object holder) {
        try {
            Field f = sBaseItemViewField;
            if (f != null && f.getDeclaringClass().isInstance(holder)) {
                Object val = f.get(holder);
                return val instanceof View ? (View) val : null;
            }
            Class<?> cls = holder.getClass();
            f = ITEM_VIEW_FIELDS.get(cls);
            if (f == null) {
                f = HookEntry.findField(cls, "itemView");
                if (f != null) {
                    ITEM_VIEW_FIELDS.put(cls, f);
                }
            }
            if (f == null) return null;
            Object val = f.get(holder);
            return val instanceof View ? (View) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isAdView(View view, int depth) {
        if (view == null || depth > 3) return false;
        CharSequence descCs = view.getContentDescription();
        Object tagObj = view.getTag();
        String desc = descCs != null ? descCs.toString() : null;
        String tag = tagObj instanceof String ? (String) tagObj : null;
        if (isAdDescOrTag(desc, tag)) {
            return true;
        }
        if (view instanceof TextView) {
            CharSequence txt = ((TextView) view).getText();
            if (txt != null && isAdLabel(txt.toString())) {
                return true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = Math.min(vg.getChildCount(), 16);
            for (int i = 0; i < count; i++) {
                if (isAdView(vg.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collapseAdView(View view) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (!ORIG_AD_STATE.containsKey(view)) {
            int h = lp != null ? lp.height : Integer.MIN_VALUE;
            int tm = lp instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) lp).topMargin : 0;
            int bm = lp instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) lp).bottomMargin : 0;
            ORIG_AD_STATE.put(view, new int[]{view.getVisibility(), h, tm, bm});
        }
        if (view.getVisibility() != View.GONE) {
            view.setVisibility(View.GONE);
        }
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                mlp.topMargin = 0;
                mlp.bottomMargin = 0;
            }
            view.setLayoutParams(lp);
        }
    }

    private static void restoreAdView(View view) {
        int[] orig = ORIG_AD_STATE.remove(view);
        if (orig == null) return;
        view.setVisibility(orig[0]);
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null && orig[1] != Integer.MIN_VALUE) {
            lp.height = orig[1];
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                mlp.topMargin = orig[2];
                mlp.bottomMargin = orig[3];
            }
            view.setLayoutParams(lp);
        }
    }
}
