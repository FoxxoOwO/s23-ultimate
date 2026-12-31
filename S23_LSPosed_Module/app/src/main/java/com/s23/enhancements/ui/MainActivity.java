package com.s23.enhancements.ui;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.biometrics.BiometricPrompt;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.CollapsingToolbarLayout;
import com.s23.enhancements.AptxHdUnlock;
import com.s23.enhancements.CameraImageTuning;
import com.s23.enhancements.CameraPropTuning;
import com.s23.enhancements.ChromatixGamma;
import com.s23.enhancements.CcFeatureUnlock;
import com.s23.enhancements.PrefKeys;
import com.s23.enhancements.RestartRequirements;
import com.s23.enhancements.AdbEndpointHelper;
import com.s23.enhancements.AdbVpnHook;
import com.s23.enhancements.AndroidAutoPolicy;
import com.s23.enhancements.AppInfoShareHook;
import com.s23.enhancements.AppLanguageHook;
import com.s23.enhancements.AppLockPolicy;
import com.s23.enhancements.AppUpdater;
import com.s23.enhancements.AudioTweaksPolicy;
import com.s23.enhancements.AutoUpdateBlockPolicy;
import com.s23.enhancements.BixbySummaryBridge;
import com.s23.enhancements.ChargeLimitController;
import com.s23.enhancements.ChargeWakeHook;
import com.s23.enhancements.ExtendedPowerMenuHook;
import com.s23.enhancements.FinderEnterHook;
import com.s23.enhancements.OtaDatePolicy;
import com.s23.enhancements.ShellExec;
import com.s23.enhancements.GboardFlags;
import com.s23.enhancements.GboardRambler;
import com.s23.enhancements.DiscoverAdsHook;
import com.s23.enhancements.GoogleMapsHooks;
import com.s23.enhancements.GooglePhotosSpoofHook;
import com.s23.enhancements.GrantService;
import com.s23.enhancements.NotesMyFilesBridge;
import com.s23.enhancements.AiApiClient;
import com.s23.enhancements.AiKeyStore;
import com.s23.enhancements.HookDiagnostics;
import com.s23.enhancements.LocalModelDownloader;
import com.s23.enhancements.LocalSummaryProvider;
import com.s23.enhancements.OneHandedModeHook;
import com.s23.enhancements.PatchedAppRestarter;
import com.s23.enhancements.PausePointPhotos;
import com.s23.enhancements.PausePointPolicy;
import com.s23.enhancements.PausePointUsage;
import com.s23.enhancements.PdBypassPolicy;
import com.s23.enhancements.ShadeLagFixPolicy;
import com.s23.enhancements.SummaryBackend;
import com.s23.enhancements.IGrantService;
import com.s23.enhancements.PermissionGuard;
import com.s23.enhancements.R;
import com.s23.enhancements.SamsungWalletCscHook;
import com.s23.enhancements.SettingsImportValidator;
import com.s23.enhancements.SettingsMirror;
import com.s23.enhancements.SoftRebootBiometricsPolicy;
import com.s23.enhancements.SoftRebootPerfFix;
import com.s23.enhancements.StatusBarActions;
import com.s23.enhancements.SystemNotifFilterPolicy;
import com.s23.enhancements.ui.oneui.OneUiCategoryIcon;
import com.s23.enhancements.ui.oneui.OneUiDialog;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import org.json.JSONObject;

import rikka.shizuku.Shizuku;

/**
 * Companion app main screen built with SESL9 (One UI 9) AppBarLayout,
 * CollapsingToolbarLayout, and PreferenceFragmentCompat.
 */
public class MainActivity extends AppCompatActivity {

    public static final String PREF_NAME = "s23_preferences";
    /** Local-only flag: show the permission explanation once, not on every launch. */
    private static final String KEY_PERM_WARNED = PrefKeys.PERMISSIONS_WARNED;

    // Camera
    public static final String KEY_CAMERA_LOG_VIDEO = PrefKeys.CAMERA_LOG_VIDEO;
    public static final String KEY_CAMERA_4K60_LENSES = PrefKeys.CAMERA_4K60_LENSES;
    public static final String KEY_CAMERA_4K120_SLOWMO = PrefKeys.CAMERA_4K120_SLOWMO;
    public static final String KEY_CAMERA_FRONT_4K60 = PrefKeys.CAMERA_FRONT_4K60;
    public static final String KEY_CAMERA_JPEG_100 = PrefKeys.CAMERA_JPEG_100;
    public static final String KEY_CAMERA_SHUTTER_MUTE = PrefKeys.CAMERA_SHUTTER_MUTE;
    public static final String KEY_CAMERA_SKIP_POSTPROC = PrefKeys.CAMERA_SKIP_POSTPROC;
    public static final String KEY_CAMERA_AGGRESSIVE_SKIP = PrefKeys.CAMERA_AGGRESSIVE_SKIP;
    public static final String KEY_CAMERA_24FPS = PrefKeys.CAMERA_24FPS;
    public static final String KEY_CAMERA_ULTRAWIDE_FLASH = PrefKeys.CAMERA_ULTRAWIDE_FLASH;
    public static final String KEY_CAMERA_VIDEO_ZOOM_ROCKER = PrefKeys.CAMERA_VIDEO_ZOOM_ROCKER;
    public static final String KEY_CAMERA_PRO_200MP = PrefKeys.CAMERA_PRO_200MP;
    public static final String KEY_CAMERA_MOTION_PHOTO_EXTRAS = PrefKeys.CAMERA_MOTION_PHOTO_EXTRAS;
    public static final String KEY_CAMERA_IMAGE_TUNING = PrefKeys.CAMERA_IMAGE_TUNING;
    public static final String KEY_CAMERA_SHARPNESS_MODE = PrefKeys.CAMERA_SHARPNESS_MODE;
    public static final String KEY_CAMERA_SHARPNESS_STRENGTH = PrefKeys.CAMERA_SHARPNESS_STRENGTH;
    public static final String KEY_CAMERA_NOISE_REDUCTION_MODE = PrefKeys.CAMERA_NOISE_REDUCTION_MODE;
    public static final String KEY_CAMERA_AI_DENOISER = PrefKeys.CAMERA_AI_DENOISER;
    public static final String KEY_CAMERA_LTM_DYNAMIC_CONTRAST = PrefKeys.CAMERA_LTM_DYNAMIC_CONTRAST;
    public static final String KEY_CAMERA_LTM_DARK_BOOST = PrefKeys.CAMERA_LTM_DARK_BOOST;
    public static final String KEY_CAMERA_LTM_BRIGHT_SUPPRESS = PrefKeys.CAMERA_LTM_BRIGHT_SUPPRESS;
    public static final String KEY_CAMERA_COLOR_INTENSITY = PrefKeys.CAMERA_COLOR_INTENSITY;
    public static final String KEY_CAMERA_COLOR_CONTRAST = PrefKeys.CAMERA_COLOR_CONTRAST;
    public static final String KEY_CAMERA_COLOR_SATURATION = PrefKeys.CAMERA_COLOR_SATURATION;
    public static final String KEY_CAMERA_COLOR_HIGHLIGHT = PrefKeys.CAMERA_COLOR_HIGHLIGHT;
    public static final String KEY_CAMERA_COLOR_SHADOWS = PrefKeys.CAMERA_COLOR_SHADOWS;
    public static final String KEY_CAMERA_COLOR_TEMPERATURE = PrefKeys.CAMERA_COLOR_TEMPERATURE;
    public static final String KEY_CAMERA_COLOR_TINT = PrefKeys.CAMERA_COLOR_TINT;
    public static final String KEY_CAMERA_COLOR_GRAIN = PrefKeys.CAMERA_COLOR_GRAIN;
    public static final String KEY_CAMERA_PROP_AI_DENOISER_BYPASS = PrefKeys.CAMERA_PROP_AI_DENOISER_BYPASS;
    public static final String KEY_CAMERA_PROP_ATC_BYPASS = PrefKeys.CAMERA_PROP_ATC_BYPASS;
    public static final String KEY_CAMERA_PROP_DATC_BYPASS = PrefKeys.CAMERA_PROP_DATC_BYPASS;
    public static final String KEY_CAMERA_PROP_TONE_BYPASS = PrefKeys.CAMERA_PROP_TONE_BYPASS;
    public static final String KEY_CAMERA_PROP_LOCALTM_AI_OFF = PrefKeys.CAMERA_PROP_LOCALTM_AI_OFF;
    public static final String KEY_CAMERA_PROP_PERSONAL_AIS_OFF = PrefKeys.CAMERA_PROP_PERSONAL_AIS_OFF;
    public static final String KEY_CAMERA_PROP_AI_STRENGTH_ZERO = PrefKeys.CAMERA_PROP_AI_STRENGTH_ZERO;
    public static final String KEY_CAMERA_GAMMA_SCALE = PrefKeys.CAMERA_GAMMA_SCALE;
    public static final String KEY_CAMERA_ASF_SCALE = PrefKeys.CAMERA_ASF_SCALE;
    public static final String KEY_CAMERA_ANR_OFF = PrefKeys.CAMERA_ANR_OFF;
    public static final String KEY_CAMERA_TF_OFF = PrefKeys.CAMERA_TF_OFF;
    public static final String KEY_CAMERA_ANR_SCALE = PrefKeys.CAMERA_ANR_SCALE;
    private static final String[] CAMERA_PROP_KEYS = {
            KEY_CAMERA_PROP_AI_DENOISER_BYPASS, KEY_CAMERA_PROP_ATC_BYPASS,
            KEY_CAMERA_PROP_DATC_BYPASS, KEY_CAMERA_PROP_TONE_BYPASS,
            KEY_CAMERA_PROP_LOCALTM_AI_OFF, KEY_CAMERA_PROP_PERSONAL_AIS_OFF,
            KEY_CAMERA_PROP_AI_STRENGTH_ZERO};

    static boolean[] cameraPropStates(SharedPreferences prefs) {
        boolean[] states = new boolean[CAMERA_PROP_KEYS.length];
        for (int i = 0; i < CAMERA_PROP_KEYS.length; i++) {
            states[i] = prefs.getBoolean(CAMERA_PROP_KEYS[i], false);
        }
        return states;
    }
    public static final String KEY_MYFILES_CLOUD_SUMMARY = PrefKeys.MYFILES_CLOUD_SUMMARY;
    public static final String KEY_NOTI_HIGHLIGHTS_SUMMARY = PrefKeys.NOTI_HIGHLIGHTS_SUMMARY;
    public static final String KEY_NOTI_PRIORITY = PrefKeys.NOTI_PRIORITY;

    // Display
    public static final String KEY_DISPLAY_OUTDOOR = PrefKeys.DISPLAY_OUTDOOR_MODE;
    public static final String KEY_DISPLAY_SCREEN_MODE = PrefKeys.DISPLAY_SCREEN_MODE;
    public static final String KEY_DISPLAY_SCREEN_TIMEOUT = PrefKeys.DISPLAY_SCREEN_TIMEOUT;
    public static final String KEY_DISPLAY_ACTION_TIMEOUT = PrefKeys.DISPLAY_ACTION_TIMEOUT;
    public static final String KEY_DISPLAY_EAD = PrefKeys.DISPLAY_ADAPTIVE_COLOR_TONE;
    public static final String KEY_DISPLAY_FONTS = PrefKeys.DISPLAY_UNLOCK_FONTS;
    public static final String KEY_DISPLAY_ONEHAND_BLACK_BG = OneHandedModeHook.PREF_BLACK_BG;

    // System & Updates
    public static final String KEY_SYSTEM_CALL_RECORDING = PrefKeys.TELEPHONY_CALL_RECORDING;
    public static final String KEY_TELEPHONY_THIRD_PARTY_CALL_LOGS = PrefKeys.TELEPHONY_THIRD_PARTY_CALL_LOGS;
    public static final String KEY_SYSTEM_WIFI_PASSWORDS = PrefKeys.SYSTEM_SHOW_WIFI_PASSWORDS;
    public static final String KEY_SYSTEM_SOFT_REBOOT_PERF_FIX = PrefKeys.SYSTEM_SOFT_REBOOT_PERF_FIX;
    public static final String KEY_SYSTEM_SETTINGS_HOME_ROW = PrefKeys.SYSTEM_SETTINGS_HOME_ROW;
    public static final String KEY_SETTINGS_SEARCH_AI = PrefKeys.SETTINGS_SEARCH_AI;
    public static final String KEY_SYSTEM_DISABLE_OTA_UPDATES = PrefKeys.SYSTEM_DISABLE_OTA_UPDATES;
    public static final String KEY_SYSTEM_DATE_FORMAT = PrefKeys.SYSTEM_DATE_FORMAT;
    public static final String KEY_SYSTEM_DATE_FORMAT_SETTING = "date_format";
    public static final String KEY_SYSTEM_FLAG_SECURE = PrefKeys.SYSTEM_DISABLE_FLAG_SECURE;
    public static final String KEY_SYSTEM_ALL_COUNTRY_ISO = PrefKeys.CSC_ALL_COUNTRY_ISO;
    public static final String KEY_WIFI_HOTSPOT_6GHZ = PrefKeys.WIFI_HOTSPOT_6GHZ;
    public static final String KEY_NETWORK_MODE_UNLOCK = PrefKeys.NETWORK_MODE_UNLOCK;
    public static final String KEY_SYSTEM_SAMSUNG_WALLET_CSC = SamsungWalletCscHook.PREF_ENABLED;
    public static final String KEY_SYSTEM_SAMSUNG_WALLET_REGION = SamsungWalletCscHook.PREF_REGION;
    public static final String KEY_ADB_VPN = AdbVpnHook.PREF;
    public static final String KEY_AA_ALLOW_ALL_APPS = AndroidAutoPolicy.PREF_ALLOW_ALL_APPS;
    public static final String KEY_AA_UNLOCK_KEYBOARD = AndroidAutoPolicy.PREF_UNLOCK_KEYBOARD;
    public static final String KEY_AA_BYPASS_RESTRICTIONS = AndroidAutoPolicy.PREF_BYPASS_RESTRICTIONS;
    public static final String KEY_APTX_HD = PrefKeys.APTX_HD;
    public static final String KEY_SYSTEM_TELEMETRY = PrefKeys.SYSTEM_DISABLE_TELEMETRY;
    public static final String KEY_SYSTEM_DUAL_MESSENGER_ALL_APPS = PrefKeys.SYSTEM_DUAL_MESSENGER_ALL_APPS;
    public static final String KEY_SYSTEM_EXTENDED_POWER_MENU = ExtendedPowerMenuHook.PREF;
    public static final String KEY_SYSTEM_APP_INFO_DETAILS = PrefKeys.SYSTEM_APP_INFO_DETAILS;
    public static final String KEY_SYSTEM_APP_LANGUAGE_ALL_APPS = AppLanguageHook.PREF;
    public static final String KEY_SYSTEM_SHARE_APK = AppInfoShareHook.PREF;
    public static final String KEY_LAUNCHER_FINDER_ENTER_FIRST = FinderEnterHook.PREF_ENABLED;
    public static final String KEY_QUICKSHARE_TAP_TO_SHARE = PrefKeys.QUICKSHARE_TAP_TO_SHARE;
    public static final String KEY_SYSTEM_FP_IMPROVE_ACCURACY = PrefKeys.SYSTEM_FP_IMPROVE_ACCURACY;
    public static final String KEY_APPLOCK_ENABLED = AppLockPolicy.PREF_ENABLED;
    public static final String KEY_APPLOCK_HIDE_RECENTS = AppLockPolicy.PREF_HIDE_RECENTS;
    public static final String KEY_APPLOCK_MODE = AppLockPolicy.PREF_MODE;
    public static final String KEY_APPLOCK_PACKAGES = AppLockPolicy.PREF_PACKAGES;
    public static final String KEY_APPLOCK_TIMEOUT_MINUTES = AppLockPolicy.PREF_TIMEOUT_MINUTES;
    public static final String KEY_PAUSE_POINT_ENABLED = PausePointPolicy.PREF_ENABLED;
    public static final String KEY_PAUSE_POINT_PACKAGES = PausePointPolicy.PREF_PACKAGES;
    public static final String KEY_PAUSE_POINT_WEBSITES = PausePointPolicy.PREF_WEBSITES;
    public static final String KEY_PAUSE_POINT_SECONDS = PausePointPolicy.PREF_SECONDS;
    public static final String KEY_PAUSE_POINT_COOLDOWN_MINUTES = PausePointPolicy.PREF_COOLDOWN_MINUTES;
    public static final String KEY_PAUSE_POINT_PHOTO_MODE = PausePointPolicy.PREF_PHOTO_MODE;
    public static final String KEY_PAUSE_POINT_ALBUM_ID = PausePointPolicy.PREF_ALBUM_ID;
    public static final String KEY_PAUSE_POINT_ALBUM_NAME = PausePointPolicy.PREF_ALBUM_NAME;
    public static final String KEY_PAUSE_POINT_PERSON_ID = PausePointPolicy.PREF_PERSON_ID;
    public static final String KEY_PAUSE_POINT_PERSON_NAME = PausePointPolicy.PREF_PERSON_NAME;
    public static final String KEY_PAUSE_POINT_MESSAGE = PausePointPolicy.PREF_MESSAGE;
    public static final String KEY_SYSTEM_DISABLE_SAFE_VOLUME = PrefKeys.SYSTEM_DISABLE_SAFE_VOLUME;
    public static final String KEY_SYSTEM_ALLOW_APK_DOWNGRADE = PrefKeys.SYSTEM_ALLOW_APK_DOWNGRADE;
    public static final String KEY_SYSTEM_VOLUME_STEPS = PrefKeys.SYSTEM_VOLUME_STEPS;
    public static final String KEY_SYSTEM_DISABLE_AUTO_MEMORY_CLEANING = PrefKeys.SYSTEM_DISABLE_AUTO_MEMORY_CLEANING;
    public static final String KEY_AUTO_UPDATE = PrefKeys.APP_AUTO_UPDATE;

    // Battery
    public static final String KEY_BATTERY_INFO = PrefKeys.SYSTEM_BATTERY_INFO;
    public static final String KEY_BATTERY_CHARGE_LIMIT = ChargeLimitController.PREF;
    public static final String KEY_BATTERY_NO_LOW_LIMIT = PrefKeys.BATTERY_NO_LOW_LIMIT;
    public static final String KEY_BATTERY_NO_WAKE_ON_CHARGE = ChargeWakeHook.PREF;
    public static final String KEY_BATTERY_PD_BYPASS = PdBypassPolicy.PREF_ENABLED;
    public static final String KEY_BATTERY_PD_BYPASS_AUTO_APPS = PdBypassPolicy.PREF_AUTO_APPS;
    public static final String KEY_BATTERY_PSM_REFRESH_RATE = PrefKeys.BATTERY_PSM_REFRESH_RATE;
    public static final String KEY_BATTERY_FORCE_DOZE = PrefKeys.BATTERY_FORCE_DOZE;
    public static final String KEY_SYSTEM_VULKAN_RENDERER = PrefKeys.SYSTEM_VULKAN_RENDERER;
    public static final String KEY_SYSTEM_GBOARD_RAMBLER = PrefKeys.SYSTEM_GBOARD_RAMBLER;
    public static final String KEY_GBOARD_WRITING_TOOLS = PrefKeys.GBOARD_WRITING_TOOLS;
    public static final String KEY_GBOARD_AMOLED_DARK = PrefKeys.GBOARD_AMOLED_DARK;
    public static final String KEY_GBOARD_BACKUP_RESTORE = PrefKeys.GBOARD_BACKUP_RESTORE;
    public static final String KEY_GBOARD_CLEAN_CLIPBOARD_LINKS = PrefKeys.GBOARD_CLEAN_CLIPBOARD_LINKS;
    public static final String KEY_GBOARD_EMOJI_PALETTE_V2 = PrefKeys.GBOARD_EMOJI_PALETTE_V2;
    public static final String KEY_GBOARD_QUICK_MAGIC_EMOJI = PrefKeys.GBOARD_QUICK_MAGIC_EMOJI;
    public static final String KEY_GBOARD_OCR = PrefKeys.GBOARD_OCR;
    public static final String KEY_GBOARD_EXTENDED_CLIPBOARD = PrefKeys.GBOARD_EXTENDED_CLIPBOARD;
    public static final String KEY_PHOTOS_PIXEL_XL_SPOOF = GooglePhotosSpoofHook.PREF_ENABLED;
    public static final String KEY_MAPS_HIGH_REFRESH_RATE = GoogleMapsHooks.PREF_HIGH_REFRESH;
    public static final String KEY_MAPS_BLACK_THEME = GoogleMapsHooks.PREF_BLACK_THEME;
    public static final String KEY_MAPS_REMOVE_TELEMETRY = GoogleMapsHooks.PREF_REMOVE_TELEMETRY;
    public static final String KEY_MAPS_ENABLE_SPEEDOMETER = GoogleMapsHooks.PREF_ENABLE_SPEEDOMETER;
    public static final String KEY_MAPS_FORCE_ZOOM_BUTTONS = GoogleMapsHooks.PREF_FORCE_ZOOM_BUTTONS;
    public static final String KEY_MAPS_HIDE_ADS = GoogleMapsHooks.PREF_HIDE_ADS;
    public static final String KEY_MAPS_POWER_SAVING_MODE = GoogleMapsHooks.PREF_POWER_SAVING_MODE;
    public static final String KEY_MAPS_SPEEDING_CHIME = GoogleMapsHooks.PREF_SPEEDING_CHIME;
    public static final String KEY_DISCOVER_HIDE_ADS = DiscoverAdsHook.PREF_HIDE_ADS;
    public static final String KEY_GALAXY_STORE_NO_ADS = PrefKeys.GALAXY_STORE_NO_ADS;
    public static final String KEY_SYSTEM_BLOCK_AUTO_UPDATE = AutoUpdateBlockPolicy.PREF_ENABLED;
    public static final String KEY_SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES = AutoUpdateBlockPolicy.PREF_PACKAGES;
    public static final String KEY_BATTERY_DOZE_EXCLUSIONS = PrefKeys.BATTERY_DOZE_EXCLUSIONS;

    // Lock screen
    public static final String KEY_LOCKSCREEN_WIDGET_ROWS = PrefKeys.LOCKSCREEN_WIDGET_ROWS;
    public static final String KEY_LOCKSCREEN_CHARGING_INFO = PrefKeys.LOCKSCREEN_CHARGING_INFO;
    public static final String KEY_LOCKSCREEN_SOFT_REBOOT_BIOMETRICS = SoftRebootBiometricsPolicy.PREF_ENABLED;
    public static final String KEY_LOCKSCREEN_AOD_CLOCK = PrefKeys.AOD_CLOCK_WEIGHT;
    public static final String KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER = PrefKeys.AOD_CLOCK_WALLPAPER;

    // Recents
    public static final String KEY_RECENTS_FORCE_STOP = PrefKeys.RECENTS_FORCE_STOP;
    public static final String KEY_RECENTS_RESTART = PrefKeys.RECENTS_RESTART;
    public static final String KEY_RECENTS_CLEAR_CACHE = PrefKeys.RECENTS_CLEAR_CACHE;
    public static final String KEY_RECENTS_SCREENSHOT = PrefKeys.RECENTS_SCREENSHOT;

    // Status bar
    public static final String KEY_SB_EDGE_MODE = PrefKeys.SB_EDGE_SPACE_MODE;
    public static final String KEY_SB_EDGE_DP = PrefKeys.SB_EDGE_SPACE_DP;
    public static final String KEY_SB_ITEM_SPACING = PrefKeys.SB_ITEM_SPACING;
    public static final String KEY_SB_MAX_NOTIF_ICONS = PrefKeys.SB_MAX_NOTIF_ICONS;
    public static final String KEY_SB_HIDDEN_ICONS = PrefKeys.SB_HIDDEN_ICONS;
    public static final String KEY_SB_ONE_CONN_ICON = PrefKeys.SB_ONE_CONNECTION_ICON;
    public static final String KEY_SB_BACK_BUTTON = PrefKeys.SB_BACK_BUTTON;
    public static final String KEY_SB_HIDE_BATTERY_PCT = PrefKeys.SB_HIDE_BATTERY_PCT;
    public static final String KEY_SB_PILL_WIDTH = PrefKeys.SB_BATTERY_PILL_WIDTH;
    public static final String KEY_SB_HEIGHT_DP = PrefKeys.SB_HEIGHT_DP;
    public static final String KEY_SB_BURN_IN = PrefKeys.SB_BURN_IN_PROTECT;
    public static final String KEY_SB_NET_SPEED = PrefKeys.SB_NET_SPEED;
    public static final String KEY_SB_NET_SPEED_MODE = PrefKeys.SB_NET_SPEED_MODE;
    public static final String KEY_SB_NET_SPEED_AUTO_HIDE = PrefKeys.SB_NET_SPEED_AUTO_HIDE;

    // Status bar taps & feedback
    public static final String KEY_SB_DOUBLE_TAP_SLEEP = PrefKeys.SB_DOUBLE_TAP_SLEEP;
    public static final String KEY_SB_TAP_VIBRATE = PrefKeys.SB_TAP_VIBRATE;
    public static final String KEY_SB_TAP_VIBRATE_STRENGTH = PrefKeys.SB_TAP_VIBRATE_STRENGTH;
    public static final String KEY_SB_TAP_BATTERY = PrefKeys.SB_TAP_BATTERY;
    public static final String KEY_SB_LONG_BATTERY = PrefKeys.SB_LONG_BATTERY;
    public static final String KEY_SB_TAP_CLOCK = PrefKeys.SB_TAP_CLOCK;
    public static final String KEY_SB_LONG_CLOCK = PrefKeys.SB_LONG_CLOCK;
    public static final String KEY_SB_TAP_CAMERA_HOLE = PrefKeys.SB_TAP_CAMERA_HOLE;
    public static final String KEY_SB_LONG_CAMERA_HOLE = PrefKeys.SB_LONG_CAMERA_HOLE;
    public static final String KEY_SB_TAP_WIFI = PrefKeys.SB_TAP_WIFI;
    public static final String KEY_SB_LONG_WIFI = PrefKeys.SB_LONG_WIFI;
    public static final String KEY_SB_TAP_MOBILE = PrefKeys.SB_TAP_MOBILE;
    public static final String KEY_SB_LONG_MOBILE = PrefKeys.SB_LONG_MOBILE;

    // Notifications
    public static final String KEY_NOTIF_AUTO_EXPAND = PrefKeys.NOTIF_AUTO_EXPAND;
    public static final String KEY_NOTIF_GROUPS_ONE_TAP = PrefKeys.NOTIF_EXPAND_GROUPS_ONE_TAP;
    public static final String KEY_NOTIF_KEEP_SILENT_SMALL = PrefKeys.NOTIF_KEEP_SILENT_SMALL;
    public static final String KEY_SHADE_LAG_FIX = ShadeLagFixPolicy.PREF_ENABLED;

    private static final int[] SCREEN_MODE_VALUES = {4, 3, 0, 1, 2};
    private static final long[] SCREEN_TIMEOUT_VALUES = {
            15000L, 30000L, 60000L, 120000L, 300000L, 600000L, 1800000L, 3600000L, Integer.MAX_VALUE
    };
    private static final int[] ACTION_TIMEOUT_VALUES = {
            0, 5000, 10000, 20000, 30000, 60000, 120000, 300000, -1
    };

    private static final String[][] STATUS_ICON_SLOT_GROUPS = {
            {"alarm_clock"},
            {"nfc", "nfc_on"},
            {"bluetooth", "bluetooth_connected"},
            {"volume"},
            {"dnd", "zen"},
            {"location"},
            {"ims_volte", "ims_volte2", "volte", "vowifi", "ims_vowifi"},
            {"headset"},
            {"rotate"},
            {"airplane"},
            {"hotspot"},
            {"data_saver"},
            {"vpn"},
            {"cast"},
            {"power_saver"},
            {"secure_folder"},
            {"wifi"},
            {"mobile"},
            {"clock"},
            {"battery"}
    };
    private static final int[] STATUS_ICON_LABELS = {
            R.string.sb_icon_alarm, R.string.sb_icon_nfc, R.string.sb_icon_bluetooth,
            R.string.sb_icon_volume, R.string.sb_icon_zen, R.string.sb_icon_location,
            R.string.sb_icon_ims_volte, R.string.sb_icon_headset, R.string.sb_icon_rotate,
            R.string.sb_icon_airplane, R.string.sb_icon_hotspot, R.string.sb_icon_data_saver,
            R.string.sb_icon_vpn, R.string.sb_icon_cast, R.string.sb_icon_power_saver,
            R.string.sb_icon_secure_folder, R.string.sb_icon_wifi, R.string.sb_icon_mobile,
            R.string.sb_icon_clock, R.string.sb_icon_battery
    };

    private static final String GLOBAL_PREFIX = "s23enh_";

    /** Every mirrored preference is explicitly classified in RestartRequirements. */
    private static boolean isZygoteKey(String key) {
        return RestartRequirements.forKey(key).kind == RestartRequirements.Kind.ZYGOTE;
    }

    private static final String PENDING_RESTART_KEY = GLOBAL_PREFIX + "pending_restart";
    private static final String PENDING_ZYGOTE_KEY = GLOBAL_PREFIX + "pending_zygote";
    private static final String APPLIED_AT_KEY = GLOBAL_PREFIX + "applied_at";
    private static final String SYSTEM_STARTED_AT_KEY = GLOBAL_PREFIX + "system_started_at";

    /** Long-press on a Quick Settings tile opens the matching settings folder here. */
    public static final String EXTRA_FOLDER = "com.s23.enhancements.extra.FOLDER";
    public static final String FOLDER_DISPLAY = "display";
    public static final String FOLDER_SYSTEM = "system";
    public static final String FOLDER_BATTERY = "battery";

    private static final String[] ALL_KEYS = {
            KEY_CAMERA_LOG_VIDEO, KEY_CAMERA_4K60_LENSES, KEY_CAMERA_4K120_SLOWMO, KEY_CAMERA_FRONT_4K60,
            KEY_CAMERA_JPEG_100,
            KEY_CAMERA_SHUTTER_MUTE, KEY_CAMERA_SKIP_POSTPROC, KEY_CAMERA_AGGRESSIVE_SKIP,
            KEY_CAMERA_24FPS, KEY_CAMERA_ULTRAWIDE_FLASH, KEY_CAMERA_VIDEO_ZOOM_ROCKER,
            KEY_CAMERA_PRO_200MP,
            KEY_CAMERA_MOTION_PHOTO_EXTRAS, KEY_CAMERA_IMAGE_TUNING,
            KEY_CAMERA_PROP_AI_DENOISER_BYPASS, KEY_CAMERA_PROP_ATC_BYPASS,
            KEY_CAMERA_PROP_DATC_BYPASS, KEY_CAMERA_PROP_TONE_BYPASS,
            KEY_CAMERA_PROP_LOCALTM_AI_OFF, KEY_CAMERA_PROP_PERSONAL_AIS_OFF,
            KEY_CAMERA_PROP_AI_STRENGTH_ZERO,
            KEY_CAMERA_ANR_OFF, KEY_CAMERA_TF_OFF,
            KEY_MYFILES_CLOUD_SUMMARY,
            KEY_NOTI_HIGHLIGHTS_SUMMARY, KEY_NOTI_PRIORITY,
            KEY_DISPLAY_OUTDOOR, KEY_DISPLAY_SCREEN_MODE, KEY_DISPLAY_SCREEN_TIMEOUT,
            KEY_DISPLAY_ACTION_TIMEOUT, KEY_DISPLAY_EAD, KEY_DISPLAY_FONTS,
            KEY_DISPLAY_ONEHAND_BLACK_BG,
            KEY_LOCKSCREEN_CHARGING_INFO, KEY_LOCKSCREEN_SOFT_REBOOT_BIOMETRICS,
            KEY_LOCKSCREEN_AOD_CLOCK,
            KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER,
            KEY_RECENTS_FORCE_STOP, KEY_RECENTS_RESTART, KEY_RECENTS_CLEAR_CACHE, KEY_RECENTS_SCREENSHOT,
            KEY_SYSTEM_CALL_RECORDING, KEY_TELEPHONY_THIRD_PARTY_CALL_LOGS, KEY_SYSTEM_WIFI_PASSWORDS,
            KEY_SYSTEM_SOFT_REBOOT_PERF_FIX,
            KEY_SYSTEM_FLAG_SECURE, KEY_SYSTEM_DISABLE_SAFE_VOLUME, KEY_SYSTEM_ALLOW_APK_DOWNGRADE,
            KEY_SYSTEM_DISABLE_AUTO_MEMORY_CLEANING,
            KEY_SYSTEM_ALL_COUNTRY_ISO, KEY_WIFI_HOTSPOT_6GHZ,
            KEY_NETWORK_MODE_UNLOCK,
            KEY_SYSTEM_SAMSUNG_WALLET_CSC, KEY_ADB_VPN,
            KEY_AA_ALLOW_ALL_APPS, KEY_AA_UNLOCK_KEYBOARD, KEY_AA_BYPASS_RESTRICTIONS,
            KEY_APTX_HD,
            KEY_SYSTEM_TELEMETRY, KEY_SYSTEM_DUAL_MESSENGER_ALL_APPS,
            KEY_SYSTEM_EXTENDED_POWER_MENU,
            KEY_SYSTEM_SETTINGS_HOME_ROW, KEY_SYSTEM_DISABLE_OTA_UPDATES, KEY_SETTINGS_SEARCH_AI,
            KEY_SYSTEM_APP_INFO_DETAILS, KEY_SYSTEM_APP_LANGUAGE_ALL_APPS, KEY_SYSTEM_SHARE_APK,
            KEY_LAUNCHER_FINDER_ENTER_FIRST,
            KEY_QUICKSHARE_TAP_TO_SHARE,
            KEY_SYSTEM_FP_IMPROVE_ACCURACY,
            KEY_APPLOCK_ENABLED, KEY_APPLOCK_HIDE_RECENTS,
            KEY_PAUSE_POINT_ENABLED,
            KEY_BATTERY_INFO, KEY_BATTERY_NO_LOW_LIMIT, KEY_BATTERY_NO_WAKE_ON_CHARGE,
            KEY_BATTERY_PD_BYPASS, KEY_BATTERY_FORCE_DOZE,
            KEY_SYSTEM_VULKAN_RENDERER, KEY_SYSTEM_GBOARD_RAMBLER,
            KEY_GBOARD_WRITING_TOOLS, KEY_GBOARD_AMOLED_DARK,
            KEY_GBOARD_BACKUP_RESTORE, KEY_GBOARD_CLEAN_CLIPBOARD_LINKS,
            KEY_GBOARD_EMOJI_PALETTE_V2, KEY_GBOARD_QUICK_MAGIC_EMOJI, KEY_GBOARD_OCR,
            KEY_GBOARD_EXTENDED_CLIPBOARD,
            KEY_PHOTOS_PIXEL_XL_SPOOF,
            KEY_MAPS_HIGH_REFRESH_RATE, KEY_MAPS_BLACK_THEME, KEY_MAPS_REMOVE_TELEMETRY,
            KEY_MAPS_ENABLE_SPEEDOMETER, KEY_MAPS_FORCE_ZOOM_BUTTONS, KEY_MAPS_HIDE_ADS,
            KEY_MAPS_POWER_SAVING_MODE,
            KEY_DISCOVER_HIDE_ADS,
            KEY_GALAXY_STORE_NO_ADS,
            KEY_SYSTEM_BLOCK_AUTO_UPDATE,
            KEY_SB_ONE_CONN_ICON, KEY_SB_BACK_BUTTON, KEY_SB_BURN_IN,
            KEY_SB_NET_SPEED, KEY_SB_NET_SPEED_AUTO_HIDE,
            KEY_SB_DOUBLE_TAP_SLEEP, KEY_SB_TAP_VIBRATE,
            KEY_SB_HIDE_BATTERY_PCT,
            KEY_NOTIF_AUTO_EXPAND, KEY_NOTIF_GROUPS_ONE_TAP, KEY_NOTIF_KEEP_SILENT_SMALL,
            KEY_SHADE_LAG_FIX
    };

    private static final String[] ALL_INT_KEYS = {
            KEY_LOCKSCREEN_WIDGET_ROWS,
            KEY_SB_EDGE_MODE, KEY_SB_EDGE_DP, KEY_SB_ITEM_SPACING,
            KEY_SB_MAX_NOTIF_ICONS, KEY_SB_NET_SPEED_MODE, KEY_SB_TAP_VIBRATE_STRENGTH,
            KEY_SB_PILL_WIDTH, KEY_SB_HEIGHT_DP, KEY_APPLOCK_MODE, KEY_APPLOCK_TIMEOUT_MINUTES,
            KEY_BATTERY_PSM_REFRESH_RATE, KEY_BATTERY_CHARGE_LIMIT,
            KEY_SYSTEM_VOLUME_STEPS, KEY_MAPS_SPEEDING_CHIME,
            KEY_PAUSE_POINT_COOLDOWN_MINUTES,
            KEY_CAMERA_SHARPNESS_MODE, KEY_CAMERA_SHARPNESS_STRENGTH,
            KEY_CAMERA_NOISE_REDUCTION_MODE, KEY_CAMERA_AI_DENOISER,
            KEY_CAMERA_LTM_DYNAMIC_CONTRAST, KEY_CAMERA_LTM_DARK_BOOST,
            KEY_CAMERA_LTM_BRIGHT_SUPPRESS, KEY_CAMERA_COLOR_INTENSITY,
            KEY_CAMERA_COLOR_CONTRAST, KEY_CAMERA_COLOR_SATURATION,
            KEY_CAMERA_COLOR_HIGHLIGHT, KEY_CAMERA_COLOR_SHADOWS,
            KEY_CAMERA_COLOR_TEMPERATURE, KEY_CAMERA_COLOR_TINT, KEY_CAMERA_COLOR_GRAIN,
            KEY_CAMERA_GAMMA_SCALE, KEY_CAMERA_ASF_SCALE, KEY_CAMERA_ANR_SCALE
    };

    /** Companion-app-only integer preferences. Exportable, never mirrored to Settings.Global. */
    private static final String[] LOCAL_INT_KEYS = {
            KEY_PAUSE_POINT_SECONDS, KEY_PAUSE_POINT_PHOTO_MODE
    };

    /** Settings.Global mirror whitelist. Settings.Global is readable by EVERY app, so secrets and
     * device-local UI state must never be added here. Only keys a hook actually reads belong in it. */
    private static final String[] ALL_STRING_KEYS = {
            SummaryBackend.PREF,
            KEY_SYSTEM_SAMSUNG_WALLET_REGION,
            KEY_APPLOCK_PACKAGES,
            KEY_PAUSE_POINT_PACKAGES,
            KEY_BATTERY_DOZE_EXCLUSIONS,
            KEY_BATTERY_PD_BYPASS_AUTO_APPS,
            KEY_SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES,
            SystemNotifFilterPolicy.PREF_TYPES,
            KEY_SB_HIDDEN_ICONS,
            KEY_SB_TAP_BATTERY, KEY_SB_LONG_BATTERY,
            KEY_SB_TAP_CLOCK, KEY_SB_LONG_CLOCK,
            KEY_SB_TAP_CAMERA_HOLE, KEY_SB_LONG_CAMERA_HOLE,
            KEY_SB_TAP_WIFI, KEY_SB_LONG_WIFI,
            KEY_SB_TAP_MOBILE, KEY_SB_LONG_MOBILE
    };

    /** Companion-app-only config. Importable from the user's own backup, but never mirrored. */
    private static final String[] LOCAL_STRING_KEYS = {
            AiApiClient.KEY_DIALECT, AiApiClient.KEY_URL, AiApiClient.KEY_MODEL,
            AiApiClient.KEY_PROMPT,
            KEY_PAUSE_POINT_WEBSITES,
            KEY_PAUSE_POINT_ALBUM_ID, KEY_PAUSE_POINT_ALBUM_NAME,
            KEY_PAUSE_POINT_PERSON_ID, KEY_PAUSE_POINT_PERSON_NAME,
            KEY_PAUSE_POINT_MESSAGE,
            // Date format is applied straight to Settings.System by the companion app;
            // no hook reads a mirror of it, so it stays local (still exportable).
            KEY_SYSTEM_DATE_FORMAT
    };

    /** Old mirror rows that must be purged; previous releases leaked the API key, the Notes
     * SCS token and full Bixby conversations this way. */
    private static final String[] STALE_GLOBAL_KEYS = {
            AiApiClient.KEY_DIALECT, AiApiClient.KEY_URL, AiApiClient.KEY_MODEL,
            AiApiClient.KEY_API_KEY, AiApiClient.KEY_PROMPT, AiApiSettings.KEY_TEST_RESULT,
            NotesMyFilesBridge.KEY_NOTES_APP_INFO, NotesMyFilesBridge.KEY_NOTES_APP_INFO_AT,
            BixbySummaryBridge.KEY_REQUEST, BixbySummaryBridge.KEY_RESULT,
            KEY_PAUSE_POINT_WEBSITES, KEY_PAUSE_POINT_SECONDS, KEY_PAUSE_POINT_PHOTO_MODE
    };

    private static final ExecutorService sRootExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "s23enh-root");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService sBgExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "s23enh-bg");
        t.setDaemon(true);
        return t;
    });
    private final Set<ServiceConnection> mActiveShizukuConnections =
            Collections.synchronizedSet(new HashSet<>());
    private SharedPreferences mPrefs;
    private AppBarLayout mAppBar;
    private CollapsingToolbarLayout mCollapsingToolbar;
    private View mSearchPill;
    private boolean mAppBarExpanded = true;

    private boolean isUiDead() {
        return isFinishing() || isDestroyed();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        final WeakReference<MainActivity> actRef = new WeakReference<>(this);
        final Context appCtx = getApplicationContext();
        SharedPreferences startupPrefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);

        // Recover stale Samsung/Qualcomm performance HALs if a KernelSU/module soft reboot bypassed init triggers.
        if (startupPrefs.getBoolean(KEY_SYSTEM_SOFT_REBOOT_PERF_FIX, true)) {
            sRootExecutor.execute(SoftRebootPerfFix::healIfStale);
        }

        // The patched carrier file is baked at toggle time; regenerate it in case the CSC changed.
        if (startupPrefs.getBoolean(KEY_NETWORK_MODE_UNLOCK, false)) {
            sRootExecutor.execute(() -> writeNetworkModeUnlock(true));
        }

        // The aptX HD bind mount does not survive a reboot; re-prepare it on open and queue
        // the zygote restart (the user confirms via Apply - never restart from here).
        if (startupPrefs.getBoolean(KEY_APTX_HD, false)) {
            sRootExecutor.execute(() -> {
                if (!AptxHdUnlock.isApplied() && AptxHdUnlock.prepareApply()) {
                    MainActivity act = actRef.get();
                    if (act != null && !act.isUiDead()) {
                        act.runOnUiThread(() -> {
                            if (!act.isUiDead()) act.noteRestartTargets(KEY_APTX_HD);
                        });
                    }
                }
            });
        }

        // Phase 2 camera vendor properties: persist.* survive reboot, but
        // vendor.camera.aidenoiser.bypass does not. Reapply on open without
        // restarting the provider; it is in place for the next camera start.
        boolean[] propStates = cameraPropStates(startupPrefs);
        boolean anyProp = false;
        for (boolean b : propStates) anyProp |= b;
        if (anyProp) {
            sRootExecutor.execute(() -> CameraPropTuning.apply(propStates, false));
        }

        // Chromatix gamma/ASF bind mount does not survive reboot; reapply on
        // open if either slider is non-stock. This restarts the provider.
        int gammaScale = startupPrefs.getInt(KEY_CAMERA_GAMMA_SCALE, ChromatixGamma.DEFAULT_PERCENT);
        int asfScale = startupPrefs.getInt(KEY_CAMERA_ASF_SCALE, ChromatixGamma.DEFAULT_PERCENT);
        boolean anrOff = startupPrefs.getBoolean(KEY_CAMERA_ANR_OFF, false);
        boolean tfOff = startupPrefs.getBoolean(KEY_CAMERA_TF_OFF, false);
        int anrScale = startupPrefs.getInt(KEY_CAMERA_ANR_SCALE, ChromatixGamma.DEFAULT_PERCENT);
        if (gammaScale != ChromatixGamma.DEFAULT_PERCENT
                || asfScale != ChromatixGamma.DEFAULT_PERCENT || anrOff || tfOff
                || anrScale != ChromatixGamma.DEFAULT_PERCENT) {
            Context app = getApplicationContext();
            sRootExecutor.execute(() -> ChromatixGamma.apply(app, gammaScale, asfScale, anrOff, tfOff, anrScale));
        }

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        // targetSdk 35 draws edge-to-edge, so the status bar is transparent. Cover that band with
        // an opaque view; otherwise the collapsing header shows through behind the clock.
        View scrim = findViewById(R.id.status_bar_scrim);
        View rootLayout = findViewById(R.id.root);
        if (scrim != null && rootLayout != null) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                int top = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top;
                if (scrim.getLayoutParams().height != top) {
                    scrim.getLayoutParams().height = top;
                    scrim.requestLayout();
                }
                return insets;
            });
        }

        mAppBar = findViewById(R.id.app_bar);
        if (mAppBar != null) {
            mAppBar.addOnOffsetChangedListener((appBarLayout, verticalOffset) ->
                    mAppBarExpanded = (verticalOffset == 0));
        }
        mCollapsingToolbar = findViewById(R.id.collapsing_toolbar);
        mSearchPill = findViewById(R.id.search_pill);
        if (mSearchPill != null) {
            mSearchPill.setOnClickListener(v -> {
                SettingsFragment fragment = (SettingsFragment) getSupportFragmentManager()
                        .findFragmentById(R.id.settings_container);
                if (fragment != null) fragment.openSearchDialog();
            });
        }
        updateHeader(getString(R.string.app_name), false);

        mPrefs = startupPrefs;

        if (savedInstanceState == null) {
            SettingsFragment fragment = new SettingsFragment();
            Bundle args = new Bundle();
            args.putString(EXTRA_FOLDER, getIntent().getStringExtra(EXTRA_FOLDER));
            fragment.setArguments(args);
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, fragment)
                    .commit();
        }

        mRestartFab = findViewById(R.id.fab_restart_sysui);
        if (mRestartFab != null) {
            mRestartFab.setOnClickListener(v -> applyHooksNow());
        }
        sBgExecutor.execute(() -> {
            // Earlier releases mirrored AI config (including the plaintext API key) into the
            // world-readable Settings.Global. Remove those rows; nothing in the hooks reads them.
            SettingsMirror.delete(appCtx, STALE_GLOBAL_KEYS);
            AiKeyStore.get(appCtx);
            syncAllPrefsToGlobal();
            boolean needed = computeRestartFabNeeded();
            MainActivity act = actRef.get();
            if (act != null && !act.isUiDead()) {
                act.runOnUiThread(() -> {
                    if (!act.isUiDead()) act.updateRestartFabVisibility(needed);
                });
            }
        });
        if (!PermissionGuard.allGranted(this) && !mPrefs.getBoolean(KEY_PERM_WARNED, false)) {
            mPrefs.edit().putBoolean(KEY_PERM_WARNED, true).apply();
            getWindow().getDecorView().post(this::showPermissionDialog);
        }
        Shizuku.addRequestPermissionResultListener(mShizukuPermissionListener);
        // If Shizuku is running, ask for its access up front so the one-tap grant works immediately.
        if (shizukuBinderAlive()
                && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
                && !Shizuku.shouldShowRequestPermissionRationale()) {
            Shizuku.requestPermission(REQ_SHIZUKU);
        }
        AppUpdater.checkOnStartup(this, mPrefs);
    }

    boolean isAppBarExpanded() {
        return mAppBarExpanded;
    }

    void updateHeader(CharSequence title, boolean showBack) {
        updateHeader(title, showBack, true);
    }

    void updateHeader(CharSequence title, boolean showBack, boolean expandAppBar) {
        if (mCollapsingToolbar != null) {
            mCollapsingToolbar.setTitle(title != null ? title : getString(R.string.app_name));
            mCollapsingToolbar.seslSetSubtitle(null);
        }
        if (mSearchPill != null) {
            mSearchPill.setVisibility(showBack ? View.GONE : View.VISIBLE);
        }
        ActionBar ab = getSupportActionBar();
        if (ab != null) {
            ab.setDisplayHomeAsUpEnabled(showBack);
        }
        if (mAppBar != null) {
            mAppBar.setExpanded(expandAppBar, false);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        SettingsFragment fragment = (SettingsFragment) getSupportFragmentManager()
                .findFragmentById(R.id.settings_container);
        if (fragment != null) fragment.applyFolder(intent.getStringExtra(EXTRA_FOLDER));
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(mShizukuPermissionListener);
        for (ServiceConnection conn : new ArrayList<>(mActiveShizukuConnections)) {
            try {
                Shizuku.unbindUserService(grantServiceArgs(), conn, false);
            } catch (Throwable ignored) {
            }
        }
        mActiveShizukuConnections.clear();
        super.onDestroy();
    }

    private static final int REQ_SHIZUKU = 1001;
    private static final int REQ_POST_NOTIFICATIONS = 402;

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            PdBypassController.showOrCancelNotification(this,
                    PdBypassController.isEnabled(this)
                            && PdBypassController.isDirectPowerActiveNow(this));
        }
    }

    private final Shizuku.OnRequestPermissionResultListener mShizukuPermissionListener =
            (requestCode, grantResult) -> {
                if (requestCode == REQ_SHIZUKU
                        && grantResult == PackageManager.PERMISSION_GRANTED) {
                    if (!PermissionGuard.allGranted(this)) {
                        grantPermissionsAutomatically();
                    } else {
                        Toast.makeText(this, R.string.perm_shizuku_ready, Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(this, R.string.perm_shizuku_denied, Toast.LENGTH_SHORT).show();
                }
            };

    private View mRestartFab;
    private final AtomicLong mLastMirrorFailureToast = new AtomicLong(0L);

    private void warnMirrorFailure() {
        long now = SystemClock.elapsedRealtime();
        long prev = mLastMirrorFailureToast.get();
        if (now - prev < 10_000L || !mLastMirrorFailureToast.compareAndSet(prev, now)) {
            return;
        }
        runOnUiThread(() -> {
            if (!isUiDead()) {
                Toast.makeText(getApplicationContext(), R.string.perm_mirror_failed, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Explains the out-of-band permissions and offers automatic (root/Shizuku) or ADB grant. */
    boolean hasWriteSecureSettings() {
        try {
            return SettingsMirror.canWrite(this);
        } catch (Throwable ignored) {
            return false;
        }
    }

    void showPermissionDialog() {
        String pkg = getPackageName();
        String message = getString(R.string.perm_message_auto,
                getString(R.string.perm_adb_secure, pkg),
                getString(R.string.perm_adb_appops, pkg))
                + "\n\n" + getString(R.string.perm_shizuku_state, shizukuStatus(this));
        OneUiDialog.showConfirm(
                this,
                getString(R.string.perm_title),
                message,
                getString(R.string.perm_grant_auto),
                this::grantPermissionsAutomatically,
                getString(R.string.perm_copy),
                this::copyAdbCommands);
    }

    private void copyAdbCommands() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("adb", PermissionGuard.adbCommands(getPackageName())));
            Toast.makeText(this, R.string.perm_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean shizukuBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean shizukuReady() {
        return shizukuBinderAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    @FunctionalInterface
    private interface GrantTask {
        void run(IGrantService remote) throws Exception;
    }

    /** Prefers Shizuku/Sui, falls back to root su, otherwise asks for Shizuku access. */
    private void grantPermissionsAutomatically() {
        Toast.makeText(this, R.string.perm_auto_granting, Toast.LENGTH_SHORT).show();
        sRootExecutor.execute(() -> {
            // When Shizuku is running but not yet authorized, ask for its permission first
            // (this also covers the button press if the startup request was missed).
            if (shizukuBinderAlive()
                    && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> Shizuku.requestPermission(REQ_SHIZUKU));
                return;
            }
            if (shizukuReady()) {
                runWithGrantService(remote -> {
                    boolean allOk = false;
                    try {
                        allOk = remote.grantPermissions() == 0;
                    } catch (Throwable ignored) {
                    }
                    finishGrant(allOk);
                }, () -> runOnUiThread(() -> Toast.makeText(
                        this, R.string.perm_auto_failed, Toast.LENGTH_LONG).show()));
                return;
            }
            if (rootAvailable()) {
                runRootCommands();
                return;
            }
            runOnUiThread(() -> Toast.makeText(
                    this, R.string.perm_no_method, Toast.LENGTH_LONG).show());
        });
    }

    private String[] grantCommands() {
        String pkg = getPackageName();
        return new String[]{
                "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS",
                "appops set " + pkg + " WRITE_SETTINGS allow",
                "appops set " + pkg + " GET_USAGE_STATS allow"
        };
    }

    private void runRootCommands() {
        boolean allOk = true;
        for (String command : grantCommands()) {
            allOk &= runPrivileged(command);
        }
        finishGrant(allOk);
    }

    private void finishGrant(boolean allOk) {
        boolean granted = PermissionGuard.allGranted(this);
        runOnUiThread(() -> {
            Toast.makeText(this,
                    allOk && granted ? R.string.perm_auto_success : R.string.perm_auto_failed,
                    Toast.LENGTH_LONG).show();
            if (granted) recreate();
        });
    }

    private boolean rootAvailable() {
        try {
            ShellExec.Result r = ShellExec.runCapture(new String[]{"su", "-c", "id"},
                    null, ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 && r.output.contains("uid=0");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Executes a shell command as root via su. Shizuku uses GrantService instead. */
    private boolean runPrivileged(String command) {
        try {
            ShellExec.Result r = ShellExec.runCapture(new String[]{"su", "-c", command},
                    null, ShellExec.DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private Shizuku.UserServiceArgs grantServiceArgs() {
        return new Shizuku.UserServiceArgs(new ComponentName(this, GrantService.class))
                .daemon(false)
                .processNameSuffix("grant")
                .debuggable(false)
                .version(1);
    }

    private void runWithGrantService(GrantTask task, Runnable onBindFail) {
        if (isFinishing() || isDestroyed()) {
            if (onBindFail != null) onBindFail.run();
            return;
        }
        final ServiceConnection[] holder = new ServiceConnection[1];
        ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                IGrantService remote = IGrantService.Stub.asInterface(service);
                sRootExecutor.execute(() -> {
                    try {
                        task.run(remote);
                    } catch (Throwable ignored) {
                    } finally {
                        mActiveShizukuConnections.remove(holder[0]);
                        try {
                            Shizuku.unbindUserService(grantServiceArgs(), holder[0], false);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                mActiveShizukuConnections.remove(holder[0]);
            }
        };
        holder[0] = conn;
        mActiveShizukuConnections.add(conn);
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                mActiveShizukuConnections.remove(conn);
                return;
            }
            try {
                Shizuku.bindUserService(grantServiceArgs(), conn);
            } catch (Throwable t) {
                mActiveShizukuConnections.remove(conn);
                if (onBindFail != null) onBindFail.run();
            }
        });
    }

    private void revertSwitchPref(String key, boolean revertedValue) {
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(key, revertedValue).apply();
        mirrorToGlobal(key, revertedValue, false);
        runOnUiThread(() -> {
            if (isUiDead()) return;
            SettingsFragment fragment = (SettingsFragment) getSupportFragmentManager()
                    .findFragmentById(R.id.settings_container);
            if (fragment != null) {
                fragment.syncSwitchChecked(key, revertedValue);
            }
        });
    }

    /** Immediate alternative to the system_server hook: put adbd on TCP 5555 so ADB works over
     * VPN with no Wi-Fi. Tries root first, then the Shizuku user service. */
    void applyVulkanRenderer(boolean enable) {
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                ok = ShellExec.runSu(enable
                        ? "setprop debug.hwui.renderer skiavk"
                        : "resetprop -d debug.hwui.renderer 2>/dev/null || setprop debug.hwui.renderer ''") == 0;
            } catch (Throwable ignored) {
            }
            if (ok) {
                showVulkanResult(true);
                return;
            }
            if (shizukuReady()) {
                runWithGrantService(remote -> {
                    boolean shizukuOk = false;
                    try {
                        shizukuOk = remote.setVulkanRenderer(enable) == 0;
                    } catch (Throwable ignored) {
                    }
                    if (!shizukuOk) revertSwitchPref(KEY_SYSTEM_VULKAN_RENDERER, !enable);
                    showVulkanResult(shizukuOk);
                }, () -> {
                    revertSwitchPref(KEY_SYSTEM_VULKAN_RENDERER, !enable);
                    showVulkanResult(false);
                });
                return;
            }
            revertSwitchPref(KEY_SYSTEM_VULKAN_RENDERER, !enable);
            showVulkanResult(false);
        });
    }

    /** Both AOD switches drive the same hook; only the wallpaper value differs. */
    void applyAodClock(boolean thickness, boolean wallpaper) {
        sRootExecutor.execute(() -> {
            try {
                // The flags are read while the AOD service starts, so a restart is all it takes.
                // Always write the value: turning the wallpaper switch off must clear a stale 1.
                String cmd = "settings put system aod_show_lockscreen_wallpaper "
                        + (wallpaper ? 1 : 0) + "; killall com.samsung.android.app.aodservice";
                ShellExec.runSu(cmd);
            } catch (Throwable ignored) {
            }
        });
    }

    /** Writes Gboard's own flag-override store through root; Gboard is restarted right away. */
    void applyGboardRambler(boolean enable) {
        sRootExecutor.execute(() -> {
            int code = -1;
            try {
                code = ShellExec.runSuM("sh -s",
                        GboardRambler.script(enable).getBytes("UTF-8"),
                        ShellExec.DEFAULT_TIMEOUT_MS);
            } catch (Throwable ignored) {
            }
            if (code != 0) {
                revertSwitchPref(KEY_SYSTEM_GBOARD_RAMBLER, !enable);
            }
            final int result = code;
            runOnUiThread(() -> {
                if (isUiDead()) return;
                Toast.makeText(getApplicationContext(),
                        result == 0 ? (enable ? R.string.toast_rambler_on : R.string.toast_rambler_off)
                                : result == 3 ? R.string.toast_rambler_locked
                                : result == 4 ? R.string.toast_rambler_unknown : R.string.toast_rambler_fail,
                        Toast.LENGTH_LONG).show();
            });
        });
    }

    /** Merges or removes a Nexfusion-ported Gboard flag set inside {@code flag_override.xml}. */
    void applyGboardFeature(GboardFlags.Feature feature, boolean enable) {
        sRootExecutor.execute(() -> {
            int code = -1;
            try {
                code = ShellExec.runSuM("sh -s",
                        GboardFlags.script(feature, enable).getBytes("UTF-8"),
                        ShellExec.DEFAULT_TIMEOUT_MS);
            } catch (Throwable ignored) {
            }
            if (code != 0) {
                revertSwitchPref(feature.prefKey, !enable);
            }
            final int result = code;
            runOnUiThread(() -> {
                if (isUiDead()) return;
                Toast.makeText(getApplicationContext(),
                        result == 0 ? (enable ? R.string.toast_gboard_flags_on : R.string.toast_gboard_flags_off)
                                : result == 3 ? R.string.toast_rambler_locked
                                : result == 4 ? R.string.toast_rambler_unknown : R.string.toast_rambler_fail,
                        Toast.LENGTH_LONG).show();
            });
        });
    }

    /**
     * Offers the 6 GHz band in Mobile Hotspot the way Samsung's own override does:
     * {@code vendor.wifiap.6gbandcountry=1} is honoured only while system_server sees
     * {@code ro.product_ship=false} (read once, latched into 6g_Country), so both props are
     * set through KernelSU's resetprop and the zygote restart queued by the pending flag
     * loads them. ro.product_ship has to stay false while the switch is on: every later zygote
     * restart reads it again, and restoring it would drop the 6 GHz band back to locked.
     */
    void applyHotspot6Ghz(boolean enable) {
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                String rp = "/data/adb/ksu/bin/resetprop";
                if (enable) {
                    int a = ShellExec.runSu(rp + " vendor.wifiap.6gbandcountry 1");
                    String ship = readProp("ro.product_ship");
                    int b = 0;
                    if (!"false".equals(ship)) {
                        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                                .putString("s23enh_hotspot6g_ship_backup", ship).apply();
                        b = ShellExec.runSu(rp + " ro.product_ship false");
                    }
                    ok = (a == 0 && b == 0);
                } else {
                    int a = ShellExec.runSu(rp + " -d vendor.wifiap.6gbandcountry");
                    restoreProductShip();
                    ok = (a == 0);
                }
            } catch (Throwable ignored) {
            }
            if (!ok) {
                revertSwitchPref(KEY_WIFI_HOTSPOT_6GHZ, !enable);
            }
        });
    }

    /**
     * Enables aptX HD: patches one byte in the phone's own Bluetooth library and bind-mounts
     * the patched copy, adds aptx_hd to the A2DP offload capability (see {@link AptxHdUnlock}).
     * Build-gated by exact MD5. The switch is a ZYGOTE key, so the restart itself goes through
     * the pending-restart Apply flow; prepareForRestart() runs right before it.
     */
    void applyAptxHd(boolean enable) {
        sRootExecutor.execute(() -> {
            boolean ok = enable ? AptxHdUnlock.prepareApply() : AptxHdUnlock.prepareRemove();
            if (!ok) {
                boolean reverted = !enable;
                revertSwitchPref(KEY_APTX_HD, reverted);
                runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(), R.string.toast_aptx_fail,
                                Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
            runOnUiThread(() -> {
                if (!isUiDead()) {
                    Toast.makeText(getApplicationContext(),
                            enable ? R.string.toast_aptx_on : R.string.toast_aptx_off,
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    /**
     * Unlocks "LTE only" and "5G only" in Settings > Connections > Mobile networks > Network mode.
     * The patched carrier file is bind-mounted over the CSC file (no KernelSU module: the module's
     * hook re-mounts it in every hooked process after a reboot) and the CSC getter is patched too,
     * so the entries appear as soon as the apps listed in RestartRequirements restart.
     */
    void applyNetworkModeUnlock(boolean enable) {
        sRootExecutor.execute(() -> {
            boolean ok = writeNetworkModeUnlock(enable);
            if (!ok) {
                revertSwitchPref(KEY_NETWORK_MODE_UNLOCK, !enable);
            }
            final boolean done = ok;
            runOnUiThread(() -> {
                if (!isUiDead()) {
                    Toast.makeText(getApplicationContext(),
                            done ? (enable ? R.string.toast_netmode_on : R.string.toast_netmode_off)
                                    : R.string.toast_netmode_fail, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    /** Writes (or removes) the carrier feature patch and its mount. Safe to call again. */
    private boolean writeNetworkModeUnlock(boolean enable) {
        boolean ok = false;
        try {
            String target = CcFeatureUnlock.targetPath();
            String qTarget = ShellExec.quoteArg(target);
            String qPatch = ShellExec.quoteArg(CcFeatureUnlock.PATCH_FILE);
            if (enable) {
                byte[] stock = readRootFile(target);
                if (stock == null) throw new IOException("cannot read " + target);
                String plain = new String(CcFeatureUnlock.decode(stock), "UTF-8");
                byte[] patched = CcFeatureUnlock.encode(
                        CcFeatureUnlock.patch(plain).getBytes("UTF-8"));
                ok = writeRootFile(CcFeatureUnlock.PATCH_FILE, patched)
                        && runPrivilegedMount("chmod 644 " + qPatch
                                + "; chcon u:object_r:vendor_configs_file:s0 " + qPatch
                                + "; mount --bind " + qPatch + " " + qTarget);
            } else {
                ok = runPrivilegedMount("umount " + qTarget + " || umount -l " + qTarget
                        + "; rm -f " + qPatch
                        + "; ! mount | grep -qF -- " + qTarget);
            }
        } catch (Throwable ignored) {
        }
        return ok;
    }

    /** Root shell in the global mount namespace; a bind mount from the app namespace stays invisible. */
    private static boolean runPrivilegedMount(String command) {
        try {
            return ShellExec.runSuM(command, ShellExec.DEFAULT_TIMEOUT_MS) == 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static byte[] readRootFile(String path) {
        try {
            byte[] data = ShellExec.runCaptureBytes(
                    new String[]{"su", "-c", "cat " + ShellExec.quoteArg(path)},
                    ShellExec.DEFAULT_TIMEOUT_MS);
            return data != null && data.length > 0 ? data : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeRootFile(String path, byte[] data) {
        try {
            return ShellExec.runSu("cat > " + ShellExec.quoteArg(path),
                    data, ShellExec.DEFAULT_TIMEOUT_MS) == 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String readProp(String name) {
        try {
            ShellExec.Result r = ShellExec.runCapture(new String[]{"getprop", name}, null, 5000);
            if (r.exitCode != 0) return null;
            int nl = r.output.indexOf('\n');
            String line = nl >= 0 ? r.output.substring(0, nl) : r.output;
            return line.isEmpty() ? null : line;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Puts ro.product_ship back after the zygote restart latched the 6 GHz override. */
    void restoreProductShip() {
        String backup = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("s23enh_hotspot6g_ship_backup", null);
        if (backup == null) return;
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .remove("s23enh_hotspot6g_ship_backup").apply();
        if (!ShellExec.isSafeToken(backup)) return;
        sRootExecutor.execute(() -> {
            try {
                ShellExec.runSu("/data/adb/ksu/bin/resetprop ro.product_ship "
                        + ShellExec.quoteArg(backup));
            } catch (Throwable ignored) {
            }
        });
    }

    void showVulkanResult(boolean ok) {
        runOnUiThread(() -> {
            if (!isUiDead()) {
                Toast.makeText(getApplicationContext(),
                        ok ? R.string.toast_vulkan_ok : R.string.toast_vulkan_fail,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Root first, then the Shizuku user service; same shape as the Vulkan switch. */
    void applyOtaUpdatesDisabled(boolean disable) {
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                ok = ShellExec.runSu(OtaDatePolicy.buildOtaCommand(disable)) == 0;
            } catch (Throwable ignored) {
            }
            if (ok) {
                showOtaResult(true, disable);
                return;
            }
            if (shizukuReady()) {
                runWithGrantService(remote -> {
                    boolean shizukuOk = false;
                    try {
                        shizukuOk = remote.setOtaUpdatesDisabled(disable) == 0;
                    } catch (Throwable ignored) {
                    }
                    if (!shizukuOk) revertSwitchPref(KEY_SYSTEM_DISABLE_OTA_UPDATES, !disable);
                    showOtaResult(shizukuOk, disable);
                }, () -> {
                    revertSwitchPref(KEY_SYSTEM_DISABLE_OTA_UPDATES, !disable);
                    showOtaResult(false, disable);
                });
                return;
            }
            revertSwitchPref(KEY_SYSTEM_DISABLE_OTA_UPDATES, !disable);
            showOtaResult(false, disable);
        });
    }

    void showOtaResult(boolean ok, boolean disable) {
        runOnUiThread(() -> {
            if (!isUiDead()) {
                Toast.makeText(getApplicationContext(),
                        ok ? (disable ? R.string.toast_sys_ota_disabled : R.string.toast_sys_ota_enabled)
                                : R.string.toast_sys_ota_fail,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Formats offered in the picker; "" is the system default (no date_format key). */
    static final String[] DATE_FORMAT_VALUES = OtaDatePolicy.DATE_FORMAT_VALUES;

    /** Write Settings.System date_format directly; fall back to root on failure. */
    void applyDateFormat(String format) {
        if (!OtaDatePolicy.isKnownDateFormat(format)) {
            runOnUiThread(() -> Toast.makeText(this, R.string.toast_date_format_fail,
                    Toast.LENGTH_LONG).show());
            return;
        }
        boolean ok;
        try {
            ok = format.isEmpty()
                    ? (Settings.System.putString(getContentResolver(), KEY_SYSTEM_DATE_FORMAT_SETTING, null)
                            && Settings.System.getString(getContentResolver(), KEY_SYSTEM_DATE_FORMAT_SETTING) == null)
                    : Settings.System.putString(getContentResolver(), KEY_SYSTEM_DATE_FORMAT_SETTING, format);
        } catch (Throwable ignored) {
            ok = false;
        }
        if (ok) {
            runOnUiThread(() -> Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_LONG).show());
            return;
        }
        sRootExecutor.execute(() -> {
            boolean rootOk = false;
            try {
                rootOk = ShellExec.runSu(OtaDatePolicy.buildDateFormatCommand(format)) == 0;
            } catch (Throwable ignored) {
            }
            boolean okFinal = rootOk;
            runOnUiThread(() -> {
                if (!isUiDead()) {
                    Toast.makeText(getApplicationContext(),
                            okFinal ? R.string.toast_saved : R.string.toast_date_format_fail,
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void configureAdbTcp(boolean enable) {
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                String portVal = enable ? "5555" : "0";
                ok = ShellExec.runSu(
                        "setprop service.adb.tcp.port " + portVal + "; setprop ctl.restart adbd") == 0;
            } catch (Throwable ignored) {
            }
            final int okMsg = enable ? R.string.toast_adb_tcp_ok : R.string.toast_adb_tcp_disabled;
            if (ok) {
                runOnUiThread(() -> {
                    if (isUiDead()) return;
                    Toast.makeText(getApplicationContext(), okMsg, Toast.LENGTH_LONG).show();
                    refreshAdbAddressRow();
                });
            } else if (shizukuReady()) {
                runWithGrantService(remote -> {
                    boolean shizukuOk = false;
                    try {
                        shizukuOk = remote.configureAdbTcp(enable) == 0;
                    } catch (Throwable ignored) {
                    }
                    final boolean result = shizukuOk;
                    runOnUiThread(() -> {
                        if (isUiDead()) return;
                        Toast.makeText(getApplicationContext(),
                                result ? okMsg : R.string.toast_adb_tcp_fail,
                                Toast.LENGTH_LONG).show();
                        if (result) refreshAdbAddressRow();
                    });
                }, () -> runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(), R.string.toast_adb_tcp_fail,
                                Toast.LENGTH_LONG).show();
                    }
                }));
            } else {
                runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(), R.string.toast_adb_tcp_fail,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void startAdbTcp() {
        configureAdbTcp(true);
    }

    private void stopAdbTcp() {
        configureAdbTcp(false);
    }

    private void refreshAdbAddressRow() {
        SettingsFragment fragment = (SettingsFragment) getSupportFragmentManager()
                .findFragmentById(R.id.settings_container);
        if (fragment != null) {
            fragment.syncAdbAddressSummary();
        }
    }

    private void openAiNetworkGuard() {
        sRootExecutor.execute(() -> {
            boolean ok = runPrivileged(
                    "am start -n com.android.settings/.SubSettings --es :settings:show_fragment "
                    + "com.samsung.android.settings.wifi.develop.networkrestrictionmode."
                    + "NetworkRestrictionMainFragment");
            if (!ok) {
                runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(),
                                R.string.toast_ai_network_guard_fail, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    /** Human-readable Shizuku/Sui authorization state for the permissions panel. */
    static String shizukuStatus(Context ctx) {
        try {
            if (!Shizuku.pingBinder()) return ctx.getString(R.string.perm_shizuku_not_running);
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                return ctx.getString(R.string.perm_shizuku_authorized);
            }
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                return ctx.getString(R.string.perm_shizuku_denied_state);
            }
            return ctx.getString(R.string.perm_shizuku_available);
        } catch (Throwable ignored) {
            return ctx.getString(R.string.perm_shizuku_not_running);
        }
    }

    static String permissionStatusSummary(Context ctx) {
        String shizuku = ctx.getString(R.string.perm_shizuku_state, shizukuStatus(ctx));
        if (PermissionGuard.allGranted(ctx)) {
            return ctx.getString(R.string.perm_status_ok) + " · " + shizuku;
        }
        StringBuilder missing = new StringBuilder();
        if (!PermissionGuard.hasWriteSecureSettings(ctx)) {
            missing.append(ctx.getString(R.string.perm_missing_secure));
        }
        if (!PermissionGuard.hasWriteSettingsAppOp(ctx)) {
            if (missing.length() > 0) missing.append(", ");
            missing.append(ctx.getString(R.string.perm_missing_write_settings));
        }
        return ctx.getString(R.string.perm_status_missing, missing.toString()) + " · " + shizuku;
    }

    /**
     * Every status bar toggle is applied live by the SystemUI pref observer, so the only case that
     * still needs a restart is a SystemUI process started by an older build of this module (after
     * an update the running hooks are the previous version).
     */
    boolean systemUiOutdated() {
        long installed = installedAt();
        if (installed == 0L || appliedAt() >= installed) return false;
        long started = 0L;
        try {
            started = Settings.Global.getLong(getContentResolver(), GLOBAL_PREFIX + "sysui_started_at", 0L);
        } catch (Throwable ignored) {
        }
        return started > 0L && started < installed;
    }

    /** Returns {@code true} when running {@code system_server} predates the updated module APK. */
    boolean systemServerOutdated() {
        long started = 0L;
        try {
            started = Settings.Global.getLong(getContentResolver(), SYSTEM_STARTED_AT_KEY, 0L);
        } catch (Throwable ignored) {
        }
        return PatchedAppRestarter.isSystemServerOutdated(started, installedAt(), appliedAt());
    }

    private long installedAt() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private long appliedAt() {
        try {
            return Settings.Global.getLong(getContentResolver(), APPLIED_AT_KEY, 0L);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private boolean isZygoteRestartPending() {
        long pendingAt = 0L;
        try {
            pendingAt = Settings.Global.getLong(getContentResolver(), PENDING_ZYGOTE_KEY, 0L);
        } catch (Throwable ignored) {
        }
        if (pendingAt <= 0L) return false;
        long sysStarted = 0L;
        try {
            sysStarted = Settings.Global.getLong(getContentResolver(), SYSTEM_STARTED_AT_KEY, 0L);
        } catch (Throwable ignored) {
        }
        if (!PatchedAppRestarter.isZygotePendingActive(pendingAt, sysStarted)) {
            try {
                Settings.Global.putLong(getContentResolver(), PENDING_ZYGOTE_KEY, 0L);
                Settings.Global.putString(getContentResolver(), PENDING_RESTART_KEY, "");
                if (sysStarted > appliedAt()) {
                    Settings.Global.putLong(getContentResolver(), APPLIED_AT_KEY, sysStarted);
                }
            } catch (Throwable ignored) {
            }
            clearRestartPending();
            return false;
        }
        return true;
    }

    /**
     * Hooked apps whose process was started by an older build of this module (their start marker
     * is older than the installed APK). Apps already restarted after this build are ignored.
     */
    List<String> outdatedHookedPackages() {
        List<String> out = new ArrayList<>();
        long installed = installedAt();
        if (installed == 0L || appliedAt() >= installed) return out;
        for (String pkg : getResources().getStringArray(R.array.xposed_scope)) {
            if ("system".equals(pkg) || "android".equals(pkg)
                    || PatchedAppRestarter.SYSTEMUI_PACKAGE.equals(pkg)
                    || getPackageName().equals(pkg)) {
                continue;
            }
            long started;
            try {
                started = Settings.Global.getLong(getContentResolver(),
                        GLOBAL_PREFIX + "started_" + pkg, 0L);
            } catch (Throwable ignored) {
                continue;
            }
            if (started > 0L && started < installed) out.add(pkg);
        }
        return out;
    }

    /** Applies pending hook updates: restarts the app processes still running an older build. */
    void applyHooksNow() {
        if (isZygoteRestartPending() || systemServerOutdated()) {
            OneUiDialog.showConfirm(this,
                    getString(R.string.confirm_zygote_title),
                    getString(R.string.confirm_zygote_msg),
                    getString(R.string.action_restart),
                    () -> restartZygoteNow(() -> {
                        clearRestartPending();
                        if (mRestartFab != null) mRestartFab.setVisibility(View.GONE);
                    }));
            return;
        }
        Set<String> pkgs = new HashSet<>(outdatedHookedPackages());
        pkgs.addAll(pendingRestartPackages());
        if (systemUiOutdated()) pkgs.add(PatchedAppRestarter.SYSTEMUI_PACKAGE);
        if (pkgs.isEmpty()) {
            if (mRestartFab != null) mRestartFab.setVisibility(View.GONE);
            return;
        }
        restartPatchedAppsNow(PatchedAppRestarter.buildPlan(pkgs.toArray(new String[0])));
    }

    /** Packages whose hooks only read their pref when the process starts (install-time gates). */
    private Set<String> pendingRestartPackages() {
        Set<String> out = new HashSet<>();
        try {
            String raw = Settings.Global.getString(getContentResolver(), PENDING_RESTART_KEY);
            if (raw != null) {
                for (String p : raw.split(",")) {
                    if (!p.trim().isEmpty()) out.add(p.trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Marks every process that must be restarted because {@code key} changed. LIVE keys need
     * nothing; ZYGOTE keys are preloaded with the framework, so the whole framework has to start
     * again and the switch carries the (Restart) suffix. */
    private void noteRestartTargets(String key) {
        RestartRequirements.Target target = RestartRequirements.forKey(key);
        if (target.kind == RestartRequirements.Kind.LIVE) return;
        if (target.kind == RestartRequirements.Kind.ZYGOTE) {
            try {
                Settings.Global.putLong(getContentResolver(), PENDING_ZYGOTE_KEY,
                        System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
            markRestartPending();
            return;
        }
        Set<String> pending = pendingRestartPackages();
        if (!pending.addAll(target.packages)) return;
        try {
            Settings.Global.putString(getContentResolver(), PENDING_RESTART_KEY,
                    String.join(",", pending));
        } catch (Throwable ignored) {
        }
        markRestartPending();
    }

    private boolean computeRestartFabNeeded() {
        return mRestartPending || isZygoteRestartPending()
                || systemServerOutdated() || systemUiOutdated()
                || !outdatedHookedPackages().isEmpty()
                || !pendingRestartPackages().isEmpty();
    }

    private void updateRestartFabVisibility(boolean needed) {
        if (mRestartFab != null && !isUiDead()) {
            mRestartFab.setVisibility(needed ? View.VISIBLE : View.GONE);
        }
    }

    void refreshRestartFab() {
        final WeakReference<MainActivity> actRef = new WeakReference<>(this);
        sBgExecutor.execute(() -> {
            boolean needed = computeRestartFabNeeded();
            MainActivity act = actRef.get();
            if (act != null && !act.isUiDead()) {
                act.runOnUiThread(() -> {
                    if (!act.isUiDead()) act.updateRestartFabVisibility(needed);
                });
            }
        });
    }

    void restartZygoteNow(Runnable onStarted) {
        Toast.makeText(getApplicationContext(), R.string.toast_zygote_restarting, Toast.LENGTH_LONG).show();
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                boolean aptxOn = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_APTX_HD, false);
                boolean prepOk = AptxHdUnlock.prepareForRestart(aptxOn);
                if (aptxOn && !prepOk) {
                    runOnUiThread(() -> {
                        if (!isUiDead()) {
                            Toast.makeText(getApplicationContext(),
                                    R.string.toast_aptx_fail, Toast.LENGTH_LONG).show();
                        }
                    });
                }
                String script = PatchedAppRestarter.buildZygoteRestartScript(
                        PENDING_ZYGOTE_KEY, PENDING_RESTART_KEY, APPLIED_AT_KEY,
                        System.currentTimeMillis());
                ok = ShellExec.runSu(script) == 0;
            } catch (Throwable ignored) {
            }
            if (ok) {
                if (onStarted != null) runOnUiThread(() -> {
                    if (!isUiDead()) onStarted.run();
                });
            } else {
                runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(), R.string.toast_soft_reboot_fail,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private volatile boolean mRestartPending;

    void markRestartPending() {
        runOnUiThread(() -> {
            mRestartPending = true;
            updateRestartFabVisibility(true);
        });
    }

    void clearRestartPending() {
        mRestartPending = false;
    }

    void restartSystemUiNow() {
        Toast.makeText(getApplicationContext(), R.string.toast_restarting_systemui, Toast.LENGTH_SHORT).show();
        clearRestartPending();
        if (mRestartFab != null) mRestartFab.setVisibility(View.GONE);
        sRootExecutor.execute(() -> {
            try {
                Settings.Global.putLong(getContentResolver(),
                        GLOBAL_PREFIX + "cmd_restart_systemui", System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
            try {
                Thread.sleep(400L);
                ShellExec.runSu("killall com.android.systemui 2>/dev/null || pkill -x com.android.systemui 2>/dev/null");
            } catch (Throwable ignored) {
            }
        });
    }

    void fixSoftRebootPerfNow() {
        fixSoftRebootPerfNow(null);
    }

    void fixSoftRebootPerfNow(Runnable onAfter) {
        sRootExecutor.execute(() -> {
            boolean ok = SoftRebootPerfFix.healNow();
            runOnUiThread(() -> {
                if (!isUiDead()) {
                    Toast.makeText(getApplicationContext(),
                            ok ? R.string.toast_soft_reboot_perf_fix_ok
                                    : R.string.toast_soft_reboot_perf_fix_fail,
                            Toast.LENGTH_LONG).show();
                    if (ok && onAfter != null) onAfter.run();
                }
            });
        });
    }

    void applyVolumeSteps(int steps) {
        int stepIndex = AudioTweaksPolicy.stepIndexForVolumeSteps(steps);
        try {
            Settings.System.putInt(getContentResolver(),
                    AudioTweaksPolicy.SETTING_MEDIA_VOLUME_STEP_INDEX, stepIndex);
        } catch (Throwable ignored) {
        }
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                Method m = am.getClass().getMethod("semSetAudioServiceConfig", String.class);
                m.invoke(am, AudioTweaksPolicy.audioServiceConfigParam(steps));
            }
        } catch (Throwable ignored) {
        }
    }

    void restartPatchedAppsNow(PatchedAppRestarter.Plan plan) {
        if (plan == null || plan.totalCount() == 0) return;
        Toast.makeText(getApplicationContext(),
                getString(R.string.toast_restarting_patched_apps, plan.totalCount()),
                Toast.LENGTH_SHORT).show();
        sRootExecutor.execute(() -> {
            boolean ok = false;
            try {
                ok = ShellExec.runSu(PatchedAppRestarter.buildRootShellScript(plan)) == 0;
            } catch (Throwable ignored) {
            }
            if (ok) {
                try {
                    Settings.Global.putLong(getContentResolver(), APPLIED_AT_KEY,
                            System.currentTimeMillis());
                    Settings.Global.putString(getContentResolver(), PENDING_RESTART_KEY, "");
                } catch (Throwable ignored) {
                }
                runOnUiThread(() -> {
                    if (isUiDead()) return;
                    clearRestartPending();
                    Toast.makeText(getApplicationContext(),
                            getString(R.string.toast_restart_patched_apps_ok, plan.totalCount()),
                            Toast.LENGTH_SHORT).show();
                    if (plan.restartSystemUi) {
                        restartSystemUiNow();
                    } else {
                        refreshRestartFab();
                    }
                });
            } else if (shizukuReady()) {
                runWithGrantService(remote -> {
                    boolean shizukuOk = false;
                    try {
                        String[] forceStop = plan.forceStopPackages.toArray(new String[0]);
                        String[] serviceKill = plan.serviceKillPackages.toArray(new String[0]);
                        shizukuOk = remote.restartPatchedApps(forceStop, serviceKill) == 0;
                    } catch (Throwable ignored) {
                    }
                    if (shizukuOk) {
                        try {
                            Settings.Global.putLong(getContentResolver(), APPLIED_AT_KEY,
                                    System.currentTimeMillis());
                            Settings.Global.putString(getContentResolver(), PENDING_RESTART_KEY, "");
                        } catch (Throwable ignored) {
                        }
                    }
                    final boolean result = shizukuOk;
                    runOnUiThread(() -> {
                        if (isUiDead()) return;
                        if (result) {
                            clearRestartPending();
                            Toast.makeText(getApplicationContext(),
                                    getString(R.string.toast_restart_patched_apps_ok, plan.totalCount()),
                                    Toast.LENGTH_SHORT).show();
                            if (plan.restartSystemUi) {
                                restartSystemUiNow();
                            } else {
                                refreshRestartFab();
                            }
                        } else {
                            Toast.makeText(getApplicationContext(),
                                    R.string.toast_restart_patched_apps_fail, Toast.LENGTH_LONG).show();
                        }
                    });
                }, () -> runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(),
                                R.string.toast_restart_patched_apps_fail, Toast.LENGTH_LONG).show();
                    }
                }));
            } else {
                runOnUiThread(() -> {
                    if (!isUiDead()) {
                        Toast.makeText(getApplicationContext(),
                                R.string.toast_restart_patched_apps_fail, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    boolean mirrorToGlobal(String key, boolean value) {
        return mirrorToGlobal(key, value, true);
    }

    boolean mirrorToGlobal(String key, boolean value, boolean triggerRestart) {
        try {
            int before = Settings.Global.getInt(getContentResolver(), GLOBAL_PREFIX + key,
                    Integer.MIN_VALUE);
            if (before == (value ? 1 : 0)) return true;
            if (!SettingsMirror.putBoolean(this, key, value)) {
                warnMirrorFailure();
                return false;
            }
            if (triggerRestart && before != Integer.MIN_VALUE) noteRestartTargets(key);
            return true;
        } catch (Throwable t) {
            warnMirrorFailure();
            return false;
        }
    }

    boolean mirrorIntToGlobal(String key, int value) {
        return mirrorIntToGlobal(key, value, true);
    }

    boolean mirrorIntToGlobal(String key, int value, boolean triggerRestart) {
        try {
            int before = Settings.Global.getInt(getContentResolver(), GLOBAL_PREFIX + key,
                    Integer.MIN_VALUE);
            if (before == value) return true;
            if (!SettingsMirror.putInt(this, key, value)) {
                warnMirrorFailure();
                return false;
            }
            if (triggerRestart && before != Integer.MIN_VALUE) noteRestartTargets(key);
            return true;
        } catch (Throwable t) {
            warnMirrorFailure();
            return false;
        }
    }

    boolean mirrorStringToGlobal(String key, String value) {
        return mirrorStringToGlobal(key, value, true);
    }

    boolean mirrorStringToGlobal(String key, String value, boolean triggerRestart) {
        try {
            String before = Settings.Global.getString(getContentResolver(), GLOBAL_PREFIX + key);
            if (value == null ? before == null : value.equals(before)) return true;
            if (!SettingsMirror.putString(this, key, value)) {
                warnMirrorFailure();
                return false;
            }
            if (triggerRestart && before != null) noteRestartTargets(key);
            return true;
        } catch (Throwable t) {
            warnMirrorFailure();
            return false;
        }
    }

    private void syncAllPrefsToGlobal() {
        for (String key : ALL_KEYS) {
            try {
                mirrorToGlobal(key, mPrefs.getBoolean(key, defaultFor(key)), false);
            } catch (Throwable ignored) {
            }
        }
        for (String key : ALL_INT_KEYS) {
            try {
                mirrorIntToGlobal(key, mPrefs.getInt(key, defaultIntFor(key)), false);
            } catch (Throwable ignored) {
            }
        }
        for (String key : ALL_STRING_KEYS) {
            try {
                mirrorStringToGlobal(key, mPrefs.getString(key, defaultStringFor(key)), false);
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean defaultFor(String key) {
        if (KEY_CAMERA_SKIP_POSTPROC.equals(key)
                || KEY_CAMERA_AGGRESSIVE_SKIP.equals(key)
                || KEY_CAMERA_PRO_200MP.equals(key)
                || KEY_CAMERA_MOTION_PHOTO_EXTRAS.equals(key)
                || KEY_CAMERA_IMAGE_TUNING.equals(key)
                || KEY_CAMERA_PROP_AI_DENOISER_BYPASS.equals(key)
                || KEY_CAMERA_PROP_ATC_BYPASS.equals(key)
                || KEY_CAMERA_PROP_DATC_BYPASS.equals(key)
                || KEY_CAMERA_PROP_TONE_BYPASS.equals(key)
                || KEY_CAMERA_PROP_LOCALTM_AI_OFF.equals(key)
                || KEY_CAMERA_PROP_PERSONAL_AIS_OFF.equals(key)
                || KEY_CAMERA_PROP_AI_STRENGTH_ZERO.equals(key)
                || KEY_GALAXY_STORE_NO_ADS.equals(key)
                || KEY_QUICKSHARE_TAP_TO_SHARE.equals(key)
                || KEY_SYSTEM_BLOCK_AUTO_UPDATE.equals(key)
                || KEY_TELEPHONY_THIRD_PARTY_CALL_LOGS.equals(key)
                || KEY_MYFILES_CLOUD_SUMMARY.equals(key)
                || KEY_NOTI_HIGHLIGHTS_SUMMARY.equals(key)
                || KEY_NOTI_PRIORITY.equals(key)
                || KEY_ADB_VPN.equals(key)
                || KEY_AA_ALLOW_ALL_APPS.equals(key)
                || KEY_AA_UNLOCK_KEYBOARD.equals(key)
                || KEY_AA_BYPASS_RESTRICTIONS.equals(key)
                || KEY_APTX_HD.equals(key)
                || KEY_WIFI_HOTSPOT_6GHZ.equals(key)
                || KEY_NETWORK_MODE_UNLOCK.equals(key)
                || KEY_SYSTEM_GBOARD_RAMBLER.equals(key)
                || KEY_GBOARD_WRITING_TOOLS.equals(key)
                || KEY_GBOARD_AMOLED_DARK.equals(key)
                || KEY_GBOARD_BACKUP_RESTORE.equals(key)
                || KEY_GBOARD_CLEAN_CLIPBOARD_LINKS.equals(key)
                || KEY_GBOARD_EMOJI_PALETTE_V2.equals(key)
                || KEY_GBOARD_QUICK_MAGIC_EMOJI.equals(key)
                || KEY_GBOARD_OCR.equals(key)
                || KEY_GBOARD_EXTENDED_CLIPBOARD.equals(key)
                || KEY_PHOTOS_PIXEL_XL_SPOOF.equals(key)
                || KEY_MAPS_HIGH_REFRESH_RATE.equals(key)
                || KEY_MAPS_BLACK_THEME.equals(key)
                || KEY_MAPS_REMOVE_TELEMETRY.equals(key)
                || KEY_MAPS_ENABLE_SPEEDOMETER.equals(key)
                || KEY_MAPS_FORCE_ZOOM_BUTTONS.equals(key)
                || KEY_MAPS_HIDE_ADS.equals(key)
                || KEY_MAPS_POWER_SAVING_MODE.equals(key)
                || KEY_DISCOVER_HIDE_ADS.equals(key)
                || KEY_LAUNCHER_FINDER_ENTER_FIRST.equals(key)
                || KEY_SB_ONE_CONN_ICON.equals(key)
                || KEY_SB_BACK_BUTTON.equals(key)
                || KEY_SB_NET_SPEED.equals(key)
                || KEY_SB_DOUBLE_TAP_SLEEP.equals(key)
                || KEY_SB_HIDE_BATTERY_PCT.equals(key)
                || KEY_NOTIF_AUTO_EXPAND.equals(key)
                || KEY_NOTIF_GROUPS_ONE_TAP.equals(key)
                || KEY_SYSTEM_SAMSUNG_WALLET_CSC.equals(key)
                || KEY_APPLOCK_ENABLED.equals(key)
                || KEY_DISPLAY_ONEHAND_BLACK_BG.equals(key)
                || KEY_BATTERY_PD_BYPASS.equals(key)
                || KEY_BATTERY_FORCE_DOZE.equals(key)
                || KEY_SYSTEM_VULKAN_RENDERER.equals(key)
                || KEY_SYSTEM_DUAL_MESSENGER_ALL_APPS.equals(key)
                || KEY_SYSTEM_EXTENDED_POWER_MENU.equals(key)
                || KEY_SYSTEM_APP_LANGUAGE_ALL_APPS.equals(key)
                || KEY_BATTERY_NO_WAKE_ON_CHARGE.equals(key)
                || KEY_SHADE_LAG_FIX.equals(key)
                || KEY_SYSTEM_SETTINGS_HOME_ROW.equals(key)
                || KEY_SETTINGS_SEARCH_AI.equals(key)
                || KEY_SYSTEM_DISABLE_OTA_UPDATES.equals(key)
                || KEY_APPLOCK_HIDE_RECENTS.equals(key)
                || KEY_BATTERY_NO_LOW_LIMIT.equals(key)
                || KEY_SYSTEM_DISABLE_SAFE_VOLUME.equals(key)
                || KEY_SYSTEM_ALLOW_APK_DOWNGRADE.equals(key)
                || KEY_LOCKSCREEN_SOFT_REBOOT_BIOMETRICS.equals(key)
                || KEY_CAMERA_24FPS.equals(key)
                || KEY_CAMERA_ULTRAWIDE_FLASH.equals(key)
                || KEY_CAMERA_VIDEO_ZOOM_ROCKER.equals(key)
                || KEY_LOCKSCREEN_AOD_CLOCK.equals(key)
                || KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER.equals(key)
                || KEY_SYSTEM_DISABLE_AUTO_MEMORY_CLEANING.equals(key)
                || KEY_PAUSE_POINT_ENABLED.equals(key)) {
            return false;
        }
        return true;
    }

    private static int defaultIntFor(String key) {
        if (KEY_SB_EDGE_DP.equals(key)) return 4;
        if (KEY_SB_ITEM_SPACING.equals(key)) return -1;
        if (KEY_SB_TAP_VIBRATE_STRENGTH.equals(key)) return 1;
        if (KEY_SB_PILL_WIDTH.equals(key)) return -1;
        if (KEY_SB_HEIGHT_DP.equals(key)) return -1;
        if (KEY_APPLOCK_TIMEOUT_MINUTES.equals(key)) return AppLockPolicy.DEFAULT_TIMEOUT_MINUTES;
        if (KEY_SYSTEM_VOLUME_STEPS.equals(key)) return AudioTweaksPolicy.DEFAULT_STEP_INDEX;
        if (KEY_MAPS_SPEEDING_CHIME.equals(key)) return GoogleMapsHooks.CHIME_OFF;
        if (KEY_PAUSE_POINT_SECONDS.equals(key)) return PausePointPolicy.DEFAULT_SECONDS;
        if (KEY_PAUSE_POINT_COOLDOWN_MINUTES.equals(key)) return PausePointPolicy.DEFAULT_COOLDOWN_MINUTES;
        if (KEY_PAUSE_POINT_PHOTO_MODE.equals(key)) return PausePointPolicy.PHOTO_MODE_NONE;
        if (KEY_CAMERA_NOISE_REDUCTION_MODE.equals(key)
                || KEY_CAMERA_AI_DENOISER.equals(key)) return CameraImageTuning.STOCK;
        if (KEY_CAMERA_SHARPNESS_STRENGTH.equals(key)
                || KEY_CAMERA_LTM_DYNAMIC_CONTRAST.equals(key)
                || KEY_CAMERA_LTM_DARK_BOOST.equals(key)
                || KEY_CAMERA_LTM_BRIGHT_SUPPRESS.equals(key)) {
            return CameraImageTuning.DEFAULT_PERCENT;
        }
        if (KEY_CAMERA_COLOR_INTENSITY.equals(key)) return CameraImageTuning.DEFAULT_INTENSITY;
        if (KEY_CAMERA_GAMMA_SCALE.equals(key) || KEY_CAMERA_ASF_SCALE.equals(key) || KEY_CAMERA_ANR_SCALE.equals(key)) return ChromatixGamma.DEFAULT_PERCENT;
        return 0;
    }

    private static String defaultStringFor(String key) {
        if (SummaryBackend.PREF.equals(key)) return SummaryBackend.SAMSUNG;
        if (KEY_SYSTEM_SAMSUNG_WALLET_REGION.equals(key)) return SamsungWalletCscHook.DEFAULT_REGION;
        if (KEY_SYSTEM_DATE_FORMAT.equals(key)) return "";
        if (KEY_SB_HIDDEN_ICONS.equals(key) || KEY_APPLOCK_PACKAGES.equals(key)
                || KEY_PAUSE_POINT_PACKAGES.equals(key)
                || KEY_PAUSE_POINT_WEBSITES.equals(key)
                || KEY_PAUSE_POINT_ALBUM_ID.equals(key)
                || KEY_PAUSE_POINT_ALBUM_NAME.equals(key)
                || KEY_PAUSE_POINT_PERSON_ID.equals(key)
                || KEY_PAUSE_POINT_PERSON_NAME.equals(key)
                || KEY_PAUSE_POINT_MESSAGE.equals(key)
                || KEY_BATTERY_DOZE_EXCLUSIONS.equals(key)
                || KEY_BATTERY_PD_BYPASS_AUTO_APPS.equals(key)
                || SystemNotifFilterPolicy.PREF_TYPES.equals(key)
                || KEY_SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES.equals(key)) return "";
        return StatusBarActions.ACTION_NONE;
    }

    public static Set<String> exportableBooleanKeys() {
        Set<String> keys = new LinkedHashSet<>(Arrays.asList(ALL_KEYS));
        keys.add(KEY_AUTO_UPDATE);
        return keys;
    }

    public static Set<String> exportableIntKeys() {
        Set<String> keys = new LinkedHashSet<>(Arrays.asList(ALL_INT_KEYS));
        keys.addAll(Arrays.asList(LOCAL_INT_KEYS));
        return keys;
    }

    public static Set<String> exportableStringKeys() {
        Set<String> keys = new LinkedHashSet<>(Arrays.asList(ALL_STRING_KEYS));
        keys.addAll(Arrays.asList(LOCAL_STRING_KEYS));
        return keys;
    }

    // ------------------------------------------------------------------ SESL9 PreferenceFragmentCompat

    public static class SettingsFragment extends PreferenceFragmentCompat {

        private Preference mBattLevelRow;
        private Preference mBattStatusRow;
        private Preference mBattSourceRow;
        private Preference mBattRemainingRow;
        private Preference mBattHealthRow;
        private Preference mBattTempRow;
        private Preference mBattVoltageRow;
        private Preference mBattCurrentRow;
        private Preference mBattPowerRow;
        private Preference mBattChargeRow;
        private Preference mBattTechRow;
        private Preference mBattProtectRow;
        private boolean mBatteryReceiverRegistered;

        private Preference mScreenModeRow;
        private Preference mScreenTimeoutRow;
        private Preference mActionTimeoutRow;
        private Preference mLockscreenWidgetRowsRow;
        private Preference mSbEdgeSpaceRow;
        private Preference mSbItemSpacingRow;
        private Preference mSbMaxNotifRow;
        private Preference mSbPillWidthRow;
        private Preference mSbHeightRow;
        private Preference mSbHiddenIconsRow;
        private Preference mSbNetSpeedModeRow;
        private SwitchPreferenceCompat mSbNetSpeedAutoHideSwitch;
        private Preference mSummaryBackendRow;
        private Preference mLocalModelRow;
        private Preference mWalletRegionRow;
        private SwitchPreferenceCompat mAppLockSwitch;
        private SwitchPreferenceCompat mAppLockHideRecentsSwitch;
        private Preference mAppLockAppsRow;
        private Preference mAppLockModeRow;
        private SwitchPreferenceCompat mPdBypassSwitch;
        private Preference mPdBypassAutoAppsRow;
        private Preference mChargeLimitRow;
        private Preference mPsmRateRow;
        private Preference mDozeExclusionsRow;
        private Preference mHideSystemNotifRow;
        private Preference mVolumeStepsRow;
        private Preference mPerfHalDiagRow;
        private Preference mBlockAutoUpdateAppsRow;
        private Preference mDateFormatRow;
        private Preference mAdbAddressRow;
        private Preference mHeroPref;
        private PreferenceScreen mRootScreen;
        private PreferenceScreen mConnectionsScreen, mAiScreen, mAiApiScreen;
        private PreferenceScreen mConnCallsSubScreen, mConnAdbSubScreen, mAndroidAutoSubScreen;
        private PreferenceScreen mNotificationsScreen, mStatusBarScreen;
        private PreferenceScreen mStatusBarSubScreen, mStatusTapsSubScreen;
        private PreferenceScreen mDisplayScreen, mBatteryScreen;
        private PreferenceScreen mLockScreenScreen, mCameraScreen;
        private PreferenceScreen mCamVideoSubScreen, mCamPhotoSubScreen, mCamImageTuningSubScreen,
                mCamImageAdvancedSubScreen, mRecentsScreen;
        private SwitchPreferenceCompat mCamImageTuningSwitch;
        private PreferenceScreen mAppLockScreen, mPausePointScreen;
        private Preference mPauseAppsRow, mPauseWebsitesRow, mPauseSecondsRow, mPauseCooldownRow;
        private Preference mPauseUsagePermRow;
        private Preference mPausePhotoModeRow, mPauseAlbumRow, mPausePersonRow, mPausePickedRow, mPauseMessageRow;
        private int mPendingMediaPermAction;
        private ActivityResultLauncher<Intent> mPausePhotosPickerLauncher;
        private ActivityResultLauncher<String[]> mMediaPermLauncher;
        private static final String STATE_MEDIA_PERM_ACTION = "s23enh_media_perm_action";
        private PreferenceScreen mAdvancedScreen, mBackupScreen;
        private PreferenceScreen mAdvSystemSubScreen, mGboardSubScreen, mPhotosSubScreen,
                mMapsSubScreen, mDiscoverSubScreen;
        private PreferenceScreen mUpdateScreen, mDeviceScreen;
        private final ArrayDeque<PreferenceScreen> mNavStack = new ArrayDeque<>();
        private final Map<PreferenceScreen, Parcelable> mScrollStates = new IdentityHashMap<>();
        private final Map<PreferenceScreen, Boolean> mAppBarExpandedStates = new IdentityHashMap<>();
        private boolean mImportAuthenticated;
        private Preference mSbVibrateStrengthRow;
        private Preference mAdbTcpRow;
        private OnBackPressedCallback mBackCallback;
        private static final String STATE_NAV_STACK = "s23enh_nav_stack";
        private static final String STATE_IMPORT_AUTHED = "s23enh_import_authed";

        void syncSwitchChecked(String key, boolean checked) {
            Preference pref = findPreference(key);
            if (pref instanceof SwitchPreferenceCompat) {
                ((SwitchPreferenceCompat) pref).setChecked(checked);
            }
        }

        private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                    updateBattery(intent);
                }
            }
        };

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            Context ctx = requireContext();
            getPreferenceManager().setSharedPreferencesName(PREF_NAME);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
            mRootScreen = screen;
            setPreferenceScreen(screen);

            mBackCallback = new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    if (!mNavStack.isEmpty()) {
                        popScreen();
                    }
                }
            };
            requireActivity().getOnBackPressedDispatcher().addCallback(this, mBackCallback);

            // Card 0: Hero module status card (matches Samsung Account header card)
            PreferenceCategory heroGroup = groupCard(screen, ctx);
            mHeroPref = new Preference(ctx);
            mHeroPref.setLayoutResource(R.layout.pref_oneui_hero);
            mHeroPref.setPersistent(false);
            mHeroPref.setIconSpaceReserved(false);
            mHeroPref.setTitle(R.string.app_name);
            refreshHeroSummary(ctx);
            mHeroPref.setOnPreferenceClickListener(p -> {
                pushScreen(mDeviceScreen);
                return true;
            });
            heroGroup.addPreference(mHeroPref);

            // Card 1: Connections
            PreferenceCategory connGroup = groupCard(screen, ctx);
            mConnectionsScreen = folder(connGroup, ctx,
                    R.string.folder_connections, 0,
                    R.drawable.ic_cat_connections, OneUiCategoryIcon.BLUE);
            PreferenceCategory connSubGroup = groupCard(mConnectionsScreen, ctx);
            mConnCallsSubScreen = folder(connSubGroup, ctx,
                    R.string.sub_system_connectivity, R.string.sub_conn_calls_sum, 0, 0);
            addConnectivityCallsSection(mConnCallsSubScreen, ctx);
            mConnAdbSubScreen = folder(connSubGroup, ctx,
                    R.string.sub_conn_adb, R.string.sub_conn_adb_sum, 0, 0);
            addConnectivityAdbSection(mConnAdbSubScreen, ctx);
            mAndroidAutoSubScreen = folder(connSubGroup, ctx,
                    R.string.sec_android_auto, R.string.sub_android_auto_sum, 0, 0);
            addAndroidAutoSection(mAndroidAutoSubScreen, ctx);

            // Card 2: AI, Notifications, Status bar
            PreferenceCategory aiNotifGroup = groupCard(screen, ctx);
            mAiScreen = folder(aiNotifGroup, ctx,
                    R.string.folder_ai, 0,
                    R.drawable.ic_cat_ai, OneUiCategoryIcon.INDIGO);
            addAiSummarySection(mAiScreen, ctx);
            PreferenceCategory aiApiCard = groupCard(mAiScreen, ctx);
            mAiApiScreen = folder(aiApiCard, ctx,
                    R.string.folder_ai_api, R.string.folder_ai_api_sum, 0, 0);
            AiApiSettings.add(mAiApiScreen, ctx, prefs());

            mNotificationsScreen = folder(aiNotifGroup, ctx,
                    R.string.folder_notifications, 0,
                    R.drawable.ic_cat_notifications, OneUiCategoryIcon.ORANGE);
            addNotificationsSection(mNotificationsScreen, ctx);

            mStatusBarScreen = folder(aiNotifGroup, ctx,
                    R.string.folder_statusbar, 0,
                    R.drawable.ic_cat_statusbar, OneUiCategoryIcon.PURPLE);
            PreferenceCategory statusBarGroup = groupCard(mStatusBarScreen, ctx);
            mStatusBarSubScreen = folder(statusBarGroup, ctx,
                    R.string.sub_notif_statusbar, R.string.sub_notif_statusbar_sum, 0, 0);
            addStatusBarSection(mStatusBarSubScreen, ctx);
            mStatusTapsSubScreen = folder(statusBarGroup, ctx,
                    R.string.sub_notif_gestures, R.string.sub_notif_gestures_sum, 0, 0);
            addStatusBarTapsSection(mStatusTapsSubScreen, ctx);

            // Card 3: Display & Battery (Samsung One UI pairing)
            PreferenceCategory displayBatteryGroup = groupCard(screen, ctx);
            mDisplayScreen = folder(displayBatteryGroup, ctx,
                    R.string.folder_display, 0,
                    R.drawable.ic_sun, OneUiCategoryIcon.LIME);
            addDisplaySection(mDisplayScreen, ctx);

            mBatteryScreen = folder(displayBatteryGroup, ctx,
                    R.string.folder_battery, 0,
                    R.drawable.ic_cat_battery, OneUiCategoryIcon.GREEN);
            addBatterySection(mBatteryScreen, ctx);

            // Card 4: Lock screen, Camera & Recents
            PreferenceCategory lockCameraGroup = groupCard(screen, ctx);
            mLockScreenScreen = folder(lockCameraGroup, ctx,
                    R.string.folder_lockscreen, 0,
                    R.drawable.ic_cat_lockscreen, OneUiCategoryIcon.BLUE);
            addLockScreenSection(mLockScreenScreen, ctx);

            mCameraScreen = folder(lockCameraGroup, ctx,
                    R.string.folder_camera, 0,
                    R.drawable.ic_cat_camera, OneUiCategoryIcon.PINK);
            PreferenceCategory cameraGroup = groupCard(mCameraScreen, ctx);
            mCamVideoSubScreen = folder(cameraGroup, ctx,
                    R.string.sub_camera_video, R.string.sub_camera_video_sum, 0, 0);
            addCameraVideoSection(mCamVideoSubScreen, ctx);
            mCamPhotoSubScreen = folder(cameraGroup, ctx,
                    R.string.sub_camera_photo, R.string.sub_camera_photo_sum, 0, 0);
            addCameraPhotoSection(mCamPhotoSubScreen, ctx);
            mCamImageTuningSubScreen = folder(cameraGroup, ctx,
                    R.string.sub_camera_image_tuning, R.string.sub_camera_image_tuning_sum, 0, 0);
            addCameraImageTuningSection(mCamImageTuningSubScreen, ctx);

            mRecentsScreen = folder(lockCameraGroup, ctx,
                    R.string.folder_recents, 0,
                    R.drawable.ic_cat_recents, OneUiCategoryIcon.SKY);
            addRecentsSection(mRecentsScreen, ctx);

            // Card 5: Security (App Lock)
            PreferenceCategory securityGroup = groupCard(screen, ctx);
            mAppLockScreen = folder(securityGroup, ctx,
                    R.string.folder_applock, 0,
                    R.drawable.ic_cat_security, OneUiCategoryIcon.INDIGO);
            addAppLockSection(mAppLockScreen, ctx);
            mPausePointScreen = folder(securityGroup, ctx,
                    R.string.folder_pause_point, 0,
                    R.drawable.ic_cat_security, OneUiCategoryIcon.TEAL);
            addPausePointSection(mPausePointScreen, ctx);

            // Card 6: Advanced features & Backup / restarts
            PreferenceCategory advancedGroup = groupCard(screen, ctx);
            mAdvancedScreen = folder(advancedGroup, ctx,
                    R.string.folder_advanced, 0,
                    R.drawable.ic_cat_system, OneUiCategoryIcon.AMBER);
            PreferenceCategory advSubGroup = groupCard(mAdvancedScreen, ctx);
            mAdvSystemSubScreen = folder(advSubGroup, ctx,
                    R.string.sub_system_tweaks, R.string.sub_adv_system_sum, 0, 0);
            addSystemTweaksSection(mAdvSystemSubScreen, ctx);
            mGboardSubScreen = folder(advSubGroup, ctx,
                    R.string.sec_gboard, R.string.sub_gboard_sum, 0, 0);
            addGboardSection(mGboardSubScreen, ctx);
            mPhotosSubScreen = folder(advSubGroup, ctx,
                    R.string.sec_google_photos, R.string.sub_google_photos_sum, 0, 0);
            addGooglePhotosSection(mPhotosSubScreen, ctx);
            mMapsSubScreen = folder(advSubGroup, ctx,
                    R.string.sec_google_maps, R.string.sub_google_maps_sum, 0, 0);
            addGoogleMapsSection(mMapsSubScreen, ctx);
            mDiscoverSubScreen = folder(advSubGroup, ctx,
                    R.string.sec_google_discover, R.string.sub_google_discover_sum, 0, 0);
            addGoogleDiscoverSection(mDiscoverSubScreen, ctx);

            mBackupScreen = folder(advancedGroup, ctx,
                    R.string.folder_backup, 0,
                    R.drawable.ic_cat_backup, OneUiCategoryIcon.TEAL);
            addRestartAndBackupSection(mBackupScreen, ctx);

            // Card 7: Software update & About module (Samsung One UI bottom card)
            PreferenceCategory bottomGroup = groupCard(screen, ctx);
            mUpdateScreen = folder(bottomGroup, ctx,
                    R.string.folder_update, 0,
                    R.drawable.ic_cat_update, OneUiCategoryIcon.BLUE);
            addUpdateSection(mUpdateScreen, ctx);

            mDeviceScreen = folder(bottomGroup, ctx,
                    R.string.folder_device, 0,
                    R.drawable.ic_cat_device, OneUiCategoryIcon.SLATE);
            addDeviceSection(mDeviceScreen, ctx);

            mExportLauncher = registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("application/json"), this::exportSettings);
            mImportLauncher = registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(), this::importSettings);
            mPausePhotosPickerLauncher = registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(), result -> {
                        if (result == null || result.getResultCode() != android.app.Activity.RESULT_OK
                                || result.getData() == null) return;
                        List<Uri> uris = extractPickedImageUris(result.getData());
                        if (uris.isEmpty()) return;
                        MainActivity act = host();
                        Context appCtx = act.getApplicationContext();
                        sBgExecutor.execute(() -> {
                            int saved = PausePointPhotos.importPickedUris(appCtx, uris);
                            act.runOnUiThread(() -> {
                                if (!isAdded() || act.isUiDead()) return;
                                if (saved > 0) {
                                    prefs().edit().putInt(KEY_PAUSE_POINT_PHOTO_MODE,
                                            PausePointPolicy.PHOTO_MODE_PICKED).apply();
                                    syncPausePointSummaries();
                                    toast(getString(R.string.pause_point_picked_saved, saved));
                                }
                            });
                        });
                    });
            mMediaPermLauncher = registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(), results -> {
                        boolean granted = false;
                        if (results != null) {
                            for (Boolean b : results.values()) {
                                if (Boolean.TRUE.equals(b)) {
                                    granted = true;
                                    break;
                                }
                            }
                        }
                        if (granted) {
                            if (mPendingMediaPermAction == 1) {
                                showPausePointPersonPicker();
                            } else {
                                showPausePointAlbumPicker();
                            }
                        } else if (isAdded()) {
                            toast(getString(R.string.pause_point_perm_denied));
                        }
                    });

            Bundle args = getArguments();
            String extraFolder = args != null ? args.getString(EXTRA_FOLDER) : null;
            if (extraFolder != null) {
                applyFolder(extraFolder);
            } else if (savedInstanceState != null) {
                mImportAuthenticated = savedInstanceState.getBoolean(STATE_IMPORT_AUTHED, false);
                mPendingMediaPermAction = savedInstanceState.getInt(STATE_MEDIA_PERM_ACTION, 0);
                restoreNavStack(savedInstanceState.getStringArrayList(STATE_NAV_STACK));
            }
        }

        @Override
        public void onSaveInstanceState(Bundle outState) {
            super.onSaveInstanceState(outState);
            outState.putBoolean(STATE_IMPORT_AUTHED, mImportAuthenticated);
            outState.putInt(STATE_MEDIA_PERM_ACTION, mPendingMediaPermAction);
            ArrayList<String> stackKeys = new ArrayList<>();
            PreferenceScreen current = getPreferenceScreen();
            if (current != null && current != mRootScreen) {
                String k = keyForScreen(current);
                if (k != null) stackKeys.add(k);
            }
            for (PreferenceScreen s : mNavStack) {
                String k = keyForScreen(s);
                if (k != null && !"root".equals(k)) stackKeys.add(k);
            }
            outState.putStringArrayList(STATE_NAV_STACK, stackKeys);
        }

        private void restoreNavStack(List<String> keys) {
            if (keys == null || keys.isEmpty()) return;
            mNavStack.clear();
            List<PreferenceScreen> screens = new ArrayList<>();
            for (String k : keys) {
                PreferenceScreen s = screenForKey(k);
                if (s != null && s != mRootScreen) screens.add(s);
            }
            if (screens.isEmpty()) return;
            PreferenceScreen top = screens.get(0);
            for (int i = screens.size() - 1; i >= 1; i--) {
                mNavStack.push(screens.get(i));
            }
            mNavStack.push(mRootScreen);
            setPreferenceScreen(top);
            CharSequence title = top.getTitle();
            host().updateHeader(title != null ? title : getString(R.string.app_name), true, false);
            if (mBackCallback != null) mBackCallback.setEnabled(true);
            if (top == mConnAdbSubScreen) syncAdbAddressSummary();
        }

        private String keyForScreen(PreferenceScreen s) {
            if (s == null || s == mRootScreen) return "root";
            if (s == mConnectionsScreen) return "connections";
            if (s == mConnCallsSubScreen) return "connections_calls";
            if (s == mConnAdbSubScreen) return "connections_adb";
            if (s == mAndroidAutoSubScreen) return "android_auto";
            if (s == mAiScreen) return "ai";
            if (s == mAiApiScreen) return "ai_api";
            if (s == mNotificationsScreen) return "notifications";
            if (s == mStatusBarScreen) return "statusbar";
            if (s == mStatusBarSubScreen) return "statusbar_sub";
            if (s == mStatusTapsSubScreen) return "statusbar_taps";
            if (s == mDisplayScreen) return "display";
            if (s == mBatteryScreen) return "battery";
            if (s == mLockScreenScreen) return "lockscreen";
            if (s == mCameraScreen) return "camera";
            if (s == mCamVideoSubScreen) return "camera_video";
            if (s == mCamPhotoSubScreen) return "camera_photo";
            if (s == mCamImageTuningSubScreen) return "camera_tuning";
            if (s == mCamImageAdvancedSubScreen) return "camera_tuning_advanced";
            if (s == mRecentsScreen) return "recents";
            if (s == mAppLockScreen) return "applock";
            if (s == mPausePointScreen) return "pause_point";
            if (s == mAdvancedScreen) return "advanced";
            if (s == mAdvSystemSubScreen) return "advanced_system";
            if (s == mGboardSubScreen) return "gboard";
            if (s == mPhotosSubScreen) return "photos";
            if (s == mMapsSubScreen) return "maps";
            if (s == mDiscoverSubScreen) return "discover";
            if (s == mBackupScreen) return "backup";
            if (s == mUpdateScreen) return "update";
            if (s == mDeviceScreen) return "device";
            return null;
        }

        private PreferenceScreen screenForKey(String k) {
            if (k == null) return null;
            if ("connections".equals(k)) return mConnectionsScreen;
            if ("connections_calls".equals(k)) return mConnCallsSubScreen;
            if ("connections_adb".equals(k)) return mConnAdbSubScreen;
            if ("android_auto".equals(k)) return mAndroidAutoSubScreen;
            if ("ai".equals(k)) return mAiScreen;
            if ("ai_api".equals(k)) return mAiApiScreen;
            if ("notifications".equals(k)) return mNotificationsScreen;
            if ("statusbar".equals(k)) return mStatusBarScreen;
            if ("statusbar_sub".equals(k)) return mStatusBarSubScreen;
            if ("statusbar_taps".equals(k)) return mStatusTapsSubScreen;
            if ("display".equals(k)) return mDisplayScreen;
            if ("battery".equals(k)) return mBatteryScreen;
            if ("lockscreen".equals(k)) return mLockScreenScreen;
            if ("camera".equals(k)) return mCameraScreen;
            if ("camera_video".equals(k)) return mCamVideoSubScreen;
            if ("camera_photo".equals(k)) return mCamPhotoSubScreen;
            if ("camera_tuning".equals(k)) return mCamImageTuningSubScreen;
            if ("camera_tuning_advanced".equals(k)) return mCamImageAdvancedSubScreen;
            if ("recents".equals(k)) return mRecentsScreen;
            if ("applock".equals(k)) return mAppLockScreen;
            if ("pause_point".equals(k)) return mPausePointScreen;
            if ("advanced".equals(k)) return mAdvancedScreen;
            if ("advanced_system".equals(k)) return mAdvSystemSubScreen;
            if ("gboard".equals(k)) return mGboardSubScreen;
            if ("photos".equals(k)) return mPhotosSubScreen;
            if ("maps".equals(k)) return mMapsSubScreen;
            if ("discover".equals(k)) return mDiscoverSubScreen;
            if ("backup".equals(k)) return mBackupScreen;
            if ("update".equals(k)) return mUpdateScreen;
            if ("device".equals(k)) return mDeviceScreen;
            return null;
        }

        /** Open a settings folder by key (used by Quick Settings tile long-press / notifications). */
        void applyFolder(String key) {
            if (key == null) return;
            mNavStack.clear();
            setPreferenceScreen(mRootScreen);
            if ("ai_api".equals(key) && mAiScreen != null && mAiApiScreen != null) {
                mNavStack.push(mRootScreen);
                mNavStack.push(mAiScreen);
                setPreferenceScreen(mAiApiScreen);
                host().updateHeader(mAiApiScreen.getTitle(), true);
                if (mBackCallback != null) mBackCallback.setEnabled(true);
                return;
            }
            PreferenceScreen target;
            if (MainActivity.FOLDER_DISPLAY.equals(key)) target = mDisplayScreen;
            else if (MainActivity.FOLDER_BATTERY.equals(key)) target = mBatteryScreen;
            else if ("applock".equals(key)) target = mAppLockScreen;
            else if ("pause_point".equals(key)) target = mPausePointScreen;
            else if ("ai".equals(key)) target = mAiScreen;
            else if ("device".equals(key)) target = mDeviceScreen;
            else if ("camera".equals(key)) target = mCameraScreen;
            else if ("notifications".equals(key)) target = mNotificationsScreen;
            else if ("connections".equals(key)) target = mConnectionsScreen;
            else if ("statusbar".equals(key)) target = mStatusBarScreen;
            else if ("lockscreen".equals(key)) target = mLockScreenScreen;
            else if ("recents".equals(key)) target = mRecentsScreen;
            else if ("backup".equals(key)) target = mBackupScreen;
            else if ("update".equals(key)) target = mUpdateScreen;
            else if (MainActivity.FOLDER_SYSTEM.equals(key) || "advanced".equals(key)) target = mAdvancedScreen;
            else target = null;
            if (target != null) pushScreen(target);
            if (mBackCallback != null) mBackCallback.setEnabled(!mNavStack.isEmpty());
        }

        private ActivityResultLauncher<String> mExportLauncher;
        private ActivityResultLauncher<String[]> mImportLauncher;

        private void addBackupSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_backup);
            Preference export = actionPref(cat, ctx, R.string.title_export_settings);
            export.setSummary(R.string.desc_export_settings);
            export.setOnPreferenceClickListener(p -> {
                if (mExportLauncher != null) mExportLauncher.launch("s23enhancer-settings.json");
                return true;
            });
            Preference importPref = actionPref(cat, ctx, R.string.title_import_settings);
            importPref.setSummary(R.string.desc_import_settings);
            importPref.setOnPreferenceClickListener(p -> {
                if (!host().hasWriteSecureSettings()) {
                    host().showPermissionDialog();
                    return true;
                }
                if (prefs().getBoolean(KEY_APPLOCK_ENABLED, false)
                        && AppLockActivity.canAuthenticateDevice(host())) {
                    authenticateForAppLockSettings(() -> {
                        mImportAuthenticated = true;
                        if (mImportLauncher != null) {
                            mImportLauncher.launch(new String[]{"application/json"});
                        }
                    });
                } else {
                    mImportAuthenticated = true;
                    if (mImportLauncher != null) {
                        mImportLauncher.launch(new String[]{"application/json"});
                    }
                }
                return true;
            });
        }

        private void exportSettings(Uri uri) {
            if (uri == null || getActivity() == null) return;
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            SharedPreferences sp = prefs();
            final String payload;
            try {
                JSONObject out = new JSONObject();
                for (String key : exportableBooleanKeys()) {
                    out.put(key, sp.getBoolean(key, defaultFor(key)));
                }
                for (String key : exportableIntKeys()) {
                    out.put(key, sp.getInt(key, defaultIntFor(key)));
                }
                for (String key : ALL_STRING_KEYS) {
                    out.put(key, sp.getString(key, defaultStringFor(key)));
                }
                for (String key : LOCAL_STRING_KEYS) {
                    if (sp.contains(key)) {
                        out.put(key, sp.getString(key, ""));
                    }
                }
                payload = out.toString(2);
            } catch (Throwable t) {
                toast(getString(R.string.toast_settings_io_failed));
                return;
            }
            sBgExecutor.execute(() -> {
                boolean ok = false;
                try (OutputStream os = appCtx.getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new IllegalStateException("no stream");
                    os.write(payload.getBytes(StandardCharsets.UTF_8));
                    ok = true;
                } catch (Throwable ignored) {
                }
                final boolean success = ok;
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    toast(getString(success
                            ? R.string.toast_settings_exported
                            : R.string.toast_settings_io_failed));
                });
            });
        }

        private void importSettings(Uri uri) {
            boolean authed = mImportAuthenticated;
            mImportAuthenticated = false;
            if (uri == null || getActivity() == null) return;
            MainActivity activity = host();
            if (!activity.hasWriteSecureSettings()) {
                activity.showPermissionDialog();
                return;
            }
            if (prefs().getBoolean(KEY_APPLOCK_ENABLED, false)
                    && AppLockActivity.canAuthenticateDevice(activity) && !authed) {
                return;
            }
            Context appCtx = activity.getApplicationContext();
            Set<String> booleans = exportableBooleanKeys();
            Set<String> ints = exportableIntKeys();
            Set<String> strings = exportableStringKeys();
            SharedPreferences sp = prefs();
            sBgExecutor.execute(() -> {
                try (InputStream is = appCtx.getContentResolver().openInputStream(uri)) {
                    if (is == null) throw new IllegalStateException("no stream");
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int n;
                    while ((n = is.read(chunk)) > 0) {
                        buf.write(chunk, 0, n);
                        if (buf.size() > SettingsImportValidator.MAX_FILE_SIZE) {
                            throw new IllegalArgumentException("settings file too large");
                        }
                    }

                    Map<String, Object> validated = SettingsImportValidator.validate(
                            new String(buf.toByteArray(), StandardCharsets.UTF_8),
                            booleans,
                            ints,
                            strings);

                    Set<String> changed = new HashSet<>();
                    for (Map.Entry<String, Object> entry : validated.entrySet()) {
                        String key = entry.getKey();
                        Object v = entry.getValue();
                        boolean differs;
                        if (v instanceof Boolean) {
                            differs = sp.getBoolean(key, defaultFor(key)) != (Boolean) v;
                        } else if (v instanceof Long) {
                            differs = sp.getLong(key, 0L) != (Long) v;
                        } else if (v instanceof Integer) {
                            differs = sp.getInt(key, defaultIntFor(key)) != (Integer) v;
                        } else {
                            String curVal = sp.getString(key,
                                    Arrays.asList(LOCAL_STRING_KEYS).contains(key) ? "" : defaultStringFor(key));
                            differs = !String.valueOf(v).equals(curVal);
                        }
                        if (differs) changed.add(key);
                    }

                    if (changed.contains(AiApiClient.KEY_URL)) {
                        AiKeyStore.clear(appCtx);
                    }
                    if (changed.contains(KEY_PAUSE_POINT_PERSON_ID)
                            || changed.contains(KEY_PAUSE_POINT_PHOTO_MODE)) {
                        PausePointPhotos.clearPersonCache(appCtx);
                    }
                    if (changed.contains(KEY_PAUSE_POINT_WEBSITES)) {
                        try {
                            appCtx.getContentResolver().notifyChange(
                                    LocalSummaryProvider.WEBSITES_URI, null);
                        } catch (Throwable ignored) {
                        }
                    }

                    SharedPreferences.Editor ed = sp.edit();
                    for (Map.Entry<String, Object> entry : validated.entrySet()) {
                        String key = entry.getKey();
                        Object v = entry.getValue();
                        if (v instanceof Boolean) ed.putBoolean(key, (Boolean) v);
                        else if (v instanceof Long) ed.putLong(key, (Long) v);
                        else if (v instanceof Integer) ed.putInt(key, (Integer) v);
                        else ed.putString(key, (String) v);
                    }
                    ed.commit();

                    for (String key : ALL_KEYS) {
                        activity.mirrorToGlobal(key, sp.getBoolean(key, defaultFor(key)),
                                changed.contains(key));
                    }
                    for (String key : ALL_INT_KEYS) {
                        activity.mirrorIntToGlobal(key, sp.getInt(key, defaultIntFor(key)),
                                changed.contains(key));
                    }
                    for (String key : ALL_STRING_KEYS) {
                        activity.mirrorStringToGlobal(key, sp.getString(key, defaultStringFor(key)),
                                changed.contains(key));
                    }

                    sRootExecutor.execute(() -> {
                        if (changed.contains(KEY_SB_HIDDEN_ICONS)) {
                            String black = (String) validated.get(KEY_SB_HIDDEN_ICONS);
                            try {
                                Settings.Secure.putString(appCtx.getContentResolver(), "icon_blacklist", black);
                            } catch (Throwable t) {
                                if (ShellExec.isSafeToken("icon_blacklist") && black != null) {
                                    try {
                                        ShellExec.runSu("settings put secure icon_blacklist "
                                                + ShellExec.quoteArg(black));
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                        if (changed.contains(KEY_BATTERY_CHARGE_LIMIT)) {
                            ChargeLimitController.apply(
                                    appCtx, (Integer) validated.get(KEY_BATTERY_CHARGE_LIMIT), null);
                        }
                        if (changed.contains(KEY_BATTERY_PD_BYPASS)) {
                            PdBypassController.setEnabled(
                                    appCtx, (Boolean) validated.get(KEY_BATTERY_PD_BYPASS));
                        }
                        if (changed.contains(KEY_SYSTEM_VULKAN_RENDERER)) {
                            activity.applyVulkanRenderer((Boolean) validated.get(KEY_SYSTEM_VULKAN_RENDERER));
                        }
                        if (changed.contains(KEY_SYSTEM_GBOARD_RAMBLER)) {
                            activity.applyGboardRambler((Boolean) validated.get(KEY_SYSTEM_GBOARD_RAMBLER));
                        }
                        for (GboardFlags.Feature f : GboardFlags.Feature.values()) {
                            if (changed.contains(f.prefKey)) {
                                activity.applyGboardFeature(f, (Boolean) validated.get(f.prefKey));
                            }
                        }
                        if (changed.contains(KEY_LOCKSCREEN_AOD_CLOCK)
                                || changed.contains(KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER)) {
                            activity.applyAodClock(
                                    sp.getBoolean(KEY_LOCKSCREEN_AOD_CLOCK, false),
                                    sp.getBoolean(KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER, false));
                        }
                        if (changed.contains(KEY_NETWORK_MODE_UNLOCK)) {
                            activity.applyNetworkModeUnlock((Boolean) validated.get(KEY_NETWORK_MODE_UNLOCK));
                        }
                        if (changed.contains(KEY_WIFI_HOTSPOT_6GHZ)) {
                            activity.applyHotspot6Ghz((Boolean) validated.get(KEY_WIFI_HOTSPOT_6GHZ));
                        }
                        if (changed.contains(KEY_APTX_HD)) {
                            activity.applyAptxHd((Boolean) validated.get(KEY_APTX_HD));
                        }
                        if (changed.contains(KEY_SYSTEM_DISABLE_OTA_UPDATES)) {
                            activity.applyOtaUpdatesDisabled((Boolean) validated.get(KEY_SYSTEM_DISABLE_OTA_UPDATES));
                        }
                        if (changed.contains(KEY_SYSTEM_DATE_FORMAT)) {
                            activity.applyDateFormat((String) validated.get(KEY_SYSTEM_DATE_FORMAT));
                        }
                        if (changed.contains(KEY_SYSTEM_VOLUME_STEPS)) {
                            activity.applyVolumeSteps((Integer) validated.get(KEY_SYSTEM_VOLUME_STEPS));
                        }
                        activity.runOnUiThread(() -> {
                            if (activity.isUiDead() || !isAdded()) return;
                            activity.refreshRestartFab();
                            toast(getString(R.string.toast_settings_imported));
                            activity.recreate();
                        });
                    });
                } catch (IllegalArgumentException invalid) {
                    android.util.Log.w("S23EnhancerApp", "Invalid settings import: " + invalid.getMessage());
                    final int msgRes = "settings file too large".equals(invalid.getMessage())
                            ? R.string.toast_settings_too_large : R.string.toast_settings_invalid;
                    activity.runOnUiThread(() -> {
                        if (isAdded() && !activity.isUiDead()) toast(getString(msgRes));
                    });
                } catch (Throwable t) {
                    activity.runOnUiThread(() -> {
                        if (isAdded() && !activity.isUiDead()) {
                            toast(getString(R.string.toast_settings_io_failed));
                        }
                    });
                }
            });
        }

        @Override
        public void onViewCreated(View view, Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            if (getListView() != null) {
                int bottomPad = Math.round(TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, 88f, getResources().getDisplayMetrics()));
                getListView().setPadding(
                        getListView().getPaddingLeft(),
                        getListView().getPaddingTop(),
                        getListView().getPaddingRight(),
                        bottomPad);
                getListView().setClipToPadding(false);
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            if (getActivity() != null) {
                refreshHeroSummary(getActivity());
            }
            registerBatteryReceiver();
            syncScreenModeFromSystem();
            syncScreenTimeoutFromSystem();
            syncActionTimeoutFromSystem();
            syncLockScreenSummary();
            syncStatusBarSummaries();
            syncVibrateStrengthSummary();
            syncWalletRegionSummary();
            syncAppLockSummaries();
            syncPausePointSummaries();
            syncAdbAddressSummary();
            if (mPdBypassSwitch != null) {
                mPdBypassSwitch.setChecked(PdBypassController.isEnabled(host()));
            }
            syncDependencies();
            host().refreshRestartFab();
        }

        @Override
        public void onPause() {
            super.onPause();
            if (mBatteryReceiverRegistered && getActivity() != null) {
                try {
                    getActivity().unregisterReceiver(mBatteryReceiver);
                } catch (Throwable ignored) {
                }
                mBatteryReceiverRegistered = false;
            }
        }

        private MainActivity host() {
            return (MainActivity) requireActivity();
        }

        private SharedPreferences prefs() {
            MainActivity activity = host();
            // During Activity recreation the fragment is restored inside super.onCreate(),
            // before the activity field below is assigned.
            if (activity.mPrefs == null) {
                activity.mPrefs = activity.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            }
            return activity.mPrefs;
        }

        private void toast(String msg) {
            if (getActivity() != null) {
                Toast.makeText(getActivity(), msg, Toast.LENGTH_SHORT).show();
            }
        }

        private void saveCurrentScrollState() {
            PreferenceScreen current = getPreferenceScreen();
            if (current == null) return;
            RecyclerView rv = getListView();
            if (rv != null && rv.getLayoutManager() != null) {
                mScrollStates.put(current, rv.getLayoutManager().onSaveInstanceState());
            }
            if (getActivity() instanceof MainActivity) {
                mAppBarExpandedStates.put(current, host().isAppBarExpanded());
            }
        }

        private void restoreScrollStateIfNeeded(PreferenceScreen target, boolean reverse) {
            if (!reverse || target == null) return;
            final Parcelable savedState = mScrollStates.get(target);
            if (savedState == null) return;
            final RecyclerView rv = getListView();
            if (rv != null) {
                rv.post(() -> {
                    RecyclerView.LayoutManager lm = rv.getLayoutManager();
                    if (lm != null) {
                        lm.onRestoreInstanceState(savedState);
                    }
                });
            }
        }

        private void pushScreen(PreferenceScreen target) {
            if (target == null) return;
            if (target == mConnAdbSubScreen) {
                syncAdbAddressSummary();
            }
            PreferenceScreen current = getPreferenceScreen();
            if (current == target) return;
            saveCurrentScrollState();
            if (current != null && (mNavStack.isEmpty() || mNavStack.peek() != current)) {
                mNavStack.push(current);
            }
            if (mBackCallback != null) mBackCallback.setEnabled(!mNavStack.isEmpty());
            navigateTo(target, false);
        }

        private void popScreen() {
            if (mNavStack.isEmpty()) return;
            PreferenceScreen parent = mNavStack.pop();
            if (mBackCallback != null) mBackCallback.setEnabled(!mNavStack.isEmpty());
            navigateTo(parent, true);
        }

        /** Short cross-fade with a directional slide when switching between preference screens. */
        private void navigateTo(final PreferenceScreen target, final boolean reverse) {
            CharSequence title = target == mRootScreen
                    ? getString(R.string.app_name)
                    : target.getTitle();
            Boolean savedExpanded = reverse ? mAppBarExpandedStates.get(target) : null;
            boolean expandAppBar = !reverse || savedExpanded == null || savedExpanded;
            host().updateHeader(title, target != mRootScreen, expandAppBar);
            View view = getView();
            if (view == null || !isAdded()) {
                setPreferenceScreen(target);
                restoreScrollStateIfNeeded(target, reverse);
                return;
            }
            float distance = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24f,
                    getResources().getDisplayMetrics());
            view.animate().cancel();
            view.setAlpha(1f);
            view.setTranslationX(0f);
            view.animate()
                    .alpha(0f)
                    .translationX(reverse ? distance : -distance)
                    .setDuration(110)
                    .withEndAction(() -> {
                        if (!isAdded()) return;
                        setPreferenceScreen(target);
                        restoreScrollStateIfNeeded(target, reverse);
                        view.setAlpha(0f);
                        view.setTranslationX(reverse ? -distance : distance);
                        view.animate()
                                .alpha(1f)
                                .translationX(0f)
                                .setDuration(150)
                                .start();
                    })
                    .start();
        }

        private PreferenceCategory groupCard(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = new PreferenceCategory(ctx);
            screen.addPreference(cat);
            return cat;
        }

        private void refreshHeroSummary(Context ctx) {
            if (mHeroPref == null || getActivity() == null) return;
            Context appCtx = ctx.getApplicationContext();
            String ver = AppUpdater.getCurrentVersion(appCtx);
            sBgExecutor.execute(() -> {
                String summary = HookDiagnostics.summary(appCtx);
                MainActivity activity = getActivity() instanceof MainActivity
                        ? (MainActivity) getActivity() : null;
                if (activity == null || activity.isUiDead()) return;
                activity.runOnUiThread(() -> {
                    if (!isAdded() || mHeroPref == null) return;
                    boolean hooksActive = !summary.equals(appCtx.getString(R.string.diag_hooks_none));
                    String status = appCtx.getString(hooksActive
                            ? R.string.hero_status_active
                            : R.string.hero_status_inactive);
                    mHeroPref.setSummary("v" + ver + " • " + status);
                });
            });
        }

        private PreferenceScreen folder(PreferenceGroup parent, Context ctx,
                                        int titleRes, int summaryRes,
                                        int iconRes, int badgeColor) {
            PreferenceScreen folder = getPreferenceManager().createPreferenceScreen(ctx);
            folder.setTitle(titleRes);
            if (summaryRes != 0) {
                folder.setSummary(summaryRes);
            }
            if (iconRes != 0) {
                folder.setIconSpaceReserved(true);
                folder.setIcon(OneUiCategoryIcon.create(ctx, iconRes, badgeColor));
            } else {
                folder.setIconSpaceReserved(false);
            }
            folder.setOnPreferenceClickListener(p -> {
                pushScreen(folder);
                return true;
            });
            parent.addPreference(folder);
            return folder;
        }

        private static final class SearchEntry {
            final String title;
            final String summary;
            final String breadcrumb;
            final String normText;
            final PreferenceScreen targetScreen;
            final List<PreferenceScreen> ancestors;

            SearchEntry(String title, String summary, String breadcrumb,
                        PreferenceScreen targetScreen, List<PreferenceScreen> ancestors) {
                this.title = title;
                this.summary = summary;
                this.breadcrumb = breadcrumb;
                this.targetScreen = targetScreen;
                this.ancestors = ancestors;
                this.normText = normalizeSearch(title + " " + summary + " " + breadcrumb);
            }
        }

        private static String normalizeSearch(String text) {
            if (text == null) return "";
            String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
            return decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        }

        private void collectSearchEntries(PreferenceGroup group, PreferenceScreen ownerScreen,
                                          List<PreferenceScreen> parentChain, String breadcrumb,
                                          List<SearchEntry> out) {
            if (group == null) return;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (p == mHeroPref) continue;
                if (p instanceof PreferenceCategory) {
                    collectSearchEntries((PreferenceCategory) p, ownerScreen, parentChain, breadcrumb, out);
                    continue;
                }
                CharSequence rawTitle = p.getTitle();
                String title = rawTitle == null ? "" : rawTitle.toString().trim();
                CharSequence rawSummary = p.getSummary();
                String summary = rawSummary == null ? "" : rawSummary.toString().trim();
                if (p instanceof PreferenceScreen) {
                    PreferenceScreen child = (PreferenceScreen) p;
                    List<PreferenceScreen> childAncestors = new ArrayList<>(parentChain);
                    if (ownerScreen != null) childAncestors.add(ownerScreen);
                    if (!title.isEmpty()) {
                        String crumb = breadcrumb.isEmpty() ? title : (breadcrumb + " > " + title);
                        out.add(new SearchEntry(title, summary, crumb, child, childAncestors));
                        collectSearchEntries(child, child, childAncestors, crumb, out);
                    } else {
                        collectSearchEntries(child, child, childAncestors, breadcrumb, out);
                    }
                    continue;
                }
                if (!p.isSelectable() || title.isEmpty()) continue;
                if (ownerScreen != null) {
                    out.add(new SearchEntry(title, summary, breadcrumb, ownerScreen, parentChain));
                }
            }
        }

        void openSearchDialog() {
            if (!isAdded() || mRootScreen == null) return;
            Context ctx = requireContext();
            List<SearchEntry> allEntries = new ArrayList<>();
            collectSearchEntries(mRootScreen, mRootScreen, Collections.emptyList(), "", allEntries);

            List<SearchEntry> visibleEntries = new ArrayList<>(allEntries);
            float density = ctx.getResources().getDisplayMetrics().density;
            int padH = Math.round(20f * density);
            int padTop = Math.round(12f * density);
            int padBot = Math.round(8f * density);

            LinearLayout container = new LinearLayout(ctx);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(padH, padTop, padH, padBot);

            EditText input = new EditText(ctx);
            input.setHint(R.string.search_hint);
            input.setSingleLine(true);
            container.addView(input, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            int listHeight = Math.round(320f * density);
            ListView listView = new ListView(ctx);
            LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, listHeight);
            listLp.topMargin = Math.round(8f * density);
            container.addView(listView, listLp);

            TextView emptyView = new TextView(ctx);
            emptyView.setText(R.string.search_no_results);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            int emptyPad = Math.round(24f * density);
            emptyView.setPadding(emptyPad, emptyPad, emptyPad, emptyPad);
            emptyView.setVisibility(View.GONE);
            container.addView(emptyView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, listHeight));
            listView.setEmptyView(emptyView);

            ArrayAdapter<SearchEntry> adapter = new ArrayAdapter<SearchEntry>(
                    ctx, android.R.layout.simple_list_item_2, android.R.id.text1, visibleEntries) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    View row = super.getView(position, convertView, parent);
                    SearchEntry item = getItem(position);
                    TextView t1 = row.findViewById(android.R.id.text1);
                    TextView t2 = row.findViewById(android.R.id.text2);
                    if (item != null) {
                        t1.setText(item.title);
                        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                        t2.setText(item.breadcrumb);
                        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                    }
                    return row;
                }
            };
            listView.setAdapter(adapter);

            input.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    String q = normalizeSearch(s == null ? "" : s.toString().trim());
                    visibleEntries.clear();
                    if (q.isEmpty()) {
                        visibleEntries.addAll(allEntries);
                    } else {
                        for (SearchEntry entry : allEntries) {
                            if (entry.normText.contains(q)) {
                                visibleEntries.add(entry);
                            }
                        }
                    }
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });

            AlertDialog dialog = new AlertDialog.Builder(ctx)
                    .setTitle(R.string.search_title)
                    .setView(container)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();

            listView.setOnItemClickListener((parent, view, position, id) -> {
                SearchEntry picked = adapter.getItem(position);
                dialog.dismiss();
                if (picked != null && picked.targetScreen != null) {
                    saveCurrentScrollState();
                    mNavStack.clear();
                    for (PreferenceScreen ancestor : picked.ancestors) {
                        mNavStack.push(ancestor);
                    }
                    if (mBackCallback != null) mBackCallback.setEnabled(!mNavStack.isEmpty());
                    if (picked.targetScreen == mConnAdbSubScreen) {
                        syncAdbAddressSummary();
                    }
                    navigateTo(picked.targetScreen, false);
                }
            });

            dialog.show();
            input.requestFocus();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            }
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }

        private PreferenceCategory category(PreferenceScreen screen, Context ctx, int titleRes) {
            PreferenceCategory cat = new PreferenceCategory(ctx);
            cat.setTitle(titleRes);
            screen.addPreference(cat);
            return cat;
        }

        private Preference infoPref(PreferenceCategory cat, Context ctx, int titleRes) {
            Preference p = new Preference(ctx);
            p.setTitle(titleRes);
            p.setPersistent(false);
            p.setSelectable(false);
            p.setIconSpaceReserved(false);
            cat.addPreference(p);
            return p;
        }

        private Preference actionPref(PreferenceCategory cat, Context ctx, int titleRes) {
            Preference p = new Preference(ctx);
            p.setTitle(titleRes);
            p.setPersistent(false);
            p.setIconSpaceReserved(false);
            cat.addPreference(p);
            return p;
        }

        private boolean saveIntPref(String key, int value) {
            if (!host().hasWriteSecureSettings()) {
                host().showPermissionDialog();
                return false;
            }
            boolean had = prefs().contains(key);
            int prev = prefs().getInt(key, defaultIntFor(key));
            prefs().edit().putInt(key, value).apply();
            if (!host().mirrorIntToGlobal(key, value)) {
                SharedPreferences.Editor ed = prefs().edit();
                if (had) ed.putInt(key, prev); else ed.remove(key);
                ed.apply();
                return false;
            }
            return true;
        }

        private boolean saveStringPref(String key, String value) {
            if (!host().hasWriteSecureSettings()) {
                host().showPermissionDialog();
                return false;
            }
            boolean had = prefs().contains(key);
            String prev = prefs().getString(key, defaultStringFor(key));
            prefs().edit().putString(key, value).apply();
            if (!host().mirrorStringToGlobal(key, value)) {
                SharedPreferences.Editor ed = prefs().edit();
                if (had) ed.putString(key, prev); else ed.remove(key);
                ed.apply();
                return false;
            }
            return true;
        }

        private SwitchPreferenceCompat switchPref(PreferenceCategory cat, Context ctx,
                                                  String key, int titleRes, int summaryRes, boolean def) {
            return switchPref(cat, ctx, key, titleRes, summaryRes, def, null);
        }

        private SwitchPreferenceCompat switchPref(PreferenceCategory cat, Context ctx,
                                                  String key, int titleRes, int summaryRes, boolean def,
                                                  java.util.function.Consumer<Boolean> afterSave) {
            SwitchPreferenceCompat sw = new SwitchPreferenceCompat(ctx);
            sw.setKey(key);
            // Only keys that need a full phone restart say so in the title; app restarts are
            // handled by the Apply button.
            sw.setTitle(isZygoteKey(key)
                    ? getString(titleRes) + " (" + getString(R.string.suffix_restart) + ")"
                    : getString(titleRes));
            sw.setSummary(summaryRes);
            sw.setIconSpaceReserved(false);
            sw.setPersistent(false);
            sw.setChecked(prefs().getBoolean(key, def));
            sw.setOnPreferenceChangeListener((pref, newVal) -> {
                boolean checked = Boolean.TRUE.equals(newVal);
                if (KEY_AUTO_UPDATE.equals(key)) {
                    prefs().edit().putBoolean(key, checked).apply();
                    toast(getString(R.string.toast_saved));
                    if (afterSave != null) afterSave.accept(checked);
                    return true;
                }
                // Without secure-settings write access the mirror cannot land and the
                // hooks would never see the change; refuse instead of lying to the user.
                if (!host().hasWriteSecureSettings()) {
                    host().showPermissionDialog();
                    return false;
                }
                boolean previous = prefs().getBoolean(key, def);
                prefs().edit().putBoolean(key, checked).apply();
                if (!host().mirrorToGlobal(key, checked)) {
                    // Roll back: UI must match what the hooks actually read.
                    prefs().edit().putBoolean(key, previous).apply();
                    syncDependencies();
                    return false;
                }
                if (host().systemUiOutdated()) host().markRestartPending();
                syncDependencies();
                toast(getString(R.string.toast_saved));
                if (afterSave != null) afterSave.accept(checked);
                return true;
            });
            cat.addPreference(sw);
            return sw;
        }

        private int backendLabelRes(String backend) {
            if (SummaryBackend.BIXBY.equals(backend)) return R.string.backend_bixby;
            if (SummaryBackend.LOCAL.equals(backend)) return R.string.backend_local;
            if (SummaryBackend.AI_API.equals(backend)) return R.string.backend_ai;
            return R.string.backend_samsung;
        }

        private void refreshBackendRow() {
            if (mSummaryBackendRow == null) return;
            String backend = prefs().getString(SummaryBackend.PREF, SummaryBackend.SAMSUNG);
            mSummaryBackendRow.setSummary(getString(R.string.summary_backend_current,
                    getString(backendLabelRes(backend))));
        }

        private boolean setBackend(String backend) {
            if (!saveStringPref(SummaryBackend.PREF, backend)) {
                return false;
            }
            refreshBackendRow();
            syncDependencies();
            return true;
        }

        // ---------------------------------------------------------- sections

        private void addDeviceSection(PreferenceScreen screen, Context ctx) {
            String model = Build.MODEL == null ? "Galaxy S23 Ultra" : Build.MODEL;
            String vendor = Build.MANUFACTURER == null ? "Samsung" : Build.MANUFACTURER;
            if (vendor.length() > 0) {
                vendor = Character.toUpperCase(vendor.charAt(0)) + vendor.substring(1);
            }
            boolean supported = model.toUpperCase(Locale.ROOT).contains("S918");
            String status = getString(supported ? R.string.status_supported : R.string.status_test_device);

            PreferenceCategory cat = new PreferenceCategory(ctx);
            screen.addPreference(cat);

            Preference device = new Preference(ctx);
            device.setTitle(model);
            device.setSummary("Android " + Build.VERSION.RELEASE + " • " + vendor + " • " + status);
            device.setPersistent(false);
            device.setSelectable(false);
            device.setIconSpaceReserved(false);
            cat.addPreference(device);

            PreferenceCategory toolsCat = groupCard(screen, ctx);
            Preference perm = actionPref(toolsCat, ctx, R.string.perm_title);
            perm.setSummary(permissionStatusSummary(ctx));
            perm.setOnPreferenceClickListener(p -> {
                host().showPermissionDialog();
                p.setSummary(permissionStatusSummary(ctx));
                return true;
            });

            Preference diag = actionPref(toolsCat, ctx, R.string.diag_hooks_title);
            Context appCtx = ctx.getApplicationContext();
            sBgExecutor.execute(() -> {
                String summary = HookDiagnostics.summary(appCtx);
                MainActivity activity = getActivity() instanceof MainActivity
                        ? (MainActivity) getActivity() : null;
                if (activity == null || activity.isUiDead()) return;
                activity.runOnUiThread(() -> {
                    if (isAdded()) diag.setSummary(summary);
                });
            });
            diag.setOnPreferenceClickListener(p -> {
                sBgExecutor.execute(() -> {
                    String detail = HookDiagnostics.detail(appCtx);
                    String summary = HookDiagnostics.summary(appCtx);
                    MainActivity activity = getActivity() instanceof MainActivity
                            ? (MainActivity) getActivity() : null;
                    if (activity == null || activity.isUiDead()) return;
                    activity.runOnUiThread(() -> {
                        if (!isAdded() || activity.isUiDead()) return;
                        OneUiDialog.showInfo(
                                activity,
                                getString(R.string.diag_hooks_title),
                                detail,
                                getString(R.string.diag_hooks_ok));
                        p.setSummary(summary);
                    });
                });
                return true;
            });

            mPerfHalDiagRow = actionPref(toolsCat, ctx, R.string.row_diag_perf_hals);
            mPerfHalDiagRow.setSummary(R.string.diag_perf_loading);
            loadPerfHalDiagnostics(false);
            mPerfHalDiagRow.setOnPreferenceClickListener(p -> {
                loadPerfHalDiagnostics(true);
                return true;
            });

            PreferenceCategory aboutCat = groupCard(screen, ctx);
            infoPref(aboutCat, ctx, R.string.about_made_by);

            Preference github = actionPref(aboutCat, ctx, R.string.about_github_title);
            github.setSummary(R.string.about_github_url);
            github.setOnPreferenceClickListener(p -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(getString(R.string.about_github_url))));
                } catch (Throwable ignored) {
                }
                return true;
            });
        }

        private void addAiSummarySection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_ai_summaries);

            switchPref(cat, ctx, KEY_MYFILES_CLOUD_SUMMARY,
                    R.string.title_myfiles_cloud_summary,
                    R.string.desc_myfiles_cloud_summary, false);
            switchPref(cat, ctx, KEY_NOTI_HIGHLIGHTS_SUMMARY,
                    R.string.title_noti_highlights_summary,
                    R.string.desc_noti_highlights_summary, false);
            switchPref(cat, ctx, KEY_NOTI_PRIORITY,
                    R.string.title_noti_priority,
                    R.string.desc_noti_priority, false);
            mSummaryBackendRow = actionPref(cat, ctx, R.string.title_summary_backend);
            refreshBackendRow();
            mSummaryBackendRow.setOnPreferenceClickListener(p -> {
                final String currentBackend =
                        prefs().getString(SummaryBackend.PREF, SummaryBackend.SAMSUNG);
                CharSequence[] labels = new CharSequence[]{
                        getString(R.string.backend_samsung),
                        getString(R.string.backend_bixby),
                        getString(R.string.backend_local),
                        getString(R.string.backend_ai)
                };
                int selected = 0;
                for (int i = 0; i < SummaryBackend.VALUES.length; i++) {
                    if (SummaryBackend.VALUES[i].equals(currentBackend)) selected = i;
                }
                OneUiDialog.showSingleChoice(host(),
                        getString(R.string.title_summary_backend), labels, selected, idx -> {
                            String picked = SummaryBackend.VALUES[idx];
                            if (SummaryBackend.BIXBY.equals(picked)) {
                                toast(getString(R.string.toast_bixby_unavailable));
                                setBackend(currentBackend);
                                return;
                            }
                            if (SummaryBackend.LOCAL.equals(picked)
                                    && !LocalSummaryProvider.modelAvailable(host())) {
                                OneUiDialog.showConfirm(
                                        host(),
                                        getString(R.string.confirm_local_model_title),
                                        getString(R.string.confirm_local_model_msg),
                                        getString(R.string.action_download_model),
                                        () -> {
                                            if (!setBackend(picked)) return;
                                            toast(getString(R.string.toast_local_model_started));
                                            WeakReference<SettingsFragment> fragRef = new WeakReference<>(this);
                                            Context appCtx = host().getApplicationContext();
                                            LocalModelDownloader.download(appCtx, (ok, msg) -> {
                                                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                                                    SettingsFragment frag = fragRef.get();
                                                    if (frag == null || !frag.isAdded()) return;
                                                    frag.toast(ok
                                                            ? frag.getString(R.string.toast_local_model_ok)
                                                            : frag.getString(R.string.toast_local_model_fail,
                                                                    msg != null ? msg : ""));
                                                });
                                            });
                                        },
                                        getString(android.R.string.cancel),
                                        () -> setBackend(currentBackend));
                            } else {
                                setBackend(picked);
                            }
                        });
                return true;
            });

            mLocalModelRow = actionPref(cat, ctx, R.string.row_delete_local_model);
            mLocalModelRow.setSummary(R.string.desc_delete_local_model);
            mLocalModelRow.setOnPreferenceClickListener(p -> {
                if (LocalModelDownloader.isDownloading()) {
                    toast(getString(R.string.toast_local_model_started));
                    return true;
                }
                OneUiDialog.showConfirm(
                        host(),
                        getString(R.string.row_delete_local_model),
                        getString(R.string.confirm_delete_local_model_msg),
                        getString(R.string.action_delete),
                        () -> {
                            MainActivity activity = host();
                            Context appCtx = activity.getApplicationContext();
                            sBgExecutor.execute(() -> {
                                boolean deleted = false;
                                if (!LocalModelDownloader.isDownloading()) {
                                    File modelFile = new File(appCtx.getFilesDir(),
                                            LocalSummaryProvider.MODEL_NAME);
                                    deleted = modelFile.exists() && modelFile.delete();
                                }
                                boolean ok = deleted;
                                activity.runOnUiThread(() -> {
                                    if (!isAdded() || activity.isUiDead()) return;
                                    if (ok) {
                                        if (SummaryBackend.LOCAL.equals(SummaryBackend.current(activity))) {
                                            setBackend(SummaryBackend.SAMSUNG);
                                        }
                                        toast(getString(R.string.toast_local_model_deleted));
                                    }
                                });
                            });
                        });
                return true;
            });
        }

        private void addBatterySection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory infoCat = category(screen, ctx, R.string.sec_battery_status);
            mBattLevelRow = infoPref(infoCat, ctx, R.string.batt_level);
            mBattStatusRow = infoPref(infoCat, ctx, R.string.batt_status);
            mBattSourceRow = infoPref(infoCat, ctx, R.string.batt_source);
            mBattRemainingRow = infoPref(infoCat, ctx, R.string.batt_remaining);
            mBattHealthRow = infoPref(infoCat, ctx, R.string.batt_health);
            mBattTempRow = infoPref(infoCat, ctx, R.string.batt_temp);
            mBattVoltageRow = infoPref(infoCat, ctx, R.string.batt_voltage);
            mBattCurrentRow = infoPref(infoCat, ctx, R.string.batt_current);
            mBattPowerRow = infoPref(infoCat, ctx, R.string.batt_power);
            mBattChargeRow = infoPref(infoCat, ctx, R.string.batt_charge);
            mBattTechRow = infoPref(infoCat, ctx, R.string.batt_tech);
            mBattProtectRow = infoPref(infoCat, ctx, R.string.batt_protect);

            PreferenceCategory cat = category(screen, ctx, R.string.sec_battery);
            switchPref(cat, ctx, KEY_BATTERY_INFO, R.string.title_battery_info, R.string.desc_battery_info, true);
            mPdBypassSwitch = switchPref(cat, ctx, KEY_BATTERY_PD_BYPASS,
                    R.string.title_battery_pd_bypass, R.string.desc_battery_pd_bypass, false);
            mPdBypassSwitch.setOnPreferenceChangeListener((pref, newVal) -> {
                if (!host().hasWriteSecureSettings()) {
                    host().showPermissionDialog();
                    return false;
                }
                boolean checked = Boolean.TRUE.equals(newVal);
                if (checked && Build.VERSION.SDK_INT >= 33
                        && host().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    host().requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            REQ_POST_NOTIFICATIONS);
                }
                boolean previous = PdBypassController.isEnabled(host());
                if (!PdBypassController.setEnabled(host(), checked)) {
                    PdBypassController.setEnabled(host(), previous);
                    syncDependencies();
                    toast(getString(R.string.perm_mirror_failed));
                    return false;
                }
                if (checked && host().systemUiOutdated()) host().markRestartPending();
                syncDependencies();
                toast(getString(R.string.toast_saved));
                return true;
            });
            mPdBypassAutoAppsRow = actionPref(cat, ctx, R.string.row_battery_pd_bypass_auto_apps);
            mPdBypassAutoAppsRow.setOnPreferenceClickListener(p -> {
                pickMultiPackages(KEY_BATTERY_PD_BYPASS_AUTO_APPS,
                        R.string.row_battery_pd_bypass_auto_apps,
                        this::syncPdBypassAutoAppsSummary);
                return true;
            });
            syncPdBypassAutoAppsSummary();
            switchPref(cat, ctx, KEY_BATTERY_NO_LOW_LIMIT,
                    R.string.title_battery_no_low_limit,
                    R.string.desc_battery_no_low_limit, false);
            mPsmRateRow = actionPref(cat, ctx, R.string.row_battery_psm_refresh);
            mPsmRateRow.setOnPreferenceClickListener(p -> {
                pickPsmRefreshRate();
                return true;
            });
            mChargeLimitRow = actionPref(cat, ctx, R.string.title_battery_charge_limit);
            mChargeLimitRow.setOnPreferenceClickListener(p -> {
                pickChargeLimit();
                return true;
            });
            syncChargeLimitSummary();
            switchPref(cat, ctx, KEY_BATTERY_NO_WAKE_ON_CHARGE,
                    R.string.title_battery_no_wake_on_charge,
                    R.string.desc_battery_no_wake_on_charge, false);
            switchPref(cat, ctx, KEY_BATTERY_FORCE_DOZE,
                    R.string.title_battery_force_doze, R.string.desc_battery_force_doze, false);
            mDozeExclusionsRow = actionPref(cat, ctx, R.string.row_battery_doze_exclusions);
            mDozeExclusionsRow.setOnPreferenceClickListener(p -> {
                pickDozeExclusions();
                return true;
            });
            syncPsmRefreshSummary();
            syncDozeExclusionsSummary();
            updateBattery(null);
        }

        private void addCameraVideoSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sub_camera_video);
            switchPref(cat, ctx, KEY_CAMERA_LOG_VIDEO, R.string.title_camera_log_video, R.string.desc_camera_log_video, true);
            switchPref(cat, ctx, KEY_CAMERA_4K60_LENSES, R.string.title_camera_4k60_lenses, R.string.desc_camera_4k60_lenses, true);
            switchPref(cat, ctx, KEY_CAMERA_4K120_SLOWMO, R.string.title_camera_4k120_slowmo, R.string.desc_camera_4k120_slowmo, true);
            switchPref(cat, ctx, KEY_CAMERA_FRONT_4K60, R.string.title_camera_front_4k60, R.string.desc_camera_front_4k60, true);
            switchPref(cat, ctx, KEY_CAMERA_24FPS, R.string.title_camera_24fps, R.string.desc_camera_24fps, false);
            switchPref(cat, ctx, KEY_CAMERA_ULTRAWIDE_FLASH, R.string.title_camera_ultrawide_flash, R.string.desc_camera_ultrawide_flash, false);
            switchPref(cat, ctx, KEY_CAMERA_VIDEO_ZOOM_ROCKER, R.string.title_camera_zoom_rocker, R.string.desc_camera_zoom_rocker, false);
        }

        private void addCameraPhotoSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sub_camera_photo);
            switchPref(cat, ctx, KEY_CAMERA_JPEG_100, R.string.title_camera_jpeg_100, R.string.desc_camera_jpeg_100, true);
            switchPref(cat, ctx, KEY_CAMERA_SHUTTER_MUTE, R.string.title_camera_shutter_mute, R.string.desc_camera_shutter_mute, true);
            switchPref(cat, ctx, KEY_CAMERA_SKIP_POSTPROC, R.string.title_camera_skip_postproc, R.string.desc_camera_skip_postproc, false);
            switchPref(cat, ctx, KEY_CAMERA_AGGRESSIVE_SKIP, R.string.title_camera_aggressive_skip, R.string.desc_camera_aggressive_skip, false);
            switchPref(cat, ctx, KEY_CAMERA_PRO_200MP, R.string.title_camera_pro_200mp, R.string.desc_camera_pro_200mp, false);
            switchPref(cat, ctx, KEY_CAMERA_MOTION_PHOTO_EXTRAS, R.string.title_camera_motion_photo_extras, R.string.desc_camera_motion_photo_extras, false);
        }

        private void addCameraImageTuningSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory sharpCat = category(screen, ctx, R.string.sec_camera_sharpening);
            addCameraTuningSlider(sharpCat, ctx, KEY_CAMERA_ASF_SCALE,
                    R.string.title_camera_asf_scale, R.string.desc_camera_asf_scale,
                    ChromatixGamma.ASF_MIN_PERCENT, ChromatixGamma.ASF_MAX_PERCENT,
                    ChromatixGamma.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v),
                    v -> applyCameraChromatix());

            PreferenceCategory denoiseCat = category(screen, ctx, R.string.sec_camera_denoise);
            addCameraTuningSlider(denoiseCat, ctx, KEY_CAMERA_ANR_SCALE,
                    R.string.title_camera_anr_scale, R.string.desc_camera_anr_scale,
                    ChromatixGamma.ANR_MIN_PERCENT, ChromatixGamma.ANR_MAX_PERCENT,
                    ChromatixGamma.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v),
                    v -> applyCameraChromatix());
            java.util.function.Consumer<Boolean> applyChromatix = checked -> applyCameraChromatix();
            switchPref(denoiseCat, ctx, KEY_CAMERA_ANR_OFF, R.string.title_camera_anr_off,
                    R.string.desc_camera_anr_off, false, applyChromatix);
            switchPref(denoiseCat, ctx, KEY_CAMERA_TF_OFF, R.string.title_camera_tf_off,
                    R.string.desc_camera_tf_off, false, applyChromatix);

            PreferenceCategory colorCat = category(screen, ctx, R.string.sec_camera_colors);
            java.util.function.IntConsumer autoEnable = v -> ensureCameraImageTuningEnabled();
            addCameraTuningSlider(colorCat, ctx, KEY_CAMERA_COLOR_INTENSITY,
                    R.string.title_camera_color_intensity, R.string.desc_camera_color_intensity,
                    0, 100, CameraImageTuning.DEFAULT_INTENSITY,
                    v -> getString(R.string.camera_tuning_percent, v), autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_CONTRAST,
                    R.string.title_camera_color_contrast, autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_SATURATION,
                    R.string.title_camera_color_saturation, autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_HIGHLIGHT,
                    R.string.title_camera_color_highlight, autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_SHADOWS,
                    R.string.title_camera_color_shadows, autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_TEMPERATURE,
                    R.string.title_camera_color_temperature, autoEnable);
            addCameraColorSlider(colorCat, ctx, KEY_CAMERA_COLOR_TINT,
                    R.string.title_camera_color_tint, autoEnable);
            addCameraTuningSlider(colorCat, ctx, KEY_CAMERA_COLOR_GRAIN,
                    R.string.title_camera_color_grain, R.string.desc_camera_color_tune,
                    0, 100, 0, v -> getString(R.string.camera_tuning_value, v), autoEnable);

            PreferenceCategory brightnessCat = category(screen, ctx, R.string.sec_camera_brightness);
            addCameraTuningSlider(brightnessCat, ctx, KEY_CAMERA_GAMMA_SCALE,
                    R.string.title_camera_gamma_scale, R.string.desc_camera_gamma_scale,
                    ChromatixGamma.MIN_PERCENT, ChromatixGamma.MAX_PERCENT,
                    ChromatixGamma.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v),
                    v -> applyCameraChromatix());

            PreferenceCategory advGroup = groupCard(screen, ctx);
            mCamImageAdvancedSubScreen = folder(advGroup, ctx,
                    R.string.sub_camera_image_advanced, R.string.sub_camera_image_advanced_sum, 0, 0);
            addCameraImageAdvancedSection(mCamImageAdvancedSubScreen, ctx);
        }

        private void addCameraImageAdvancedSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory captureCat = category(screen, ctx, R.string.sec_camera_capture_tuning);
            mCamImageTuningSwitch = switchPref(captureCat, ctx, KEY_CAMERA_IMAGE_TUNING,
                    R.string.title_camera_image_tuning, R.string.desc_camera_image_tuning, false);
            java.util.function.IntConsumer autoEnable = v -> ensureCameraImageTuningEnabled();
            addCameraTuningChoice(captureCat, ctx, KEY_CAMERA_SHARPNESS_MODE,
                    R.string.title_camera_sharpness_mode, R.string.desc_camera_sharpness_mode,
                    new CharSequence[]{getString(R.string.camera_tuning_stock),
                            getString(R.string.camera_tuning_off), "10%", "55%", "100%", "130%",
                            getString(R.string.camera_tuning_custom)},
                    new int[]{CameraImageTuning.SHARPNESS_STOCK, CameraImageTuning.SHARPNESS_OFF,
                            CameraImageTuning.SHARPNESS_10, CameraImageTuning.SHARPNESS_55,
                            CameraImageTuning.SHARPNESS_100, CameraImageTuning.SHARPNESS_130,
                            CameraImageTuning.SHARPNESS_CUSTOM},
                    autoEnable);
            addCameraTuningSlider(captureCat, ctx, KEY_CAMERA_SHARPNESS_STRENGTH,
                    R.string.title_camera_sharpness_strength, R.string.desc_camera_sharpness_strength,
                    0, 200, CameraImageTuning.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v), autoEnable);
            addCameraTuningChoice(captureCat, ctx, KEY_CAMERA_NOISE_REDUCTION_MODE,
                    R.string.title_camera_noise_reduction, R.string.desc_camera_noise_reduction,
                    new CharSequence[]{getString(R.string.camera_tuning_stock),
                            getString(R.string.camera_tuning_off), getString(R.string.camera_nr_minimal),
                            getString(R.string.camera_nr_fast), getString(R.string.camera_nr_high_quality),
                            getString(R.string.camera_nr_zsl)},
                    new int[]{CameraImageTuning.STOCK, 0, 3, 1, 2, 4},
                    autoEnable);
            addCameraTuningChoice(captureCat, ctx, KEY_CAMERA_AI_DENOISER,
                    R.string.title_camera_ai_denoiser, R.string.desc_camera_ai_denoiser,
                    new CharSequence[]{getString(R.string.camera_tuning_stock),
                            getString(R.string.camera_tuning_off), getString(R.string.camera_tuning_on)},
                    new int[]{CameraImageTuning.STOCK, 0, 1},
                    autoEnable);
            addCameraTuningSlider(captureCat, ctx, KEY_CAMERA_LTM_DYNAMIC_CONTRAST,
                    R.string.title_camera_ltm_dynamic, R.string.desc_camera_ltm_dynamic,
                    0, 200, CameraImageTuning.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v), autoEnable);
            addCameraTuningSlider(captureCat, ctx, KEY_CAMERA_LTM_DARK_BOOST,
                    R.string.title_camera_ltm_dark, R.string.desc_camera_ltm_dark,
                    0, 200, CameraImageTuning.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v), autoEnable);
            addCameraTuningSlider(captureCat, ctx, KEY_CAMERA_LTM_BRIGHT_SUPPRESS,
                    R.string.title_camera_ltm_bright, R.string.desc_camera_ltm_bright,
                    0, 200, CameraImageTuning.DEFAULT_PERCENT,
                    v -> getString(R.string.camera_tuning_percent, v), autoEnable);

            // Vendor properties are applied via root on toggle, which restarts the camera
            // provider and is the only way the HAL picks them up.
            PreferenceCategory propsCat = category(screen, ctx, R.string.sec_camera_vendor_props);
            java.util.function.Consumer<Boolean> applyProps = checked -> applyCameraPropTuning();
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_ATC_BYPASS, R.string.title_camera_prop_atc,
                    R.string.desc_camera_prop_atc, false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_TONE_BYPASS, R.string.title_camera_prop_tone,
                    R.string.desc_camera_prop_tone, false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_AI_DENOISER_BYPASS,
                    R.string.title_camera_prop_ai_denoiser, R.string.desc_camera_prop_experimental,
                    false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_DATC_BYPASS, R.string.title_camera_prop_datc,
                    R.string.desc_camera_prop_experimental, false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_LOCALTM_AI_OFF,
                    R.string.title_camera_prop_localtm_ai, R.string.desc_camera_prop_experimental,
                    false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_PERSONAL_AIS_OFF,
                    R.string.title_camera_prop_personal, R.string.desc_camera_prop_experimental,
                    false, applyProps);
            switchPref(propsCat, ctx, KEY_CAMERA_PROP_AI_STRENGTH_ZERO,
                    R.string.title_camera_prop_ai_strength, R.string.desc_camera_prop_experimental,
                    false, applyProps);
        }

        private void applyCameraChromatix() {
            Context app = requireContext().getApplicationContext();
            int gamma = prefs().getInt(KEY_CAMERA_GAMMA_SCALE, ChromatixGamma.DEFAULT_PERCENT);
            int asf = prefs().getInt(KEY_CAMERA_ASF_SCALE, ChromatixGamma.DEFAULT_PERCENT);
            boolean anrOff = prefs().getBoolean(KEY_CAMERA_ANR_OFF, false);
            boolean tfOff = prefs().getBoolean(KEY_CAMERA_TF_OFF, false);
            int anrScale = prefs().getInt(KEY_CAMERA_ANR_SCALE, ChromatixGamma.DEFAULT_PERCENT);
            sRootExecutor.execute(() -> ChromatixGamma.apply(app, gamma, asf, anrOff, tfOff, anrScale));
            toast(getString(R.string.toast_camera_gamma_applying));
        }

        private boolean cameraCaptureTuningActive() {
            if (prefs().getInt(KEY_CAMERA_SHARPNESS_MODE, CameraImageTuning.SHARPNESS_STOCK)
                    != CameraImageTuning.SHARPNESS_STOCK) return true;
            if (prefs().getInt(KEY_CAMERA_NOISE_REDUCTION_MODE, CameraImageTuning.STOCK)
                    != CameraImageTuning.STOCK) return true;
            if (prefs().getInt(KEY_CAMERA_AI_DENOISER, CameraImageTuning.STOCK)
                    != CameraImageTuning.STOCK) return true;
            if (prefs().getInt(KEY_CAMERA_LTM_DYNAMIC_CONTRAST, CameraImageTuning.DEFAULT_PERCENT)
                    != CameraImageTuning.DEFAULT_PERCENT) return true;
            if (prefs().getInt(KEY_CAMERA_LTM_DARK_BOOST, CameraImageTuning.DEFAULT_PERCENT)
                    != CameraImageTuning.DEFAULT_PERCENT) return true;
            if (prefs().getInt(KEY_CAMERA_LTM_BRIGHT_SUPPRESS, CameraImageTuning.DEFAULT_PERCENT)
                    != CameraImageTuning.DEFAULT_PERCENT) return true;
            if (prefs().getInt(KEY_CAMERA_COLOR_INTENSITY, CameraImageTuning.DEFAULT_INTENSITY)
                    != CameraImageTuning.DEFAULT_INTENSITY) return true;
            return CameraImageTuning.isColorTuneActive(
                    prefs().getInt(KEY_CAMERA_COLOR_CONTRAST, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_SATURATION, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_HIGHLIGHT, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_SHADOWS, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_TEMPERATURE, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_TINT, 0),
                    prefs().getInt(KEY_CAMERA_COLOR_GRAIN, 0));
        }

        /** Turns the capture-time master on as soon as any of its options is non-stock. */
        private void ensureCameraImageTuningEnabled() {
            if (prefs().getBoolean(KEY_CAMERA_IMAGE_TUNING, false)) return;
            if (!cameraCaptureTuningActive()) return;
            if (!host().hasWriteSecureSettings()) return;
            prefs().edit().putBoolean(KEY_CAMERA_IMAGE_TUNING, true).apply();
            if (!host().mirrorToGlobal(KEY_CAMERA_IMAGE_TUNING, true)) {
                prefs().edit().putBoolean(KEY_CAMERA_IMAGE_TUNING, false).apply();
                return;
            }
            if (mCamImageTuningSwitch != null) mCamImageTuningSwitch.setChecked(true);
            if (host().systemUiOutdated()) host().markRestartPending();
            syncDependencies();
        }

        private void applyCameraPropTuning() {
            boolean[] states = cameraPropStates(prefs());
            sRootExecutor.execute(() -> CameraPropTuning.apply(states, true));
            toast(getString(R.string.toast_camera_prop_applying));
        }

        private void addCameraColorSlider(PreferenceCategory cat, Context ctx, String key,
                                          int titleRes, java.util.function.IntConsumer onSaved) {
            addCameraTuningSlider(cat, ctx, key, titleRes, R.string.desc_camera_color_tune,
                    -100, 100, 0, v -> getString(R.string.camera_tuning_signed, v), onSaved);
        }

        private void addCameraTuningChoice(PreferenceCategory cat, Context ctx, String key,
                                           int titleRes, int descRes,
                                           CharSequence[] labels, int[] values) {
            addCameraTuningChoice(cat, ctx, key, titleRes, descRes, labels, values, null);
        }

        private void addCameraTuningChoice(PreferenceCategory cat, Context ctx, String key,
                                           int titleRes, int descRes,
                                           CharSequence[] labels, int[] values,
                                           java.util.function.IntConsumer onSaved) {
            Preference row = actionPref(cat, ctx, titleRes);
            Runnable sync = () -> {
                int cur = prefs().getInt(key, defaultIntFor(key));
                int idx = 0;
                for (int i = 0; i < values.length; i++) if (values[i] == cur) idx = i;
                row.setSummary(labels[idx] + "\n" + getString(descRes));
            };
            sync.run();
            row.setOnPreferenceClickListener(p -> {
                int cur = prefs().getInt(key, defaultIntFor(key));
                int checked = 0;
                for (int i = 0; i < values.length; i++) if (values[i] == cur) checked = i;
                OneUiDialog.showSingleChoice(host(), getString(titleRes), labels, checked, which -> {
                    if (!saveIntPref(key, values[which])) return;
                    sync.run();
                    if (onSaved != null) onSaved.accept(values[which]);
                    toast(getString(R.string.toast_saved));
                });
                return true;
            });
        }

        private void addCameraTuningSlider(PreferenceCategory cat, Context ctx, String key,
                                           int titleRes, int descRes, int min, int max, int resetValue,
                                           java.util.function.IntFunction<String> formatter) {
            addCameraTuningSlider(cat, ctx, key, titleRes, descRes, min, max, resetValue,
                    formatter, null);
        }

        private void addCameraTuningSlider(PreferenceCategory cat, Context ctx, String key,
                                           int titleRes, int descRes, int min, int max, int resetValue,
                                           java.util.function.IntFunction<String> formatter,
                                           java.util.function.IntConsumer onSaved) {
            Preference row = actionPref(cat, ctx, titleRes);
            Runnable sync = () -> {
                int cur = CameraImageTuning.clamp(prefs().getInt(key, defaultIntFor(key)), min, max);
                row.setSummary(formatter.apply(cur) + "\n" + getString(descRes));
            };
            sync.run();
            row.setOnPreferenceClickListener(p -> {
                int cur = CameraImageTuning.clamp(prefs().getInt(key, defaultIntFor(key)), min, max);
                OneUiDialog.showSlider(host(), getString(titleRes), getString(descRes),
                        min, max, cur, v -> formatter.apply(v),
                        getString(R.string.sb_reset), resetValue, getString(R.string.sb_save),
                        value -> {
                            int saved = CameraImageTuning.clamp(value, min, max);
                            if (!saveIntPref(key, saved)) return;
                            sync.run();
                            if (onSaved != null) onSaved.accept(saved);
                            toast(getString(R.string.toast_saved));
                        });
                return true;
            });
        }

        private void addDisplaySection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_display);
            switchPref(cat, ctx, KEY_DISPLAY_OUTDOOR, R.string.title_display_outdoor, R.string.desc_display_outdoor, true);
            switchPref(cat, ctx, KEY_DISPLAY_SCREEN_MODE, R.string.title_display_screen_mode, R.string.desc_display_screen_mode, true);
            mScreenModeRow = actionPref(cat, ctx, R.string.row_active_profile);
            mScreenModeRow.setOnPreferenceClickListener(p -> {
                pickScreenMode();
                return true;
            });

            switchPref(cat, ctx, KEY_DISPLAY_SCREEN_TIMEOUT, R.string.title_display_screen_timeout, R.string.desc_display_screen_timeout, true);
            mScreenTimeoutRow = actionPref(cat, ctx, R.string.row_screen_timeout);
            mScreenTimeoutRow.setOnPreferenceClickListener(p -> {
                pickScreenTimeout();
                return true;
            });

            switchPref(cat, ctx, KEY_DISPLAY_ACTION_TIMEOUT, R.string.title_display_action_timeout, R.string.desc_display_action_timeout, true);
            mActionTimeoutRow = actionPref(cat, ctx, R.string.row_action_timeout);
            mActionTimeoutRow.setOnPreferenceClickListener(p -> {
                pickActionTimeout();
                return true;
            });

            switchPref(cat, ctx, KEY_DISPLAY_EAD, R.string.title_display_ead, R.string.desc_display_ead, true);
            switchPref(cat, ctx, KEY_DISPLAY_FONTS, R.string.title_display_fonts, R.string.desc_display_fonts, true);
            switchPref(cat, ctx, KEY_DISPLAY_ONEHAND_BLACK_BG,
                    R.string.title_display_onehand_black_bg,
                    R.string.desc_display_onehand_black_bg, false);
        }

        private void addLockScreenSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_lockscreen);
            mLockscreenWidgetRowsRow = actionPref(cat, ctx, R.string.row_lockscreen_widget_rows);
            mLockscreenWidgetRowsRow.setOnPreferenceClickListener(p -> {
                pickLockscreenWidgetRows();
                return true;
            });
            syncLockScreenSummary();
            switchPref(cat, ctx, KEY_LOCKSCREEN_CHARGING_INFO, R.string.title_ls_charging_info,
                    R.string.desc_ls_charging_info, true);
            switchPref(cat, ctx, KEY_LOCKSCREEN_SOFT_REBOOT_BIOMETRICS,
                    R.string.title_ls_soft_reboot_biometrics,
                    R.string.desc_ls_soft_reboot_biometrics, false);
            switchPref(cat, ctx, KEY_LOCKSCREEN_AOD_CLOCK, R.string.title_ls_aod_clock,
                    R.string.desc_ls_aod_clock, false,
                    checked -> host().applyAodClock(checked,
                            prefs().getBoolean(KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER, false)));
            switchPref(cat, ctx, KEY_LOCKSCREEN_AOD_CLOCK_WALLPAPER,
                    R.string.title_ls_aod_clock_wallpaper,
                    R.string.desc_ls_aod_clock_wallpaper, false,
                    checked -> host().applyAodClock(
                            prefs().getBoolean(KEY_LOCKSCREEN_AOD_CLOCK, false), checked));
        }

        private void addRecentsSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_recents);
            switchPref(cat, ctx, KEY_RECENTS_FORCE_STOP, R.string.title_recents_force_stop,
                    R.string.desc_recents_force_stop, true);
            switchPref(cat, ctx, KEY_RECENTS_RESTART, R.string.title_recents_restart,
                    R.string.desc_recents_restart, true);
            switchPref(cat, ctx, KEY_RECENTS_CLEAR_CACHE, R.string.title_recents_clear_cache,
                    R.string.desc_recents_clear_cache, true);
            switchPref(cat, ctx, KEY_RECENTS_SCREENSHOT, R.string.title_recents_screenshot,
                    R.string.desc_recents_screenshot, true);
        }

        private void pickLockscreenWidgetRows() {
            final CharSequence[] labels = {
                    getString(R.string.ls_rows_default),
                    getString(R.string.ls_rows_2),
                    getString(R.string.ls_rows_3)
            };
            final int[] values = {0, 2, 3};
            int cur = prefs().getInt(KEY_LOCKSCREEN_WIDGET_ROWS, 0);
            int checked = cur == 2 ? 1 : (cur == 3 ? 2 : 0);
            OneUiDialog.showSingleChoice(
                    host(),
                    getString(R.string.row_lockscreen_widget_rows),
                    labels,
                    checked,
                    which -> {
                        int val = values[which];
                        if (!saveIntPref(KEY_LOCKSCREEN_WIDGET_ROWS, val)) return;
                        syncLockScreenSummary();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void syncLockScreenSummary() {
            if (mLockscreenWidgetRowsRow == null || getActivity() == null) return;
            int v = prefs().getInt(KEY_LOCKSCREEN_WIDGET_ROWS, 0);
            int res = v == 2 ? R.string.ls_rows_2 : (v == 3 ? R.string.ls_rows_3 : R.string.ls_rows_default);
            mLockscreenWidgetRowsRow.setSummary(res);
        }

        private void addStatusBarSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_statusbar);

            mSbEdgeSpaceRow = actionPref(cat, ctx, R.string.sb_row_edge_space);
            mSbEdgeSpaceRow.setOnPreferenceClickListener(p -> {
                pickEdgeSpace();
                return true;
            });

            mSbItemSpacingRow = actionPref(cat, ctx, R.string.sb_row_item_spacing);
            mSbItemSpacingRow.setOnPreferenceClickListener(p -> {
                pickItemSpacing();
                return true;
            });

            mSbMaxNotifRow = actionPref(cat, ctx, R.string.sb_row_max_notif_icons);
            mSbMaxNotifRow.setOnPreferenceClickListener(p -> {
                pickMaxNotifIcons();
                return true;
            });

            mSbHiddenIconsRow = actionPref(cat, ctx, R.string.sb_row_hidden_icons);
            mSbHiddenIconsRow.setOnPreferenceClickListener(p -> {
                pickHiddenIcons();
                return true;
            });

            switchPref(cat, ctx, KEY_SB_ONE_CONN_ICON, R.string.title_sb_one_conn, R.string.desc_sb_one_conn, false);
            switchPref(cat, ctx, KEY_SB_BACK_BUTTON, R.string.title_sb_back_btn, R.string.desc_sb_back_btn, false);
            mSbPillWidthRow = actionPref(cat, ctx, R.string.sb_row_pill_width);
            mSbPillWidthRow.setOnPreferenceClickListener(p -> {
                pickPillWidth();
                return true;
            });
            mSbHeightRow = actionPref(cat, ctx, R.string.sb_row_status_bar_height);
            mSbHeightRow.setOnPreferenceClickListener(p -> {
                pickStatusBarHeight();
                return true;
            });

            switchPref(cat, ctx, KEY_SB_HIDE_BATTERY_PCT, R.string.title_sb_hide_battery_pct, R.string.desc_sb_hide_battery_pct, false);
            switchPref(cat, ctx, KEY_SB_BURN_IN, R.string.title_sb_burn_in, R.string.desc_sb_burn_in, true);
            switchPref(cat, ctx, KEY_SB_NET_SPEED, R.string.title_sb_net_speed, R.string.desc_sb_net_speed, false);

            mSbNetSpeedModeRow = actionPref(cat, ctx, R.string.sb_row_net_speed_mode);
            mSbNetSpeedModeRow.setOnPreferenceClickListener(p -> {
                pickNetSpeedMode();
                return true;
            });

            mSbNetSpeedAutoHideSwitch = switchPref(
                    cat, ctx, KEY_SB_NET_SPEED_AUTO_HIDE,
                    R.string.title_sb_net_speed_auto_hide, R.string.desc_sb_net_speed_auto_hide, true);
        }

        private void addStatusBarTapsSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_sb_taps);

            switchPref(cat, ctx, KEY_SB_DOUBLE_TAP_SLEEP, R.string.title_sb_double_tap_sleep, R.string.desc_sb_double_tap_sleep, false);
            switchPref(cat, ctx, KEY_SB_TAP_VIBRATE, R.string.title_sb_vibrate, R.string.desc_sb_vibrate, true);

            mSbVibrateStrengthRow = actionPref(cat, ctx, R.string.sb_row_vibrate_strength);
            mSbVibrateStrengthRow.setOnPreferenceClickListener(p -> {
                pickVibrateStrength();
                return true;
            });

            addActionPickerRow(cat, ctx, KEY_SB_TAP_BATTERY, R.string.sb_tap_batt);
            addActionPickerRow(cat, ctx, KEY_SB_LONG_BATTERY, R.string.sb_long_batt);
            addActionPickerRow(cat, ctx, KEY_SB_TAP_CLOCK, R.string.sb_tap_clock);
            addActionPickerRow(cat, ctx, KEY_SB_LONG_CLOCK, R.string.sb_long_clock);
            addActionPickerRow(cat, ctx, KEY_SB_TAP_CAMERA_HOLE, R.string.sb_tap_hole);
            addActionPickerRow(cat, ctx, KEY_SB_LONG_CAMERA_HOLE, R.string.sb_long_hole);
            addActionPickerRow(cat, ctx, KEY_SB_TAP_WIFI, R.string.sb_tap_wifi);
            addActionPickerRow(cat, ctx, KEY_SB_LONG_WIFI, R.string.sb_long_wifi);
            addActionPickerRow(cat, ctx, KEY_SB_TAP_MOBILE, R.string.sb_tap_mobile);
            addActionPickerRow(cat, ctx, KEY_SB_LONG_MOBILE, R.string.sb_long_mobile);
        }

        private void addNotificationsSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_notifications);
            switchPref(cat, ctx, KEY_NOTIF_AUTO_EXPAND, R.string.title_notif_auto_expand, R.string.desc_notif_auto_expand, false);
            switchPref(cat, ctx, KEY_NOTIF_GROUPS_ONE_TAP, R.string.title_notif_groups_one_tap, R.string.desc_notif_groups_one_tap, false);
            switchPref(cat, ctx, KEY_NOTIF_KEEP_SILENT_SMALL, R.string.title_notif_keep_silent_small, R.string.desc_notif_keep_silent_small, true);
            switchPref(cat, ctx, KEY_SHADE_LAG_FIX, R.string.title_shade_lag_fix, R.string.desc_shade_lag_fix, false);
            mHideSystemNotifRow = actionPref(cat, ctx, R.string.row_notif_hide_system);
            mHideSystemNotifRow.setOnPreferenceClickListener(p -> {
                pickSystemNotifCategories();
                return true;
            });
            syncSystemNotifSummary();
        }

        private void addConnectivityCallsSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sub_system_connectivity);
            switchPref(cat, ctx, KEY_SYSTEM_CALL_RECORDING, R.string.title_call_recording, R.string.desc_call_recording, true);
            switchPref(cat, ctx, KEY_TELEPHONY_THIRD_PARTY_CALL_LOGS, R.string.title_third_party_call_logs, R.string.desc_third_party_call_logs, false);
            switchPref(cat, ctx, KEY_SYSTEM_WIFI_PASSWORDS, R.string.title_wifi_passwords, R.string.desc_wifi_passwords, true);
            Preference aiNetworkGuard = actionPref(cat, ctx, R.string.row_ai_network_guard);
            aiNetworkGuard.setSummary(R.string.desc_ai_network_guard);
            aiNetworkGuard.setOnPreferenceClickListener(p -> {
                host().openAiNetworkGuard();
                return true;
            });
            switchPref(cat, ctx, KEY_SYSTEM_ALL_COUNTRY_ISO, R.string.title_all_country_iso, R.string.desc_all_country_iso, true);
            switchPref(cat, ctx, KEY_SYSTEM_SAMSUNG_WALLET_CSC, R.string.title_samsung_wallet_csc, R.string.desc_samsung_wallet_csc, false);
            mWalletRegionRow = actionPref(cat, ctx, R.string.row_samsung_wallet_region);
            mWalletRegionRow.setOnPreferenceClickListener(p -> {
                pickWalletRegion();
                return true;
            });
            syncWalletRegionSummary();
            switchPref(cat, ctx, KEY_WIFI_HOTSPOT_6GHZ,
                    R.string.title_hotspot_6ghz, R.string.desc_hotspot_6ghz, false,
                    checked -> host().applyHotspot6Ghz(checked));

            switchPref(cat, ctx, KEY_NETWORK_MODE_UNLOCK,
                    R.string.title_network_mode_unlock, R.string.desc_network_mode_unlock, false,
                    checked -> host().applyNetworkModeUnlock(checked));

            switchPref(cat, ctx, KEY_APTX_HD, R.string.title_aptx_hd, R.string.desc_aptx_hd, false,
                    checked -> host().applyAptxHd(checked));
        }

        private void addConnectivityAdbSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sub_conn_adb);
            switchPref(cat, ctx, KEY_ADB_VPN, R.string.title_adb_vpn, R.string.desc_adb_vpn, false);

            mAdbTcpRow = actionPref(cat, ctx, R.string.row_adb_tcp);
            mAdbTcpRow.setSummary(R.string.desc_adb_tcp);
            mAdbTcpRow.setOnPreferenceClickListener(p -> {
                MainActivity activity = host();
                sBgExecutor.execute(() -> {
                    int port = AdbEndpointHelper.detectAdbTcpPort();
                    activity.runOnUiThread(() -> {
                        if (!isAdded() || activity.isUiDead()) return;
                        if (port > 0) {
                            activity.stopAdbTcp();
                        } else {
                            activity.startAdbTcp();
                        }
                    });
                });
                return true;
            });

            mAdbAddressRow = actionPref(cat, ctx, R.string.row_adb_address);
            mAdbAddressRow.setOnPreferenceClickListener(p -> {
                copyAdbAddress();
                return true;
            });
            syncAdbAddressSummary();
        }

        private void addAndroidAutoSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory aaCat = category(screen, ctx, R.string.sec_android_auto);
            switchPref(aaCat, ctx, KEY_AA_ALLOW_ALL_APPS,
                    R.string.title_aa_allow_all_apps, R.string.desc_aa_allow_all_apps, false);
            switchPref(aaCat, ctx, KEY_AA_UNLOCK_KEYBOARD,
                    R.string.title_aa_unlock_keyboard, R.string.desc_aa_unlock_keyboard, false);
            switchPref(aaCat, ctx, KEY_AA_BYPASS_RESTRICTIONS,
                    R.string.title_aa_bypass_restrictions, R.string.desc_aa_bypass_restrictions, false);
        }

        void syncAdbAddressSummary() {
            if (mAdbAddressRow == null || !isAdded()) return;
            MainActivity activity = getActivity() instanceof MainActivity
                    ? (MainActivity) getActivity() : null;
            if (activity == null) return;
            sBgExecutor.execute(() -> {
                String ip = AdbEndpointHelper.detectLocalIpv4();
                int port = AdbEndpointHelper.detectAdbTcpPort();
                String endpoint = AdbEndpointHelper.formatEndpoint(ip, port);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (mAdbTcpRow != null) {
                        mAdbTcpRow.setTitle(port > 0
                                ? R.string.row_adb_tcp_disable : R.string.row_adb_tcp);
                    }
                    if (mAdbAddressRow != null) {
                        if (endpoint != null) {
                            mAdbAddressRow.setSummary(endpoint);
                        } else if (ip != null) {
                            mAdbAddressRow.setSummary(getString(R.string.adb_address_inactive, ip));
                        } else {
                            mAdbAddressRow.setSummary(R.string.adb_address_no_ip);
                        }
                    }
                });
            });
        }

        private void copyAdbAddress() {
            if (!isAdded()) return;
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            sBgExecutor.execute(() -> {
                String ip = AdbEndpointHelper.detectLocalIpv4();
                int port = AdbEndpointHelper.detectAdbTcpPort();
                String endpoint = AdbEndpointHelper.formatEndpoint(ip, port);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (mAdbTcpRow != null) {
                        mAdbTcpRow.setTitle(port > 0
                                ? R.string.row_adb_tcp_disable : R.string.row_adb_tcp);
                    }
                    if (mAdbAddressRow != null) {
                        if (endpoint != null) {
                            mAdbAddressRow.setSummary(endpoint);
                        } else if (ip != null) {
                            mAdbAddressRow.setSummary(getString(R.string.adb_address_inactive, ip));
                        } else {
                            mAdbAddressRow.setSummary(R.string.adb_address_no_ip);
                        }
                    }
                    if (endpoint == null) {
                        Toast.makeText(appCtx, R.string.toast_adb_address_unavailable,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ClipboardManager cm = (ClipboardManager) appCtx
                            .getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("adb_address", endpoint));
                    }
                    Toast.makeText(appCtx,
                            appCtx.getString(R.string.toast_adb_address_copied, endpoint),
                            Toast.LENGTH_SHORT).show();
                });
            });
        }

        private void addSystemTweaksSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sub_system_tweaks);
            switchPref(cat, ctx, KEY_SYSTEM_FLAG_SECURE, R.string.title_flag_secure, R.string.desc_flag_secure, true);
            switchPref(cat, ctx, KEY_SYSTEM_TELEMETRY, R.string.title_telemetry, R.string.desc_telemetry, true);
            switchPref(cat, ctx, KEY_SYSTEM_SETTINGS_HOME_ROW, R.string.title_settings_home_row, R.string.desc_settings_home_row, false);
            switchPref(cat, ctx, KEY_SETTINGS_SEARCH_AI, R.string.title_settings_search_ai, R.string.desc_settings_search_ai, false);
            switchPref(cat, ctx, KEY_SYSTEM_APP_INFO_DETAILS, R.string.title_app_info_details, R.string.desc_app_info_details, true);
            switchPref(cat, ctx, KEY_SYSTEM_APP_LANGUAGE_ALL_APPS, R.string.title_app_language_all_apps, R.string.desc_app_language_all_apps, false);
            switchPref(cat, ctx, KEY_SYSTEM_SHARE_APK, R.string.title_system_share_apk, R.string.desc_system_share_apk, true);
            switchPref(cat, ctx, KEY_LAUNCHER_FINDER_ENTER_FIRST,
                    R.string.title_launcher_finder_enter_first, R.string.desc_launcher_finder_enter_first, false);
            switchPref(cat, ctx, KEY_QUICKSHARE_TAP_TO_SHARE, R.string.title_quickshare_tap_to_share, R.string.desc_quickshare_tap_to_share, false);
            switchPref(cat, ctx, KEY_SYSTEM_DUAL_MESSENGER_ALL_APPS, R.string.title_dual_messenger_all_apps, R.string.desc_dual_messenger_all_apps, false);
            switchPref(cat, ctx, KEY_SYSTEM_EXTENDED_POWER_MENU, R.string.title_extended_power_menu, R.string.desc_extended_power_menu, false);
            switchPref(cat, ctx, KEY_SYSTEM_FP_IMPROVE_ACCURACY, R.string.title_fp_improve_accuracy, R.string.desc_fp_improve_accuracy, true);
            switchPref(cat, ctx, KEY_SYSTEM_DISABLE_SAFE_VOLUME,
                    R.string.title_sys_disable_safe_volume,
                    R.string.desc_sys_disable_safe_volume, false);
            switchPref(cat, ctx, KEY_SYSTEM_ALLOW_APK_DOWNGRADE,
                    R.string.title_sys_allow_apk_downgrade,
                    R.string.desc_sys_allow_apk_downgrade, false);
            switchPref(cat, ctx, KEY_SYSTEM_DISABLE_AUTO_MEMORY_CLEANING,
                    R.string.title_sys_disable_auto_memory_cleaning,
                    R.string.desc_sys_disable_auto_memory_cleaning, false);
            mVolumeStepsRow = actionPref(cat, ctx, R.string.row_sys_volume_steps);
            mVolumeStepsRow.setOnPreferenceClickListener(p -> {
                pickVolumeSteps();
                return true;
            });
            syncVolumeStepsSummary();
            switchPref(cat, ctx, KEY_GALAXY_STORE_NO_ADS, R.string.title_galaxy_store_no_ads, R.string.desc_galaxy_store_no_ads, false);
            switchPref(cat, ctx, KEY_SYSTEM_BLOCK_AUTO_UPDATE, R.string.title_block_auto_update, R.string.desc_block_auto_update, false);
            mBlockAutoUpdateAppsRow = actionPref(cat, ctx, R.string.row_block_auto_update_apps);
            mBlockAutoUpdateAppsRow.setOnPreferenceClickListener(p -> {
                pickBlockedAutoUpdateApps();
                return true;
            });
            syncBlockedAutoUpdateAppsSummary();

            switchPref(cat, ctx, KEY_SYSTEM_DISABLE_OTA_UPDATES, R.string.title_sys_disable_ota_updates,
                    R.string.desc_sys_disable_ota_updates, false,
                    checked -> host().applyOtaUpdatesDisabled(checked));

            mDateFormatRow = actionPref(cat, ctx, R.string.row_sys_date_format);
            mDateFormatRow.setOnPreferenceClickListener(p -> {
                pickDateFormat();
                return true;
            });
            syncDateFormatSummary();

            switchPref(cat, ctx, KEY_SYSTEM_VULKAN_RENDERER,
                    R.string.title_vulkan, R.string.desc_vulkan, false,
                    checked -> host().applyVulkanRenderer(checked));
        }

        private void addGboardSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory gboardCat = category(screen, ctx, R.string.sec_gboard);
            switchPref(gboardCat, ctx, KEY_SYSTEM_GBOARD_RAMBLER,
                    R.string.title_gboard_rambler, R.string.desc_gboard_rambler, false,
                    checked -> host().applyGboardRambler(checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_WRITING_TOOLS,
                    R.string.title_gboard_writing_tools, R.string.desc_gboard_writing_tools, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.WRITING_TOOLS, checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_AMOLED_DARK,
                    R.string.title_gboard_amoled_dark, R.string.desc_gboard_amoled_dark, false);
            switchPref(gboardCat, ctx, KEY_GBOARD_BACKUP_RESTORE,
                    R.string.title_gboard_backup_restore, R.string.desc_gboard_backup_restore, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.BACKUP_RESTORE, checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_CLEAN_CLIPBOARD_LINKS,
                    R.string.title_gboard_clean_clipboard_links, R.string.desc_gboard_clean_clipboard_links, false);
            switchPref(gboardCat, ctx, KEY_GBOARD_EMOJI_PALETTE_V2,
                    R.string.title_gboard_emoji_palette_v2, R.string.desc_gboard_emoji_palette_v2, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.EMOJI_PALETTE_V2, checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_QUICK_MAGIC_EMOJI,
                    R.string.title_gboard_quick_magic_emoji, R.string.desc_gboard_quick_magic_emoji, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.QUICK_MAGIC_EMOJI, checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_OCR,
                    R.string.title_gboard_ocr, R.string.desc_gboard_ocr, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.OCR, checked));
            switchPref(gboardCat, ctx, KEY_GBOARD_EXTENDED_CLIPBOARD,
                    R.string.title_gboard_extended_clipboard, R.string.desc_gboard_extended_clipboard, false,
                    checked -> host().applyGboardFeature(GboardFlags.Feature.EXTENDED_CLIPBOARD, checked));
        }

        private void addGooglePhotosSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory photosCat = category(screen, ctx, R.string.sec_google_photos);
            switchPref(photosCat, ctx, KEY_PHOTOS_PIXEL_XL_SPOOF,
                    R.string.title_photos_pixel_xl_spoof, R.string.desc_photos_pixel_xl_spoof, false);
        }

        private void addGoogleMapsSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory mapsCat = category(screen, ctx, R.string.sec_google_maps);
            switchPref(mapsCat, ctx, KEY_MAPS_ENABLE_SPEEDOMETER,
                    R.string.title_maps_enable_speedometer, R.string.desc_maps_enable_speedometer, false);
            Preference chimeRow = actionPref(mapsCat, ctx, R.string.title_maps_speeding_chime);
            final String[] chimeLabels = {
                    getString(R.string.maps_speeding_chime_off),
                    getString(R.string.maps_speeding_chime_at_limit),
                    getString(R.string.maps_speeding_chime_red),
                    getString(R.string.maps_speeding_chime_far),
            };
            int curChime = Math.max(GoogleMapsHooks.CHIME_OFF,
                    Math.min(GoogleMapsHooks.CHIME_FAR, prefs().getInt(KEY_MAPS_SPEEDING_CHIME, GoogleMapsHooks.CHIME_OFF)));
            chimeRow.setSummary(chimeLabels[curChime] + "\n"
                    + getString(R.string.desc_maps_speeding_chime));
            chimeRow.setOnPreferenceClickListener(p -> {
                int selected = Math.max(GoogleMapsHooks.CHIME_OFF,
                        Math.min(GoogleMapsHooks.CHIME_FAR, prefs().getInt(KEY_MAPS_SPEEDING_CHIME, GoogleMapsHooks.CHIME_OFF)));
                OneUiDialog.showSingleChoice(host(), getString(R.string.title_maps_speeding_chime),
                        chimeLabels, selected, idx -> {
                            if (!saveIntPref(KEY_MAPS_SPEEDING_CHIME, idx)) return;
                            chimeRow.setSummary(chimeLabels[idx] + "\n"
                                    + getString(R.string.desc_maps_speeding_chime));
                            toast(getString(R.string.toast_saved));
                        });
                return true;
            });
            switchPref(mapsCat, ctx, KEY_MAPS_FORCE_ZOOM_BUTTONS,
                    R.string.title_maps_force_zoom_buttons, R.string.desc_maps_force_zoom_buttons, false);
            switchPref(mapsCat, ctx, KEY_MAPS_HIDE_ADS,
                    R.string.title_maps_hide_ads, R.string.desc_maps_hide_ads, false);
            switchPref(mapsCat, ctx, KEY_MAPS_POWER_SAVING_MODE,
                    R.string.title_maps_power_saving_mode, R.string.desc_maps_power_saving_mode, false);
            switchPref(mapsCat, ctx, KEY_MAPS_HIGH_REFRESH_RATE,
                    R.string.title_maps_high_refresh_rate, R.string.desc_maps_high_refresh_rate, false);
            switchPref(mapsCat, ctx, KEY_MAPS_BLACK_THEME,
                    R.string.title_maps_black_theme, R.string.desc_maps_black_theme, false);
            switchPref(mapsCat, ctx, KEY_MAPS_REMOVE_TELEMETRY,
                    R.string.title_maps_remove_telemetry, R.string.desc_maps_remove_telemetry, false);
        }

        private void addGoogleDiscoverSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory discCat = category(screen, ctx, R.string.sec_google_discover);
            switchPref(discCat, ctx, KEY_DISCOVER_HIDE_ADS,
                    R.string.title_discover_hide_ads, R.string.desc_discover_hide_ads, false);
        }

        private void addUpdateSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_updates);
            switchPref(cat, ctx, KEY_AUTO_UPDATE, R.string.title_auto_update, R.string.desc_auto_update, true);

            Preference checkUpdates = actionPref(cat, ctx, R.string.row_check_updates);
            checkUpdates.setSummary(getString(R.string.val_version, AppUpdater.getCurrentVersion(ctx)));
            checkUpdates.setOnPreferenceClickListener(p -> {
                AppUpdater.checkNow(host(), prefs());
                return true;
            });
        }

        private void addRestartAndBackupSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_maintenance);
            Preference restartSysUi = actionPref(cat, ctx, R.string.row_restart_systemui);
            restartSysUi.setSummary(R.string.val_restart_systemui);
            restartSysUi.setOnPreferenceClickListener(p -> {
                OneUiDialog.showConfirm(
                        host(),
                        getString(R.string.row_restart_systemui),
                        getString(R.string.confirm_restart_systemui_msg),
                        getString(R.string.action_restart),
                        this::restartSystemUi);
                return true;
            });

            Preference restartAll = actionPref(cat, ctx, R.string.row_restart_patched_apps);
            restartAll.setSummary(R.string.val_restart_patched_apps);
            restartAll.setOnPreferenceClickListener(p -> {
                PatchedAppRestarter.Plan plan = PatchedAppRestarter.buildPlan(
                        getResources().getStringArray(R.array.xposed_scope));
                OneUiDialog.showConfirm(
                        host(),
                        getString(R.string.row_restart_patched_apps),
                        getString(R.string.confirm_restart_patched_apps_msg, plan.totalCount()),
                        getString(R.string.action_restart),
                        () -> host().restartPatchedAppsNow(plan));
                return true;
            });

            Preference softReboot = actionPref(cat, ctx, R.string.row_soft_reboot);
            softReboot.setSummary(R.string.val_soft_reboot);
            softReboot.setOnPreferenceClickListener(p -> {
                OneUiDialog.showConfirm(
                        host(),
                        getString(R.string.row_soft_reboot),
                        getString(R.string.confirm_soft_reboot_msg),
                        getString(R.string.action_restart),
                        () -> host().restartZygoteNow(() -> {
                            host().clearRestartPending();
                            if (host().mRestartFab != null) host().mRestartFab.setVisibility(View.GONE);
                        }));
                return true;
            });

            switchPref(cat, ctx, KEY_SYSTEM_SOFT_REBOOT_PERF_FIX,
                    R.string.title_soft_reboot_perf_fix, R.string.desc_soft_reboot_perf_fix, true,
                    checked -> {
                        if (checked) sRootExecutor.execute(SoftRebootPerfFix::healIfStale);
                    });

            Preference fixSoftRebootPerf = actionPref(cat, ctx, R.string.row_fix_soft_reboot_perf);
            fixSoftRebootPerf.setSummary(R.string.val_fix_soft_reboot_perf);
            fixSoftRebootPerf.setOnPreferenceClickListener(p -> {
                host().fixSoftRebootPerfNow();
                return true;
            });

            addBackupSection(screen, ctx);

            Preference footer = new Preference(ctx);
            footer.setSummary(R.string.footer_note);
            footer.setPersistent(false);
            footer.setSelectable(false);
            footer.setIconSpaceReserved(false);
            screen.addPreference(footer);
        }

        // ---------------------------------------------------------- action pickers

        private void addActionPickerRow(PreferenceCategory cat, Context ctx, String prefKey, int titleRes) {
            String title = getString(titleRes);
            Preference row = actionPref(cat, ctx, titleRes);
            row.setSummary(StatusBarActions.formatLabel(ctx, prefs().getString(prefKey, StatusBarActions.ACTION_NONE)));
            row.setOnPreferenceClickListener(p -> {
                String cur = prefs().getString(prefKey, StatusBarActions.ACTION_NONE);
                String matchId = (cur != null && cur.startsWith(StatusBarActions.ACTION_APP_PREFIX))
                        ? StatusBarActions.ACTION_APP
                        : cur;
                int sel = 0;
                CharSequence[] labels = new CharSequence[StatusBarActions.ACTION_IDS.length];
                for (int i = 0; i < StatusBarActions.ACTION_IDS.length; i++) {
                    String id = StatusBarActions.ACTION_IDS[i];
                    labels[i] = getString(StatusBarActions.labelResFor(id));
                    if (id.equals(matchId)) sel = i;
                }
                OneUiDialog.showSingleChoice(
                        host(),
                        title,
                        labels,
                        sel,
                        idx -> {
                            String picked = StatusBarActions.ACTION_IDS[idx];
                            if (StatusBarActions.ACTION_APP.equals(picked)) {
                                pickAppForAction(prefKey, row);
                                return;
                            }
                            if (!saveStringPref(prefKey, picked)) return;
                            row.setSummary(labels[idx]);
                            toast(getString(R.string.toast_saved));
                        },
                        getString(R.string.sb_action_test),
                        idx -> {
                            String testId = StatusBarActions.ACTION_IDS[idx];
                            if (StatusBarActions.ACTION_APP.equals(testId)) {
                                String saved = prefs().getString(prefKey, StatusBarActions.ACTION_NONE);
                                if (saved != null && saved.startsWith(StatusBarActions.ACTION_APP_PREFIX)) {
                                    StatusBarActions.performHaptic(
                                            host(),
                                            prefs().getBoolean(KEY_SB_TAP_VIBRATE, true),
                                            prefs().getInt(KEY_SB_TAP_VIBRATE_STRENGTH, 1));
                                    StatusBarActions.execute(host(), saved);
                                } else {
                                    pickAppForAction(prefKey, row);
                                }
                                return;
                            }
                            StatusBarActions.performHaptic(
                                    host(),
                                    prefs().getBoolean(KEY_SB_TAP_VIBRATE, true),
                                    prefs().getInt(KEY_SB_TAP_VIBRATE_STRENGTH, 1));
                            StatusBarActions.execute(host(), testId);
                        });
                return true;
            });
        }

        private static List<Map.Entry<String, String>> queryLaunchableApps(
                Context appCtx, boolean excludeSelf, boolean lockableOnly) {
            PackageManager pm = appCtx.getPackageManager();
            Intent mainIntent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
            String selfPkg = appCtx.getPackageName();
            Map<String, String> byPkg = new LinkedHashMap<>();
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri == null || ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if ((excludeSelf && pkg.equals(selfPkg))
                            || (lockableOnly && !AppLockPolicy.canLockPackage(pkg))
                            || byPkg.containsKey(pkg)) {
                        continue;
                    }
                    CharSequence labelCs = ri.loadLabel(pm);
                    String label = labelCs != null ? labelCs.toString().trim() : pkg;
                    byPkg.put(pkg, label.isEmpty() ? pkg : label);
                }
            }
            List<Map.Entry<String, String>> entries = new ArrayList<>(byPkg.entrySet());
            Collections.sort(entries, (a, b) -> {
                int c = a.getValue().compareToIgnoreCase(b.getValue());
                return c != 0 ? c : a.getKey().compareTo(b.getKey());
            });
            return entries;
        }

        private void pickAppForAction(String prefKey, Preference row) {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            sBgExecutor.execute(() -> {
                List<Map.Entry<String, String>> entries = queryLaunchableApps(appCtx, false, false);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (entries.isEmpty()) {
                        toast(getString(R.string.sb_act_app_none_found));
                        return;
                    }
                    String cur = prefs().getString(prefKey, StatusBarActions.ACTION_NONE);
                    String curPkg = (cur != null && cur.startsWith(StatusBarActions.ACTION_APP_PREFIX))
                            ? cur.substring(StatusBarActions.ACTION_APP_PREFIX.length())
                            : null;
                    int sel = 0;
                    CharSequence[] labels = new CharSequence[entries.size()];
                    String[] pkgs = new String[entries.size()];
                    for (int i = 0; i < entries.size(); i++) {
                        pkgs[i] = entries.get(i).getKey();
                        labels[i] = entries.get(i).getValue();
                        if (pkgs[i].equals(curPkg)) sel = i;
                    }
                    OneUiDialog.showSingleChoice(
                            host(),
                            getString(R.string.sb_act_app_pick_title),
                            labels,
                            sel,
                            idx -> {
                                String actionVal = StatusBarActions.ACTION_APP_PREFIX + pkgs[idx];
                                if (!saveStringPref(prefKey, actionVal)) return;
                                row.setSummary(StatusBarActions.formatLabel(appCtx, actionVal));
                                toast(getString(R.string.toast_saved));
                            },
                            getString(R.string.sb_action_test),
                            idx -> {
                                StatusBarActions.performHaptic(
                                        host(),
                                        prefs().getBoolean(KEY_SB_TAP_VIBRATE, true),
                                        prefs().getInt(KEY_SB_TAP_VIBRATE_STRENGTH, 1));
                                StatusBarActions.execute(host(), StatusBarActions.ACTION_APP_PREFIX + pkgs[idx]);
                            });
                });
            });
        }

        // ---------------------------------------------------------- status bar pickers

        private void pickEdgeSpace() {
            final CharSequence[] options = {
                    getString(R.string.sb_edge_samsung),
                    getString(R.string.sb_edge_tight),
                    getString(R.string.sb_edge_custom)
            };
            int curMode = Math.max(0, Math.min(2, prefs().getInt(KEY_SB_EDGE_MODE, 0)));
            OneUiDialog.showSingleChoice(host(), getString(R.string.sb_row_edge_space), options, curMode, idx -> {
                if (idx == 2) {
                    int curDp = prefs().getInt(KEY_SB_EDGE_DP, 4);
                    OneUiDialog.showInput(host(), getString(R.string.sb_edge_custom_title),
                            getString(R.string.sb_edge_custom_hint), String.valueOf(curDp),
                            getString(R.string.action_set), value -> {
                                try {
                                    int dp = Math.max(0, Math.min(32, Integer.parseInt(value)));
                                    if (!saveIntPref(KEY_SB_EDGE_MODE, 2)
                                            || !saveIntPref(KEY_SB_EDGE_DP, dp)) {
                                        return;
                                    }
                                    syncStatusBarSummaries();
                                    toast(getString(R.string.toast_saved));
                                } catch (NumberFormatException e) {
                                    toast(getString(R.string.toast_invalid_value));
                                }
                            });
                } else {
                    if (!saveIntPref(KEY_SB_EDGE_MODE, idx)) return;
                    syncStatusBarSummaries();
                    toast(getString(R.string.toast_saved));
                }
            });
        }

        private void pickItemSpacing() {
            int cur = prefs().getInt(KEY_SB_ITEM_SPACING, -1);
            int start = cur < 0 ? 4 : Math.max(0, Math.min(12, cur));
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.sb_row_item_spacing),
                    getString(R.string.sb_item_spacing_sub),
                    0, 12, start,
                    v -> getString(R.string.sb_item_spacing_val, v),
                    getString(R.string.sb_reset), -1,
                    getString(R.string.sb_save),
                    value -> {
                        if (!saveIntPref(KEY_SB_ITEM_SPACING, value)) return;
                        syncStatusBarSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickMaxNotifIcons() {
            int cur = prefs().getInt(KEY_SB_MAX_NOTIF_ICONS, 0);
            int start = cur <= 0 ? 3 : Math.max(1, Math.min(10, cur));
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.sb_row_max_notif_icons),
                    getString(R.string.sb_max_notif_sub),
                    1, 10, start,
                    v -> getString(R.string.sb_max_notif_val, v),
                    getString(R.string.sb_reset), 0,
                    getString(R.string.sb_save),
                    value -> {
                        if (!saveIntPref(KEY_SB_MAX_NOTIF_ICONS, value)) return;
                        syncStatusBarSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickStatusBarHeight() {
            int cur = prefs().getInt(KEY_SB_HEIGHT_DP, -1);
            int start = cur < 0 ? 24 : Math.max(24, Math.min(64, cur));
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.sb_row_status_bar_height),
                    getString(R.string.sb_status_bar_height_sub),
                    24, 64, start,
                    v -> getString(R.string.sb_status_bar_height_val, v),
                    getString(R.string.sb_reset), -1,
                    getString(R.string.sb_save),
                    value -> {
                        int dp = value <= 0 ? -1 : Math.max(24, Math.min(64, value));
                        if (!saveIntPref(KEY_SB_HEIGHT_DP, dp)) return;
                        if (host().systemUiOutdated()) host().markRestartPending();
                        syncStatusBarSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickPillWidth() {
            int cur = prefs().getInt(KEY_SB_PILL_WIDTH, -1);
            int start = cur < 0 ? 0 : Math.max(0, Math.min(100, cur));
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.sb_row_pill_width),
                    getString(R.string.sb_pill_width_sub),
                    0, 100, start,
                    v -> getString(R.string.sb_pill_width_val, v),
                    getString(R.string.sb_reset), -1,
                    getString(R.string.sb_save),
                    value -> {
                        if (!saveIntPref(KEY_SB_PILL_WIDTH, value)) return;
                        if (host().systemUiOutdated()) host().markRestartPending();
                        syncStatusBarSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickPsmRefreshRate() {
            final CharSequence[] labels = {
                    getString(R.string.psm_rate_stock),
                    getString(R.string.psm_rate_90),
                    getString(R.string.psm_rate_120)
            };
            final int[] values = {0, 90, 120};
            int cur = prefs().getInt(KEY_BATTERY_PSM_REFRESH_RATE, 0);
            int checked = cur == 90 ? 1 : (cur == 120 ? 2 : 0);
            OneUiDialog.showSingleChoice(
                    host(),
                    getString(R.string.title_battery_psm_refresh),
                    labels,
                    checked,
                    which -> {
                        int val = values[which];
                        if (!saveIntPref(KEY_BATTERY_PSM_REFRESH_RATE, val)) return;
                        syncPsmRefreshSummary();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void syncDateFormatSummary() {
            if (mDateFormatRow == null) return;
            String fmt = prefs().getString(KEY_SYSTEM_DATE_FORMAT, "");
            mDateFormatRow.setSummary(fmt.isEmpty()
                    ? getString(R.string.date_format_system) : fmt);
        }

        private void pickDateFormat() {
            final String[] values = DATE_FORMAT_VALUES;
            final CharSequence[] labels = new CharSequence[values.length];
            String cur = prefs().getString(KEY_SYSTEM_DATE_FORMAT, "");
            int checked = 0;
            for (int i = 0; i < values.length; i++) {
                labels[i] = values[i].isEmpty() ? getString(R.string.date_format_system) : values[i];
                if (values[i].equals(cur)) checked = i;
            }
            OneUiDialog.showSingleChoice(
                    host(),
                    getString(R.string.row_sys_date_format),
                    labels,
                    checked,
                    index -> {
                        String chosen = values[index];
                        prefs().edit().putString(KEY_SYSTEM_DATE_FORMAT, chosen).apply();
                        host().applyDateFormat(chosen);
                        syncDateFormatSummary();
                    });
        }

        private void syncPsmRefreshSummary() {
            if (mPsmRateRow == null) return;
            int v = prefs().getInt(KEY_BATTERY_PSM_REFRESH_RATE, 0);
            mPsmRateRow.setSummary(v == 90 ? R.string.psm_rate_90
                    : (v == 120 ? R.string.psm_rate_120 : R.string.psm_rate_stock));
        }

        private void pickChargeLimit() {
            int cur = prefs().getInt(KEY_BATTERY_CHARGE_LIMIT, 0);
            int start = cur > 0 ? ChargeLimitController.normalizeLimit(cur) : 85;
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.title_battery_charge_limit),
                    getString(R.string.desc_battery_charge_limit),
                    ChargeLimitController.MIN_LIMIT, ChargeLimitController.MAX_LIMIT, start,
                    v -> getString(R.string.battery_charge_limit_val, v),
                    getString(R.string.battery_charge_limit_off), ChargeLimitController.OFF,
                    getString(R.string.sb_save),
                    value -> {
                        int normalized = ChargeLimitController.normalizeLimit(value);
                        if (!saveIntPref(KEY_BATTERY_CHARGE_LIMIT, normalized)) return;
                        ChargeLimitController.apply(host(), normalized, () -> {
                            if (isAdded()) setRowSummary(mBattProtectRow, protectionLabel());
                        });
                        syncChargeLimitSummary();
                        setRowSummary(mBattProtectRow, protectionLabel());
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void syncChargeLimitSummary() {
            if (mChargeLimitRow == null) return;
            int v = ChargeLimitController.normalizeLimit(
                    prefs().getInt(KEY_BATTERY_CHARGE_LIMIT, ChargeLimitController.OFF));
            mChargeLimitRow.setSummary(v > 0
                    ? getString(R.string.battery_charge_limit_val, v)
                    : getString(R.string.battery_charge_limit_off));
        }

        private void pickDozeExclusions() {
            pickMultiPackages(KEY_BATTERY_DOZE_EXCLUSIONS, R.string.row_battery_doze_exclusions,
                    this::syncDozeExclusionsSummary);
        }

        private void syncDozeExclusionsSummary() {
            syncPackageCountSummary(mDozeExclusionsRow, KEY_BATTERY_DOZE_EXCLUSIONS,
                    R.string.doze_exclusions_none, R.string.doze_exclusions_count);
        }

        private void pickBlockedAutoUpdateApps() {
            pickMultiPackages(KEY_SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES, R.string.row_block_auto_update_apps,
                    this::syncBlockedAutoUpdateAppsSummary);
        }

        private void syncBlockedAutoUpdateAppsSummary() {
            syncPackageCountSummary(mBlockAutoUpdateAppsRow, KEY_SYSTEM_BLOCK_AUTO_UPDATE_PACKAGES,
                    R.string.block_auto_update_apps_none, R.string.block_auto_update_apps_count);
        }

        private void pickMultiPackages(String prefKey, int titleRes, Runnable afterSave) {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            sBgExecutor.execute(() -> {
                List<Map.Entry<String, String>> entries = queryLaunchableApps(appCtx, false, false);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (entries.isEmpty()) {
                        toast(getString(R.string.sb_act_app_none_found));
                        return;
                    }
                    Set<String> current = AutoUpdateBlockPolicy.parsePackages(
                            prefs().getString(prefKey, ""));
                    CharSequence[] labels = new CharSequence[entries.size()];
                    String[] pkgs = new String[entries.size()];
                    boolean[] checked = new boolean[entries.size()];
                    for (int i = 0; i < entries.size(); i++) {
                        pkgs[i] = entries.get(i).getKey();
                        labels[i] = entries.get(i).getValue();
                        checked[i] = current.contains(pkgs[i]);
                    }
                    OneUiDialog.showMultiChoice(
                            host(),
                            getString(titleRes),
                            labels,
                            checked,
                            getString(R.string.sb_save),
                            selected -> {
                                List<String> chosen = new ArrayList<>();
                                for (int i = 0; i < pkgs.length; i++) {
                                    if (selected[i]) chosen.add(pkgs[i]);
                                }
                                Collections.sort(chosen);
                                String csv = String.join(",", chosen);
                                if (!saveStringPref(prefKey, csv)) return;
                                if (afterSave != null) afterSave.run();
                                toast(getString(R.string.toast_saved));
                            });
                });
            });
        }

        private void syncPackageCountSummary(Preference row, String prefKey, int noneRes, int countRes) {
            if (row == null) return;
            int count = AutoUpdateBlockPolicy.parsePackages(
                    prefs().getString(prefKey, "")).size();
            row.setSummary(count == 0 ? getString(noneRes) : getString(countRes, count));
        }

        private void pickHiddenIcons() {
            String raw = Settings.Secure.getString(host().getContentResolver(), "icon_blacklist");
            if (raw == null || raw.isEmpty()) {
                raw = prefs().getString(KEY_SB_HIDDEN_ICONS, "");
            }
            Set<String> active = new HashSet<>();
            if (raw != null && !raw.isEmpty() && !"null".equals(raw.trim())) {
                for (String s : raw.split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) active.add(t);
                }
            }
            CharSequence[] labels = new CharSequence[STATUS_ICON_SLOT_GROUPS.length];
            boolean[] checked = new boolean[STATUS_ICON_SLOT_GROUPS.length];
            for (int i = 0; i < STATUS_ICON_SLOT_GROUPS.length; i++) {
                labels[i] = getString(STATUS_ICON_LABELS[i]);
                boolean any = false;
                for (String sl : STATUS_ICON_SLOT_GROUPS[i]) {
                    if (active.contains(sl)) {
                        any = true;
                        break;
                    }
                }
                checked[i] = any;
            }
            final String baseBlacklist = raw == null ? "" : raw;
            OneUiDialog.showMultiChoice(
                    host(),
                    getString(R.string.sb_row_hidden_icons),
                    labels,
                    checked,
                    getString(R.string.sb_save),
                    res -> {
                        Set<String> managedSlots = new HashSet<>();
                        List<String> wantSlots = new ArrayList<>();
                        for (int i = 0; i < STATUS_ICON_SLOT_GROUPS.length; i++) {
                            for (String sl : STATUS_ICON_SLOT_GROUPS[i]) {
                                managedSlots.add(sl);
                                if (res[i] && !wantSlots.contains(sl)) {
                                    wantSlots.add(sl);
                                }
                            }
                        }
                        List<String> merged = new ArrayList<>();
                        if (!baseBlacklist.trim().equals("null")) {
                            for (String s : baseBlacklist.split(",")) {
                                String t = s.trim();
                                if (!t.isEmpty() && !managedSlots.contains(t) && !merged.contains(t)) {
                                    merged.add(t);
                                }
                            }
                        }
                        for (String sl : wantSlots) {
                            if (!merged.contains(sl)) merged.add(sl);
                        }
                        StringBuilder sb = new StringBuilder();
                        for (String sl : merged) {
                            if (sb.length() > 0) sb.append(',');
                            sb.append(sl);
                        }
                        String joined = sb.toString();
                        if (!saveStringPref(KEY_SB_HIDDEN_ICONS, joined)) return;
                        putSecureSetting("icon_blacklist", joined);
                        syncStatusBarSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickVibrateStrength() {
            final CharSequence[] options = {
                    getString(R.string.sb_vib_light),
                    getString(R.string.sb_vib_medium),
                    getString(R.string.sb_vib_strong)
            };
            int cur = Math.max(0, Math.min(2, prefs().getInt(KEY_SB_TAP_VIBRATE_STRENGTH, 1)));
            OneUiDialog.showSingleChoice(host(), getString(R.string.sb_row_vibrate_strength), options, cur, idx -> {
                if (!saveIntPref(KEY_SB_TAP_VIBRATE_STRENGTH, idx)) return;
                syncVibrateStrengthSummary();
                StatusBarActions.performHaptic(host(), prefs().getBoolean(KEY_SB_TAP_VIBRATE, true), idx);
                toast(getString(R.string.toast_saved));
            });
        }

        private void pickNetSpeedMode() {
            final CharSequence[] options = {
                    getString(R.string.sb_net_mode_total),
                    getString(R.string.sb_net_mode_both),
                    getString(R.string.sb_net_mode_down)
            };
            int cur = Math.max(0, Math.min(2, prefs().getInt(KEY_SB_NET_SPEED_MODE, 0)));
            OneUiDialog.showSingleChoice(host(), getString(R.string.sb_row_net_speed_mode), options, cur, idx -> {
                if (!saveIntPref(KEY_SB_NET_SPEED_MODE, idx)) return;
                syncStatusBarSummaries();
                toast(getString(R.string.toast_saved));
            });
        }

        private void syncStatusBarSummaries() {
            if (getActivity() == null) return;
            if (mSbEdgeSpaceRow != null) {
                int mode = prefs().getInt(KEY_SB_EDGE_MODE, 0);
                if (mode == 1) {
                    mSbEdgeSpaceRow.setSummary(R.string.sb_edge_tight);
                } else if (mode == 2) {
                    mSbEdgeSpaceRow.setSummary(getString(R.string.sb_edge_custom_val, prefs().getInt(KEY_SB_EDGE_DP, 4)));
                } else {
                    mSbEdgeSpaceRow.setSummary(R.string.sb_edge_samsung);
                }
            }
            if (mSbItemSpacingRow != null) {
                int sp = prefs().getInt(KEY_SB_ITEM_SPACING, -1);
                mSbItemSpacingRow.setSummary(sp < 0
                        ? getString(R.string.sb_edge_samsung)
                        : getString(R.string.sb_item_spacing_val, sp));
            }
            if (mSbMaxNotifRow != null) {
                int max = prefs().getInt(KEY_SB_MAX_NOTIF_ICONS, 0);
                mSbMaxNotifRow.setSummary(max <= 0
                        ? getString(R.string.sb_edge_samsung)
                        : getString(R.string.sb_max_notif_val, max));
            }
            if (mSbPillWidthRow != null) {
                int pw = prefs().getInt(KEY_SB_PILL_WIDTH, -1);
                mSbPillWidthRow.setSummary(pw <= 0
                        ? getString(R.string.sb_edge_samsung)
                        : getString(R.string.sb_pill_width_val, pw));
            }
            if (mSbHeightRow != null) {
                int h = prefs().getInt(KEY_SB_HEIGHT_DP, -1);
                mSbHeightRow.setSummary(h <= 0
                        ? getString(R.string.sb_edge_samsung)
                        : getString(R.string.sb_status_bar_height_val, h));
            }
            if (mSbHiddenIconsRow != null) {
                String raw = Settings.Secure.getString(host().getContentResolver(), "icon_blacklist");
                if (raw == null) raw = prefs().getString(KEY_SB_HIDDEN_ICONS, "");
                Set<String> active = new HashSet<>();
                if (raw != null && !raw.isEmpty() && !"null".equals(raw.trim())) {
                    for (String s : raw.split(",")) {
                        String t = s.trim();
                        if (!t.isEmpty()) active.add(t);
                    }
                }
                int count = 0;
                for (String[] grp : STATUS_ICON_SLOT_GROUPS) {
                    for (String sl : grp) {
                        if (active.contains(sl)) {
                            count++;
                            break;
                        }
                    }
                }
                mSbHiddenIconsRow.setSummary(count == 0
                        ? getString(R.string.sb_hidden_none)
                        : getString(R.string.sb_hidden_count, count));
            }
            if (mSbNetSpeedModeRow != null) {
                int mode = prefs().getInt(KEY_SB_NET_SPEED_MODE, 0);
                int res = mode == 1 ? R.string.sb_net_mode_both
                        : (mode == 2 ? R.string.sb_net_mode_down : R.string.sb_net_mode_total);
                mSbNetSpeedModeRow.setSummary(res);
            }
        }

        private void syncVibrateStrengthSummary() {
            if (mSbVibrateStrengthRow == null || getActivity() == null) return;
            int cur = prefs().getInt(KEY_SB_TAP_VIBRATE_STRENGTH, 1);
            int res = cur == 0 ? R.string.sb_vib_light : (cur == 2 ? R.string.sb_vib_strong : R.string.sb_vib_medium);
            mSbVibrateStrengthRow.setSummary(res);
        }

        private void syncDependencies() {
            boolean modeOn = prefs().getBoolean(KEY_DISPLAY_SCREEN_MODE, true);
            boolean timeoutOn = prefs().getBoolean(KEY_DISPLAY_SCREEN_TIMEOUT, true);
            boolean actionOn = prefs().getBoolean(KEY_DISPLAY_ACTION_TIMEOUT, true);
            boolean vibOn = prefs().getBoolean(KEY_SB_TAP_VIBRATE, true);
            boolean netSpeedOn = prefs().getBoolean(KEY_SB_NET_SPEED, false);
            boolean walletOn = prefs().getBoolean(KEY_SYSTEM_SAMSUNG_WALLET_CSC, false);
            boolean appLockOn = prefs().getBoolean(KEY_APPLOCK_ENABLED, false);
            if (mScreenModeRow != null) mScreenModeRow.setEnabled(modeOn);
            if (mScreenTimeoutRow != null) mScreenTimeoutRow.setEnabled(timeoutOn);
            if (mActionTimeoutRow != null) mActionTimeoutRow.setEnabled(actionOn);
            if (mSbVibrateStrengthRow != null) mSbVibrateStrengthRow.setEnabled(vibOn);
            if (mSbNetSpeedModeRow != null) mSbNetSpeedModeRow.setEnabled(netSpeedOn);
            if (mSbNetSpeedAutoHideSwitch != null) mSbNetSpeedAutoHideSwitch.setEnabled(netSpeedOn);
            if (mWalletRegionRow != null) mWalletRegionRow.setEnabled(walletOn);
            if (mAppLockAppsRow != null) mAppLockAppsRow.setEnabled(appLockOn);
            if (mAppLockModeRow != null) mAppLockModeRow.setEnabled(appLockOn);
            if (mAppLockHideRecentsSwitch != null) mAppLockHideRecentsSwitch.setEnabled(appLockOn);
            syncChargeLimitSummary();
        }

        private void addPausePointSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_pause_point);
            SwitchPreferenceCompat master = switchPref(
                    cat, ctx, KEY_PAUSE_POINT_ENABLED,
                    R.string.title_pause_point_enabled,
                    R.string.desc_pause_point_enabled, false);
            master.setOnPreferenceChangeListener((pref, newVal) -> {
                if (!host().hasWriteSecureSettings()) {
                    host().showPermissionDialog();
                    return false;
                }
                boolean checked = Boolean.TRUE.equals(newVal);
                boolean had = prefs().contains(KEY_PAUSE_POINT_ENABLED);
                boolean prev = prefs().getBoolean(KEY_PAUSE_POINT_ENABLED, false);
                prefs().edit().putBoolean(KEY_PAUSE_POINT_ENABLED, checked).apply();
                if (!host().mirrorToGlobal(KEY_PAUSE_POINT_ENABLED, checked)) {
                    SharedPreferences.Editor ed = prefs().edit();
                    if (had) ed.putBoolean(KEY_PAUSE_POINT_ENABLED, prev);
                    else ed.remove(KEY_PAUSE_POINT_ENABLED);
                    ed.apply();
                    return false;
                }
                if (checked) {
                    MainActivity act = host();
                    Context appCtx = act.getApplicationContext();
                    if (act.systemUiOutdated()) {
                        act.markRestartPending();
                    }
                    sRootExecutor.execute(() -> {
                        if (!PausePointUsage.hasUsageAccess(appCtx)
                                && PausePointUsage.grantUsageAccessViaRoot(appCtx)) {
                            act.runOnUiThread(() -> {
                                if (isAdded() && !act.isUiDead()) syncPausePointSummaries();
                            });
                        }
                    });
                }
                syncPausePointSummaries();
                toast(getString(R.string.toast_saved));
                return true;
            });

            mPauseAppsRow = actionPref(cat, ctx, R.string.row_pause_point_apps);
            mPauseAppsRow.setOnPreferenceClickListener(p -> {
                pickPausePointApps();
                return true;
            });

            mPauseWebsitesRow = actionPref(cat, ctx, R.string.row_pause_point_websites);
            mPauseWebsitesRow.setOnPreferenceClickListener(p -> {
                onPausePointWebsitesClicked();
                return true;
            });

            mPauseSecondsRow = actionPref(cat, ctx, R.string.row_pause_point_seconds);
            mPauseSecondsRow.setOnPreferenceClickListener(p -> {
                pickPausePointSeconds();
                return true;
            });

            mPauseCooldownRow = actionPref(cat, ctx, R.string.row_pause_point_cooldown);
            mPauseCooldownRow.setOnPreferenceClickListener(p -> {
                pickPausePointCooldown();
                return true;
            });

            mPauseUsagePermRow = actionPref(cat, ctx, R.string.row_pause_point_usage_perm);
            mPauseUsagePermRow.setOnPreferenceClickListener(p -> {
                onPausePointUsagePermClicked();
                return true;
            });

            PreferenceCategory remCat = category(screen, ctx, R.string.sec_pause_point_reminder);
            mPausePhotoModeRow = actionPref(remCat, ctx, R.string.row_pause_point_photo_mode);
            mPausePhotoModeRow.setOnPreferenceClickListener(p -> {
                pickPausePointPhotoMode();
                return true;
            });

            mPauseAlbumRow = actionPref(remCat, ctx, R.string.row_pause_point_album);
            mPauseAlbumRow.setOnPreferenceClickListener(p -> {
                openPausePointAlbumPickerWithPerm();
                return true;
            });

            mPausePersonRow = actionPref(remCat, ctx, R.string.row_pause_point_person);
            mPausePersonRow.setOnPreferenceClickListener(p -> {
                openPausePointPersonPickerWithPerm();
                return true;
            });

            mPausePickedRow = actionPref(remCat, ctx, R.string.row_pause_point_pick_photos);
            mPausePickedRow.setOnPreferenceClickListener(p -> {
                onPausePointPickPhotosClicked();
                return true;
            });

            mPauseMessageRow = actionPref(remCat, ctx, R.string.row_pause_point_message);
            mPauseMessageRow.setOnPreferenceClickListener(p -> {
                editPausePointMessage();
                return true;
            });

            Preference previewRow = actionPref(remCat, ctx, R.string.row_pause_point_preview);
            previewRow.setSummary(R.string.desc_pause_point_preview);
            previewRow.setOnPreferenceClickListener(p -> {
                String nonce = PausePointPolicy.mintPreviewNonce();
                Intent i = new Intent(host(), PausePointActivity.class);
                i.putExtra(PausePointPolicy.EXTRA_PREVIEW, true);
                i.putExtra(PausePointPolicy.EXTRA_NONCE, nonce);
                startActivity(i);
                return true;
            });

            syncPausePointSummaries();
        }

        private void syncPausePointSummaries() {
            if (getContext() == null) return;
            if (mPauseAppsRow != null) {
                Set<String> pkgs = AppLockPolicy.parsePackages(
                        prefs().getString(KEY_PAUSE_POINT_PACKAGES, ""));
                mPauseAppsRow.setSummary(pkgs.isEmpty()
                        ? getString(R.string.pause_point_apps_none)
                        : getString(R.string.pause_point_apps_count, pkgs.size()));
            }
            if (mPauseWebsitesRow != null) {
                Set<String> domains = PausePointPolicy.parseDomains(
                        prefs().getString(KEY_PAUSE_POINT_WEBSITES, ""));
                mPauseWebsitesRow.setSummary(domains.isEmpty()
                        ? getString(R.string.pause_point_websites_none) + "\n"
                                + getString(R.string.desc_pause_point_websites_scope)
                        : getString(R.string.pause_point_websites_count, domains.size()));
            }
            if (mPauseSecondsRow != null) {
                int sec = PausePointPolicy.normalizeSeconds(
                        prefs().getInt(KEY_PAUSE_POINT_SECONDS, PausePointPolicy.DEFAULT_SECONDS));
                mPauseSecondsRow.setSummary(getString(R.string.pause_point_seconds_val, sec));
            }
            if (mPauseCooldownRow != null) {
                int min = PausePointPolicy.normalizeCooldownMinutes(
                        prefs().getInt(KEY_PAUSE_POINT_COOLDOWN_MINUTES, PausePointPolicy.DEFAULT_COOLDOWN_MINUTES));
                mPauseCooldownRow.setSummary(min == 0
                        ? getString(R.string.pause_point_cooldown_once)
                        : getString(R.string.pause_point_cooldown_min, min));
            }
            if (mPauseUsagePermRow != null) {
                boolean granted = PausePointUsage.hasUsageAccess(getContext());
                mPauseUsagePermRow.setSummary(granted
                        ? R.string.pause_point_usage_perm_granted
                        : R.string.pause_point_usage_perm_missing);
            }
            int mode = PausePointPolicy.normalizePhotoMode(
                    prefs().getInt(KEY_PAUSE_POINT_PHOTO_MODE, PausePointPolicy.PHOTO_MODE_NONE));
            if (mPausePhotoModeRow != null) {
                int res = mode == PausePointPolicy.PHOTO_MODE_ALBUM
                        ? R.string.pause_point_photo_album
                        : (mode == PausePointPolicy.PHOTO_MODE_PICKED
                                ? R.string.pause_point_photo_picked
                                : (mode == PausePointPolicy.PHOTO_MODE_PERSON_PET
                                        ? R.string.pause_point_photo_person_pet
                                        : R.string.pause_point_photo_none));
                mPausePhotoModeRow.setSummary(res);
            }
            if (mPauseAlbumRow != null) {
                String albumName = prefs().getString(KEY_PAUSE_POINT_ALBUM_NAME, "");
                mPauseAlbumRow.setSummary(albumName == null || albumName.isEmpty()
                        ? getString(R.string.pause_point_album_none)
                        : albumName);
            }
            if (mPausePersonRow != null) {
                String personName = prefs().getString(KEY_PAUSE_POINT_PERSON_NAME, "");
                mPausePersonRow.setSummary(personName == null || personName.isEmpty()
                        ? getString(R.string.pause_point_person_none)
                        : personName);
            }
            if (mPausePickedRow != null) {
                int count = PausePointPhotos.countPickedPhotos(getContext());
                mPausePickedRow.setSummary(count == 0
                        ? getString(R.string.pause_point_picked_none)
                        : getString(R.string.pause_point_picked_count, count));
            }
            if (mPauseMessageRow != null) {
                String msg = prefs().getString(KEY_PAUSE_POINT_MESSAGE, "");
                mPauseMessageRow.setSummary(msg == null || msg.trim().isEmpty()
                        ? getString(R.string.pause_point_default_message)
                        : msg.trim());
            }
        }

        private void pickPausePointApps() {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            sBgExecutor.execute(() -> {
                List<Map.Entry<String, String>> entries = queryLaunchableApps(appCtx, true, true);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (entries.isEmpty()) {
                        toast(getString(R.string.sb_act_app_none_found));
                        return;
                    }
                    Set<String> cur = AppLockPolicy.parsePackages(
                            prefs().getString(KEY_PAUSE_POINT_PACKAGES, ""));
                    CharSequence[] labels = new CharSequence[entries.size()];
                    String[] pkgs = new String[entries.size()];
                    boolean[] checked = new boolean[entries.size()];
                    for (int i = 0; i < entries.size(); i++) {
                        pkgs[i] = entries.get(i).getKey();
                        labels[i] = entries.get(i).getValue();
                        checked[i] = cur.contains(pkgs[i]);
                    }
                    OneUiDialog.showMultiChoice(
                            host(),
                            getString(R.string.row_pause_point_apps),
                            labels,
                            checked,
                            getString(R.string.sb_save),
                            selected -> {
                                List<String> chosen = new ArrayList<>();
                                for (int i = 0; i < pkgs.length; i++) {
                                    if (selected[i]) chosen.add(pkgs[i]);
                                }
                                Collections.sort(chosen);
                                String csv = String.join(",", chosen);
                                if (!saveStringPref(KEY_PAUSE_POINT_PACKAGES, csv)) return;
                                syncPausePointSummaries();
                                toast(getString(R.string.toast_saved));
                            });
                });
            });
        }

        private void onPausePointWebsitesClicked() {
            Set<String> cur = PausePointPolicy.parseDomains(
                    prefs().getString(KEY_PAUSE_POINT_WEBSITES, ""));
            if (cur.isEmpty()) {
                CharSequence[] opts = {
                        getString(R.string.pause_point_websites_choose),
                        getString(R.string.pause_point_websites_add_custom)
                };
                OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_websites),
                        opts, 0, idx -> {
                            if (idx == 0) pickPausePointWebsites();
                            else addCustomPausePointWebsite();
                        });
            } else {
                CharSequence[] opts = {
                        getString(R.string.pause_point_websites_choose),
                        getString(R.string.pause_point_websites_add_custom),
                        getString(R.string.pause_point_websites_clear)
                };
                OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_websites),
                        opts, 0, idx -> {
                            if (idx == 0) {
                                pickPausePointWebsites();
                            } else if (idx == 1) {
                                addCustomPausePointWebsite();
                            } else {
                                savePausePointWebsites("");
                                toast(getString(R.string.pause_point_websites_cleared));
                            }
                        });
            }
        }

        private void savePausePointWebsites(String csv) {
            prefs().edit().putString(KEY_PAUSE_POINT_WEBSITES, csv).apply();
            try {
                host().getContentResolver().notifyChange(LocalSummaryProvider.WEBSITES_URI, null);
            } catch (Throwable ignored) {
            }
            syncPausePointSummaries();
        }

        private void pickPausePointWebsites() {
            Set<String> cur = PausePointPolicy.parseDomains(
                    prefs().getString(KEY_PAUSE_POINT_WEBSITES, ""));
            LinkedHashSet<String> all = new LinkedHashSet<>(
                    Arrays.asList(PausePointPolicy.DEFAULT_WEBSITE_PRESETS));
            all.addAll(cur);
            String[] items = all.toArray(new String[0]);
            boolean[] checked = new boolean[items.length];
            for (int i = 0; i < items.length; i++) {
                checked[i] = cur.contains(items[i]);
            }
            OneUiDialog.showMultiChoice(
                    host(),
                    getString(R.string.row_pause_point_websites),
                    items,
                    checked,
                    getString(R.string.sb_save),
                    selected -> {
                        Set<String> chosen = new LinkedHashSet<>();
                        for (int i = 0; i < items.length; i++) {
                            if (selected[i]) chosen.add(items[i]);
                        }
                        savePausePointWebsites(PausePointPolicy.formatDomains(chosen));
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void addCustomPausePointWebsite() {
            OneUiDialog.showInput(
                    host(),
                    getString(R.string.pause_point_websites_add_custom),
                    getString(R.string.pause_point_websites_custom_hint),
                    "",
                    getString(R.string.sb_save),
                    text -> {
                        String norm = PausePointPolicy.normalizeDomain(text);
                        if (norm == null) {
                            toast(getString(R.string.pause_point_websites_invalid));
                            return;
                        }
                        Set<String> updated = new LinkedHashSet<>(PausePointPolicy.parseDomains(
                                prefs().getString(KEY_PAUSE_POINT_WEBSITES, "")));
                        updated.add(norm);
                        savePausePointWebsites(PausePointPolicy.formatDomains(updated));
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickPausePointSeconds() {
            int[] opts = PausePointPolicy.SECONDS_OPTIONS;
            CharSequence[] labels = new CharSequence[opts.length];
            int cur = PausePointPolicy.normalizeSeconds(
                    prefs().getInt(KEY_PAUSE_POINT_SECONDS, PausePointPolicy.DEFAULT_SECONDS));
            int sel = 0;
            for (int i = 0; i < opts.length; i++) {
                labels[i] = getString(R.string.pause_point_seconds_val, opts[i]);
                if (opts[i] == cur) sel = i;
            }
            OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_seconds),
                    labels, sel, idx -> {
                        prefs().edit().putInt(KEY_PAUSE_POINT_SECONDS, opts[idx]).apply();
                        syncPausePointSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickPausePointCooldown() {
            int[] opts = PausePointPolicy.COOLDOWN_OPTIONS;
            CharSequence[] labels = new CharSequence[opts.length];
            int cur = PausePointPolicy.normalizeCooldownMinutes(
                    prefs().getInt(KEY_PAUSE_POINT_COOLDOWN_MINUTES, PausePointPolicy.DEFAULT_COOLDOWN_MINUTES));
            int sel = 0;
            for (int i = 0; i < opts.length; i++) {
                labels[i] = opts[i] == 0
                        ? getString(R.string.pause_point_cooldown_once)
                        : getString(R.string.pause_point_cooldown_min, opts[i]);
                if (opts[i] == cur) sel = i;
            }
            OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_cooldown),
                    labels, sel, idx -> {
                        if (!saveIntPref(KEY_PAUSE_POINT_COOLDOWN_MINUTES, opts[idx])) return;
                        syncPausePointSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void onPausePointUsagePermClicked() {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            if (PausePointUsage.hasUsageAccess(appCtx)) {
                toast(getString(R.string.pause_point_usage_perm_ok));
                return;
            }
            sRootExecutor.execute(() -> {
                boolean granted = PausePointUsage.grantUsageAccessViaRoot(appCtx);
                if (!granted && activity.shizukuReady()) {
                    activity.runWithGrantService(remote -> {
                        try {
                            remote.grantPermissions();
                        } catch (Throwable ignored) {
                        }
                        boolean ok = PausePointUsage.hasUsageAccess(appCtx);
                        activity.runOnUiThread(() -> {
                            if (!isAdded() || activity.isUiDead()) return;
                            syncPausePointSummaries();
                            if (ok) {
                                toast(getString(R.string.pause_point_usage_perm_ok));
                            } else {
                                openUsageAccessSettings();
                            }
                        });
                    }, () -> activity.runOnUiThread(() -> {
                        if (!isAdded() || activity.isUiDead()) return;
                        openUsageAccessSettings();
                    }));
                    return;
                }
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    syncPausePointSummaries();
                    if (granted) {
                        toast(getString(R.string.pause_point_usage_perm_ok));
                    } else {
                        openUsageAccessSettings();
                    }
                });
            });
        }

        private void openUsageAccessSettings() {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Throwable ignored) {
            }
        }

        private void pickPausePointPhotoMode() {
            CharSequence[] labels = {
                    getString(R.string.pause_point_photo_none),
                    getString(R.string.pause_point_photo_album),
                    getString(R.string.pause_point_photo_picked),
                    getString(R.string.pause_point_photo_person_pet),
            };
            int cur = PausePointPolicy.normalizePhotoMode(
                    prefs().getInt(KEY_PAUSE_POINT_PHOTO_MODE, PausePointPolicy.PHOTO_MODE_NONE));
            OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_photo_mode),
                    labels, cur, idx -> {
                        prefs().edit().putInt(KEY_PAUSE_POINT_PHOTO_MODE, idx).apply();
                        syncPausePointSummaries();
                        if (idx == PausePointPolicy.PHOTO_MODE_ALBUM) {
                            openPausePointAlbumPickerWithPerm();
                        } else if (idx == PausePointPolicy.PHOTO_MODE_PICKED
                                && PausePointPhotos.countPickedPhotos(host()) == 0) {
                            launchPausePhotosPicker();
                        } else if (idx == PausePointPolicy.PHOTO_MODE_PERSON_PET) {
                            openPausePointPersonPickerWithPerm();
                        } else {
                            toast(getString(R.string.toast_saved));
                        }
                    });
        }

        private boolean hasMediaReadAccess() {
            if (Build.VERSION.SDK_INT >= 34) {
                return host().checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)
                        == PackageManager.PERMISSION_GRANTED
                        || host().checkSelfPermission(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                        == PackageManager.PERMISSION_GRANTED;
            }
            String perm = Build.VERSION.SDK_INT >= 33
                    ? android.Manifest.permission.READ_MEDIA_IMAGES
                    : android.Manifest.permission.READ_EXTERNAL_STORAGE;
            return host().checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
        }

        private String[] mediaReadPermissions() {
            if (Build.VERSION.SDK_INT >= 34) {
                return new String[]{
                        android.Manifest.permission.READ_MEDIA_IMAGES,
                        android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                };
            }
            if (Build.VERSION.SDK_INT >= 33) {
                return new String[]{android.Manifest.permission.READ_MEDIA_IMAGES};
            }
            return new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE};
        }

        private void openPausePointAlbumPickerWithPerm() {
            if (hasMediaReadAccess()) {
                showPausePointAlbumPicker();
            } else {
                mPendingMediaPermAction = 0;
                mMediaPermLauncher.launch(mediaReadPermissions());
            }
        }

        private void openPausePointPersonPickerWithPerm() {
            String curId = prefs().getString(KEY_PAUSE_POINT_PERSON_ID, "");
            if (curId != null && !curId.isEmpty()) {
                CharSequence[] opts = {
                        getString(R.string.row_pause_point_person),
                        getString(R.string.pause_point_clear_photos),
                };
                OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_person),
                        opts, 0, idx -> {
                            if (idx == 0) {
                                launchPersonPickerWithPerm();
                            } else {
                                prefs().edit()
                                        .putString(KEY_PAUSE_POINT_PERSON_ID, "")
                                        .putString(KEY_PAUSE_POINT_PERSON_NAME, "")
                                        .apply();
                                PausePointPhotos.clearPersonCache(host());
                                if (prefs().getInt(KEY_PAUSE_POINT_PHOTO_MODE, 0)
                                        == PausePointPolicy.PHOTO_MODE_PERSON_PET) {
                                    prefs().edit().putInt(KEY_PAUSE_POINT_PHOTO_MODE,
                                            PausePointPolicy.PHOTO_MODE_NONE).apply();
                                }
                                syncPausePointSummaries();
                                toast(getString(R.string.pause_point_person_cleared));
                            }
                        });
                return;
            }
            launchPersonPickerWithPerm();
        }

        private void launchPersonPickerWithPerm() {
            if (hasMediaReadAccess()) {
                showPausePointPersonPicker();
            } else {
                mPendingMediaPermAction = 1;
                mMediaPermLauncher.launch(mediaReadPermissions());
            }
        }

        private void showPausePointPersonPicker() {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            String unnamedPersonFmt = getString(R.string.pause_point_person_unnamed);
            String unnamedPetFmt = getString(R.string.pause_point_pet_unnamed);
            toast(getString(R.string.pause_point_person_loading));
            sBgExecutor.execute(() -> {
                List<PausePointPhotos.PersonEntry> people = PausePointPhotos.listGalleryPeopleAndPets(
                        appCtx, unnamedPersonFmt, unnamedPetFmt);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (people.isEmpty()) {
                        toast(getString(R.string.pause_point_person_empty));
                        return;
                    }
                    String curId = prefs().getString(KEY_PAUSE_POINT_PERSON_ID, "");
                    CharSequence[] labels = new CharSequence[people.size()];
                    int sel = 0;
                    for (int i = 0; i < people.size(); i++) {
                        PausePointPhotos.PersonEntry entry = people.get(i);
                        String kindLabel = getString(entry.isPet
                                ? R.string.pause_point_kind_pet
                                : R.string.pause_point_kind_person);
                        labels[i] = getString(R.string.pause_point_person_entry,
                                entry.name, kindLabel, entry.count);
                        if (entry.id.equals(curId)) sel = i;
                    }
                    OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_person),
                            labels, sel, idx -> {
                                PausePointPhotos.PersonEntry chosen = people.get(idx);
                                prefs().edit()
                                        .putString(KEY_PAUSE_POINT_PERSON_ID, chosen.id)
                                        .putString(KEY_PAUSE_POINT_PERSON_NAME, chosen.name)
                                        .putInt(KEY_PAUSE_POINT_PHOTO_MODE,
                                                PausePointPolicy.PHOTO_MODE_PERSON_PET)
                                        .apply();
                                sBgExecutor.execute(() ->
                                        PausePointPhotos.refreshPersonCache(appCtx, chosen.id));
                                syncPausePointSummaries();
                                toast(getString(R.string.toast_saved));
                            });
                });
            });
        }

        private void showPausePointAlbumPicker() {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            String favLabel = getString(R.string.pause_point_album_favorites);
            sBgExecutor.execute(() -> {
                List<PausePointPhotos.AlbumEntry> albums = PausePointPhotos.listAlbums(appCtx, favLabel);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (albums.isEmpty()) {
                        toast(getString(R.string.pause_point_album_empty));
                        return;
                    }
                    String curId = prefs().getString(KEY_PAUSE_POINT_ALBUM_ID, "");
                    CharSequence[] labels = new CharSequence[albums.size()];
                    int sel = 0;
                    for (int i = 0; i < albums.size(); i++) {
                        PausePointPhotos.AlbumEntry a = albums.get(i);
                        labels[i] = getString(R.string.pause_point_album_entry, a.name, a.count);
                        if (a.id.equals(curId)) sel = i;
                    }
                    OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_album),
                            labels, sel, idx -> {
                                PausePointPhotos.AlbumEntry chosen = albums.get(idx);
                                prefs().edit()
                                        .putString(KEY_PAUSE_POINT_ALBUM_ID, chosen.id)
                                        .putString(KEY_PAUSE_POINT_ALBUM_NAME, chosen.name)
                                        .putInt(KEY_PAUSE_POINT_PHOTO_MODE,
                                                PausePointPolicy.PHOTO_MODE_ALBUM)
                                        .apply();
                                syncPausePointSummaries();
                                toast(getString(R.string.toast_saved));
                            });
                });
            });
        }

        private void onPausePointPickPhotosClicked() {
            int count = PausePointPhotos.countPickedPhotos(host());
            if (count > 0) {
                CharSequence[] opts = {
                        getString(R.string.row_pause_point_pick_photos),
                        getString(R.string.pause_point_clear_photos),
                };
                OneUiDialog.showSingleChoice(host(), getString(R.string.row_pause_point_pick_photos),
                        opts, 0, idx -> {
                            if (idx == 0) {
                                launchPausePhotosPicker();
                            } else {
                                PausePointPhotos.clearPickedPhotos(host());
                                if (prefs().getInt(KEY_PAUSE_POINT_PHOTO_MODE, 0) == PausePointPolicy.PHOTO_MODE_PICKED) {
                                    prefs().edit().putInt(KEY_PAUSE_POINT_PHOTO_MODE,
                                            PausePointPolicy.PHOTO_MODE_NONE).apply();
                                }
                                syncPausePointSummaries();
                                toast(getString(R.string.pause_point_picked_cleared));
                            }
                        });
            } else {
                launchPausePhotosPicker();
            }
        }

        private void launchPausePhotosPicker() {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    Intent pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
                    pick.setType("image/*");
                    pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 30);
                    mPausePhotosPickerLauncher.launch(pick);
                    return;
                }
            } catch (Throwable ignored) {
            }
            Intent fallback = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            fallback.addCategory(Intent.CATEGORY_OPENABLE);
            fallback.setType("image/*");
            fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            mPausePhotosPickerLauncher.launch(fallback);
        }

        private List<Uri> extractPickedImageUris(Intent data) {
            List<Uri> out = new ArrayList<>();
            if (data.getClipData() != null) {
                android.content.ClipData clip = data.getClipData();
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) out.add(u);
                }
            } else if (data.getData() != null) {
                out.add(data.getData());
            }
            return out;
        }

        private void editPausePointMessage() {
            String cur = prefs().getString(KEY_PAUSE_POINT_MESSAGE, "");
            OneUiDialog.showInput(
                    host(),
                    getString(R.string.row_pause_point_message),
                    getString(R.string.pause_point_message_hint),
                    cur,
                    getString(R.string.sb_save),
                    text -> {
                        String trimmed = text == null ? "" : text.trim();
                        prefs().edit().putString(KEY_PAUSE_POINT_MESSAGE, trimmed).apply();
                        syncPausePointSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void addAppLockSection(PreferenceScreen screen, Context ctx) {
            PreferenceCategory cat = category(screen, ctx, R.string.sec_applock);
            mAppLockSwitch = switchPref(
                    cat, ctx, KEY_APPLOCK_ENABLED, R.string.title_applock_enabled,
                    R.string.desc_applock_enabled, false);
            mAppLockSwitch.setOnPreferenceChangeListener(
                    (pref, newVal) -> onToggleAppLock(Boolean.TRUE.equals(newVal)));

            mAppLockAppsRow = actionPref(cat, ctx, R.string.row_applock_apps);
            mAppLockAppsRow.setOnPreferenceClickListener(p -> {
                guardAppLockEdit(this::pickAppLockApps);
                return true;
            });

            mAppLockModeRow = actionPref(cat, ctx, R.string.row_applock_mode);
            mAppLockModeRow.setOnPreferenceClickListener(p -> {
                guardAppLockEdit(this::pickAppLockMode);
                return true;
            });

            mAppLockHideRecentsSwitch = switchPref(
                    cat, ctx, KEY_APPLOCK_HIDE_RECENTS,
                    R.string.title_applock_hide_recents,
                    R.string.desc_applock_hide_recents, false);
            mAppLockHideRecentsSwitch.setOnPreferenceChangeListener((pref, newVal) -> {
                if (!host().hasWriteSecureSettings()) {
                    host().showPermissionDialog();
                    return false;
                }
                boolean checked = Boolean.TRUE.equals(newVal);
                Runnable applyChange = () -> {
                    boolean previous = prefs().getBoolean(KEY_APPLOCK_HIDE_RECENTS, false);
                    prefs().edit().putBoolean(KEY_APPLOCK_HIDE_RECENTS, checked).apply();
                    if (!host().mirrorToGlobal(KEY_APPLOCK_HIDE_RECENTS, checked)) {
                        prefs().edit().putBoolean(KEY_APPLOCK_HIDE_RECENTS, previous).apply();
                        syncDependencies();
                        return;
                    }
                    if (mAppLockHideRecentsSwitch != null
                            && mAppLockHideRecentsSwitch.isChecked() != checked) {
                        mAppLockHideRecentsSwitch.setChecked(checked);
                    }
                    if (host().systemUiOutdated()) host().markRestartPending();
                    syncDependencies();
                    toast(getString(R.string.toast_saved));
                };
                if (prefs().getBoolean(KEY_APPLOCK_ENABLED, false)
                        && AppLockActivity.canAuthenticateDevice(host())) {
                    authenticateForAppLockSettings(applyChange);
                    return false;
                }
                applyChange.run();
                return true;
            });

            syncAppLockSummaries();
        }

        private boolean onToggleAppLock(boolean checked) {
            if (!host().hasWriteSecureSettings()) {
                host().showPermissionDialog();
                return false;
            }
            if (checked) {
                if (!AppLockActivity.canAuthenticateDevice(host())) {
                    toast(getString(R.string.applock_no_credential));
                    return false;
                }
                applyAppLockEnabled(true);
                return true;
            }
            if (prefs().getBoolean(KEY_APPLOCK_ENABLED, false)
                    && AppLockActivity.canAuthenticateDevice(host())) {
                authenticateForAppLockSettings(() -> applyAppLockEnabled(false));
                return false;
            }
            applyAppLockEnabled(false);
            return true;
        }

        private void applyAppLockEnabled(boolean enabled) {
            prefs().edit().putBoolean(KEY_APPLOCK_ENABLED, enabled).apply();
            host().mirrorToGlobal(KEY_APPLOCK_ENABLED, enabled);
            if (mAppLockSwitch != null && mAppLockSwitch.isChecked() != enabled) {
                mAppLockSwitch.setChecked(enabled);
            }
            if (enabled && host().systemUiOutdated()) host().markRestartPending();
            syncDependencies();
            toast(getString(R.string.toast_saved));
        }

        private void guardAppLockEdit(Runnable action) {
            if (prefs().getBoolean(KEY_APPLOCK_ENABLED, false)
                    && AppLockActivity.canAuthenticateDevice(host())) {
                authenticateForAppLockSettings(action);
            } else {
                action.run();
            }
        }

        private void authenticateForAppLockSettings(Runnable onAuthenticated) {
            AppLockActivity.showBiometricPrompt(
                    host(),
                    getString(R.string.applock_auth_settings_title),
                    getString(R.string.applock_auth_settings_subtitle),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            if (getActivity() != null && isAdded()) {
                                getActivity().runOnUiThread(onAuthenticated);
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            if (getActivity() != null && isAdded()
                                    && errString != null && errString.length() > 0
                                    && errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    && errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                getActivity().runOnUiThread(() -> toast(errString.toString()));
                            }
                        }
                    });
        }

        private void syncAppLockSummaries() {
            if (mAppLockAppsRow != null) {
                Set<String> locked = AppLockPolicy.parsePackages(
                        prefs().getString(KEY_APPLOCK_PACKAGES, ""));
                mAppLockAppsRow.setSummary(locked.isEmpty()
                        ? getString(R.string.applock_apps_none)
                        : getString(R.string.applock_apps_count, locked.size()));
            }
            if (mAppLockModeRow != null) {
                int mode = prefs().getInt(KEY_APPLOCK_MODE, AppLockPolicy.MODE_UNTIL_SCREEN_OFF);
                if (mode == AppLockPolicy.MODE_ON_LEAVE) {
                    mAppLockModeRow.setSummary(R.string.applock_mode_on_leave);
                } else if (mode == AppLockPolicy.MODE_TIMEOUT) {
                    int mins = AppLockPolicy.normalizeTimeoutMinutes(
                            prefs().getInt(KEY_APPLOCK_TIMEOUT_MINUTES, AppLockPolicy.DEFAULT_TIMEOUT_MINUTES));
                    int res = mins == 1 ? R.string.applock_mode_timeout_1
                            : (mins == 15 ? R.string.applock_mode_timeout_15 : R.string.applock_mode_timeout_5);
                    mAppLockModeRow.setSummary(res);
                } else {
                    mAppLockModeRow.setSummary(R.string.applock_mode_screen_off);
                }
            }
        }

        private void syncPdBypassAutoAppsSummary() {
            if (mPdBypassAutoAppsRow == null) return;
            Set<String> pkgs = PdBypassPolicy.parseAutoApps(
                    prefs().getString(KEY_BATTERY_PD_BYPASS_AUTO_APPS, ""));
            mPdBypassAutoAppsRow.setSummary(pkgs.isEmpty()
                    ? getString(R.string.pd_bypass_auto_apps_none)
                    : getString(R.string.pd_bypass_auto_apps_count, pkgs.size()));
        }

        private void loadPerfHalDiagnostics(boolean showDialog) {
            if (getActivity() == null) return;
            MainActivity activity = host();
            sRootExecutor.execute(() -> {
                SoftRebootPerfFix.Diagnostics d =
                        SoftRebootPerfFix.collectDiagnostics(activity.getApplicationContext());
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (mPerfHalDiagRow != null) mPerfHalDiagRow.setSummary(d.summary);
                    if (showDialog) {
                        if (d.hasIssues()) {
                            OneUiDialog.showConfirm(
                                    host(),
                                    getString(R.string.row_diag_perf_hals),
                                    d.detail,
                                    getString(R.string.diag_perf_fix_now),
                                    () -> host().fixSoftRebootPerfNow(() -> loadPerfHalDiagnostics(false)),
                                    getString(R.string.diag_hooks_ok),
                                    null);
                        } else {
                            OneUiDialog.showInfo(
                                    host(),
                                    getString(R.string.row_diag_perf_hals),
                                    d.detail,
                                    getString(R.string.diag_hooks_ok));
                        }
                    }
                });
            });
        }

        private void syncSystemNotifSummary() {
            if (mHideSystemNotifRow == null) return;
            Set<String> cats = SystemNotifFilterPolicy.parseCategories(
                    prefs().getString(SystemNotifFilterPolicy.PREF_TYPES, ""));
            mHideSystemNotifRow.setSummary(cats.isEmpty()
                    ? getString(R.string.notif_hide_system_none)
                    : getString(R.string.notif_hide_system_count, cats.size()));
        }

        private void pickSystemNotifCategories() {
            String[] keys = SystemNotifFilterPolicy.ALL_CATEGORIES;
            CharSequence[] labels = {
                    getString(R.string.notif_cat_adb),
                    getString(R.string.notif_cat_bg_apps),
                    getString(R.string.notif_cat_charging),
                    getString(R.string.notif_cat_vpn),
                    getString(R.string.notif_cat_keyboard)
            };
            Set<String> cur = SystemNotifFilterPolicy.parseCategories(
                    prefs().getString(SystemNotifFilterPolicy.PREF_TYPES, ""));
            boolean[] checked = new boolean[keys.length];
            for (int i = 0; i < keys.length; i++) {
                checked[i] = cur.contains(keys[i]);
            }
            OneUiDialog.showMultiChoice(
                    host(),
                    getString(R.string.row_notif_hide_system),
                    labels,
                    checked,
                    getString(R.string.sb_save),
                    selected -> {
                        Set<String> chosen = new LinkedHashSet<>();
                        for (int i = 0; i < keys.length; i++) {
                            if (selected[i]) chosen.add(keys[i]);
                        }
                        String csv = SystemNotifFilterPolicy.formatCategories(chosen);
                        if (!saveStringPref(SystemNotifFilterPolicy.PREF_TYPES, csv)) return;
                        syncSystemNotifSummary();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void syncVolumeStepsSummary() {
            if (mVolumeStepsRow == null) return;
            int stepSize = AudioTweaksPolicy.stepIndexForVolumeSteps(
                    prefs().getInt(KEY_SYSTEM_VOLUME_STEPS, AudioTweaksPolicy.DEFAULT_STEP_INDEX));
            mVolumeStepsRow.setSummary(stepSize == AudioTweaksPolicy.DEFAULT_STEP_INDEX
                    ? getString(R.string.volume_steps_stock)
                    : getString(R.string.volume_steps_val, stepSize));
        }

        private void pickVolumeSteps() {
            int startStep = AudioTweaksPolicy.stepIndexForVolumeSteps(
                    prefs().getInt(KEY_SYSTEM_VOLUME_STEPS, AudioTweaksPolicy.DEFAULT_STEP_INDEX));
            OneUiDialog.showSlider(
                    host(),
                    getString(R.string.row_sys_volume_steps),
                    getString(R.string.volume_steps_sub),
                    AudioTweaksPolicy.MIN_STEP_INDEX, AudioTweaksPolicy.MAX_STEP_INDEX, startStep,
                    v -> v == AudioTweaksPolicy.DEFAULT_STEP_INDEX
                            ? getString(R.string.volume_steps_stock)
                            : getString(R.string.volume_steps_val, v),
                    getString(R.string.sb_reset), AudioTweaksPolicy.DEFAULT_STEP_INDEX,
                    getString(R.string.sb_save),
                    value -> {
                        int picked = AudioTweaksPolicy.stepIndexForVolumeSteps(value);
                        if (!saveIntPref(KEY_SYSTEM_VOLUME_STEPS, picked)) return;
                        host().applyVolumeSteps(picked);
                        syncVolumeStepsSummary();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private void pickAppLockApps() {
            MainActivity activity = host();
            Context appCtx = activity.getApplicationContext();
            sBgExecutor.execute(() -> {
                List<Map.Entry<String, String>> entries = queryLaunchableApps(appCtx, true, true);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isUiDead()) return;
                    if (entries.isEmpty()) {
                        toast(getString(R.string.sb_act_app_none_found));
                        return;
                    }
                    Set<String> cur = AppLockPolicy.parsePackages(
                            prefs().getString(KEY_APPLOCK_PACKAGES, ""));
                    CharSequence[] labels = new CharSequence[entries.size()];
                    String[] pkgs = new String[entries.size()];
                    boolean[] checked = new boolean[entries.size()];
                    for (int i = 0; i < entries.size(); i++) {
                        pkgs[i] = entries.get(i).getKey();
                        labels[i] = entries.get(i).getValue();
                        checked[i] = cur.contains(pkgs[i]);
                    }
                    OneUiDialog.showMultiChoice(
                            host(),
                            getString(R.string.row_applock_apps),
                            labels,
                            checked,
                            getString(R.string.sb_save),
                            selected -> {
                                List<String> chosen = new ArrayList<>();
                                for (int i = 0; i < pkgs.length; i++) {
                                    if (selected[i]) chosen.add(pkgs[i]);
                                }
                                Collections.sort(chosen);
                                String csv = String.join(",", chosen);
                                if (!saveStringPref(KEY_APPLOCK_PACKAGES, csv)) return;
                                syncAppLockSummaries();
                                toast(getString(R.string.toast_saved));
                            });
                });
            });
        }

        private void pickAppLockMode() {
            CharSequence[] options = {
                    getString(R.string.applock_mode_screen_off),
                    getString(R.string.applock_mode_on_leave),
                    getString(R.string.applock_mode_timeout_1),
                    getString(R.string.applock_mode_timeout_5),
                    getString(R.string.applock_mode_timeout_15)
            };
            int curMode = prefs().getInt(KEY_APPLOCK_MODE, AppLockPolicy.MODE_UNTIL_SCREEN_OFF);
            int curMins = AppLockPolicy.normalizeTimeoutMinutes(
                    prefs().getInt(KEY_APPLOCK_TIMEOUT_MINUTES, AppLockPolicy.DEFAULT_TIMEOUT_MINUTES));
            int sel;
            if (curMode == AppLockPolicy.MODE_ON_LEAVE) sel = 1;
            else if (curMode == AppLockPolicy.MODE_TIMEOUT) sel = curMins == 1 ? 2 : (curMins == 15 ? 4 : 3);
            else sel = 0;
            OneUiDialog.showSingleChoice(
                    host(),
                    getString(R.string.row_applock_mode),
                    options,
                    sel,
                    idx -> {
                        int mode;
                        int mins = AppLockPolicy.DEFAULT_TIMEOUT_MINUTES;
                        if (idx == 1) {
                            mode = AppLockPolicy.MODE_ON_LEAVE;
                        } else if (idx >= 2) {
                            mode = AppLockPolicy.MODE_TIMEOUT;
                            mins = idx == 2 ? 1 : (idx == 4 ? 15 : 5);
                        } else {
                            mode = AppLockPolicy.MODE_UNTIL_SCREEN_OFF;
                        }
                        if (!saveIntPref(KEY_APPLOCK_MODE, mode)
                                || !saveIntPref(KEY_APPLOCK_TIMEOUT_MINUTES, mins)) {
                            return;
                        }
                        syncAppLockSummaries();
                        toast(getString(R.string.toast_saved));
                    });
        }

        private static int walletRegionLabelRes(String code) {
            if ("EUX/DE".equals(code)) return R.string.wallet_region_eux_de;
            if ("EUX/GB".equals(code)) return R.string.wallet_region_eux_gb;
            if ("EUX/FR".equals(code)) return R.string.wallet_region_eux_fr;
            if ("XAA/US".equals(code)) return R.string.wallet_region_xaa_us;
            return R.string.wallet_region_eux_cz;
        }

        private void syncWalletRegionSummary() {
            if (mWalletRegionRow == null) return;
            String code = prefs().getString(
                    KEY_SYSTEM_SAMSUNG_WALLET_REGION, SamsungWalletCscHook.DEFAULT_REGION);
            mWalletRegionRow.setSummary(walletRegionLabelRes(code));
        }

        private void pickWalletRegion() {
            final String[] codes = SamsungWalletCscHook.REGION_CODES;
            final CharSequence[] labels = new CharSequence[codes.length];
            String cur = prefs().getString(
                    KEY_SYSTEM_SAMSUNG_WALLET_REGION, SamsungWalletCscHook.DEFAULT_REGION);
            int checked = 0;
            for (int i = 0; i < codes.length; i++) {
                labels[i] = getString(walletRegionLabelRes(codes[i]));
                if (codes[i].equals(cur)) checked = i;
            }
            OneUiDialog.showSingleChoice(
                    host(),
                    getString(R.string.row_samsung_wallet_region),
                    labels,
                    checked,
                    index -> {
                        String chosen = codes[index];
                        if (!saveStringPref(KEY_SYSTEM_SAMSUNG_WALLET_REGION, chosen)) return;
                        syncWalletRegionSummary();
                        toast(getString(R.string.toast_saved));
                    });
        }

        // ---------------------------------------------------------- display pickers

        private void pickScreenMode() {
            final CharSequence[] names = {
                    getString(R.string.mode_vivid),
                    getString(R.string.mode_natural),
                    getString(R.string.mode_cinema),
                    getString(R.string.mode_photo),
                    getString(R.string.mode_basic)
            };
            int currentAuto = Settings.System.getInt(host().getContentResolver(),
                    "screen_mode_automatic_setting", 1);
            int currentMode = Settings.System.getInt(host().getContentResolver(), "screen_mode_setting", 4);
            int effective = currentAuto == 1 ? 4 : currentMode;
            int selected = 0;
            for (int i = 0; i < SCREEN_MODE_VALUES.length; i++) {
                if (SCREEN_MODE_VALUES[i] == effective) {
                    selected = i;
                    break;
                }
            }
            mScreenModeRow.setSummary(names[selected]);
            OneUiDialog.showSingleChoice(host(), getString(R.string.title_display_screen_mode),
                    names, selected, index -> {
                        int value = SCREEN_MODE_VALUES[index];
                        putSystemSetting("screen_mode_automatic_setting", value == 4 ? 1 : 0);
                        putSystemSetting("screen_mode_setting", value);
                        applyMdnieMode(value);
                        mScreenModeRow.setSummary(names[index]);
                        toast(getString(R.string.toast_screen_mode, names[index]));
                    });
        }

        private void pickScreenTimeout() {
            final CharSequence[] names = {
                    getString(R.string.timeout_15s),
                    getString(R.string.timeout_30s),
                    getString(R.string.timeout_1m),
                    getString(R.string.timeout_2m),
                    getString(R.string.timeout_5m),
                    getString(R.string.timeout_10m),
                    getString(R.string.timeout_30m),
                    getString(R.string.timeout_1h),
                    getString(R.string.timeout_never)
            };
            final int startIndex = indexOfTimeout(currentTimeout());
            mScreenTimeoutRow.setSummary(names[startIndex]);
            OneUiDialog.showSingleChoice(host(), getString(R.string.title_display_screen_timeout),
                    names, startIndex, index -> {
                        long value = SCREEN_TIMEOUT_VALUES[index];
                        putSystemSettingLong("screen_off_timeout", value);
                        mScreenTimeoutRow.setSummary(names[index]);
                        toast(getString(R.string.toast_screen_timeout, names[index]));
                    });
        }

        private void pickActionTimeout() {
            final CharSequence[] names = {
                    getString(R.string.action_default),
                    getString(R.string.action_5s),
                    getString(R.string.action_10s),
                    getString(R.string.action_20s),
                    getString(R.string.action_30s),
                    getString(R.string.action_1m),
                    getString(R.string.action_2m),
                    getString(R.string.action_5m),
                    getString(R.string.action_custom)
            };
            int current = currentActionTimeoutMs();
            int selected = names.length - 1;
            for (int i = 0; i < ACTION_TIMEOUT_VALUES.length - 1; i++) {
                if (ACTION_TIMEOUT_VALUES[i] == current) {
                    selected = i;
                    break;
                }
            }
            mActionTimeoutRow.setSummary(describeActionTimeout(current));
            OneUiDialog.showSingleChoice(host(), getString(R.string.title_display_action_timeout),
                    names, selected, index -> {
                        int value = ACTION_TIMEOUT_VALUES[index];
                        if (value == -1) {
                            askCustomActionTimeout(currentActionTimeoutMs());
                        } else {
                            applyActionTimeout(value);
                        }
                    });
        }

        private void askCustomActionTimeout(int currentMs) {
            String initial = currentMs > 0 ? String.valueOf(currentMs / 1000) : "";
            OneUiDialog.showInput(host(), getString(R.string.action_custom_title),
                    getString(R.string.action_custom_hint), initial, getString(R.string.action_set),
                    value -> {
                        if (value.isEmpty()) return;
                        try {
                            int seconds = Integer.parseInt(value);
                            if (seconds <= 0 || seconds > Integer.MAX_VALUE / 1000) {
                                toast(getString(R.string.toast_invalid_value));
                                return;
                            }
                            applyActionTimeout(seconds * 1000);
                        } catch (NumberFormatException e) {
                            toast(getString(R.string.toast_invalid_value));
                        }
                    });
        }

        private void applyActionTimeout(int ms) {
            putSecureSetting("accessibility_interactive_ui_timeout_ms", String.valueOf(ms));
            putSecureSetting("accessibility_non_interactive_ui_timeout_ms", String.valueOf(ms));
            if (mActionTimeoutRow != null) {
                mActionTimeoutRow.setSummary(describeActionTimeout(ms));
            }
            toast(getString(R.string.toast_action_timeout, describeActionTimeout(ms)));
        }

        private void syncScreenModeFromSystem() {
            if (mScreenModeRow == null || getActivity() == null) return;
            int currentAuto = Settings.System.getInt(host().getContentResolver(),
                    "screen_mode_automatic_setting", 1);
            int currentMode = Settings.System.getInt(host().getContentResolver(), "screen_mode_setting", 4);
            int effective = currentAuto == 1 ? 4 : currentMode;
            CharSequence[] names = {
                    getString(R.string.mode_vivid),
                    getString(R.string.mode_natural),
                    getString(R.string.mode_cinema),
                    getString(R.string.mode_photo),
                    getString(R.string.mode_basic)
            };
            for (int i = 0; i < SCREEN_MODE_VALUES.length; i++) {
                if (SCREEN_MODE_VALUES[i] == effective) {
                    mScreenModeRow.setSummary(names[i]);
                    break;
                }
            }
        }

        private void syncScreenTimeoutFromSystem() {
            if (mScreenTimeoutRow == null || getActivity() == null) return;
            CharSequence[] names = {
                    getString(R.string.timeout_15s),
                    getString(R.string.timeout_30s),
                    getString(R.string.timeout_1m),
                    getString(R.string.timeout_2m),
                    getString(R.string.timeout_5m),
                    getString(R.string.timeout_10m),
                    getString(R.string.timeout_30m),
                    getString(R.string.timeout_1h),
                    getString(R.string.timeout_never)
            };
            mScreenTimeoutRow.setSummary(names[indexOfTimeout(currentTimeout())]);
        }

        private void syncActionTimeoutFromSystem() {
            if (mActionTimeoutRow == null || getActivity() == null) return;
            mActionTimeoutRow.setSummary(describeActionTimeout(currentActionTimeoutMs()));
        }

        // ---------------------------------------------------------- live battery stats

        private void registerBatteryReceiver() {
            if (getActivity() == null) return;
            try {
                IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
                Intent sticky = Build.VERSION.SDK_INT >= 33
                        ? getActivity().registerReceiver(mBatteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                        : getActivity().registerReceiver(mBatteryReceiver, filter);
                mBatteryReceiverRegistered = true;
                if (sticky != null) {
                    updateBattery(sticky);
                }
            } catch (Throwable ignored) {
            }
        }

        private void updateBattery(Intent intent) {
            if (mBattLevelRow == null || getActivity() == null) return;
            BatteryManager bm = (BatteryManager) getActivity().getSystemService(Context.BATTERY_SERVICE);

            int level = -1;
            int scale = 100;
            int status = BatteryManager.BATTERY_STATUS_UNKNOWN;
            int health = BatteryManager.BATTERY_HEALTH_UNKNOWN;
            int plugged = 0;
            int voltageMv = 0;
            int temperature = 0;
            String technology = null;
            long chargeCounterUah = 0L;

            if (intent != null) {
                level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
                health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
                plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
                temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                technology = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
            }
            if (level < 0 && bm != null) {
                level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            }
            if (bm != null) {
                int counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                if (counter > 0) chargeCounterUah = counter;
            }
            if (scale <= 0) scale = 100;

            int percent = level < 0 ? -1 : Math.round(level * 100f / scale);
            setRowSummary(mBattLevelRow, percent < 0 ? "—" : percent + " %");
            setRowSummary(mBattStatusRow, statusLabel(status));
            setRowSummary(mBattSourceRow, sourceLabel(plugged));
            setRowSummary(mBattHealthRow, healthLabel(health));
            setRowSummary(mBattTempRow, temperature > 0
                    ? String.format(Locale.getDefault(), "%.1f \u00B0C", temperature / 10f) : "—");
            setRowSummary(mBattVoltageRow, voltageMv > 0
                    ? String.format(Locale.getDefault(), "%.2f V", voltageMv / 1000f) : "—");

            long currentMa = 0L;
            if (intent != null) {
                int extraNow = intent.getIntExtra("current_now", 0);
                int extraAvg = intent.getIntExtra("current_avg", 0);
                if (extraNow != 0) currentMa = extraNow;
                else if (extraAvg != 0) currentMa = extraAvg;
            }
            if (currentMa == 0L && bm != null) {
                int now = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (now == Integer.MIN_VALUE || now == 0) {
                    now = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                }
                if (now != Integer.MIN_VALUE && now != 0) {
                    currentMa = Math.abs(now) > 20000L ? now / 1000L : now;
                }
            }
            long absCurrentMa = Math.abs(currentMa);
            setRowSummary(mBattCurrentRow, currentMa == 0L ? "—" : absCurrentMa + " mA");

            if (voltageMv > 0 && absCurrentMa > 0) {
                double watts = (voltageMv / 1000.0) * (absCurrentMa / 1000.0);
                setRowSummary(mBattPowerRow, String.format(Locale.getDefault(), "%.1f W", watts));
            } else {
                setRowSummary(mBattPowerRow, "—");
            }

            setRowSummary(mBattChargeRow, chargeCounterUah <= 0 ? "—" : (chargeCounterUah / 1000L) + " mAh");
            setRowSummary(mBattTechRow, (technology != null && !technology.isEmpty()) ? technology : "—");

            long remaining = -1L;
            if (bm != null) {
                try {
                    remaining = bm.computeChargeTimeRemaining();
                } catch (Throwable ignored) {
                }
            }
            if (status == BatteryManager.BATTERY_STATUS_CHARGING && remaining > 0) {
                long minutes = remaining / 60000L;
                setRowSummary(mBattRemainingRow, minutes >= 60
                        ? getString(R.string.batt_hours_minutes, minutes / 60, minutes % 60)
                        : getString(R.string.batt_minutes, minutes));
            } else {
                setRowSummary(mBattRemainingRow, "—");
            }

            setRowSummary(mBattProtectRow, protectionLabel());
        }

        private static void setRowSummary(Preference row, CharSequence value) {
            if (row != null) row.setSummary(value);
        }

        private String statusLabel(int status) {
            switch (status) {
                case BatteryManager.BATTERY_STATUS_CHARGING:
                    return getString(R.string.batt_status_charging);
                case BatteryManager.BATTERY_STATUS_DISCHARGING:
                    return getString(R.string.batt_status_discharging);
                case BatteryManager.BATTERY_STATUS_FULL:
                    return getString(R.string.batt_status_full);
                case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                    return getString(R.string.batt_status_not_charging);
                default:
                    return getString(R.string.batt_status_unknown);
            }
        }

        private String sourceLabel(int plugged) {
            switch (plugged) {
                case BatteryManager.BATTERY_PLUGGED_AC:
                    return getString(R.string.batt_src_ac);
                case BatteryManager.BATTERY_PLUGGED_USB:
                    return getString(R.string.batt_src_usb);
                case BatteryManager.BATTERY_PLUGGED_WIRELESS:
                    return getString(R.string.batt_src_wireless);
                case BatteryManager.BATTERY_PLUGGED_DOCK:
                    return getString(R.string.batt_src_dock);
                default:
                    return getString(R.string.batt_src_none);
            }
        }

        private String healthLabel(int health) {
            switch (health) {
                case BatteryManager.BATTERY_HEALTH_GOOD:
                    return getString(R.string.batt_health_good);
                case BatteryManager.BATTERY_HEALTH_OVERHEAT:
                    return getString(R.string.batt_health_overheat);
                case BatteryManager.BATTERY_HEALTH_DEAD:
                    return getString(R.string.batt_health_dead);
                case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
                    return getString(R.string.batt_health_over_voltage);
                case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:
                    return getString(R.string.batt_health_failure);
                case BatteryManager.BATTERY_HEALTH_COLD:
                    return getString(R.string.batt_health_cold);
                default:
                    return getString(R.string.batt_health_unknown);
            }
        }

        private String protectionLabel() {
            int mode = Settings.Global.getInt(host().getContentResolver(), "protect_battery", 0);
            if (mode == 0) return getString(R.string.batt_protect_off);
            if (mode == 4) {
                int maxPct = Settings.Global.getInt(host().getContentResolver(), "protect_battery_max_level", 100);
                return getString(R.string.batt_protect_adaptive, maxPct);
            }
            int fallback = Settings.Global.getInt(host().getContentResolver(), "protect_battery_limit", 80);
            int limit = Settings.Global.getInt(host().getContentResolver(), "battery_protection_threshold", fallback);
            return getString(R.string.batt_protect_on, limit);
        }

        // ---------------------------------------------------------- system helpers

        private void restartSystemUi() {
            host().restartSystemUiNow();
        }

        private long currentTimeout() {
            long value = Settings.System.getLong(host().getContentResolver(), "screen_off_timeout", 30000L);
            if (value >= Integer.MAX_VALUE - 8L || value < 0) return Integer.MAX_VALUE;
            return value;
        }

        private int indexOfTimeout(long timeout) {
            for (int i = 0; i < SCREEN_TIMEOUT_VALUES.length; i++) {
                if (SCREEN_TIMEOUT_VALUES[i] == timeout) return i;
            }
            return timeout >= Integer.MAX_VALUE - 8L ? SCREEN_TIMEOUT_VALUES.length - 1 : 1;
        }

        private int currentActionTimeoutMs() {
            return Settings.Secure.getInt(host().getContentResolver(),
                    "accessibility_interactive_ui_timeout_ms", 0);
        }

        private String describeActionTimeout(int ms) {
            if (ms <= 0) return getString(R.string.action_default);
            if (ms % 60000 == 0) return getString(R.string.action_timeout_min, ms / 60000);
            return getString(R.string.action_timeout_sec, ms / 1000);
        }

        private void putSystemSetting(String key, int value) {
            try {
                Settings.System.putInt(host().getContentResolver(), key, value);
            } catch (Throwable t) {
                runSettingsPutAsync("system", key, String.valueOf(value));
            }
        }

        private void putSystemSettingLong(String key, long value) {
            try {
                Settings.System.putLong(host().getContentResolver(), key, value);
            } catch (Throwable t) {
                runSettingsPutAsync("system", key, String.valueOf(value));
            }
        }

        private void putSecureSetting(String key, String value) {
            try {
                Settings.Secure.putString(host().getContentResolver(), key, value);
            } catch (Throwable t) {
                runSettingsPutAsync("secure", key, value);
            }
        }

        // "mDNIe" is Samsung's private system service, not a platform service constant.
        @android.annotation.SuppressLint("WrongConstant")
        private void applyMdnieMode(int mode) {
            try {
                Object mdnie = host().getSystemService("mDNIe");
                if (mdnie != null) {
                    Method m = mdnie.getClass().getMethod("setScreenMode", int.class);
                    m.invoke(mdnie, mode);
                }
            } catch (Throwable ignored) {
            }
        }

        private void runSettingsPutAsync(String namespace, String key, String value) {
            if (!ShellExec.isSafeToken(namespace) || !ShellExec.isSafeToken(key) || value == null) {
                return;
            }
            MainActivity activity = getActivity() instanceof MainActivity
                    ? (MainActivity) getActivity() : null;
            if (activity == null) return;
            String cmd = "settings put " + ShellExec.quoteArg(namespace) + " "
                    + ShellExec.quoteArg(key) + " " + ShellExec.quoteArg(value);
            sRootExecutor.execute(() -> {
                try {
                    ShellExec.runSu(cmd);
                } catch (Throwable ignored) {
                }
            });
        }
    }
}
