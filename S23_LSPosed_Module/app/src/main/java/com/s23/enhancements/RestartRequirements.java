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
        String[] launcher = {"com.sec.android.app.launcher"};
        String[] telephony = {"com.android.phone", "com.samsung.android.incallui",
                "com.samsung.android.dialer", "com.samsung.android.app.telephonyui"};
        String[] wallet = {"com.samsung.android.spay", "com.samsung.android.spayfw",
                "com.samsung.android.spaymini", "com.samsung.android.samsungpass"};
        String[] oneHand = {"com.sec.android.easyonehand"};
        String[] galaxyStore = {"com.sec.android.app.samsungapps"};
        String[] quickShare = {"com.samsung.android.app.sharelive"};
        String[] networkMode = {"com.android.settings", "com.android.phone",
                "com.samsung.android.app.telephonyui"};

        // Live: read by hooks on every call or observed via Settings.ContentObserver.
        live(
                PrefKeys.ADB_VPN,
                PrefKeys.AI_API_KEY, PrefKeys.AI_DIALECT, PrefKeys.AI_MODEL, PrefKeys.AI_PROMPT,
                PrefKeys.AI_TEST_RESULT, PrefKeys.AI_URL,
                PrefKeys.APP_AUTO_UPDATE, PrefKeys.APP_LAST_UPDATE_CHECK_MS,
                PrefKeys.APPLOCK_ENABLED, PrefKeys.APPLOCK_MODE, PrefKeys.APPLOCK_PACKAGES,
                PrefKeys.BATTERY_CHARGE_LIMIT, PrefKeys.BATTERY_NO_WAKE_ON_CHARGE,
                PrefKeys.BATTERY_PD_BYPASS, PrefKeys.BATTERY_PSM_REFRESH_RATE,
                PrefKeys.BATTERY_FORCE_DOZE, PrefKeys.BATTERY_DOZE_EXCLUSIONS,
                PrefKeys.DISPLAY_OUTDOOR_MODE,
                PrefKeys.CSC_ALL_COUNTRY_ISO,
                PrefKeys.MYFILES_CLOUD_SUMMARY,
                PrefKeys.NOTI_HIGHLIGHTS_SUMMARY, PrefKeys.NOTI_PRIORITY,
                PrefKeys.NOTIF_AUTO_EXPAND, PrefKeys.NOTIF_EXPAND_GROUPS_ONE_TAP,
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
                PrefKeys.SYSTEM_DATE_FORMAT,
                PrefKeys.SUMMARY_BACKEND,
                PrefKeys.SETTINGS_SEARCH_AI,
                PrefKeys.APTX_HD,
                PrefKeys.SYSTEM_APP_LANGUAGE_ALL_APPS,
                PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE, PrefKeys.SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES,
                PrefKeys.SYSTEM_DISABLE_FLAG_SECURE, PrefKeys.SYSTEM_DISABLE_TELEMETRY,
                PrefKeys.SYSTEM_DUAL_MESSENGER_ALL_APPS,
                PrefKeys.SYSTEM_EXTENDED_POWER_MENU,
                PrefKeys.SYSTEM_GBOARD_RAMBLER,
                PrefKeys.SYSTEM_SHARE_APK, PrefKeys.SYSTEM_VULKAN_RENDERER,
                PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS);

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
        appsFor(settings,
                PrefKeys.DISPLAY_ACTION_TIMEOUT, PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE,
                PrefKeys.DISPLAY_SCREEN_MODE, PrefKeys.DISPLAY_SCREEN_TIMEOUT,
                PrefKeys.DISPLAY_UNLOCK_FONTS,
                PrefKeys.SYSTEM_APP_INFO_DETAILS, PrefKeys.SYSTEM_BATTERY_INFO,
                PrefKeys.SYSTEM_FP_IMPROVE_ACCURACY, PrefKeys.SYSTEM_SHOW_WIFI_PASSWORDS);
        appsFor(lockscreen,
                PrefKeys.LOCKSCREEN_CHARGING_INFO, PrefKeys.LOCKSCREEN_WIDGET_ROWS);
        appsFor(launcher,
                PrefKeys.RECENTS_CLEAR_CACHE, PrefKeys.RECENTS_FORCE_STOP,
                PrefKeys.RECENTS_RESTART, PrefKeys.RECENTS_SCREENSHOT);
        appsFor(telephony, PrefKeys.TELEPHONY_CALL_RECORDING);
        appsFor(wallet,
                PrefKeys.SYSTEM_SAMSUNG_WALLET_CSC, PrefKeys.SYSTEM_SAMSUNG_WALLET_REGION);
        appsFor(oneHand, PrefKeys.DISPLAY_ONEHAND_BLACK_BG);
        appsFor(galaxyStore, PrefKeys.GALAXY_STORE_NO_ADS);
        appsFor(quickShare, PrefKeys.QUICKSHARE_TAP_TO_SHARE);
        appsFor(networkMode, PrefKeys.NETWORK_MODE_UNLOCK);

        // SemFloatingFeature flags are read while the framework is preloaded, so every forked
        // process inherits the value the flag had at boot.
        zygote(PrefKeys.AOD_CLOCK_WEIGHT, PrefKeys.AOD_CLOCK_WALLPAPER,
                PrefKeys.WIFI_HOTSPOT_6GHZ);
    }

    public static Target forKey(String key) {
        Target target = MAP.get(key);
        return target == null ? LIVE : target;
    }

    public static Set<String> allKeys() {
        return Collections.unmodifiableSet(MAP.keySet());
    }
}
