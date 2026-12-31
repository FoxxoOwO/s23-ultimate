# S23 Enhancer (LSPosed)

Also check out [Galaxy AI Offline Speech-to-Text & Diarization Module](https://github.com/FoxxoOwO/galaxyai-offline-stt)

[DOWNLOAD⬇️](https://github.com/FoxxoOwO/s23-ultimate/releases/latest)

LSPosed module + companion app built with native **SESL9 (Samsung One UI 9)** components for the **Galaxy S23 Ultra** (SM-S918B, One UI 9 / Android 16–17).

The module unlocks features Samsung software-locks on the S23 and adds SystemUI / status bar customizations. It also includes app lock, PD charging bypass, custom charging limits, an extended power menu, Dual Messenger app unlock, per-app language for all apps, configurable summaries, ADB tiles, APK sharing, and JSON settings backup/restore. Everything is toggled individually in the One UI 9-styled companion app; a smart **Apply** button restarts only the affected processes (or asks before a zygote restart).

> **Do NOT reboot the device** if you are using tethered root (KernelSU / volatile jailbreak) — rebooting will result in losing root access. After toggling a setting, tap the **Apply** button (or `force-stop` the target app).

## Screenshots

<table>
  <tr>
    <td align="center"><img src="screenshots/01-battery.jpg" width="260" alt="Live Battery Card" /><br /><sub>Live Battery card</sub></td>
    <td align="center"><img src="screenshots/02-camera-display.jpg" width="260" alt="Camera and Display" /><br /><sub>Camera &amp; Display tweaks</sub></td>
    <td align="center"><img src="screenshots/03-lockscreen-recents-statusbar.jpg" width="260" alt="Lock Screen, Recents and Status Bar" /><br /><sub>Lock Screen, Recents &amp; Status Bar</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/04-notifications-system.jpg" width="260" alt="Notifications and System" /><br /><sub>Notifications, System &amp; Updates</sub></td>
    <td align="center"><img src="screenshots/05-lockscreen-charging.jpg" width="260" alt="Lock Screen Widgets and Charging Details" /><br /><sub>Lock Screen widgets &amp; charging details</sub></td>
    <td align="center"><img src="screenshots/06-recents-menu.jpg" width="260" alt="Recents Task Menu" /><br /><sub>Recents task menu actions</sub></td>
  </tr>
</table>

## Features

Each feature has its own switch in the companion app. Preference keys are shown in `monospace` for anyone configuring backups or automation.

### 📷 Camera
- **Log Video** — enable the hidden high-bitrate video mode (`pref_camera_log_video`).
- **200 MP in Pro mode** — unlock the 12M / 50M / 200M resolution menu and 200 MP capture in Pro mode (`pref_camera_pro_200mp`).
- **4K60 / 4K120 & Video tweaks** — unlock 4K60 on more lenses, 4K120 slow motion, front 4K60 touch-AF, 24 fps video mode, ultrawide 0.6x flash, and video zoom rocker (`pref_camera_4k60_lenses`, `pref_camera_4k120_slowmo`, `pref_camera_front_4k60`, `pref_camera_24fps`, `pref_camera_ultrawide_flash`, `pref_camera_video_zoom_rocker`).
- **100% JPEG quality** — full-quality stills (`pref_camera_jpeg_100`).
- **Silent shutter** — mute the camera sound (`pref_camera_shutter_mute`).
- **Skip post-processing** — a switch inside the Camera app itself; aggressive `DRAFT_RECOVERY` saving is off by default (`pref_camera_skip_postproc`, `pref_camera_aggressive_skip`).
- **Image tuning (Camera → Image tuning)** — simple grouped screen for photo post-processing: **Sharpening** (ASF scale 0–200 %), **Denoise** (ANR scale 25–200 %, disable denoise, disable temporal filter), **Colors** (intensity + contrast, saturation, highlights, shadows, temperature, tint, grain via Samsung `COLOR_TUNE`) and **Brightness** (gamma LUT scale 50–150 %). The Chromatix sliders patch the main-camera tuning blob with a recomputed CRC, bind-mount it, restart the camera provider and reapply on boot and when the app opens (`pref_camera_asf_scale`, `pref_camera_anr_scale`, `pref_camera_anr_off`, `pref_camera_tf_off`, `pref_camera_gamma_scale`, `pref_camera_color_*`). Verified on 12 MP Photo and 12 MP Pro; see [CAMERA.md](CAMERA.md) for measurements and limits.
- **Advanced image tuning** — nested under Image tuning: capture-time master switch (turns on automatically when any capture-time option or color slider is changed) with sharpening level (off / 10 / 55 / 100 / 130 % or custom Qualcomm strength), noise-reduction mode, AI denoiser tag, LTM sliders (`pref_camera_image_tuning`, `pref_camera_sharpness_mode`, `pref_camera_sharpness_strength`, `pref_camera_noise_reduction_mode`, `pref_camera_ai_denoiser`, `pref_camera_ltm_*`), plus **Vendor properties (root)** — ATC / Tone / DATC bypass, AI denoiser bypass, LocalTM AI off, Personal AIS off and AI strength = 0 (`pref_camera_prop_atc_bypass`, `pref_camera_prop_tone_bypass`, `pref_camera_prop_datc_bypass`, `pref_camera_prop_ai_denoiser_bypass`, `pref_camera_prop_localtm_ai_off`, `pref_camera_prop_personal_ais_off`, `pref_camera_prop_ai_strength_zero`).

### 🖥️ Display & Lock Screen
- **Outdoor Mode** — force the brightness boost, with a Quick Settings tile (`pref_display_outdoor_mode`).
- **Display profiles & timeouts** — AMOLED Cinema/Photo, longer screen and action timeouts, Adaptive Color Tone, custom fonts (`pref_display_screen_mode`, `pref_display_screen_timeout`, `pref_display_action_timeout`, `pref_display_adaptive_color_tone`, `pref_display_unlock_fonts`).
- **One-handed mode** — optional solid-black background around the reduced screen (`pref_display_onehand_black_bg`).
- **Lock screen widgets** — 1, 2 or 3 rows (up to 12 widgets) instead of Samsung's single row (`pref_lockscreen_widget_rows`).
- **AOD clock weight & wallpaper** — unlock clock font weight and AOD wallpaper options (`pref_aod_clock_weight`, `pref_aod_clock_wallpaper`).
- **Live charging details** — watts, milliamps, volts and temperature on the lock screen and AOD (`pref_lockscreen_charging_info`).

### 🔋 Battery & Power
- **Live Battery card & Detailed Battery Info** — live voltage, current, power, temperature, protection state, plus EU-regulatory health/cycles/dates in Settings (`pref_system_battery_info`).
- **PD charging bypass** — keep `pass_through` active outside games, with a tile and an active-bypass notification (`pref_battery_pd_bypass`).
- **Custom charging limit** — stop charging at any custom percentage from 50% to 99% using Samsung Battery Protection (`pref_battery_charge_limit`).
- **Don't wake screen on charge** — keep the display off when plugging in or unplugging a charger (`pref_battery_no_wake_on_charge`).
- **Power saving refresh rate** — run 90 Hz (96 Hz panel mode) or 120 Hz while Power saving is active (`pref_battery_psm_refresh_rate`).
- **Force deep Doze** — enter deep Doze immediately on screen off, with per-app exclusions (`pref_battery_force_doze`, `pref_battery_doze_exclusions`).

### 📊 Status Bar & Quick Settings
- **Layout** — edge spacing, item spacing, 1–10 notification icons, hidden icons, battery pill width and adjustable bar height (`pref_sb_edge_space_mode`, `pref_sb_edge_space_dp`, `pref_sb_item_spacing`, `pref_sb_max_notif_icons`, `pref_sb_hidden_icons`, `pref_sb_battery_pill_width`, `pref_sb_height_dp`).
- **Behavior & Lag Fix** — back button, burn-in pixel shift, network speed meter, single connection icon, and Quick Settings / media-player shade lag fix (`pref_sb_back_button`, `pref_sb_burn_in_protect`, `pref_sb_net_speed`, `pref_sb_one_connection_icon`, `pref_shade_lag_fix`).
- **Taps** — double-tap to sleep, tap vibration with strength, and configurable tap/long-press actions with a live test button (`pref_sb_double_tap_sleep`, `pref_sb_tap_vibrate`, `pref_sb_tap_*`, `pref_sb_long_*`).

### 🔔 Notifications & Summaries
- **Notification behavior** — expand fully, expand groups with one tap, keep silent notifications small, force priority processing (`pref_notif_auto_expand`, `pref_notif_expand_groups_one_tap`, `pref_notif_keep_silent_small`, `pref_noti_priority`).
- **Summary backends** — choose Samsung cloud, local on-device model (MediaPipe 200M, English) or AI API; My Files and notification summaries are opt-in (`pref_summary_backend`).
- **Samsung Notes bridge** — optional cloud summaries that reuse Notes' SCS identity; no credentials are stored in world-readable settings (`pref_myfiles_cloud_summary`).
- **AI API** — Gemini/OpenAI-compatible endpoint, key and system prompt stay in the companion app; a self-test shows the result or error (`AiApiClient.KEY_*`).

### 🔐 System, Security & Connectivity
- **App Lock** — lock chosen apps behind biometrics / device PIN, with *until screen off* or *until leaving app* re-lock modes, plus a quick lock/unlock toggle in Samsung One UI Home's long-press app popup (`pref_applock_enabled`, `pref_applock_mode`, `pref_applock_packages`).
- **Extended power menu** — add **Soft reboot**, **Recovery**, and **Download mode** to One UI's power menu (`pref_system_extended_power_menu`).
- **Dual Messenger: allow any app** — unlock all installed launchable apps in Samsung Dual Messenger (`pref_system_dual_messenger_all_apps`).
- **Per-app language for all apps** — show the **Language** selector in Settings → Apps → App info for every app (`pref_system_app_language_all_apps`).
- **Samsung Wallet on unsupported CSC** — spoof sales code / region only inside Wallet, Pay Framework and Samsung Pass (`pref_system_samsung_wallet_csc`, `pref_system_samsung_wallet_region`).
- **Connectivity & Wi-Fi** — unlock LTE/5G-only Network modes (`pref_network_mode_unlock`), 6 GHz Mobile Hotspot (`pref_wifi_hotspot_6ghz`), and a direct **AI Network Guard (Connectivity Labs)** shortcut.
- **Stores & Quick Share** — remove Galaxy Store ads (`pref_galaxy_store_no_ads`), block background auto-updates per app in Play Store & Galaxy Store (`pref_system_block_auto_update`, `pref_system_block_auto_update_packages`), and experimental Quick Share Tap to Share (`pref_quickshare_tap_to_share`; full GMS Gesture Exchange bypass requires manually scoping `com.google.android.gms`, which breaks Google Wallet / Play Integrity).
- **System tweaks** — native call recording, third-party VoIP call logs, show Wi-Fi passwords, S23 Enhancer row in the Settings home screen, bypass `FLAG_SECURE`, disable telemetry, fingerprint accuracy, app info details, Vulkan HWUI renderer, and Gboard Rambler dictation (`pref_telephony_call_recording`, `pref_telephony_third_party_call_logs`, `pref_system_show_wifi_passwords`, `pref_system_settings_home_row`, `pref_system_disable_flag_secure`, `pref_system_disable_telemetry`, `pref_system_fp_improve_accuracy`, `pref_system_app_info_details`, `pref_system_vulkan_renderer`, `pref_system_gboard_rambler`).
- **Maintenance** — smart **Apply** restart button, JSON export/import backup, GitHub Releases auto-updater, in-app search, English & Czech UI (`pref_app_auto_update`).

### 🔌 ADB, Tiles & Sharing
- **Quick Settings tiles** — ADB, Wireless ADB, Outdoor Mode and PD Bypass. Long-press a tile to open its settings.
- **Wireless ADB without Wi-Fi** — keep ADB reachable over VPN by bypassing Android's Wi-Fi checks (`pref_adb_vpn`, the immediate TCP 5555 action, and a copyable ADB `IP:port` row).
- **Share APK** — long-press any app icon in Samsung Home or open Android's app details to send that app's APK through the share sheet.

For the hook-level breakdown, One UI 9 boundaries and experimental/dead-end notes, see [NOTES.md](NOTES.md). Release history is in [CHANGELOG.md](CHANGELOG.md).

## Architecture

```
App (One UI)  ──►  SharedPreferences  ──►  mirror to Settings.Global (s23enh_<key>)
   │                                                 │
   ├── AppUpdater (GitHub Releases -> PackageInstaller)
   ├── LocalSummaryProvider (local / AI API summary backends)
   └── Smart Apply ──►  HookEntry (LSPosed, main SystemUI process filtered)
                      ├── system_server      (FLAG_SECURE, telemetry, ADB, Doze, wake-on-charge,
                      │                       Dual Messenger, status-bar insets, notification summaries)
                      ├── Camera             (Log, 200 MP, 4K60, 4K120, 24fps, JPEG, shutter, zoom)
                      ├── Settings           (display, timeouts, fonts, battery, Wi-Fi passwords,
                      │                       app info, per-app language, APK sharing, network mode)
                      ├── SystemUI           (App Lock, PD bypass, extended power menu, shade lag fix,
                      │                       status-bar height/taps, outdoor mode, QS tiles, PSM Hz)
                      ├── AODService / DressRoom (lock screen widget grid & charging details)
                      ├── One UI Home (Launcher) (Recents menu, APK sharing, App Lock toggle)
                      ├── Dual Messenger     (unlocked app list in DAAgent)
                      ├── Galaxy / Play Store (ad removal & per-app auto-update blocker)
                      ├── Quick Share / GMS  (Tap to Share & Gesture Exchange check bypass)
                      ├── Wallet / Pass      (CSC region spoof, only inside those apps)
                      ├── EasyOneHand        (black background in one-handed mode)
                      ├── My Files / Notes   (experimental summaries via SCS identity)
                      └── Phone / Telecom    (call recording, third-party call logs, network mode)
```

**Why mirror through `Settings.Global`:** On One UI 9, `getRemotePreferences()` returns an empty map inside hooked processes, and `ActivityThread.currentApplication()` may be unavailable during `onPackageReady`. Sensitive AI API configuration and credentials are kept in the companion app rather than mirrored.

## Building

Prerequisites:
- Android SDK with platform `android-37` (`compileSdk = 37`), with `ANDROID_HOME` configured
- JDK 24+ (SESL9 AARs target classfile version 68); Gradle 9.9.1 is provided by the checked-in wrapper (`S23_LSPosed_Module/gradlew[.bat]`)
- GitHub authentication with `read:packages` scope (`gh auth refresh -s read:packages`, or `GPR_USER` / `GPR_TOKEN` env vars) for `tribalfs` SESL9 GitHub Packages
- ADB (optional, for automated device deployment)
- `libxposed-api-102.jar` — download from [LibXposed API releases](https://github.com/libxposed/api/releases) and place it in the repository root

```powershell
# Build + install to a connected device
powershell -ExecutionPolicy Bypass -File .\build_and_install.ps1

# Build only (skip install)
powershell -ExecutionPolicy Bypass -File .\build_and_install.ps1 -NoInstall
```

Build pipeline: Gradle wrapper `:app:assembleRelease` (`S23_LSPosed_Module`, excluding stock `androidx.*`/`material` in favor of `sesl.*`) → signed with `debug.keystore` → `adb install -r`. To run tests only: ` .\S23_LSPosed_Module\gradlew.bat -p S23_LSPosed_Module :app:testDebugUnitTest`. Instrumentation smoke tests are in `app/src/androidTest` (`connectedDebugAndroidTest`).

The APK is signed with `debug.keystore` (password: `android`, alias: `debug`). For custom builds, generate your own keystore and update `signingConfigs` in `S23_LSPosed_Module/app/build.gradle.kts`.

## Installation & Updates

1. Install the latest `S23_LSPosed_Enhancer.apk` from [Releases](https://github.com/FoxxoOwO/s23-ultimate/releases).
2. Grant required permissions – either tap **Grant automatically** in the app (uses root `su` or [Shizuku](https://shizuku.rikka.app/) / Sui, no PC needed), or use ADB:
   ```sh
   adb shell pm grant com.s23.enhancements android.permission.WRITE_SECURE_SETTINGS
   adb shell appops set com.s23.enhancements WRITE_SETTINGS allow
   ```
3. Enable the module in LSPosed. Recommended scope:

   | Group | Packages |
   | :--- | :--- |
   | Core | `system`, `android`, `com.android.systemui`, `com.android.settings` |
   | Camera & phone | `com.sec.android.app.camera`, `com.samsung.android.incallui`, `com.samsung.android.dialer`, `com.samsung.android.app.telephonyui`, `com.android.phone`, `com.android.server.telecom` |
   | Lock screen & Home | `com.samsung.android.app.aodservice`, `com.samsung.android.app.dressroom`, `com.sec.android.app.launcher`, `com.sec.android.easyonehand` |
   | Wallet & Dual Messenger | `com.samsung.android.spay`, `com.samsung.android.spayfw`, `com.samsung.android.spaymini`, `com.samsung.android.samsungpass`, `com.samsung.android.da.daagent` |
   | Stores & Quick Share | `com.sec.android.app.samsungapps`, `com.android.vending`, `com.samsung.android.app.sharelive` |
   | Summaries & Bixby (optional) | `com.samsung.android.bixby.agent`, `com.samsung.android.app.notes`, `com.sec.android.app.myfiles`, `com.osp.app.signin` |

   The full list is also in `app/src/main/resources/META-INF/xposed/scope.list`. Skip the optional groups if you do not use those features.
4. App and SystemUI changes apply via the **Apply** button in the app — no device reboot needed. Status-bar height, live battery limit, and most `system_server` toggles apply live; newly installed `system_server` / zygote hooks (such as *Wireless ADB without Wi-Fi*, *Don't wake screen on charge*, *AOD clock*, and *6 GHz Hotspot*) activate on the next soft or full reboot.
5. **Automatic Updates:** The app checks `FoxxoOwO/s23-ultimate` GitHub Releases on launch (at most once every 6 hours, toggleable) or manually via **Check for updates**, and installs new `.apk` releases via Android `PackageInstaller`.

## Related projects

- [s23-audio-eraser](https://github.com/FoxxoOwO/s23-audio-eraser) – brings the **Audio Eraser** from the S24 Gallery to the S23 (One UI 9) as a KernelSU module. It ships S24 video-editor libraries that the S23 firmware lacks, so it needs root and cannot be a toggle inside this module.

## License

Licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0).
