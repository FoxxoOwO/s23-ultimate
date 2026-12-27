package com.s23.enhancements;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Single source of truth for what has to be restarted after a preference changes.
 *
 * Every key declared in {@link PrefKeys} is listed here. LIVE keys take effect immediately;
 * PACKAGES keys need those app processes restarted; ZYGOTE keys are read once when the framework
 * is preloaded, so only a zygote restart applies them.
 */
public final class RestartRequirements {

    public enum Kind { LIVE, PACKAGES, ZYGOTE }

    public static final class Target {
        public final Kind kind;
        public final Set<String> packages;

        private Target(Kind kind, String... packages) {
            this.kind = kind;
            this.packages = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Arrays.asList(packages)));
        }
    }

    private static final Target LIVE = new Target(Kind.LIVE);
    private static final Map<String, Target> MAP = new LinkedHashMap<>();

    private static Target apps(String... packages) {
        return new Target(Kind.PACKAGES, packages);
    }

    private static void live(String... keys) {
        for (String key : keys) MAP.put(key, LIVE);
    }

    private static void appsFor(String[] packages, String... keys) {
        Target target = apps(packages);
        for (String key : keys) MAP.put(key, target);
    }

    private static void zygote(String... keys) {
        for (String key : keys) MAP.put(key, new Target(Kind.ZYGOTE));
    }

    static {
        String[] camera = {"com.sec.android.app.camera"};
        String[] settings = {"com.android.settings"};
        String[] lockscreen = {PatchedAppRestarter.SYSTEMUI_PACKAGE,
                "com.samsung.android.app.aodservice", "com.samsung.android.app.dressroom"};
        String[] telephony = {"com.android.phone", "com.samsung.android.incallui",
                "com.samsung.android.dialer", "com.samsung.android.app.telephonyui"};
        String[] wallet = {"com.samsung.android.spay", "com.samsung.android.spayfw",
                "com.samsung.android.spaymini", "com.samsung.android.samsungpass"};
        String[] quickShare = {"com.samsung.android.app.sharelive"};
        String[] myFiles = {"com.sec.android.app.myfiles"};
        String[] androidAuto = {AndroidAutoPolicy.TARGET_PACKAGE};
        String[] photos = {GooglePhotosSpoofHook.TARGET_PACKAGE};
        String[] maps = {GoogleMapsHooks.TARGET_PACKAGE};
        String[] discover = {DiscoverAdsHook.TARGET_PACKAGE};

        String[] networkMode = {"com.android.settings", "com.android.phone",
                "com.samsung.android.app.telephonyui"};

        // Live: read by hooks on every call or observed via Settings.ContentObserver.
        live(
                PrefKeys.ADB_VPN,
                PrefKeys.AI_API_KEY, PrefKeys.AI_DIALECT, PrefKeys.AI_MODEL, PrefKeys.AI_PROMPT,
                PrefKeys.AI_TEST_RESULT, PrefKeys.AI_URL,
                PrefKeys.APP_AUTO_UPDATE, PrefKeys.APP_LAST_UPDATE_CHECK_MS,
                PrefKeys.APPLOCK_ENABLED, PrefKeys.APPLOCK_HIDE_RECENTS,
                PrefKeys.APPLOCK_MODE, PrefKeys.APPLOCK_PACKAGES, PrefKeys.APPLOCK_TIMEOUT_MINUTES,
                PrefKeys.BATTERY_CHARGE_LIMIT, PrefKeys.BATTERY_NO_LOW_LIMIT,
                PrefKeys.BATTERY_NO_WAKE_ON_CHARGE,
                PrefKeys.BATTERY_PD_BYPASS, PrefKeys.BATTERY_PD_BYPASS_AUTO_APPS,
                PrefKeys.BATTERY_PSM_REFRESH_RATE,
                PrefKeys.BATTERY_FORCE_DOZE, PrefKeys.BATTERY_DOZE_EXCLUSIONS,
                PrefKeys.DISPLAY_OUTDOOR_MODE,
                PrefKeys.DISPLAY_ONEHAND_BLACK_BG,
                PrefKeys.SYSTEM_SHOW_WIFI_PASSWORDS,
                PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX,
                PrefKeys.CSC_ALL_COUNTRY_ISO,
                PrefKeys.NOTI_HIGHLIGHTS_SUMMARY, PrefKeys.NOTI_PRIORITY,
                PrefKeys.NOTIF_AUTO_EXPAND, PrefKeys.NOTIF_EXPAND_GROUPS_ONE_TAP,
                PrefKeys.NOTIF_HIDE_SYSTEM_TYPES,
                PrefKeys.NOTIF_KEEP_SILENT_SMALL,
                PrefKeys.PERMISSIONS_WARNED,
                PrefKeys.SB_BACK_BUTTON, PrefKeys.SB_BATTERY_PILL_WIDTH,
                PrefKeys.SB_BURN_IN_PROTECT, PrefKeys.SB_DOUBLE_TAP_SLEEP,
                PrefKeys.SB_EDGE_SPACE_DP, PrefKeys.SB_EDGE_SPACE_MODE, PrefKeys.SB_HEIGHT_DP,
                PrefKeys.SB_HIDDEN_ICONS, PrefKeys.SB_HIDE_BATTERY_PCT, PrefKeys.SB_ITEM_SPACING,
                PrefKeys.SB_LONG_PREFIX, PrefKeys.SB_LONG_BATTERY, PrefKeys.SB_LONG_CAMERA_HOLE,
                PrefKeys.SB_LONG_CLOCK, PrefKeys.SB_LONG_MOBILE, PrefKeys.SB_LONG_WIFI,
                PrefKeys.SB_MAX_NOTIF_ICONS, PrefKeys.SB_NET_SPEED,
                PrefKeys.SB_NET_SPEED_AUTO_HIDE, PrefKeys.SB_NET_SPEED_MODE,
                PrefKeys.SB_ONE_CONNECTION_ICON, PrefKeys.SB_TAP_PREFIX,
                PrefKeys.SB_TAP_BATTERY, PrefKeys.SB_TAP_CAMERA_HOLE, PrefKeys.SB_TAP_CLOCK,
                PrefKeys.SB_TAP_MOBILE, PrefKeys.SB_TAP_VIBRATE,
                PrefKeys.SB_TAP_VIBRATE_STRENGTH, PrefKeys.SB_TAP_WIFI,
                PrefKeys.SHADE_LAG_FIX,
                PrefKeys.SYSTEM_SETTINGS_HOME_ROW, PrefKeys.SYSTEM_DISABLE_OTA_UPDATES,
                PrefKeys.SYSTEM_APP_INFO_DETAILS, PrefKeys.SYSTEM_FP_IMPROVE_ACCURACY,
                PrefKeys.LOCKSCREEN_CHARGING_INFO, PrefKeys.LOCKSCREEN_SOFT_REBOOT_BIOMETRICS,
                PrefKeys.LOCKSCREEN_WIDGET_ROWS,
                PrefKeys.LAUNCHER_FINDER_ENTER_OPENS_FIRST,
                PrefKeys.PAUSE_POINT_ENABLED, PrefKeys.PAUSE_POINT_PACKAGES,
                PrefKeys.PAUSE_POINT_WEBSITES,
                PrefKeys.PAUSE_POINT_SECONDS, PrefKeys.PAUSE_POINT_COOLDOWN_MINUTES,
                PrefKeys.PAUSE_POINT_PHOTO_MODE, PrefKeys.PAUSE_POINT_ALBUM_ID,
                PrefKeys.PAUSE_POINT_ALBUM_NAME, PrefKeys.PAUSE_POINT_PERSON_ID,
                PrefKeys.PAUSE_POINT_PERSON_NAME, PrefKeys.PAUSE_POINT_MESSAGE,
                PrefKeys.RECENTS_CLEAR_CACHE, PrefKeys.RECENTS_FORCE_STOP,
                PrefKeys.RECENTS_RESTART, PrefKeys.RECENTS_SCREENSHOT,
                PrefKeys.GALAXY_STORE_NO_ADS,
                PrefKeys.SYSTEM_DATE_FORMAT,
                PrefKeys.SUMMARY_BACKEND,
                PrefKeys.SETTINGS_SEARCH_AI,
                PrefKeys.SYSTEM_ALLOW_APK_DOWNGRADE,
                PrefKeys.SYSTEM_APP_LANGUAGE_ALL_APPS,
                PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE, PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES,
                PrefKeys.SYSTEM_DISABLE_FLAG_SECURE, PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME,
                PrefKeys.SYSTEM_DISABLE_TELEMETRY,
                PrefKeys.SYSTEM_DUAL_MESSENGER_ALL_APPS,
                PrefKeys.SYSTEM_EXTENDED_POWER_MENU,
                PrefKeys.SYSTEM_GBOARD_RAMBLER,
                PrefKeys.GBOARD_WRITING_TOOLS,
                PrefKeys.GBOARD_AMOLED_DARK,
                PrefKeys.GBOARD_BACKUP_RESTORE,
                PrefKeys.GBOARD_CLEAN_CLIPBOARD_LINKS,
                PrefKeys.GBOARD_EMOJI_PALETTE_V2,
                PrefKeys.GBOARD_QUICK_MAGIC_EMOJI,
                PrefKeys.GBOARD_OCR,
                PrefKeys.GBOARD_EXTENDED_CLIPBOARD,
                PrefKeys.SYSTEM_SHARE_APK,
                PrefKeys.SYSTEM_VOLUME_STEPS,
                PrefKeys.SYSTEM_DISABLE_AUTO_MEMORY_CLEANING,
                PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS,
                // Camera image tuning is read on every CaptureRequest build / setFilterInfo;
                // the Settings observer invalidates the cached camera prefs.
                PrefKeys.CAMERA_IMAGE_TUNING, PrefKeys.CAMERA_SHARPNESS_MODE,
                PrefKeys.CAMERA_SHARPNESS_STRENGTH, PrefKeys.CAMERA_NOISE_REDUCTION_MODE,
                PrefKeys.CAMERA_AI_DENOISER, PrefKeys.CAMERA_LTM_DYNAMIC_CONTRAST,
                PrefKeys.CAMERA_LTM_DARK_BOOST, PrefKeys.CAMERA_LTM_BRIGHT_SUPPRESS,
                PrefKeys.CAMERA_COLOR_INTENSITY, PrefKeys.CAMERA_COLOR_CONTRAST,
                PrefKeys.CAMERA_COLOR_SATURATION, PrefKeys.CAMERA_COLOR_HIGHLIGHT,
                PrefKeys.CAMERA_COLOR_SHADOWS, PrefKeys.CAMERA_COLOR_TEMPERATURE,
                PrefKeys.CAMERA_COLOR_TINT, PrefKeys.CAMERA_COLOR_GRAIN,
                // Phase 2 vendor properties: applied via root on toggle, which
                // restarts the camera provider itself.
                PrefKeys.CAMERA_PROP_AI_DENOISER_BYPASS, PrefKeys.CAMERA_PROP_ATC_BYPASS,
                PrefKeys.CAMERA_PROP_DATC_BYPASS, PrefKeys.CAMERA_PROP_TONE_BYPASS,
                PrefKeys.CAMERA_PROP_LOCALTM_AI_OFF, PrefKeys.CAMERA_PROP_PERSONAL_AIS_OFF,
                PrefKeys.CAMERA_PROP_AI_STRENGTH_ZERO,
                // Gamma LUT scale: applied via root bind mount on save, which
                // restarts the camera provider itself.
                PrefKeys.CAMERA_GAMMA_SCALE, PrefKeys.CAMERA_ASF_SCALE,
            PrefKeys.CAMERA_ANR_OFF, PrefKeys.CAMERA_TF_OFF, PrefKeys.CAMERA_ANR_SCALE);

        // Process-start reads.
        appsFor(camera,
                PrefKeys.CAMERA_4K120_SLOWMO, PrefKeys.CAMERA_4K60_LENSES,
                PrefKeys.CAMERA_AGGRESSIVE_SKIP, PrefKeys.CAMERA_FRONT_4K60,
                PrefKeys.CAMERA_JPEG_100, PrefKeys.CAMERA_LOG_VIDEO,
                PrefKeys.CAMERA_PRO_200MP,
                PrefKeys.CAMERA_MOTION_PHOTO_EXTRAS,
                PrefKeys.CAMERA_SHUTTER_MUTE, PrefKeys.CAMERA_SKIP_POSTPROC,
                PrefKeys.CAMERA_24FPS, PrefKeys.CAMERA_ULTRAWIDE_FLASH,
                PrefKeys.CAMERA_VIDEO_ZOOM_ROCKER);
        // Battery-info controllers are only hooked when the preference is on at Settings
        // process start (hookBatteryInfo returns early otherwise).
        appsFor(settings,
                PrefKeys.DISPLAY_ACTION_TIMEOUT, PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE,
                PrefKeys.DISPLAY_SCREEN_MODE, PrefKeys.DISPLAY_SCREEN_TIMEOUT,
                PrefKeys.DISPLAY_UNLOCK_FONTS, PrefKeys.SYSTEM_BATTERY_INFO);
        appsFor(telephony, PrefKeys.TELEPHONY_CALL_RECORDING);
        appsFor(wallet,
                PrefKeys.SYSTEM_SAMSUNG_WALLET_CSC, PrefKeys.SYSTEM_SAMSUNG_WALLET_REGION);
        appsFor(networkMode, PrefKeys.NETWORK_MODE_UNLOCK);
        appsFor(quickShare, PrefKeys.QUICKSHARE_TAP_TO_SHARE);
        appsFor(myFiles, PrefKeys.MYFILES_CLOUD_SUMMARY);
        appsFor(androidAuto,
                PrefKeys.AA_ALLOW_ALL_APPS,
                PrefKeys.AA_UNLOCK_KEYBOARD,
                PrefKeys.AA_BYPASS_RESTRICTIONS);
        appsFor(photos, PrefKeys.PHOTOS_PIXEL_XL_SPOOF);
        appsFor(maps,
                PrefKeys.MAPS_HIGH_REFRESH_RATE,
                PrefKeys.MAPS_BLACK_THEME,
                PrefKeys.MAPS_REMOVE_TELEMETRY,
                PrefKeys.MAPS_ENABLE_SPEEDOMETER,
                PrefKeys.MAPS_FORCE_ZOOM_BUTTONS,
                PrefKeys.MAPS_HIDE_ADS,
                PrefKeys.MAPS_POWER_SAVING_MODE,
                PrefKeys.MAPS_SPEEDING_CHIME);
        appsFor(discover, PrefKeys.DISCOVER_HIDE_ADS);

        // Read once at framework/process-group start: the 6 GHz hotspot props (incl.
        // ro.product_ship, frozen in Build at zygote init), the HWUI renderer prop,
        // the AOD clock floating-feature flags frozen in system_server, and aptX HD.
        zygote(PrefKeys.WIFI_HOTSPOT_6GHZ, PrefKeys.SYSTEM_VULKAN_RENDERER,
                PrefKeys.AOD_CLOCK_WEIGHT, PrefKeys.AOD_CLOCK_WALLPAPER,
                PrefKeys.APTX_HD);
    }

    public static Target forKey(String key) {
        Target target = MAP.get(key);
        return target == null ? LIVE : target;
    }

    public static Set<String> allKeys() {
        return Collections.unmodifiableSet(MAP.keySet());
    }
}
