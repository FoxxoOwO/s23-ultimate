package com.s23.enhancements;

/** Single source of truth for every {@code Settings.Global} key the module mirrors.
 * The keys keep the {@code pref_} prefix because {@code HookEntry} resolves them as
 * {@code GLOBAL_PREFIX + key}; {@code PrefKeysTest} fails the build if a literal escapes. */
public final class PrefKeys {

    public static final String ADB_VPN = "pref_adb_vpn";
    public static final String AI_API_KEY = "pref_ai_api_key";
    public static final String AI_DIALECT = "pref_ai_dialect";
    public static final String AI_MODEL = "pref_ai_model";
    public static final String AI_PROMPT = "pref_ai_prompt";
    public static final String AI_TEST_RESULT = "pref_ai_test_result";
    public static final String AI_URL = "pref_ai_url";
    public static final String AOD_CLOCK_WEIGHT = "pref_aod_clock_weight";
    public static final String AOD_CLOCK_WALLPAPER = "pref_aod_clock_wallpaper";
    public static final String APP_AUTO_UPDATE = "pref_app_auto_update";
    public static final String APP_LAST_UPDATE_CHECK_MS = "pref_app_last_update_check_ms";
    public static final String APPLOCK_ENABLED = "pref_applock_enabled";
    public static final String APPLOCK_MODE = "pref_applock_mode";
    public static final String APPLOCK_PACKAGES = "pref_applock_packages";
    public static final String BATTERY_PD_BYPASS = "pref_battery_pd_bypass";
    public static final String BATTERY_PSM_REFRESH_RATE = "pref_battery_psm_refresh_rate";
    public static final String BATTERY_FORCE_DOZE = "pref_battery_force_doze";
    public static final String BATTERY_DOZE_EXCLUSIONS = "pref_battery_doze_exclusions";
    public static final String CAMERA_4K120_SLOWMO = "pref_camera_4k120_slowmo";
    public static final String CAMERA_4K60_LENSES = "pref_camera_4k60_lenses";
    public static final String CAMERA_AGGRESSIVE_SKIP = "pref_camera_aggressive_skip";
    public static final String CAMERA_FRONT_4K60 = "pref_camera_front_4k60";
    public static final String CAMERA_JPEG_100 = "pref_camera_jpeg_100";
    public static final String CAMERA_LOG_VIDEO = "pref_camera_log_video";
    public static final String CAMERA_SHUTTER_MUTE = "pref_camera_shutter_mute";
    public static final String CAMERA_SKIP_POSTPROC = "pref_camera_skip_postproc";
    public static final String CAMERA_24FPS = "pref_camera_24fps";
    public static final String CAMERA_ULTRAWIDE_FLASH = "pref_camera_ultrawide_flash";
    public static final String CAMERA_VIDEO_ZOOM_ROCKER = "pref_camera_video_zoom_rocker";
    public static final String CSC_ALL_COUNTRY_ISO = "pref_csc_all_country_iso";
    public static final String WIFI_HOTSPOT_6GHZ = "pref_wifi_hotspot_6ghz";
    public static final String NETWORK_MODE_UNLOCK = "pref_network_mode_unlock";
    public static final String DISPLAY_ACTION_TIMEOUT = "pref_display_action_timeout";
    public static final String DISPLAY_ADAPTIVE_COLOR_TONE = "pref_display_adaptive_color_tone";
    public static final String DISPLAY_ONEHAND_BLACK_BG = "pref_display_onehand_black_bg";
    public static final String DISPLAY_OUTDOOR_MODE = "pref_display_outdoor_mode";
    public static final String DISPLAY_SCREEN_MODE = "pref_display_screen_mode";
    public static final String DISPLAY_SCREEN_TIMEOUT = "pref_display_screen_timeout";
    public static final String DISPLAY_UNLOCK_FONTS = "pref_display_unlock_fonts";
    public static final String LOCKSCREEN_CHARGING_INFO = "pref_lockscreen_charging_info";
    public static final String LOCKSCREEN_WIDGET_ROWS = "pref_lockscreen_widget_rows";
    public static final String MYFILES_CLOUD_SUMMARY = "pref_myfiles_cloud_summary";
    public static final String NOTI_HIGHLIGHTS_SUMMARY = "pref_noti_highlights_summary";
    public static final String NOTI_PRIORITY = "pref_noti_priority";
    public static final String NOTIF_AUTO_EXPAND = "pref_notif_auto_expand";
    public static final String NOTIF_EXPAND_GROUPS_ONE_TAP = "pref_notif_expand_groups_one_tap";
    public static final String NOTIF_KEEP_SILENT_SMALL = "pref_notif_keep_silent_small";
    public static final String PERMISSIONS_WARNED = "pref_permissions_warned";
    public static final String RECENTS_CLEAR_CACHE = "pref_recents_clear_cache";
    public static final String RECENTS_FORCE_STOP = "pref_recents_force_stop";
    public static final String RECENTS_RESTART = "pref_recents_restart";
    public static final String RECENTS_SCREENSHOT = "pref_recents_screenshot";
    public static final String SB_BACK_BUTTON = "pref_sb_back_button";
    public static final String SB_BATTERY_PILL_WIDTH = "pref_sb_battery_pill_width";
    public static final String SB_BURN_IN_PROTECT = "pref_sb_burn_in_protect";
    public static final String SB_DOUBLE_TAP_SLEEP = "pref_sb_double_tap_sleep";
    public static final String SB_EDGE_SPACE_DP = "pref_sb_edge_space_dp";
    public static final String SB_EDGE_SPACE_MODE = "pref_sb_edge_space_mode";
    public static final String SB_HEIGHT_DP = "pref_sb_height_dp";
    public static final String SB_HIDDEN_ICONS = "pref_sb_hidden_icons";
    public static final String SB_HIDE_BATTERY_PCT = "pref_sb_hide_battery_pct";
    public static final String SB_ITEM_SPACING = "pref_sb_item_spacing";
    public static final String SB_LONG_PREFIX = "pref_sb_long_";
    public static final String SB_LONG_BATTERY = "pref_sb_long_battery";
    public static final String SB_LONG_CAMERA_HOLE = "pref_sb_long_camera_hole";
    public static final String SB_LONG_CLOCK = "pref_sb_long_clock";
    public static final String SB_LONG_MOBILE = "pref_sb_long_mobile";
    public static final String SB_LONG_WIFI = "pref_sb_long_wifi";
    public static final String SB_MAX_NOTIF_ICONS = "pref_sb_max_notif_icons";
    public static final String SB_NET_SPEED = "pref_sb_net_speed";
    public static final String SB_NET_SPEED_AUTO_HIDE = "pref_sb_net_speed_auto_hide";
    public static final String SB_NET_SPEED_MODE = "pref_sb_net_speed_mode";
    public static final String SB_ONE_CONNECTION_ICON = "pref_sb_one_connection_icon";
    public static final String SB_TAP_PREFIX = "pref_sb_tap_";
    public static final String SB_TAP_BATTERY = "pref_sb_tap_battery";
    public static final String SB_TAP_CAMERA_HOLE = "pref_sb_tap_camera_hole";
    public static final String SB_TAP_CLOCK = "pref_sb_tap_clock";
    public static final String SB_TAP_MOBILE = "pref_sb_tap_mobile";
    public static final String SB_TAP_VIBRATE = "pref_sb_tap_vibrate";
    public static final String SB_TAP_VIBRATE_STRENGTH = "pref_sb_tap_vibrate_strength";
    public static final String SB_TAP_WIFI = "pref_sb_tap_wifi";
    public static final String SHADE_LAG_FIX = "pref_shade_lag_fix";
    public static final String SUMMARY_BACKEND = "pref_summary_backend";
    public static final String SYSTEM_APP_INFO_DETAILS = "pref_system_app_info_details";
    public static final String SYSTEM_BATTERY_INFO = "pref_system_battery_info";
    public static final String SYSTEM_DISABLE_FLAG_SECURE = "pref_system_disable_flag_secure";
    public static final String SYSTEM_DISABLE_TELEMETRY = "pref_system_disable_telemetry";
    public static final String SYSTEM_FP_IMPROVE_ACCURACY = "pref_system_fp_improve_accuracy";
    public static final String SYSTEM_GBOARD_RAMBLER = "pref_system_gboard_rambler";
    public static final String SYSTEM_SAMSUNG_WALLET_CSC = "pref_system_samsung_wallet_csc";
    public static final String SYSTEM_SAMSUNG_WALLET_REGION = "pref_system_samsung_wallet_region";
    public static final String SYSTEM_SHARE_APK = "pref_system_share_apk";
    public static final String SYSTEM_SHOW_WIFI_PASSWORDS = "pref_system_show_wifi_passwords";
    public static final String SYSTEM_VULKAN_RENDERER = "pref_system_vulkan_renderer";
    public static final String TELEPHONY_CALL_RECORDING = "pref_telephony_call_recording";

    private PrefKeys() {
    }
}
