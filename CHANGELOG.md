# Changelog

All notable changes to **S23 Enhancer** are documented in this file.

## [5.0] - 2026-12-31

### Changed
- `versionCode 53`, `versionName "5.0"`.
- **Camera image tuning UI redesign**: post-processing controls moved out of *Photo & processing* into a dedicated **Camera → Image tuning** screen with simple grouped sections — **Sharpening**, **Denoise**, **Colors**, **Brightness** and a nested **Advanced image tuning** screen (capture-time tuning + vendor properties). *Photo & processing* now only holds capture options (100% JPEG, shutter sound mute, skip post-processing, aggressive skip, 200 MP Pro, Motion Photo extras).
- **Capture-time master switch** (`pref_camera_image_tuning`) now turns on automatically when any capture-time option or color slider is changed; stock values still do nothing.
- **Chromatix reapply hardening**: idempotent reapply checks the parameters fingerprint marker and mounted blob SHA-256 before restarting the camera provider; vendor-property reset uses `resetprop -d` with a PATH fallback; EN/CS labels rewritten to user-friendly descriptions (and double `%%` rendering fixed).

### Added
- **Camera post-processing customization (root + LSPosed)**:
  - **Capture-time tuning** (`pref_camera_image_tuning` master): discrete sharpening levels (off / 10 / 55 / 100 / 130 %) and custom Qualcomm sharpness strength, Android noise-reduction mode, AI denoiser tag, LTM dynamic contrast / dark boost / bright suppression, and Samsung `COLOR_TUNE` sliders (intensity, contrast, saturation, highlights, shadows, temperature, tint, grain).
  - **Vendor properties**: ATC / Tone / DATC bypass, AI denoiser bypass, LocalTM AI off, Personal AIS off and AI strength = 0 via root properties; toggling restarts the camera provider and closes Camera.
  - **Chromatix tuning blob** via root bind mount with recomputed CRC32: gamma LUT scale 50–150 %, ASF sharpening scale 0–200 %, ANR denoise scale 25–200 %, and ANR / TF off toggles; reapplied at boot and when the app opens.
  - **Unit tests**: 3 new Chromatix tests (synthetic blob patch, malformed blob rejection, reapply helpers), total 65/65 passing; CI string/locale validation and release build pass.
  - Verified on `R5CW62DSS8D` (S918BXXSAGZK4, camera 17.0.00.43): 12 MP Photo and 12 MP Pro; 50 MP Photo capture is still unverified (hangs in `PostProcessThread waitPendingRequest(AI_HIGHRES_LLS)` even with stock tuning) and other modes are untested. See [CAMERA.md](CAMERA.md) §17–18 for measurements and limits.

### Fixed
- **Vendor property reset** now deletes props with `resetprop -p -d` so disabled camera toggles also clear persistent storage and do not come back after a reboot (previously `resetprop -d` only cleared memory).
- Annotated the intentional reflective field-offset fallback in `GooglePhotosSpoofHook` (`SoonBlockedPrivateApi`) so `:app:lintRelease` and CI pass again.

## [4.9] - 2026-12-23

### Changed
- `versionCode 52`, `versionName "4.9"`.

### Added
- **Native Pause Point (One UI 9 style)**: mindful breathing pause before opening selected apps and websites (`Vivaldi`, `Chrome`, `Samsung Internet`, `Brave`, `Firefox`) with zero background battery overhead — today's usage pill, reminder photos (breathing orbs / Gallery album / Favorites / manually picked / Samsung Gallery People & Pets), session plan chips (`Once`, `5`, `10`, `15`, `30 min`), custom reminder message, live preview and One UI 9 Day/Night design.
- **One UI Finder: Enter opens 1st result** (`FinderEnterHook`): pressing Enter / Search in Samsung Finder immediately launches the topmost visible matching result instead of only dismissing the keyboard.
- **Google Maps Speeding Chime** (`DexStringFinder.resolveSpeedingChimeTargets`, `GoogleMapsHooks`): synthesized two-note bell chime on the navigation guidance audio channel (works over Bluetooth / Android Auto) with 4 modes (`Off`, `+1`, `+10 km/h / +5 mph`, `+20 km/h / +10 mph`), 20 s cooldown, hysteresis, and audio-drain protection.

### Fixed & Hardened
- Allowed non-system user-installed browsers (`Vivaldi`, `Brave`, `Firefox`) exclusively for Pause Point nonce/website IPC while keeping `FLAG_SYSTEM` enforcement for SystemUI and all privileged bridge methods.
- Moved `PAUSE_POINT_WEBSITES`, `PAUSE_POINT_SECONDS`, and `PAUSE_POINT_PHOTO_MODE` out of world-readable `Settings.Global` into private local storage served via `LocalSummaryProvider`, purged stale global mirror rows, and stopped logging visited domains.
- Fixed `KEY_PAUSE_POINT_ENABLED` defaulting to `false` in `MainActivity.defaultFor()`.
- Prevented `PausePointActivity` destruction/bypass on rotation and config changes (`onSaveInstanceState` + `configChanges`), added duplicate `onNewIntent` and generation guards, detached bitmaps before GC, and hardened `ACTION_PROCEED` (`sendOrderedBroadcast` + `FLAG_RECEIVER_FOREGROUND`) and `ACTION_CLOSE` (back navigation + 6 s close grace to avoid soft-locking browsers).
- Bound `originPackage` directly inside `PausePointPolicy.NonceEntry` (no longer trusting `EXTRA_ORIGIN_PACKAGE`) and prevented `PausePointActivity` from covering `AppLockActivity` during launch bursts (`AppLockPolicy.hasPendingPrompt()`).
- Fixed `PausePointUsage` intra-app activity transitions and prevented overnight `ACTIVITY_STOPPED` / screen-off inflation.
- Added atomic temp-file writes and locks in `PausePointPhotos`, `clearPersonCache()` on backup import/clear, `MediaStore` video filtering for pet clusters, and Android 14–17 `READ_MEDIA_VISUAL_USER_SELECTED` support.
- Improved `FinderEnterHook` (text-label header filtering, visual Y ordering, paired `ACTION_UP`/repeat handling), `DexStringFinder` (order-independent `unitsField` and `KMH` branch verification), CZ/EN localization polish, and unit tests (`60/60`).

## [4.8.1] - 2026-12-22

### Changed
- `versionCode 51`, `versionName "4.8.1"`.

### Fixed
- **Gboard AI Writing Tools & flag-based patches (`18.8.4+`)**: added dynamic DEX-based runtime hooks inside Gboard (`DexStringFinder.resolveGboardTargets`, `GboardFlags`, `GboardHooks`) so overrides work in-memory without relying on `shared_prefs/flag_override.xml` or root writes:
  - Phenotype flag getter hook (`g()`, resolved dynamically — `adfj`, `adfy`, `adgt` on Gboard 18.8.4) for all 6 flag-based Gboard features (`WRITING_TOOLS`, `BACKUP_RESTORE`, `EMOJI_PALETTE_V2`, `QUICK_MAGIC_EMOJI`, `OCR`, `EXTENDED_CLIPBOARD`).
  - `SharedPreferencesImpl` and `EditorImpl` runtime hooks (`getBoolean`, `getString`, `getAll`, `contains`, `putBoolean`, `putString`).
  - `ComponentsReadinessManager` Jarvis readiness tags (`HandlerEverProvisionedTag`, `CurrentHandlerModelProvisionedTag`, `CurrentHandlerModelReadyTag`) + `INTENT_AUTO_FIX` disambiguation gate.
  - Added `Application.onCreate()` initialization so Gboard DEX hooks activate reliably on cold start.

## [4.8] - 2026-12-22

### Changed
- `versionCode 50`, `versionName "4.8"`.
- **Settings organization**: grouped module preferences into sub-screens for cleaner navigation.
- **Security & manifest cleanup**: encrypted AI API key storage via Android Keystore (`AiKeyStore`), added `data_extraction_rules.xml` (`fullBackupContent="false"`), removed unused/exported receivers (`PdBypassReceiver`, `PowerMenuActionReceiver`, custom `PD_BYPASS_CONTROL` permission), set `PdBypassDisableReceiver` to `exported="false"`, and marked `AppLockActivity` `resizeableActivity="false"`.
- **LSPosed scope cleanup**: removed `com.samsung.android.bixby.agent` from default scope and added Android Auto, Gboard, Google Photos, Google Maps, and Google App (Discover). `com.google.android.gms` remains excluded to preserve Play Integrity / Google Wallet.
- **CI hygiene**: pinned SHA-256 verification for `libxposed-api-102.jar` and added `:app:assembleDebugAndroidTest` to CI.

### Added
- **Android Auto** (`com.google.android.projection.gearhead`): allow all apps (`pref_aa_allow_all_apps`), bypass driving restrictions (`pref_aa_bypass_restrictions`), and unlock keyboard while driving (`pref_aa_unlock_keyboard`).
- **Gboard** (`com.google.android.inputmethod.latin`): AI Writing Tools & Flow mode (`pref_gboard_writing_tools`), AMOLED dark theme (`pref_gboard_amoled_dark`), Backup & Restore (`pref_gboard_backup_restore`), clean clipboard links (`pref_gboard_clean_clipboard_links`), Emoji Palette v2 (`pref_gboard_emoji_palette_v2`), Quick/Magic/Henai emoji (`pref_gboard_quick_magic_emoji`), OCR (`pref_gboard_ocr`), and extended clipboard / screenshot chips (`pref_gboard_extended_clipboard`), with Direct Boot safety guard.
- **Google Photos Pixel XL spoof** (`pref_photos_pixel_xl_spoof`): spoofs `com.google.android.apps.photos` as 1st-gen Pixel XL (`marlin`) including `PIXEL_PRELOAD` and `PIXEL_2016_PRELOAD` feature flags without touching `com.google.android.gms`. Uses `sun.misc.Unsafe` with ART `Field.getOffset()` resolution to reliably override `public static final` `Build.*` fields on Android 16/17.
- **Google Maps** (`com.google.android.apps.maps`): dynamic DEX-based runtime hooks (`DexStringFinder`) for 120 Hz refresh rate (`pref_maps_high_refresh_rate`), black theme (`pref_maps_black_theme`), telemetry removal (`pref_maps_remove_telemetry`), speedometer & speed limits keeping metric km/h (`pref_maps_enable_speedometer`), forced zoom buttons with left-edge floating `+`/`−` overlay hidden in PiP (`pref_maps_force_zoom_buttons`), ad removal (`pref_maps_hide_ads`), and MinMode power saving mode at 30 Hz (`pref_maps_power_saving_mode`).
- **Google Discover ad removal** (`pref_discover_hide_ads`): filters promoted/ad feed slices inside `com.google.android.googlequicksearchbox`, including the One UI `-1` launcher overlay panel.

### Fixed
- Audit fixes across hooks, `ShellExec`, `AppUpdater`, `SettingsImportValidator`, `RestartRequirements`, and localization parity (EN/CS).
- **Google Photos `Build.*` spoofing on Android 16/17 ART**: resolved `IllegalAccessException` on `static final` fields and fixed `PIXEL_2016_PRELOAD` classification.
- **Google Maps PiP overlay**: floating `+`/`−`/`⚡` controls now hide automatically when entering Picture-in-Picture mode, with a tighter pinch-zoom step (`72dp ↔ 148dp`).
- **Google Discover `-1` overlay**: added `Application.onCreate()` hook so ad filtering also initializes in `DrawerOverlayService` without an `Activity`.

## [4.7] - 2026-12-14

### Changed
- `versionCode 49`, `versionName "4.7"`.
- **Shade lag fix strengthened** (`pref_shade_lag_fix`): media-wave path recomputation capped at 30 fps with paced replay invalidation (the collapsed shade no longer redraws at display rate while music plays), and QS/shade animators shortened to 0.6x duration.

### Added
- **Disable automatic memory cleaning** (`pref_system_disable_auto_memory_cleaning`): stops Device care auto-optimization (advanced cleanup) from cleaning memory in the background by forcing its decision and executor gates off in `com.samsung.android.lool`. Manual cleaning stays available; no restart needed.
- **App Lock recents privacy** (`pref_applock_hide_recents`): apps protected by App Lock show the app-theme placeholder instead of a live preview in Recents.
- **App Lock timeout** (`pref_applock_timeout_minutes`): configurable idle time before locked apps require authentication again.
- **No low-battery restrictions** (`pref_battery_no_low_limit`): disables Samsung's <=5% battery limits — the brightness cap and the camera capture/flash lockout.
- **PD bypass auto-apps** (`pref_battery_pd_bypass_auto_apps`): automatically enables PD charging bypass for selected apps.
- **Biometrics after soft reboot** (`pref_lockscreen_soft_reboot_biometrics`): allows fingerprint/face unlock right after a soft reboot instead of requiring PIN first.
- **Hide system notifications** (`pref_notif_hide_system_types`): suppresses user-selected persistent system notification categories inside NotificationManagerService.
- **Allow APK downgrade & legacy APKs** (`pref_system_allow_apk_downgrade`): permits downgrading installed apps and installing APKs with targetSdk < 23 via the system installer.
- **Disable safe media volume warning** (`pref_system_disable_safe_volume`): bypasses Android/Samsung safe-volume enforcement in system_server.
- **Media volume steps** (`pref_system_volume_steps`): custom volume step granularity for media playback, applied live.
- **Soft-reboot performance fix** (`pref_system_soft_reboot_perf_fix`): restarts Samsung/Qualcomm performance HALs and unfreezes cgroup freezers after soft reboots so performance does not stay degraded.

## [4.6] - 2026-12-11

### Changed
- `versionCode 48`, `versionName "4.6"`.

### Added
- **AI natural-language Settings search** (`pref_settings_search_ai`): searching Settings in your own words ("my eyes are tired") also asks the configured AI API which settings match and adds them to the results. The stock semantic task never runs on the S23 (`Rune.supportInAppAssist()` gate), so the module forces it and ranks the `prefs_index` corpus (screens first, then entries) through the AI API; results are materialised through the stock internal-index lookup. Requires the AI API key and network; experimental.
- **Motion Photo extras** (`pref_camera_motion_photo_extras`): forces the five motion-photo device-feature tags Samsung gates behind floating features the S23 does not ship, unlocking the AUTO trim mode (OFF/AUTO/ON instead of a plain toggle), motion capture range (before/after shutter), shutter-sound type and timing settings, and VDIS info for the motion clip. Camera restart applies.
- **aptX HD audio** (`pref_aptx_hd`): enables the aptX HD Bluetooth codec Samsung disables (48 kHz / 24-bit) by patching one byte in the phone's own `libbluetooth_jni.so` (exact MD5 for S918BXXSAGZK4), bind-mounting the patched copy, adding `aptx_hd` to the A2DP offload capability and restarting zygote through the Apply flow. Ported from s23-ultra-tweaks #50; select aptX HD in Developer options with an aptX HD device (Separate app sound must be off for hardware offload).

### Fixed
- **Restart requirement audit**: the Vulkan renderer switch now correctly queues a zygote restart (the renderer prop is read at process start), the AOD clock switches only need the lockscreen packages restarted instead of all of zygote, and per-call-read switches (Wi-Fi passwords, app-info details, fingerprint accuracy, lockscreen charging info/widgets, recents actions, Galaxy Store ads, Quick Share, one-hand black background) no longer ask for an unnecessary restart.
- **aptX HD flow**: enabling/disabling now goes through the standard Apply → confirmation → zygote restart flow instead of restarting zygote on toggle/app open (which looped), mount detection no longer stacks duplicate bind mounts, and the capability property can no longer be truncated.

## [4.5] - 2026-12-11

### Changed
- `versionCode 47`, `versionName "4.5"`.

### Added
- **S23 Enhancer row in Settings home** (`pref_system_settings_home_row`): opt-in shortcut placed between the Samsung account card and *Warranty and care* on Samsung Settings' home screen.
- **Disable system (firmware) updates** (`pref_system_disable_ota_updates`): disables Samsung's OTA updater packages (`com.samsung.android.app.updatecenter` + `com.sec.android.soagent`) via root or the Shizuku grant service, so firmware updates are neither checked nor downloaded; turning the switch off re-enables them.
- **System-wide date format** (`pref_system_date_format`): picker for the `Settings.System` `date_format` key (system default, `dd.MM.yyyy`, `dd/MM/yyyy`, `MM/dd/yyyy`, `yyyy-MM-dd`), written directly by the companion app with a root fallback.

### Fixed
- **Settings backup round-trip**: the auto-update switch is now exported (it imported before), and import re-applies the side effects of the hotspot 6 GHz, network-mode unlock, OTA disable and date format switches instead of only mirroring the preference.

## [4.4] - 2026-12-09

### Changed
- `versionCode 46`, `versionName "4.4"`.
- **Play Integrity / Google Wallet compatibility**: removed `com.google.android.gms` from the default LSPosed scope (`arrays.xml`, `scope.list`) and added a warning in *Quick Share: Tap to Share*.

### Added
- **Launcher App Lock quick toggle**: white lock/unlock icon in the top-left of Samsung One UI Home's long-press app popup (opposite the `i` button) whenever App Lock is enabled; 1-tap to lock, biometric/credential confirmation to remove from App Lock.
- **Copyable ADB IP:port row**: displays the active ADB TCP `<ip>:<port>` directly below *Enable ADB on TCP 5555 now* (preferring VPN interfaces over Wi-Fi) and copies it to clipboard on tap.

## [4.2] - 2026-12-07

### Changed
- `versionCode 44`, `versionName "4.2"`.

### Added
- **200 MP in Pro mode** (`pref_camera_pro_200mp`): unlocks the 12M / 50M / 200M resolution menu and 200 MP capture in Samsung Camera Pro mode.
- **Remove Galaxy Store ads** (`pref_galaxy_store_no_ads`): blocks MAS ads, ad data feeds, and promotional popups in Samsung Galaxy Store (`com.sec.android.app.samsungapps`).
- **Block auto-updates for selected apps** (`pref_system_block_auto_update`, `pref_system_block_auto_update_packages`): per-app picker and `PackageInstaller#createSession` hook blocking background auto-updates from Google Play Store and Galaxy Store (`AutoUpdateBlockPolicy`).
- **Third-party call logs** (`pref_telephony_third_party_call_logs`): unlocks third-party VoIP call logging in Samsung Phone / Telecom (`com.android.server.telecom`).
- **AI Network Guard (Connectivity Labs)** shortcut: forces `SemWifiManager#getNetworkRestrictionSupported` in Settings and adds a companion app row opening Intelligent Wi-Fi Connectivity Labs → AI Network Guard directly.
- **Quick Share: Tap to Share (Experimental)** (`pref_quickshare_tap_to_share`): unlocks One UI 9.5 Tap to Share in Samsung Quick Share (`com.samsung.android.app.sharelive`) and bypasses the GMS Gesture Exchange Quick Share version check (`com.google.android.gms`, `cudx#a`).

## [4.1] - 2026-12-06

### Changed
- `versionCode 43`, `versionName "4.1"`.
- Redesigned the companion app UI to match Samsung One UI 7 Settings: top module status hero card, circular 28dp colored category icons (including a dedicated Battery icon), single-line root rows grouped into 8 rounded cards, nested subcategories, and standard CollapsingToolbar Back navigation.
- Preserved `RecyclerView` scroll position and `AppBarLayout` expanded/collapsed state when navigating back from subcategories.

### Added
- Quick Settings lag fix (`pref_shade_lag_fix`, ShadeSwitch): independent toggle reducing Quick Settings and media-player shade lag (media wave `stepX`, 60 fps wave cap, album-art color and QuickStar tile image caches).
- Floating bottom Search bar in the companion app with live diacritic-insensitive search across all categories and settings.
- About module credit (`Made by FoxxoOwO ❤️`) and clickable GitHub repository link.

## [4.0] - 2026-12-05

### Changed
- `versionCode 42`, `versionName "4.0"`.

### Added
- LTE only and 5G only in Samsung's Network mode list: the switch patches the carrier feature file (`customer_carrier_feature.json`) the way the tweaks module does and re-mounts it from the hooked Settings/Telephony processes after a reboot (no KernelSU module), so the entries stay unlocked after a reboot.
- Mobile Hotspot 6 GHz switch (`pref_wifi_hotspot_6ghz`): sets `vendor.wifiap.6gbandcountry=1` plus a temporary `ro.product_ship=false` via KernelSU resetprop and queues a zygote restart (Apply asks first), which is the only state in which system_server latches Samsung's 6 GHz hotspot flag. `ro.product_ship` stays set until the switch is turned off, because every later framework restart reads it again. CSC country is never changed.
- Three more camera switches: **24 fps Video** (`pref_camera_24fps`) re-tags every `*_24FPS` camcorder map entry with `supported-mode="video"` so 24 fps shows up in the normal Video mode (and on the front camera), **Flash on 0.6x lens** (`pref_camera_ultrawide_flash`) forces the wide-lens flash gates on, and **Video zoom rocker** (`pref_camera_video_zoom_rocker`) forces `SUPPORT_VIDEO_MODE_ZOOM_ROCKER`. All three need the Camera app restarted (Apply button).
- Gboard Rambler dictation switch (`pref_system_gboard_rambler`): writes Gboard's own flag-override file through root (the Pixel 10/11 flag set from PixelBoard's `GboardRambler1803StockPolicy`) and force-stops Gboard, which starts using the overrides right away. Pick it in Gboard settings > Voice typing > Dictation type > Rambler.

### Changed
- Every switch and picker is now classified in `RestartRequirements` (single source of truth) as *live*, *needs these app processes restarted*, or *needs a zygote restart*. Changing a value marks its targets as pending, so the Apply button appears for the union of everything flipped since the last Apply and restarts exactly those processes. The initial mirroring of all preferences on app start does not mark anything, because a value is only marked when it actually changed.
- The two *AOD clock* switches moved from "phone restart" to a **zygote restart**: the `SemFloatingFeature` flags they drive are read while the framework is preloaded, so no app restart can apply them, but restarting zygote can. Tapping Apply with such a switch pending asks for confirmation first, then restarts zygote (the phone UI restarts, wireless ADB may drop). Their descriptions say so.

## [3.9] - 2026-12-04

### Changed
- `versionCode 41`, `versionName "3.9"`.
- AOD wallpaper: Samsung reads the wallpaper-on-AOD support flag once at boot (it is frozen in the zygote-preloaded framework classes), so restarting SystemUI or the AOD service never applies it — only a phone restart does. The hook is now also installed in `system_server`, and the switch description says the wallpaper appears after a restart.
- Switches that only take effect after a phone restart carry `(Restart)` in their title: both *AOD clock* switches. App restarts are handled by the Apply button, so no other switch shows it.
- **Apply button** also appears when a setting whose hook is installed only at process start is flipped: *Battery info details* (Settings), *Camera shutter mute* (Camera) and the two *AOD clock* switches (SystemUI). Everything else applies live through the hooks and does not ask for a restart.
- **Apply button** now tracks every hooked app, not just SystemUI: each process stamps `s23enh_started_<package>` when the module loads, and the button appears whenever a running hooked app still uses an older build of the module. Tapping it restarts only those apps (plus SystemUI) through the existing restart plan, then records `s23enh_applied_at` so the button stays hidden until the next update.
- **AOD clock** is now two switches: *AOD clock like lock screen* (thick clock, `aod_show_lockscreen_wallpaper 0`) and *AOD clock like lock screen, with wallpaper* (same clock, wallpaper stays, `aod_show_lockscreen_wallpaper 1`). Both drive the same floating-feature hook; the plain switch no longer forces the wallpaper off once the wallpaper switch is on.

### Fixed
- **Share APK from the Home launcher** no longer fails with `SecurityException: UID 10165 does not have permission to content://…fileprovider…`: the sharing process (Settings or launcher) now gets a read grant on the prepared APK before it forwards the URI to the chooser.

## [3.8] - 2026-12-04

### Changed
- `versionCode 40`, `versionName "3.8"`.

### Added
- **Go to top status bar action**: new tap/long-press action that flings the focused window back to the top, so a browser page can be scrolled up without reaching for the screen. Injects the drag through `InputManagerGlobal` inside SystemUI. The same change fixes the existing **Back**, **Recents** and **Screenshot** actions, which called the removed `InputManager.getInstance()` and failed silently on Android 17.
- **Force deep Doze + exclusions**: new Battery-folder switch (`pref_battery_force_doze`) that puts the phone into Android's deep Doze the moment the screen turns off instead of waiting for the usual inactivity timers, plus a `Doze exclusions` multi-select (`pref_battery_doze_exclusions`) that maintains the system power-save whitelist. Implemented as `ForceDozeHook` inside system_server: sets `DeviceIdleController.mForceIdle` and calls `becomeInactiveIfAppropriateLocked()`, and diffs the exclusion list against `IDeviceIdleController.addPowerSaveWhitelistApp` / `removePowerSaveWhitelistApp`. Measured on SM-S918B: deep Doze (`IDLE`) is reached ~40 s after the screen turns off instead of tens of minutes; the receiver and controller are bound from the `DeviceIdleController` constructor because ActivityManager is not running yet when `system_server` starts. Takes effect after the next device restart.
- **Force Vulkan renderer**: new System & maintenance switch (`pref_system_vulkan_renderer`) that sets `debug.hwui.renderer=skiavk` through root or the Shizuku service (`IGrantService.setVulkanRenderer`), so HWUI draws through Skia's Vulkan backend instead of OpenGL ES. Verified on SM-S918B with `dumpsys gfxinfo … Pipeline=Skia (Vulkan)`; turning it off restores `Pipeline=Skia (OpenGL)`. Restart the apps to apply; the property resets on reboot.
- **Refresh Rate in Power Saving**: new Battery-folder row (`pref_battery_psm_refresh_rate`) that keeps 90 or 120 Hz while Power saving mode is on. Samsung caps the panel at 60 Hz while PSM runs through `Settings.Global.pms_settings_refresh_rate_enabled`, so SystemUI clears that flag, writes `refresh_rate_mode=1` (adaptive) and sets `peak_refresh_rate` (`96.0` for the 90 Hz option, cleared for 120 Hz) — the panel has no 90 Hz mode. The same `Settings.Global` observer restores the stock values when the override is turned off or PSM ends. Because the power-saving service rewrites its 60 Hz flag on its own, the observer also re-asserts the override whenever the live settings no longer match the pref. `DisplayModeDirector` re-reads everything live, so no restart is needed. JVM test `testPsmRefreshRateMapping` covers the pref-to-panel-rate mapping.
- **AOD clock like lock screen**: new Lock screen switch (`pref_aod_clock_weight`) that draws the Always On Display clock with the same stroke weight as the lock screen clock (the S24 Ultra look). The AOD wallpaper setting is left untouched. The thick clock is gated by `SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_FULLSCREEN` and `…AOD_BRIGHTNESS_ANIMATION`; `aod.ha6.K0` is derived from them in `aod.ha6.<clinit>`, so `AodClockWeightHook` makes `SemFloatingFeature#getInt` report `1` for both keys inside the AOD process. Side effect: this also turns on the AOD brightness animation, because stock keeps `…AOD_BRIGHTNESS_ANIMATION` off for the thin clock. `Settings.System.aod_show_lockscreen_wallpaper` is kept at `0`, so no wallpaper and no doze-brightness overlay is involved. Toggling restarts `com.samsung.android.app.aodservice`. Verified on SM-S918B: `Hooked SemFloatingFeature#getInt for AOD clock weight` and `state = AOD_WITHOUT_WALLPAPER` with the thick clock visible; measured thick-with-wallpaper-off confirms the weight follows the floating-feature flags, not the wallpaper setting.

## [3.7.1] - 2026-12-04

### Security
- Shizuku `IGrantService` methods now verify the caller UID and reject calls from other packages.
- PD bypass notification's **Turn off** action moved to a receiver protected by a signature-level permission, so third-party apps can no longer disable the bypass via broadcast.
- The exported PD bypass state receiver no longer trusts the `bypass_active` extra; it recomputes the state from the live battery sticky intent, so a forged broadcast can no longer pin the "bypass active" notification on the shade.

### Changed
- `targetSdk` 35 → 37 (Android 17); `versionCode 39`, `versionName "3.7.1"`.

### Internal
- All 82 `Settings.Global` preference keys now live in `PrefKeys`; a JVM test scans the sources and fails the build if a raw `"pref_…"` literal comes back.
- `LocalSummaryProvider#callerAllowed` and `NotesMyFilesBridge#identityStale` extracted as pure functions and covered by JVM tests (caller allowlist, 30-minute SCS identity expiry).
- `HookEntry#hookSettings` split into eight per-feature hooks.

## [3.7] - 2026-12-04

### Added
- **PD Charging Bypass**: global Pause USB PD Charging toggle (`PdBypassHook`, `PdBypassPolicy`, `PdBypassController`) that powers the phone directly from a compatible USB PD charger without charging the battery—even outside games—by keeping `Settings.System.pass_through` active and re-asserting it if reset.
- **PD Bypass Quick Settings tile**: new `PdBypassTileService` (*PD Bypass*) showing live status (*Active* / *Ready (waiting for PD)* / *Off*) and long-press navigation to System settings.
- **Active bypass notification**: high-importance status notification (`PdBypassReceiver`) when a compatible PD charger enters Direct Power Mode (`BATTERY_MISC_EVENT_DIRECT_POWER_MODE`), with a quick **Turn off** action button.

## [3.6] - 2026-12-02

### Added
- **App Lock**: lock user-selected apps behind system biometrics or device PIN/pattern/password (`BiometricPrompt`, `FLAG_SECURE`, `singleInstance`), with selectable re-lock timing (*Until next phone lock* vs. *Until leaving the app*), biometric authentication required before disabling or editing App Lock settings, and live SystemUI foreground detection via `TaskStackChangeListeners` + `ShellTaskOrganizer` (no reboot needed, live `Settings.Global` sync).
- **Black background in One-handed mode**: new opt-in Display switch (`OneHandedModeHook`) replacing the wallpaper around the reduced screen in `com.sec.android.easyonehand` (`EOHBackgroundView`) with solid black; added `com.sec.android.easyonehand` to the recommended LSPosed scope (`scope.list` and `arrays.xml`).
- **Restart all patched apps**: new System action (`PatchedAppRestarter` + root / Shizuku `IGrantService.restartPatchedApps` fallback) that restarts all hooked apps and bound services derived from `R.array.xposed_scope` (safely excluding `system`, `android`, `com.android.phone`, and self) and restarts SystemUI last.

## [3.5] - 2026-12-02

### Added
- **Samsung Wallet on unsupported CSC**: new opt-in *Enable Samsung Wallet on unsupported CSC* switch and region selector (`EUX/CZ`, `EUX/DE`, `EUX/GB`, `EUX/FR`, `XAA/US`) in System, spoofing CSC sales code, country ISO/name, and Samsung Pay flags strictly inside Samsung Wallet / Payment Framework / Samsung Pass.
- **Single-file APK / `.apks` sharing & toggle**: split-APK apps are packed into a single `<package>.apks` (`ZipEntry.STORED`) archive and standalone apps share as `<package>.apk` via `ACTION_SEND`; gated by a new *Share APK button* switch in System.
- **Expanded recommended LSPosed scope**: added Samsung Wallet / Payment Framework / Pass (`com.samsung.android.spay`, `spayfw`, `spaymini`, `samsungpass`) as well as Bixby, My Files, Samsung Account (`com.osp.app.signin`), and Samsung Notes to `scope.list` and `arrays.xml`.
- **Wireless ADB without Wi-Fi (over VPN)**: a system_server hook bypasses Android's Wi-Fi checks in `AdbDebuggingManager` (Wi-Fi broadcasts, `getCurrentWifiApInfo()`, trusted-network check); gated by a new *Wireless ADB without Wi-Fi (VPN)* preference and applies after the next system_server restart. An immediate alternative row runs root/Shizuku `setprop service.adb.tcp.port 5555` + `ctl.restart adbd`.
- **Share APK in app details**: Android Settings → Apps → *app* → App details now has a *Share APK* button in the bottom action bar, between **Open** and **Uninstall** (before Archive/Force stop). It sends the APK of that exact app via ACTION_SEND, using our ContentProvider + FileProvider. Hooked into `AppInfoDashboardFragment` and the Material bottom navigation menu.
- **Status bar height setting**: new *Status bar height* row (24–64 dp, default = system) in Notifications & status bar. Experimental hook overrides `SystemBarUtils.getStatusBarHeight` inside SystemUI and calls `StatusBarWindowControllerImpl.refreshStatusBarHeight()` when the preference changes, so the bar resizes live without a reboot (one SystemUI restart is needed to load the module update). A system_server dimension hook is also installed for correct insets after reboot.
- **Share APK in launcher**: long-pressing an app icon on Samsung Home now shows *Share APK* as the last action alongside Select/Remove/Uninstall/Widgets. Hooked into HoneySpace `GlobalOptionView`, inflating the stock `global_option_item` layout so the native row keeps its styling.
- **Quick Settings tile long-press**: long-pressing *Outdoor Mode* opens the companion app directly in the Display folder (with the feature switch); long-pressing either ADB tile opens Android's Developer options (including Wireless debugging). Implemented via the standard `QS_TILE_PREFERENCES` activity, which is protected by `BIND_QUICK_SETTINGS_TILE`.

### Security
- **AI API endpoint & download hardening**: `AiApiClient` now requires HTTPS for non-loopback endpoints, caps response size (`512 KB`), and handles null error streams safely; `LocalModelDownloader` and `AppUpdater` enforce streaming byte limits, HTTPS-only redirects, and overlapping-download guards.
- **Bixby Settings.Global text bridge disabled**: `BixbySummaryBridge` no longer writes user text or captured conversations into world-readable `Settings.Global` and purges legacy rows on load.
- **GrantService deadlock & log fix**: switched `GrantService.run()` to `ProcessBuilder.redirectErrorStream(true)` and stopped logging command output on failures.
- **Secrets no longer mirrored into `Settings.Global`**: the AI API key/prompt/URL/model and the cached self-test result were being written to world-readable `s23enh_*` settings on every launch. They are now companion-app-local; the stale rows are purged on startup. The plaintext Samsung Account token / SCS keys and stale Bixby conversation dumps are purged as well.
- **SCS identity moved behind the ContentProvider allowlist**: Notes now hands the captured identity to `LocalSummaryProvider` (allowed callers: system_server, own app, My Files, Samsung Notes) instead of writing it to `Settings.Global`; legacy rows are migrated and deleted on read.
- **Settings export no longer contains the API key** or other device-local state; import whitelist is separate from the mirror whitelist and no longer accepts `pref_permissions_warned`.
- **Updater validates the candidate APK**: published SHA-256 digest is now mandatory, package name and higher version code are checked, the full signer set is compared, and downloads are bounded by the existing URL allowlist.
- **Shizuku grant AIDL is typed**: `exec(String)` (arbitrary shell command) was replaced with a fixed `grantPermissions()` operation; command output is no longer logged.

### Fixed
- **Full-app audit fixes**: fixed `KEY_ADB_VPN` defaulting to `true` in `defaultFor()`; checked `shizukuReady()` before binding `GrantService` in `startAdbTcp()`; added `AiApiClient.isErrorOutput()` (also rejecting `"AI API URL not configured"`) and updated `DEFAULT_MODEL` to `gemini-2.5-flash`; checked `PREF_SUMMARY` inside `NotificationSummaryBridge` local/AI hooks with `volatile` synchronization; cached notification prefs in `SystemUiHooks`; filtered target keys before Binder IPC in `SamsungWalletCscHook`; restored `icon_blacklist` on settings import; added `ContentObserver` sync to `AdbTileService` / `WirelessAdbTileService`; normalized `Locale.ROOT` and removed unreachable dummy-model code and 7 unused strings.
- **Share APK stability, string sync & launcher lookup**: `AppInfoShareHook` & `LauncherShareHook` now resolve localized labels via `HookEntry.isCzech(ctx)` (eliminating stale `R.string` ID mismatches across processes) and `ic_share` by resource name; `LauncherShareHook` resolves package names reflectively with a cached launcher-activity label fallback and dismisses the popup; `LocalSummaryProvider.callerAllowed()` checks each package UID independently; `AppInfoShareHook` updates `sPackage`/`OnMenuItemClickListener` on resume, attaches `ClipData`, and clamps nav insert indices.
- **StatusBarHeightHook overhead & caching**: removed global `android.view.View` `onMeasure`/`setLayoutParams` hooks in SystemUI and cached `pref_sb_height_dp` via `ContentObserver`.
- **`AdbVpnHook` receiver lookup**: probes `AdbDebuggingHandler$1..$6` for `BroadcastReceiver` instead of hardcoding `$1`.
- **Summary settings describe the real token handling**: the My Files and Notification Highlights descriptions no longer claim the Samsung Account token sits in `Settings.Global`; it lives in the module provider process memory and is refreshed from Notes once it is older than 30 minutes.
- **Hook diagnostics show the SCS identity**: the dialog now reports whether the Samsung Account identity captured from Notes exists and how old it is, instead of leaving a silent `ONDEVICE` fallback with SCS error 2603.
- **Share APK from the launcher was refused**: the provider allowlist did not include Samsung Home, so the row only produced an "APK prepare failed" toast. The launcher is now allowed for `share_apk` only, and refused calls are logged with their calling uid.
- **VPN ADB no longer disables the trusted-network check**: only the synthetic connection used when no Wi-Fi is present is auto-trusted, so real access points still have to pass the stock BSSID allowlist.
- **Dead hook-diagnostic rows are pruned**: keys written by processes that no longer exist are removed when the companion app reads the status (skipped on `hidepid` mounts, where every other PID looks gone).
- **Sharing a large APK no longer blocks the UI**: the APK copies are prepared on a worker thread instead of the caller's main thread, and stale copies in `cache/shared_apks` are pruned so the cache cannot grow without bound.
- **Camera preference reload**: all six camera flags are re-read once the hooked app context exists; previously `log_video`, `jpeg_100` and `shutter_mute` stayed at their defaults for the whole process lifetime.
- **Hook diagnostics are per-process**: subsystem keys, error counters and timestamps are namespaced by PID and aggregated in the companion app, so one process can no longer overwrite another's failure. Added unit tests.
- **Model path** is resolved from the provider's `getFilesDir()` instead of hardcoded user 0 (work profiles work).
- **Generated summaries are no longer logged** (only a character count); receiver registration uses `RECEIVER_NOT_EXPORTED` on API 33+.
- **Bixby bridge correlation**: each request carries its own id through to the published result and refuses to block the main thread.
- **CSC `SupportAllCountryIso` override is now gated** by a new System preference; malformed backup files report the correct error; CI now builds the release APK and runs lint.

## [3.4.1] - 2026-11-30

### Fixed
- **AI API backend actually used in My Files**: fixed a cross-process `BadParcelableException` (R8-renamed `ResultReceiver` could not be unmarshalled) by setting the Bundle classloader in `LocalSummaryProvider.call()`. Previously the hook silently fell back to Samsung; now `My Files summary served by AI API backend` appears and the saved summary comes from the configured AI endpoint.
- **Notification summary backend switching**: local and AI summarize hooks are installed unconditionally; the active backend is chosen on every call, so switching the radio choice no longer requires a `system_server` restart. Added explicit backend logs.

## [3.4] - 2026-11-30

### Added
- **Selectable summary backend** (radio choice): Samsung (Notes/SCS cloud), Bixby (shown as unavailable), Local model (MediaPipe TextSummarizer 200M, English only) and AI API (Gemini / OpenAI-compatible).
- **Local model backend**: on-device TextSummarizer 200M runs in the module app process via an exported ContentProvider; download with SHA-256 verification, delete button, and a settings folder for the model.
- **AI API backend**: provider type, URL, model, API key and system prompt in a new folder, with a self-test button and a persistent last-result/error row.
- **Quick Settings tiles**: ADB and Wireless ADB toggles.
- **Settings folders** with cross-fade/slide navigation, hardware Back support, and animation between pages.

### Changed
- Completed the migration to SESL9 (`tribalfs/sesl-androidx`): fixed a phantom `fragment` version that only existed in the local cache, and added the four excluded-but-unreplaced SESL9 modules (`viewpager`, `viewpager2`, `swiperefreshlayout`, `slidingpanelayout`).
- Release APK now builds only the `arm64-v8a` native libs (145 MB → ~35 MB).

### Fixed
- ContentProvider now rejects callers other than `system_server`, this app and My Files; AI API errors are no longer stored as summaries; import whitelist includes the new string keys; audit cleanup and 9 unit tests.

### Added (continued)
- **EXPERIMENTAL: My Files cloud summaries via an LSPosed bridge to Samsung Notes** (opt-in preference, default off, with a warning). A hook in Notes captures `SCSTools.makeAppInfo(CLOUD, ...)` — including the live Samsung Account token from Notes' SA SDK — and mirrors it into `Settings.Global`. My Files hooks then bypass the Language Core / SLC gates, replace `AppInfo` with that cloud identity, and delegate `Extractor.extract()` to `Summarizer` because Notes' credentials are authorised for `SUMMARIZATION` but not `EXTRACTION` (`1025 unsupported service-params`). Verified on device: `updateBriefToSearchTable()` wrote the summary and keywords from a real `scs.Scs/ScsLanguageStream` call. Requires Notes and My Files in the module scope.
- **Notification summary backend switching**: local/AI hooks are installed unconditionally and the active backend is decided on every summarize call, so switching the radio choice no longer requires a `system_server` restart. Added explicit logs when a notification summary is served by the local or AI backend.
- **AI API backend actually works in My Files**: fixed a cross-process `BadParcelableException` (R8-renamed `ResultReceiver` subclass could not be unmarshalled) by setting the Bundle classloader in `LocalSummaryProvider.call()`. Before the fix the hook silently fell back to Samsung; now the log shows `My Files summary served by AI API backend` and `updateBriefToSearchTable()` with an AI-generated Czech summary.
- **AI API test result row**: the self-test now stores and displays the full result/error below the button (survives screen reopen), with `summarizeAiDetailed()` exposing the error text that `summarizeAi()` intentionally drops so hooks never save errors as summaries.
- **AI API self-test**: the AI API folder now has a *Test AI API* row that sends a short sample prompt through the real backend and shows the summary or error in a toast (no crash, no summary stored on failure).
- **Quick Settings tiles**: added *ADB* and *Wireless ADB* tiles (no in-app switches). They read/write `Settings.Global.adb_enabled` / `adb_wifi_enabled` via the module's granted `WRITE_SECURE_SETTINGS`; both are registered with `BIND_QUICK_SETTINGS_TILE` and show a toast on failure.
- **Settings page transition**: folder open/close now uses a short cross-fade with a directional slide (110 ms fade-out + 150 ms fade-in) instead of an instant screen swap. Applies to the row click, the in-folder Back row and the hardware Back button.
- **SESL9 migration (tribalfs/sesl-androidx)**: fixed `fragment` from a phantom `rev2` (only in local Gradle cache, HTTP 404 on GitHub Packages) to the published `rev1`; replaced the previously excluded-but-unreplaced AndroidX modules with their SESL9 builds — `viewpager`, `viewpager2`, `swiperefreshlayout`, `slidingpanelayout`. Clean build with `--refresh-dependencies` and GPR credentials passes; installed and UI verified on device.
- **Audit cleanup**: removed the production `Backend check` log and dead constants; fixed the Javadoc on `systemContext()`; Gemini `systemInstruction` no longer uses the wrong `role: "user"`; AI API preference rows moved into `AiApiSettings.java`; added unit tests for the four backend values and for AI keys surviving settings import. Splitting `HookEntry.java` (2 223 lines) is explicitly deferred — it is a high-risk hook hub and a separate refactor, not an audit fix.
- **Audit fixes**: the summary ContentProvider now rejects callers other than `system_server`, this app and My Files; AI API errors are no longer saved as summaries; hardware Back returns from a settings folder to the root; AI API keys are included in the settings import whitelist; Bixby is shown as unavailable and reverts the selection; Gradle builds only the `arm64-v8a` native libs (APK 145 MB → 34.9 MB).
- **Fourth summary backend: AI API**: radio choice now has *Samsung*, *Bixby*, *Local model* and *AI API*. The AI API backend sends text to Gemini or any OpenAI-compatible endpoint (Groq, OpenAI, OpenRouter, Ollama, LM Studio) from the module app process through a ContentProvider with an async `ResultReceiver` (Binder thread is not blocked). Includes the Gemini 3/4 `thinkingLevel` vs 2.5 `thinkingBudget` fallback chain and English error messages from PR #1 of Furkan-Tsc/Samsung-NotiHighlights-AI. New *AI API* folder holds provider type, URL, model, API key and system prompt. Runtime call not verified without an API key; UI verified.
- **Settings navigation**: the flat preference list is now grouped into five folders — *Device & permissions*, *Camera*, *Display & lock screen*, *Notifications & status bar*, and *System & maintenance*. Each folder has a Back row (SESL's `PreferenceScreen` does not navigate on click by itself, so switching is handled explicitly).
- **Summary backend selection**: the separate Bixby/local switches were replaced by a single *Summary backend* radio choice — **Samsung (Notes/SCS)**, **Bixby** (experimental) and **Local model (200M)**. The My Files / notification summary switches and notification prioritization switch remain. Selecting Local without a downloaded model shows a download confirmation; Cancel restores the previous backend. Deleting the model also falls back to Samsung.
- **Local model UX**: enabling *Local model for summaries* now shows a confirmation dialog: *Download* starts the download (with size + SHA-256 verification, background thread, status in the row), *Cancel* leaves the switch off. A separate *Delete summarization model* row removes the downloaded file and turns the switch off.
- **Local model summary backend (EXPERIMENTAL)**: new toggle *Local model for summaries*. `LocalSummaryProvider` is an exported ContentProvider running in the module app process; it lazily initializes MediaPipe `TextSummarizer` (`com.google.mediapipe:tasks-text:1.2.3`, TLDR mode) from `filesDir/summarization_quant_200m_2modes.litertlm` (117,587,968 B, SHA-256 `8b2d4ef0…79de59`) and returns `TextSummarizerResult.getSummary()`. My Files and notification hooks short-circuit SCS with a completed `Task` carrying the local summary. Build passes and `content call … --method status` returns `available=false` until the user pushes the model. No cloud/account/RAM in host processes.
- **Bixby summary backend (EXPERIMENTAL, NOT FUNCTIONAL YET)**: new toggle *Use Bixby for summaries*. `BixbySummaryBridge` hooks the Bixby agent (added to LSPosed scope) and can submit text via `TextRequest`/`sdk.a.A()` through a `Settings.Global` request/result channel; My Files can short-circuit `Extractor.extract()` with a completed SCS `Task` carrying the Bixby answer. On-device test showed Bixby answering `UnsupportedVivResponse` even to plain text and the `ConversationMessagesPageResultData` capture hook was not triggered, so no usable summary is produced yet. Toggle is off by default and Bixby agent was restored to its original disabled state.
- **EXPERIMENTAL notification hooks**: new toggles *Notification Highlights summaries* and *Notification prioritization* (both default off, with warnings). In `system_server`, `NotiSummarizer` constructors are hooked and its `mScsAiAppInfo` is replaced with the Notes SCS cloud identity from the bridge (using the SDK classloader carried by that field); `AuthHeader` is forced to `package-name=Notes`. Priority notifications are forced through `PriorityNotiScenarioManager.shouldSkip()/checkAddScenario()`. Hooks were verified as installed; an end-to-end notification summary was not triggered in the test environment.
- **Automatic Notes token refresh (Variant A)**: when the captured token is older than 30 minutes, My Files starts Notes with a hidden intent; a hook in `MemoListActivity#onCreate`/`#onResume` calls `SCSTools.makeAppInfo(CLOUD, ...)` and finishes the activity immediately, so no UI is shown. Verified: a fresh token was written (new timestamp), focus stayed in My Files, and a subsequent file summary completed with `updateBriefToSearchTable()`. Cold-started Notes cannot refresh (TokenManager rejects the request); the refresh works when Notes has already been used/initialised. Token is world-readable in `Settings.Global` — privacy risk.

## [3.3] - 2026-11-29

### Added
- **Shizuku status in the Permissions panel** — shows running / authorized / denied / not installed, both in the summary row and in the dialog.
- **Hook diagnostics now include inner hook failures** from camera, SystemUI, AOD and Recents catch blocks, not only dispatch-level errors.

### Changed
- **Skip post-processing state is cached** and refreshed via `OnSharedPreferenceChangeListener` and a `Settings.Global` observer instead of re-reading all camera preferences on every `enableNodeChain` call.
- The in-Camera **Skip post-processing** switch no longer shows the 200/50 MP warning; the now-unused `CameraResolutionGate` helper was removed. An experimental hook that loaded Samsung's dummy AI model in `AI_HIGH_RES` is present but **disabled** (`TRY_AI_HIGH_RES_DUMMY_MODEL = false`): on-device it made the processing spinner run forever.
- **Aggressive skip (experimental #5)**: new opt-in preference `pref_camera_aggressive_skip` ("Aggressive skip (raw draft)"), default **off** and behind a warning in both EN/CS. When enabled together with Skip post-processing, photos are saved through Samsung's `DRAFT_RECOVERY` node chain (decode/filter/watermark/encode/SEF, no AI) instead of the normal post-saving pipeline. On-device it produced a valid 4000×3000 JPEG directly from the draft buffer; photos are noticeably darker/unprocessed. Tested only on the rear camera in Photo mode; 50/200 MP are **not** fixed by this. Variant 2 remains the default behaviour.

### Fixed
- **Settings import is strictly validated**: whitelist of keys and types, 1 MB size limit, no accidental `putFloat` for integers; `android:allowBackup="false"` prevents restored backups from injecting arbitrary preferences.
- **Camera crash at 12/50/200 MP with skip post-processing**: Samsung feeds a 200 MP RAW10 buffer through `AI_HIGH_RES` even for 12 MP photos. That chain is no longer disabled, so RAW10 never reaches SEF (`AssertionError: not supported image format - RAW10`). The resolution-based gate and the 200/50 MP warnings were removed — **skip post-processing is enabled again at all resolutions**.
- **Cold-start 12 MP error**: `SUPER_NIGHT` and `LL_HDR` are no longer disabled either. They are required by the multi-frame pending requests (`SUPER_NIGHT_HANDHELD`, `AI_HIGHRES_LLS`); skipping them produced `processResult data must be null when currentProcessCount is less than totalProcessCount` and a recovery-induced spinner. The 50 MP `waitPendingRequest(AI_HIGHRES_LLS)` wait was confirmed to occur with skip disabled too, i.e. it is stock behaviour in low light, not caused by the module.

## [3.2] - 2026-11-29

### Added
- **Permission diagnostics and one-tap grant**: the Permissions panel now explains missing `WRITE_SECURE_SETTINGS` / `WRITE_SETTINGS` and offers **Grant automatically** using root `su` or [Shizuku](https://shizuku.rikka.app/) / Sui (via a `UserService`, no PC needed), with **Copy ADB commands** as the second option. Shizuku access is requested on app start or on button press when it is running.
- **Hook diagnostics**: new *Hook diagnostics* row shows per-subsystem hook status (camera, settings, SystemUI, AOD, recents, system_server, telephony), error count and last error from `Settings.Global`.
- **Updater integrity**: downloaded APK is verified against GitHub's asset SHA-256 (when published) and always against the signing certificate of the installed app; `setAppPackageName()` is gated to API 31+ for Android 11 support.
- **Gradle wrapper (9.9.1)** checked in; CI now runs `:app:testDebugUnitTest` in addition to resource/scope/hygiene checks. Two instrumentation smoke tests added (`SettingsMirrorInstrumentationTest`, `AppUpdaterInstrumentationTest`).

### Fixed
- **Camera toggles that default to "off" could never be turned on**: `HookEntry#reloadCamPrefs()` re-reads preferences on the first resolution-map lookup and `systemContext()` prefers the app context (the framework context threw `SecurityException: Package android does not belong to <uid>`).
- **Camera → Front 4K60 Touch AF**: the per-resolution feature map hook sets `touch-af="true"` for `FRONT_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS`.
- **4K120 slow motion in 21:9**: `BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X1644_120FPS` is now covered by the existing toggle.
- **Skip post-processing at 200 MP**: disabled entirely there (RAW10/SEF caused `AssertionError: not supported image format - RAW10` and a camera crash); at 50 MP it stays enabled but the switch now warns that the Camera app may crash.
- **Crash after a successful permission grant**: `recreate()` no longer NPEs because `SettingsFragment.prefs()` lazily initialises `mPrefs` when the fragment is restored inside `super.onCreate()`.
- **Recents screenshot**: always recycles only our own bitmap copy instead of Samsung's cached thumbnail.
- **AOD charging line**: the refresh tick is re-armed even when a frame could not render, and resumes after a preference change.
- **NOTES.md** revived as a living engineering log with audits, dead ends and known issues.

### Changed
- Camera skip-post-processing switch now shows a resolution-dependent warning inside Camera settings.

## [3.1] - 2026-11-28

### Changed
- **Apply button only when SystemUI really is outdated**: an audit of every toggle showed that all status-bar options (including hide percentage and pill width) are applied live by the `Settings.Global` observer in `SystemUiHooks#registerRestartTriggers`, so they never need a restart. `SystemUiHooks#initOnce` now publishes its start time to `s23enh_sysui_started_at`, and `MainActivity#systemUiOutdated()` shows the floating Apply button only when that timestamp predates the module's `lastUpdateTime` — i.e. when SystemUI is still running hooks from an older build.

### Added
- **Backup → Export / Import settings**: writes every companion-app preference into a JSON file of your choice and restores them from one, then mirrors the values into `Settings.Global` and offers the SystemUI restart. Imported files are read tolerantly (Boolean, integer, float or string values).

## [3.0] - 2026-11-28

### Added
- **Camera → Skip post-processing** (`pref_camera_skip_postproc`, [HookEntry#hookCameraPostProcessing](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/HookEntry.java)):
  - Skips Samsung Camera 17's still-picture post-processing (HDR fusion, AI ISP, super resolution, de-flicker, face restoration, beauty, selfie correction) so the saved photo keeps the raw ISP/JPEG output.
  - Hooks `com.samsung.android.camera.core2.node.NodeChain#enableNodeChain` and refuses to enable the 25 processing chains from `NodeChainKeyContainer`; a disabled chain passes its input through unchanged. Encoding, EXIF, watermark and filter chains stay enabled, and video recording is unaffected.
  - Pref is read through the app's own `ActivityThread#currentApplication` context (`isPrefAppCtx`), because `ActivityThread#getSystemContext` belongs to package `android` and every `Settings.Global` read through it throws `SecurityException: Given calling package android does not match caller's uid` in app processes.
  - Added toggle in the **Camera** section of [MainActivity](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/ui/MainActivity.java) with English and Czech (`values-cs`) strings.
- **Camera settings → Skip post-processing switch** ([HookEntry#hookCameraSettingsToggle](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/HookEntry.java)):
  - The bypass is also controllable from inside the Camera app: the switch is injected into the Camera settings screen (`sc.p1#onCreatePreferences`) and stored in the Camera's own preferences (`s23enh_skip_postproc` in `com.sec.android.app.camera_preferences`), so it takes effect without the companion app.
  - `onResume` re-attaches the row's click listener, because the Camera settings fragment overwrites the listener of every row with its own and silently drops unknown keys.
  - The stored value is read tolerantly (Boolean or String), since Samsung's settings framework may persist it as a string. The companion-app toggle keeps working as the default until the in-camera switch is used.
- **Status bar → Hide battery percentage** (`pref_sb_hide_battery_pct`, [SystemUiHooks#hookBatteryPercent](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/SystemUiHooks.java)):
  - Keeps Samsung's battery pill in the status bar but drops the number inside it. The percentage is not driven by a setting on One UI 9: `shouldShowText` in the Compose battery layout is hardcoded to `true`, so `display_battery_percentage`, `status_bar_show_battery_percent`, `battery_percent` and `show_battery_percent` in `Settings.System`/`Secure`/`Global` change nothing.
  - Hooks the Compose draw lambda `com.android.systemui.battery.view.SamsungBatteryComposeViewKt$$ExternalSyntheticLambda0#invoke` and blanks its captured text (`f$3`) before `drawText` runs, so the pill keeps its icon and level fill.
- **Status bar → Battery pill width** (`pref_sb_battery_pill_width`, `0–100 %`):
  - `0 %` (default) keeps Samsung's layout, which permanently reserves room for three digits; higher values give that space back and shrink the pill towards just the icon.
  - Applied live by hooking `com.android.systemui.battery.SamsungBatteryMeasurePolicy#measure-3p2s80s`, so the value is recomputed on every layout instead of being frozen at the first composition. The shrink scales with the reserved space: `target = original - (original - min) * value / 100`, where `min = iconWidthPx + 0.25 × totalHeightPx`, so the pill can be reduced to an icon-only circle.
  - The original width is cached per layout state in a `WeakHashMap`, so repeated measures never shrink the pill twice.

### Fixed
- The collapsing header no longer slides underneath the status bar on Android 15+ (edge-to-edge): an opaque view sized from the window insets covers the status-bar band, so no title text is ever drawn behind the clock.
- Removed the `SamsungBatteryMeterDrawable#shouldShowPercentageIcon` override. It made One UI draw the battery as a plain circle whenever the percentage was hidden, which is why the pill sometimes lost its shape.
- The app no longer crashes on launch: the floating restart button was a `FloatingActionButton`, and `AppTheme` (parent `Theme.AppCompat.DayNight.NoActionBar`) lacks the SESL9/Material attributes it needs (`Failed to resolve attribute at index 2`).

### Changed
- The floating restart button appears when a setting that needs a SystemUI restart (`pref_sb_hide_battery_pct`, `pref_sb_battery_pill_width`) changes, and is labelled **Apply** so the required tap is obvious.
- The companion app writes `s23enh_cmd_restart_systemui` after the restart tap, because Compose does not remeasure the status bar on a preference write alone. The hide-percentage toggle leaves the restart to the user.
- **Status Bar → Restart SystemUI** now states that the restart needs root access granted to S23 Enhancer, both in the row summary and in the confirmation dialog.

## [2.9] - 2026-11-28

### Added
- **Settings → Improve fingerprint accuracy** (`pref_system_fp_improve_accuracy`, [HookEntry#hookFingerprintImproveAccuracy](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/HookEntry.java)):
  - Unlocks the Galaxy S26 / One UI 8.5–9 **Improve accuracy** option in each registered fingerprint's popup menu (*Settings → Security and privacy → Screen lock and biometrics → Fingerprints → select a fingerprint → Improve accuracy*, 10 additional scans to improve recognition with screen protectors).
  - Intercepts `FingerprintSettings#onPreferenceTreeClick` and `MenuBuilder#removeItem` to keep `R.id.update` (bypassing stock Settings' `Build.VERSION.DEVICE_INITIAL_SDK_INT < 36` check) and launches One UI's built-in `BiometricSetting` `FingerprintUpdateActivity`.
  - Added toggle in the **System** section of [MainActivity](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/ui/MainActivity.java) with full English and Czech (`values-cs`) localization.

## [2.8] - 2026-11-27

### Security
- Removed the unauthenticated `RECEIVER_EXPORTED` `ACTION_RESTART_SYSTEMUI` broadcast receiver in [SystemUiHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/SystemUiHooks.java); SystemUI restart triggers strictly via the `WRITE_SECURE_SETTINGS`-protected `Settings.Global` observer.
- Enforced caller verification (`com.s23.enhancements`, `SYSTEM_UID`, `uid 0`) in [HookEntry](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/HookEntry.java)'s `ContentProvider.call` hook for `set_outdoor_mode`.
- Removed the unused exported `PrefProvider` from `AndroidManifest.xml` and removed world-readable `shared_prefs` `setReadable(true, false)` calls.
- Restricted [AppUpdater](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/AppUpdater.java) APK downloads and HTTP redirects to HTTPS GitHub domains (`isAllowedDownloadUrl`) and added `AtomicBoolean` guards against duplicate checks/downloads.
- Added optional environment-variable release signing configuration (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) in `build.gradle.kts` with backward-compatible `debug.keystore` fallback.

### Performance & Bug Fixes
- Cached all [SystemUiHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/SystemUiHooks.java) preferences in memory refreshed by a single `Settings.Global` `ContentObserver`, plus `WeakReference` view caches — eliminating per-frame Binder IPC and repeated `findViewById` walks inside `OnPreDrawListener`.
- Hoisted camera `CaptureRequest.Key` constants, gated optical-fallback overrides behind `pref_camera_4k60_lenses`, cached `pref_camera_jpeg_100`, short-circuited `ClassLoader#loadClass` once `ComplicationWidgetSizeManager` is hooked, deduplicated `AppInfo` preference listener/logging, and fixed `getTimeoutDescription` overload handling in `HookEntry`.
- Synced the Status Bar flashlight toggle with system torch state via `CameraManager.TorchCallback` in [StatusBarActions](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/StatusBarActions.java).
- Updated [RecentsMenuHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/RecentsMenuHooks.java) cache clearing to respect `UserHandle#myUserId` and replaced synchronous `sh -c` fallback in `MainActivity` with async `settings put` execution.
- Updated `build_and_install.ps1` to fail fast on `adb install -r` errors.

### Build, Tests & Hygiene
- Enabled R8 code minification and resource shrinking ([proguard-rules.pro](S23_LSPosed_Module/app/proguard-rules.pro)), reducing release APK size from 15.5 MB to **3.23 MB** (~79% smaller).
- Removed 11 dead pre-SESL9 Java classes, 7 unused drawables, unused colors, and 2 unused strings (`batt_cycles`, `toast_error`).
- Added JVM unit tests ([ModuleLogicTest](S23_LSPosed_Module/app/src/test/java/com/s23/enhancements/ModuleLogicTest.java)) and a GitHub Actions validation workflow ([ci.yml](.github/workflows/ci.yml)), sanitized local paths/IPs in `NOTES.md`, and deduplicated `.gitignore`.

## [2.7] - 2026-11-27

### Added
- **Settings → App info package & install date** (`pref_system_app_info_details`, [HookEntry#hookAppInfoDetails](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/HookEntry.java)):
  - Injects **Package name** (tap to copy to clipboard) and **Install date** (plus **Updated** timestamp when updated more than 1 minute after initial install) directly below **App version** in `Settings > Apps > App info` (`AppVersionPreferenceController#updateState`).
- **Full Czech (`cs`) localization**:
  - Added [values-cs/strings.xml](S23_LSPosed_Module/app/src/main/res/values-cs/strings.xml) translating all 256 companion app, Quick Settings tile, dialog, live Battery card, status bar action, and updater strings.
  - Localized Recents task menu items (`Force stop`, `Restart`, `Clear cache`, `Screenshot`) and all Recents Toast notifications in [RecentsMenuHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/RecentsMenuHooks.java), and unified `HookEntry.isCzech(Context)` checks across Settings, Launcher, and SystemUI hooks (English remains the default for all other system locales).

### Changed
- Added a screenshots gallery to `README.md` and licensed the repository under GNU GPL v3.0.

## [2.6] - 2026-11-27

### Added
- **Lock Screen & AOD → Charging details** ([ChargingInfoHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/ChargingInfoHooks.java)):
  - Displays live charging telemetry (`W · mA · V · °C`) directly below One UI's charging percentage and time-to-full line on both the lock screen (`KeyguardIndicationController`) and Always-On Display (`PluginAODManager` / `ChargingInfoView`).
  - Uses Samsung's `current_now` / `current_avg` extras and the S23 Ultra `> 20,000` µA/mA scaling threshold with a live periodic refresh (`2.5 s` interactive / `5 s` AOD) and tabular digits (`tnum`).
- **Recents Task Menu Toolkit** ([RecentsMenuHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/RecentsMenuHooks.java)):
  - Adds **Force stop**, **Restart**, **Clear cache**, and **Screenshot** directly below **App info** in the One UI Home Recents task popup menu, each individually toggleable under the new **Recents** section in the app (`pref_recents_force_stop`, `pref_recents_restart`, `pref_recents_clear_cache`, `pref_recents_screenshot`).
  - Captures targets via `View#performClick()` + `TaskIconView` without leaking popup `WeakReference`s, clears strictly cache directories on **Clear cache**, and saves clean task snapshots atomically to `Pictures/Screenshots` via `MediaStore` `IS_PENDING` (with split-screen `taskId` matching and `PixelCopy` fallback).
  - Added `com.sec.android.app.launcher` to `scope.list` and `xposed_scope`.

## [2.5] - 2026-11-26

### Added
- **Status Bar → Network speed meter** (`pref_sb_net_speed`): live download/upload speed indicator in the status bar with 3 display styles (`Total speed`, `Download & upload (2 lines)`, `Download only`), tabular digits (`tnum`), automatic clock tint matching, and **Hide when inactive** (`pref_sb_net_speed_auto_hide`, < 1 KB/s), pausing automatically while the screen is off.
- **New One UI 9 Adaptive App Icon** (`mipmap-anydpi-v26/ic_launcher` + `ic_launcher_round`) with a sapphire-to-azure gradient background, One UI sliders + Galaxy sparkle foreground, and `<monochrome>` layer for One UI Color Palette themed icons.

## [2.4] - 2026-11-26

### Added
- **Lock Screen → Lock screen widget rows** (`pref_lockscreen_widget_rows`): expands the One UI 9 lock screen Complication Widget grid from Samsung's 1-row (4-slot) phone limit to **2 rows (up to 8 widgets)** or **3 rows (up to 12 widgets)**.
- Hooks `ComplicationWidgetSizeManager#getRow()` and `ComplicationWidgetSizeManager#isBiggerSize()` across `com.android.systemui`, `com.samsung.android.app.aodservice`, and `com.samsung.android.app.dressroom` (including dynamic plugin `ClassLoader` resolution) so both the live lock screen/AOD and the Wallpaper & Style editor switch to Samsung's 2D multi-row layout rules (`BigComplicationFitSortPositionRule` / `BigComplicationGridDragAndDropRule`).
- Added `com.samsung.android.app.aodservice` and `com.samsung.android.app.dressroom` to `scope.list` and `xposed_scope`.

## [2.3] - 2026-11-25

### Added
- **Status Bar tap/long-press actions**:
  - **Camera** (`camera`): opens Samsung Camera directly from any status bar target.
  - **Open app…** (`app:<packageName>`): pick any installed launcher app (with `<queries>` launcher visibility for Android 11+ and live **Test** support).
- **Native SESL9 (One UI 9) UI** using [sesl-material-components-android](https://github.com/tribalfs/sesl-material-components-android) (`1.14.0+1.0.47-sesl9+rev14`) and [sesl-androidx](https://github.com/tribalfs/sesl-androidx):
  - `CoordinatorLayout` + `AppBarLayout` + `CollapsingToolbarLayout` + `Toolbar` header with DayNight theme support and `meta_998_sesl_app.xml` SESL palette metadata.
  - `PreferenceFragmentCompat` with native grouped `PreferenceCategory`, `SwitchPreferenceCompat`, and `Preference` rows.
  - SESL9 `AlertDialog` and `SeslSeekBar` inside `OneUiDialog`.

### Changed
- Migrated `S23_LSPosed_Module` from the manual `aapt2`/`javac`/`d8` script to Gradle (`9.9.1`) + AGP (`9.5.1`) with `compileSdk = 37` and JDK 24+/25 support, while preserving `debug.keystore` signing and `META-INF/xposed/*` metadata.

## [2.2] - 2026-11-25

### Added
- **Status Bar customization** ([SystemUiHooks](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/SystemUiHooks.java)):
  - Screen edge spacing (`Samsung's default`, `Tight (4 dp)`, or `Custom 0–32 dp`)
  - Space between items (`0–12 dp` slider + Reset)
  - Custom max notification icons shown (`1–10` slider + Reset, overriding One UI 9's hardcoded 3-icon cap in `NotificationIconContainer`)
  - Choose visible status bar icons (`Settings.Secure` `icon_blacklist`)
  - One connection icon (hide mobile signal icon while Wi-Fi is active)
  - Optional Status Bar Back button (`<`)
  - Burn-in pixel-shift protection toggle (`IndicatorMarqueeGardener` + view shift loop)
- **Status Bar Taps & Feedback** ([StatusBarActions](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/StatusBarActions.java)):
  - Double-tap empty status bar area to lock screen
  - Configurable tap vibration and strength (`Light`, `Medium`, `Strong`)
  - Tap and long-press actions with live **Test** button for Battery icon (supporting One UI 9's `ComposeView` `battery_meter_composable_view`), Clock, Front camera cutout, Wi-Fi icon, and Mobile signal icon
  - Includes Samsung Device Care `dcapi` + `BatteryControllerImpl` Power Saving toggle
- **Notifications tweaks**:
  - Open notifications fully (`ExpandableNotificationRowController#setSystemExpanded`)
  - Groups open fully with one tap (`ExpandableNotificationRow#setChildrenExpanded`)
  - Keep silent/low-priority notifications collapsed
- **Restart SystemUI** action in the System section (broadcast + `Settings.Global` observer + `su` fallback; reloads SystemUI without rebooting the device)
- **Automatic Updates** ([AppUpdater](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/AppUpdater.java), [UpdateInstallReceiver](S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/UpdateInstallReceiver.java)):
  - Checks GitHub Releases (`FoxxoOwO/s23-ultimate`) on launch and manually via **Check for updates**
  - Displays scrollable release notes and downloads & installs `.apk` assets via Android `PackageInstaller`

### Changed
- Translated the entire companion app UI (`strings.xml`, Quick Settings tile subtitle, dialogs, code comments), `README.md`, `CHANGELOG.md`, and GitHub Release notes (`v2.0`) to English.
- Filtered `HookEntry` SystemUI hooks strictly to the main `com.android.systemui` process (excluding `:edgelighting` and secondary processes), added `mAppContext` fallback for reliable `Settings.Global` preference reads, and hooked `StatusBarWindowView#dispatchTouchEvent` directly for One UI 9 / Android 17.
- Enhanced `OneUiDialog` with single-choice Test buttons, multi-choice switches, seekbar sliders, and scrollable long confirmation dialogs.

---

## [2.1] - 2026-11-23

### Added
- **4K120 in Slow Motion mode** (`pref_camera_4k120_slowmo`) — resolution map hook in the Camera process.

### Changed
- Translated `README.md` to English.
- Updated `NOTES.md` with 4K120 findings and hook boundaries.

---

## [2.0] - 2026-11-11

### Added
- One UI styled companion app + live **Battery** card (level, status, power source, time until full, temperature, voltage, current, power, charge counter, technology, protection mode).
- Initial 15 LSPosed hooks (LibXposed API 102) across Camera (Log Video, 4K60 lenses, 100% JPEG, Shutter mute), Display (Outdoor Mode + QS Tile, AMOLED Cinema/Photo/Basic profiles, extended timeouts, action timeout, EAD, custom fonts), and System (call recording, Wi-Fi passwords, `FLAG_SECURE` bypass, telemetry disable, detailed battery info).
- Cross-process preference mirroring via `Settings.Global` (`s23enh_*`).
