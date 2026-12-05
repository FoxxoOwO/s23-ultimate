# S23 Enhancer (LSPosed)

Also check out [Galaxy AI Offline Speech-to-Text & Diarization Module](https://github.com/FoxxoOwO/galaxyai-offline-stt)

LSPosed module + companion app built with native **SESL9 (Samsung One UI 9)** components for the **Galaxy S23 Ultra** (SM-S918B, One UI 9 / Android 16–17).

The module unlocks features Samsung software-locks on the S23 and adds SystemUI / status bar customizations. It also includes app lock, PD charging bypass, configurable summaries, ADB tiles and APK sharing. Everything is toggled individually in the companion app; most changes apply without a device reboot.

> **Do NOT reboot the device** if you are using tethered root (KernelSU / volatile jailbreak) — rebooting will result in losing root access. After toggling a setting, either `force-stop` the target app or tap **Restart SystemUI** directly in the app.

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
- **4K60 / 4K120** — unlock 4K60 on more lenses and 4K120 slow motion (`pref_camera_4k60_lenses`, `pref_camera_4k120_slowmo`, `pref_camera_front_4k60`).
- **100% JPEG quality** — full-quality stills (`pref_camera_jpeg_100`).
- **Silent shutter** — mute the camera sound (`pref_camera_shutter_mute`).
- **Skip post-processing** — a switch inside the Camera app itself; aggressive DRAFT_RECOVERY saving is off by default (`pref_camera_skip_postproc`, `pref_camera_aggressive_skip`).

### 🖥️ Display & Lock Screen
- **Outdoor Mode** — force the brightness boost, with a Quick Settings tile (`pref_display_outdoor_mode`).
- **Display profiles & timeouts** — AMOLED Cinema/Photo, longer screen and action timeouts, Adaptive Color Tone, custom fonts (`pref_display_screen_mode`, `pref_display_screen_timeout`, `pref_display_action_timeout`, `pref_display_adaptive_color_tone`, `pref_display_unlock_fonts`).
- **One-handed mode** — optional solid-black background around the reduced screen (`pref_display_onehand_black_bg`).
- **Lock screen widgets** — 1, 2 or 3 rows (up to 12 widgets) instead of Samsung's single row (`pref_lockscreen_widget_rows`).
- **Live charging details** — watts, milliamps, volts and temperature on the lock screen and AOD (`pref_lockscreen_charging_info`).

### 📊 Status Bar
- **Layout** — edge spacing, item spacing, 1–10 notification icons, hidden icons, battery pill width and adjustable bar height (`pref_sb_edge_space_mode`, `pref_sb_edge_space_dp`, `pref_sb_item_spacing`, `pref_sb_max_notif_icons`, `pref_sb_hidden_icons`, `pref_sb_battery_pill_width`, `pref_sb_height_dp`).
- **Behavior** — back button, burn-in pixel shift, network speed meter, single connection icon (`pref_sb_back_button`, `pref_sb_burn_in_protect`, `pref_sb_net_speed`, `pref_sb_one_connection_icon`).
- **Taps** — double-tap to sleep, tap vibration with strength, and configurable tap/long-press actions with a live test button (`pref_sb_double_tap_sleep`, `pref_sb_tap_vibrate`, `pref_sb_tap_*`, `pref_sb_long_*`).

### 🔔 Notifications & Summaries
- **Notification behavior** — expand fully, expand groups with one tap, keep silent notifications small, force priority processing (`pref_notif_auto_expand`, `pref_notif_expand_groups_one_tap`, `pref_notif_keep_silent_small`, `pref_noti_priority`).
- **Summary backends** — choose Samsung cloud, local on-device model (MediaPipe 200M, English) or AI API; My Files and notification summaries are opt-in (`pref_summary_backend`).
- **Samsung Notes bridge** — optional cloud summaries that reuse Notes' SCS identity; no credentials are stored in world-readable settings (`pref_myfiles_cloud_summary`).
- **AI API** — Gemini/OpenAI-compatible endpoint, key and system prompt stay in the companion app; a self-test shows the result or error (`AiApiClient.KEY_*`).

### 🔐 System & Security
- **App Lock** — lock chosen apps behind biometrics / device PIN, with *until screen off* or *until leaving app* re-lock modes (`pref_applock_enabled`, `pref_applock_mode`, `pref_applock_packages`).
- **Samsung Wallet on unsupported CSC** — spoof sales code / region only inside Wallet, Pay Framework and Samsung Pass (`pref_system_samsung_wallet_csc`, `pref_system_samsung_wallet_region`).
- **PD charging bypass** — keep `pass_through` active outside games, with a tile and an active-bypass notification (`pref_battery_pd_bypass`).
- **Tweaks** — native call recording, show Wi-Fi passwords, bypass `FLAG_SECURE`, disable telemetry, fingerprint accuracy, app info details and battery card (`pref_telephony_call_recording`, `pref_system_show_wifi_passwords`, `pref_system_disable_flag_secure`, `pref_system_disable_telemetry`, `pref_system_fp_improve_accuracy`, `pref_system_app_info_details`, `pref_system_battery_info`).
- **Maintenance** — restart SystemUI, restart all patched apps, GitHub Releases auto-updater, English & Czech UI (`pref_app_auto_update`).

### 🔌 ADB, Tiles & Sharing
- **Quick Settings tiles** — ADB, Wireless ADB, Outdoor Mode and PD Bypass. Long-press a tile to open its settings.
- **Wireless ADB without Wi-Fi** — keep ADB reachable over VPN by bypassing Android's Wi-Fi checks (`pref_adb_vpn`, plus the immediate TCP 5555 action).
- **Share APK** — long-press any app icon in Samsung Home or open Android's app details to send that app's APK through the share sheet.

For the hook-level breakdown, One UI 9 boundaries and experimental/dead-end notes, see [NOTES.md](NOTES.md). Release history is in [CHANGELOG.md](CHANGELOG.md).

## Architecture

```
App (One UI)  ──►  SharedPreferences  ──►  mirror to Settings.Global (s23enh_<key>)
   │                                                 │
   ├── AppUpdater (GitHub Releases -> PackageInstaller)
   ├── LocalSummaryProvider (local / AI API summary backends)
   └── Restart SystemUI ──►  HookEntry (LSPosed, main SystemUI process filtered)
                             ├── system_server      (FLAG_SECURE, telemetry, ADB, status-bar insets, notification summaries)
                             ├── Camera             (Log, 4K60, 4K120, JPEG, shutter)
                             ├── Settings           (display, timeouts, fonts, battery, Wi-Fi passwords, app info, APK sharing)
                             ├── SystemUI           (App Lock, PD bypass, status-bar height/taps, outdoor mode,
                              │                      lock screen widgets, charging details, notifications, QS tiles)
                             ├── AODService / DressRoom (lock screen widget grid & charging details)
                             ├── One UI Home (Launcher) (Recents menu, APK sharing)
                             ├── Wallet / Pass      (CSC region spoof, only inside those apps)
                              ├── EasyOneHand        (black background in one-handed mode)
                              ├── My Files / Notes   (experimental summaries via SCS identity)
                             └── Phone/InCallUI     (call recording)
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

1. Install the latest `S23_LSPosed_Enhancer_v*.apk` from [Releases](https://github.com/FoxxoOwO/s23-ultimate/releases).
2. Grant required permissions – either tap **Grant automatically** in the app (uses root `su` or [Shizuku](https://shizuku.rikka.app/) / Sui, no PC needed), or use ADB:
   ```sh
   adb shell pm grant com.s23.enhancements android.permission.WRITE_SECURE_SETTINGS
   adb shell appops set com.s23.enhancements WRITE_SETTINGS allow
   ```
3. Enable the module in LSPosed. Recommended scope:

   | Group | Packages |
   | :--- | :--- |
   | Core | `system`, `android`, `com.android.systemui`, `com.android.settings` |
   | Camera & phone | `com.sec.android.app.camera`, `com.samsung.android.incallui`, `com.samsung.android.dialer`, `com.samsung.android.app.telephonyui`, `com.android.phone` |
   | Lock screen & Home | `com.samsung.android.app.aodservice`, `com.samsung.android.app.dressroom`, `com.sec.android.app.launcher`, `com.sec.android.easyonehand` |
   | Wallet & Bixby | `com.samsung.android.spay`, `com.samsung.android.spayfw`, `com.samsung.android.spaymini`, `com.samsung.android.samsungpass`, `com.samsung.android.bixby.agent` |
   | Summaries (optional) | `com.samsung.android.app.notes`, `com.sec.android.app.myfiles`, `com.osp.app.signin` |

   The full list is also in `app/src/main/resources/META-INF/xposed/scope.list`. Skip the optional groups if you do not use those features.
4. SystemUI / status-bar changes apply after **Restart SystemUI** in the System section – no device reboot needed. The status-bar height also refreshes live when you change the slider. The *Wireless ADB without Wi-Fi* hook in `system_server` takes effect after a reboot; the **Enable ADB on TCP 5555 now** action applies immediately.
5. **Automatic Updates:** The app checks `FoxxoOwO/s23-ultimate` GitHub Releases on launch (at most once every 6 hours, toggleable) or manually via **Check for updates**, and installs new `.apk` releases via Android `PackageInstaller`.

## Related projects

- [s23-audio-eraser](https://github.com/FoxxoOwO/s23-audio-eraser) – brings the **Audio Eraser** from the S24 Gallery to the S23 (One UI 9) as a KernelSU module. It ships S24 video-editor libraries that the S23 firmware lacks, so it needs root and cannot be a toggle inside this module.

## License

Licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0).
