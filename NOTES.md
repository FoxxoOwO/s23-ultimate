# Galaxy S23 Ultra Ultimate Enhancements — živý technický deník (One UI 9 / Android 16–17)
> **Projekt:** `s23ultimate`  
> **Cílové zařízení:** Samsung Galaxy S23 Ultra (`SM-S918B` / `dm3q` / `kalama` / Snapdragon 8 Gen 2 `SM8550`)  
> **Systémové prostředí:** One UI 9 / Android 16–17 (firmware `CP2A.260605.016.S918BXXUAGZIF`, `compileSdk = 37`)  
> **Typ řešení:** LSPosed Zygote Module (`LibXposed API 102`) s doprovodnou aplikací v designu Samsung One UI 9 (SESL9)  
> **Kritické provozní pravidlo:** ⚠️ **NIKDY NERESTARTOVAT ZAŘÍZENÍ** (tethered root / KernelSU jailbreak, ztráta rootu při rebootu)

> 📌 **Tento soubor je živý engineering log.** Patří sem **všechno**: co funguje, co se rozbilo, co se opravilo, co se zkoušelo a **nefunguje**, i slepé uličky, aby se neopakovaly. Uživatelsky čitelný přehled je v [README.md](README.md), historie vydání v [CHANGELOG.md](CHANGELOG.md) – oba odkazují sem pro detaily. Záznamy níže jsou průběžně aktualizovány; starší části (sekce 3, 9) obsahují původní reverse-engineering výsledky a zůstávají v platnosti, pokud u nich není uvedeno jinak.

---

## 1. Přehled a účel projektu

Projekt poskytuje sadu systémových, kamerových a zobrazovacích úprav pro **Samsung Galaxy S23 Ultra** na **One UI 9 / Android 16–17**, které nelze zapnout běžným uživatelským rozhraním.

Původně vznikl jako Magisk/KernelSU překryv (`S23_Custom_Enhancer`, modifikace `floating_feature.xml` a `system.prop`). Protože tyto úpravy vyžadovaly restart a nešly za běhu vypínat, byl projekt přepsán do podoby **nativního LSPosed modulu** (`S23_LSPosed_Module` → `S23_LSPosed_Enhancer.apk`) s doprovodnou konfigurační aplikací.

**Původní rozsah byl 14 funkcí** (13 původně požadovaných + vypnutí zvuku závěrky) a 15 přepínačů – 14 featur + odemčení podrobných informací o baterii (historický stav; aktuální rozsah viz README/CHANGELOG). Každou z nich lze v aplikaci samostatně povolit nebo zakázat a změna se projeví bez restartu (pouze po `force-stop` cílové aplikace).

---

## 2. Architektura

```
                                  ┌───────────────────────────┐
                                  │   S23 Enhancer (One UI)   │
                                  │  MainActivity + oneui/*   │
                                  └─────────────┬─────────────┘
                                                │ SharedPreferences
                                                ▼
                                  ┌───────────────────────────┐
                                  │       PrefProvider        │
                                  │ (Shared Remote Prefs IPC) │
                                  └─────────────┬─────────────┘
                                                │ + zrcadlo do Settings.Global
                                                │   (`s23enh_<pref_key>` = 0/1)
                                                ▼
                         ┌──────────────────────┼──────────────────────┐
                         ▼                      ▼                      ▼
               ┌──────────────────┐   ┌──────────────────┐   ┌──────────────────┐
               │  Samsung Camera  │   │ SecSettings / UI │   │  System Server   │
               │ (Log, 4K60, JPEG)│   │(Outdoor, mDNIe…) │   │  (FLAG_SECURE)   │
               └──────────────────┘   └──────────────────┘   └──────────────────┘
```

> **Kanál předvoleb mezi procesy (důležité).** `getRemotePreferences()` vrací v hookovaných
> procesech na One UI 9 **prázdnou mapu** a `ActivityThread.currentApplication()` je v okamžiku
> `onPackageReady` ještě `null`, takže se do procesů Kamery/Nastavení/SystemUI nedostane žádná
> hodnota. Proto aplikace po každé změně přepínače (a při startu pro všech 15 klíčů) zapisuje
> zrcadlo do `Settings.Global` pod klíčem `s23enh_<pref_key>` s hodnotou `1`/`0` (aplikace má
> `WRITE_SECURE_SETTINGS`) a `HookEntry.isPref()` čte **nejprve** toto zrcadlo přes
> `ActivityThread.currentActivityThread().getSystemContext()`, teprve pak `getRemotePreferences()`
> a nakonec výchozí hodnotu. Všechny featury mají výchozí stav **zapnuto**.

1. **Zygote injekce (`HookEntry.java`, 1133 řádků)** — `LibXposed API 102`, hooky v `system_server` a v procesech Kamera, Nastavení, SystemUI, Telefon/InCallUI.
2. **Sdílení nastavení (`PrefProvider.java`, `PreferencesHelper.java`)** — `ContentProvider` `com.s23.enhancements.prefs` + `SharedPreferences` `s23_preferences` + zrcadlo `s23enh_*` v `Settings.Global` (viz rámeček výše).
3. **UI (`MainActivity.java` + balíček `ui.oneui`)** — vlastní One UI komponentová vrstva (viz sekce 4), 4 sekce a 15 přepínačů.
4. **Quick Settings dlaždice (`OutdoorModeTileService.java`)** — okamžité zapnutí/vypnutí Venkovního režimu.
5. **Build pipeline (`build_and_install.ps1`)** — AAPT2 → javac 17 → D8 → 7-Zip → zipalign → apksigner → ADB install + grant.

---

## 3. Funkce a hooky (20 položek)

### A. Fotoaparát (`com.sec.android.app.camera`)
| # | Funkce | Pref klíč | Hook |
| :-- | :--- | :--- | :--- |
| 1 | **Log Video** v Pro Video | `pref_camera_log_video` | `floating_feature` tagy `SUPPORT_LOG_VIDEO`, `SUPPORT_FRONT_LOG_VIDEO` |
| 2 | **4K60 přepínání objektivů** (0,6x / 1x / 3x / 10x, Seamless Zoom) | `pref_camera_4k60_lenses` | `ZoomFeature.isPhysicalZoomSupported`, mapa camcorder features (`e5.g.n(Le5.l)` → `seamless-zoom-support=true`), `CameraSettings.get(AUTO_LENS_SWITCHING)`, tele-zoom tagy a `FloatTag`/`IntegerTag` mapy |
| 3 | **100% kvalita JPEG** | `pref_camera_jpeg_100` | `CaptureRequest` JPEG_QUALITY=100, `Bitmap.compress(…,100,…)`, `ro.media.enc.jpeg.quality=100` |
| 4 | **Vypnutí zvuku závěrky** | `pref_camera_shutter_mute` | `EnumMap.put` tag `SUPPORT_SHUTTER_SOUND_MENU` → `true`, `Settings.System.getInt(…, "csc_pref_camera_forced_shuttersound_key", …)` → `0`, a v `CameraAudioManager.onResume()` vynulování pole `mForceShutterSound` (obfuskované `a8.v.p`) |
| 16 | **4K120 ve Zpomaleném pohybu** | `pref_camera_4k120_slowmo` | stejný hook mapy camcorder features: pro `BACK/FRONT_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_120FPS` přidá `slow_motion` do `supported-mode` a `value=true` |
| 17 | **Přeskočení post-procesingu** (jen statické fotky) | `pref_camera_skip_postproc` | `com.samsung.android.camera.core2.node.NodeChain#enableNodeChain` — pro 25 klíčů z `NodeChainKeyContainer` (AI_ISP, LL_HDR, MF_HDR, AEB_HDR, HYBRID_HDR, SS_HDR, HIFI_LLS, SUPER_NIGHT, SR, UW_SR, RAW_SR, MACRO_RAW_SR, TETRA_SR, HIGH_RES, AI_HIGH_RES, FUSION_HIGH_RES, AI_CLEAR_ZOOM, AI_ISP_ZOOM, LOCAL_TM, SIE, DE_FLICKER, DE_FLICKER_HDR, BEAUTY, SELFIE_CORRECTION, FACE_RESTORATION) se `enableNodeChain(true)` nezavolá → chain propustí vstup beze změny. ENCODER/EXIF/WATERMARK/FILTER zůstávají zapnuté, video jde jinou pipeline. Stejné přepínač se vkládá i přímo do **Nastavení fotoaparátu** (`hookCameraSettingsToggle`): hook `sc.p1#onCreatePreferences` přidá `SwitchPreferenceCompat`, `onResume` mu znovu přiřadí `OnPreferenceClickListener` (Samsung si všechna gesta přepisuje vlastním listenerem, který náš klíč nezná), hodnota se ukládá do `com.sec.android.app.camera_preferences` pod klíčem `s23enh_skip_postproc` a má přednost před zrcadlem v `Settings.Global`; Samsungův settings framework ji může zapsat jako String, proto čtení snáší Boolean i String |

### Poznámka: obfuskované třídy kamery v One UI 9 (funkce 2 a 16)

Kamera 17.x na One UI 9 je **celá obfuskovaná** — `com.sec.android.app.camera.util.CameraResolution` ani `CameraResolutionMap` v dexech neexistují (hook na ně padal na `ClassNotFoundException`). Per-resolution atributy z `camera-feature.xml` se čtou takto (zjištěno z `dexdump` staženého `/system/priv-app/SamsungCamera/SamsungCamera.apk`, `classes2.dex`):

| Prvek | Obfuskovaný název | Význam |
| :--- | :--- | :--- |
| globální mapa features | `Le5/i;` pole `a` (`HashMap<String,Map>`) | celý parsovaný `camera-feature.xml`, klíč = jméno tagu |
| výchozí (prázdná) mapa | `Le5/i;.c()Ljava/util/HashMap;` | fallback pro resoluce bez záznamu (vše `false`) |
| čtečka mapy pro tag | `Le5/g;.n(Le5/l;)Ljava/util/Map;` → `Le5/f;.k` (`EnumMap`) | vrací mapu atributů pro daný `CAMCORDER_RESOLUTION_FEATURE_MAP_*`; pro přední kameru jiná metoda stejné třídy |
| starší varianta | `Le5/f;.r1(Le5/l;)Ljava/util/Map;` | totéž přes `Le5/i.a` |
| resolution → tag | `Lte/f0;.a(Ll9/a2;)` / `.c(Ll9/a2;)` (back/front), `Lte/c0;.v(ILl9/a2;)` | mapování `Resolution` na tag enum; `te.c0.v` čte `seamless-zoom-support`, `u1` staví seznam slow-motion resolucí |

Modul proto **nehookuje podle jmen tříd/metod, ale podle signatury**: v `e5.g` (fallback `e5.f`, `com.sec.android.app.camera.util.CameraResolutionMap`) najde všechny metody s jediným `enum` parametrem a návratovým `Map` a obalí je. Tag enum konstanty (`BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS`) jsou stabilní, takže se patchuje podle `((Enum) arg).name()`. Vrácená mapa je kopie do `HashMap` (originál může být sdílený/read-only).

### Poznámka k vypnutí zvuku závěrky (funkce 4)

Samsung umí zvuk závěrky regionálně **vynutit** (Korea, Japonsko a CSC zámek v EU). V Camera 17.0.00.43 to drží dvě nezávislé věci:

| Vrstva | Co to je | Řešení v modulu |
| :-- | :--- | :--- |
| `SUPPORT_SHUTTER_SOUND_MENU` (tag v `Le5/d`) | bez tohoto tagu se volba „Zvuk spouště" v nastavení fotoaparátu vůbec nezobrazí | `EnumMap.put` hook v `hookCamera()` vynutí `true` |
| `csc_pref_camera_forced_shuttersound_key` | `CameraAudioManager.onResume()` čte `Settings.System.getInt(resolver, "csc_pref_camera_forced_shuttersound_key", 0)`; při hodnotě `1` (nebo `IS_COUNTRY_JAPAN` / `IS_COUNTRY_KOREA`) nastaví `mForceShutterSound = true`, a `isPlaySoundAvailable()` pak zablokuje ztlumení | hook `Settings.System.getInt(ContentResolver, String, int)` → pro tento klíč vrací `0` |
| `CameraAudioManager.mForceShutterSound` | pole `p` (`boolean`) v obfuskované třídě `a8.v` | po `onResume()` se reflexí vynuluje (pojistka, kdyby první dvě vrstvy nestačily) |

Ověřeno na SM-S918B 2026-11-07: po zapnutí přepínače se v **Nastavení fotoaparátu → Obecné** objevila položka **„Zvuk spouště"** (dřív tam vůbec nebyla) a v logcatu jsou `Hooked Settings.System.getInt for shutter sound CSC flag` a `Shutter sound: cleared force flag in a8.v`. Zvuk se přestane přehrávat, když je tato volba v fotoaparátu vypnutá — přepínač v aplikaci ji jen odemkne.



### B. Displej (`com.android.settings`, `com.android.systemui`)
| # | Funkce | Pref klíč | Hook |
| :-- | :--- | :--- | :--- |
| 5 | **Venkovní režim** – *pouze zpřístupní přepínač v Nastavení* | `pref_display_outdoor_mode` | `SecOutDoorModePreferenceController.isAvailable/getAvailabilityStatus`, `Rune.supportOutdoorMode`, `BrightnessDetailAdapter` v SystemUI. Přepínač v aplikaci režim sám nezapíná; zapíná se v Nastavení > Displej (nebo QS dlaždicí, která respektuje tento pref) |
| 6 | **Profily displeje** (AMOLED Cinema 0 / Photo 1 / Basic 2) | `pref_display_screen_mode` | `NewModePreview$ScreenModeAdapter` – injektáž `mDBValue` / `mNameStringId` |
| 7 | **Screen timeouty** (30 min, 1 h, Nikdy) | `pref_display_screen_timeout` | `SecDisplayUtils.getScreenTimeoutEntryandValue`, `getTimeoutDescription` |
| 8 | **Čas pro provedení akce** (5 s – 5 min + vlastní) | `pref_display_action_timeout` | `SecAccessibilityControlTimeoutPreferenceFragment.onCreatePreferences`, zápis `accessibility_interactive_ui_timeout_ms` |
| 9 | **Adaptivní barevný tón (EAD)** | `pref_display_adaptive_color_tone` | `SecEADPreferenceController.getAvailabilityStatus` → `0` |
| 10 | **Odemčení fontů** | `pref_display_unlock_fonts` | `SecDisplayUtils.isInvalidFont` → `false` |

### C. Systém
| # | Funkce | Pref klíč | Hook |
| :-- | :--- | :--- | :--- |
| 11 | **Nahrávání hovorů** | `pref_telephony_call_recording` | `SemCscFeature.getString(CscFeature_VoiceCall_ConfigRecording)` → `"RecordingAllowed"` (InCallUI, Dialer, TelephonyUI, Phone) |
| 12 | **Zobrazení hesel Wi-Fi** | `pref_system_show_wifi_passwords` | `WifiUtils.isSupportVerifyingForPassword` → `false`; `WifiDetailPreferenceController.displayPreference` odemkne `mPasswordView` a skryje `mPasswordShowButton` |
| 13 | **Obejití screenshotu** | `pref_system_disable_flag_secure` | `WindowState.isSecureLocked` → `false`, `SurfaceControl$Builder.setSecure` → `false` |
| 14 | **Zakázání telemetrie** | `pref_system_disable_telemetry` | `SystemProperties`: `profiler.force_disable_err_rpt`, `profiler.force_disable_ulog` |
| 15 | **Podrobné informace o baterii** | `pref_system_battery_info` | `BatteryInfoUtils.isAvailableBatteryRegulatory()` → `true`; `getAvailabilityStatus()` → `0` + `supportBatteryCapacity()` → `true` na 7 kontrolerech (detail v sekci 3.D.2) |
| 18 | **Řádek S23 Enhancer v Nastavení** | `pref_system_settings_home_row` | `TopLevelSettings#onResume` – přidá/odebere `HomepagePreference` + `SecInsetCategoryPreference` na domovskou obrazovku Nastavení mezi účet Samsung a *Warranty and care* (detail v sekci 51) |
| 19 | **Zakázání systémových (firmwarových) aktualizací** | `pref_system_disable_ota_updates` | přepínač v System tweaks; `pm disable-user --user 0` balíčků `com.samsung.android.app.updatecenter` + `com.sec.android.soagent` přes root (`su`) nebo pevnou Shizuku operaci `IGrantService#setOtaUpdatesDisabled`; bez hooku, bez restartu (detail v sekci 52) |
| 20 | **Formát data celého systému** | `pref_system_date_format` | picker v System tweaks; zapíše `Settings.System` klíč `date_format` přímo z companion apky (prázdné = klíč smaže → dle lokalizace), fallback root `settings put/delete system date_format`; bez hooku (detail v sekci 52) |


### D. Baterie – karta v aplikaci + odemčení detailů v systému

Aplikace má **kartu Baterie** hned pod hlavičkou a na jejím konci jeden přepínač, který odemyká skryté řádky v systémovém Nastavení.

#### D.1 Karta Baterie (jen čtení, živě se aktualizuje)

Data nejdou číst ze sysfs – `/sys/class/power_supply/battery/*` je pro shell/uid 2000 **Permission denied** (`ls` i `cat` selžou, `adb root` na tomto zařízení není). Všechno tedy pochází ze sticky broadcastu `ACTION_BATTERY_CHANGED` + `BatteryManager`.

| Řádek | Zdroj | Poznámka |
| :--- | :--- | :--- |
| Úroveň | `EXTRA_LEVEL` / `EXTRA_SCALE`, fallback `BATTERY_PROPERTY_CAPACITY` | „45 %" |
| Stav | `EXTRA_STATUS` | „Nabíjí se" se zobrazuje v akcentní modré |
| Napájení | `EXTRA_PLUGGED` | Síťový adaptér / USB / Bezdrátově / Dok / Bez napájení |
| Zbývá do plného nabití | `BatteryManager.computeChargeTimeRemaining()` | jen při `STATUS_CHARGING` a kladné hodnotě; formát „7 h 9 min" |
| Zdraví | `EXTRA_HEALTH` | Dobrá / Přehřátá / Vadná / Přepětí / Závada / Podchlazená |
| Teplota | `EXTRA_TEMPERATURE` (desetiny °C) | `%.1f °C` |
| Napětí | `EXTRA_VOLTAGE` (mV) | `%.2f V` |
| Proud | Samsung extra `current_now` / `current_avg` (mA); fallback `BATTERY_PROPERTY_CURRENT_NOW` (µA) | **pozor:** veřejná property vrací µA, proto se dělí 1000 jen když je |hodnota| > 20000 |
| Výkon | napětí × proud | `%.1f W` |
| Nabití | `BATTERY_PROPERTY_CHARGE_COUNTER` (µAh) | zobrazuje se v mAh (`/1000`) |
| Technologie | `EXTRA_TECHNOLOGY` | Li-ion |
| Ochrana baterie | `Settings.Global protect_battery` + `battery_protection_threshold` | `0` = Vypnuto, `4` = „Adaptivní (80 %)", jiná hodnota = „Zapnuto (x %)" |

Implementace: `MainActivity.buildBatterySection()` + `updateBattery(Intent)`; receiver se registruje v `onResume()` přes `registerReceiver(mBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED))` (vrací sticky Intent, takže se karta vykreslí hned) a odregistruje v `onPause()`.

**Poznámka k cyklům:** `EXTRA`/extra `cycle_count` je na tomto zařízení **vždy 0**, takže řádek „Cykly" byl z karty odstraněn. Počet cyklů jde zjistit jen z privátního EFS uzlu `/efs/FactoryApp/batt_discharge_level` (viz D.3), a to pouze v procesu, který má na EFS právo.

#### D.2 Přepínač „Podrobné informace o baterii"

Pref klíč `pref_system_battery_info`, hook `HookEntry.hookBatteryInfo()`.

Samsung na S23 schovává celý blok „EU regulatory" informací o baterii. Všechny ty řádky dědí z `BatteryRegulatoryPreferenceController`, jehož `getAvailabilityStatus()` volá `BatteryInfoUtils.isAvailableBatteryRegulatory(Context)`:

```java
// BatteryInfoUtils.isAvailableBatteryRegulatory(Context)
if (Rune.FEATURE_BATTERY_INFO_EU_REGULATORY_WITHOUT_BATTERY_IC && Rune.isDomesticModel()) return true;
if (!batteryManager.semGetValueAsBoolean(106)) {                 // 106 = "battery IC present"
    if (SecAboutDeviceItems.ABOUTITEM_STATUS_EU_ECO_DESIGN == 1) return true;
    if (Rune.FEATURE_BATTERY_INFO_EU_REGULATORY_ALL_REGION) return true;
}
return Rune.FEATURE_BATTERY_INFO_EU_REGULATORY && BatteryInfoUtils.mIsCountryUnderEcoRegulatory;
```

Na S23 jsou všechny ty `Rune` flagy `false` a `semGetValueAsBoolean(106)` také, takže celý blok je `GONE`.

Hook proto dělá dvě věci:
1. `BatteryInfoUtils.isAvailableBatteryRegulatory(...)` → `true` (jediná brána pro všechny potomky)
2. pro jistotu `getAvailabilityStatus()` → `0` a `supportBatteryCapacity()` → `true` na 7 třídách: `BatteryRegulatoryPreferenceController` (báze), `BatteryHealthPreferenceController`, `BatteryInfoCapacityPreferenceController`, `BatteryInfoCapacityTypicalDescPreferenceController`, `SecBatteryCycleCountPreferenceController`, `SecBatteryFirstUseDatePreferenceController`, `SecBatteryManufactureDatePreferenceController`

Výsledek v **Nastavení → Baterie → Informace o baterii** (ověřeno na SM-S918B 2026-11-07, oba směry):

| Přepínač | Co je na obrazovce |
| :--- | :--- |
| ON | Stav baterie, Nabití baterie, Kapacita baterie + **Zdraví baterie (95 %)**, **Počet cyklů baterie (834)**, **Datum výroby (12. května 2023)**, **Datum prvního použití (03. srpna 2023)** |
| OFF | jen Stav / Nabití / Kapacita |

V logcatu při zapnutí: `Battery info: isAvailableBatteryRegulatory() -> true` a `Battery info: unlocked 7 battery-info controllers`.

#### D.3 EFS / sysfs uzly, ze kterých ty řádky čtou

Řádky nejsou prázdné, protože by data neexistovala – existují, ale leží v privátních souborech. Načítá je `BatteryRegulatoryPreferenceController.readNode(path)` / `readNodeAsInt(path)`; pro shell je `cat` na těchto cestách **Permission denied**, takže se hodnoty v aplikaci nedají číst (a ani se to nepokoušíme).

| Řádek v Nastavení | Zdroj |
| :--- | :--- |
| Počet cyklů baterie | `/efs/FactoryApp/batt_discharge_level` (fallback `_2nd`, `_3rd`), hodnota se dělí `100` (`getCycleCountInfo`) |
| Datum prvního použití | `/efs/FactoryApp/batt_beginning_date` (fallback `_2nd`, `_3rd`), formát `yyyyMMdd`, `parseFirstUseDate` |
| Datum výroby | `/efs/FactoryApp/HwParamBattQR` (fallback `_2nd`, `_3rd`), `parseManufactureDate` + `mManufactureYearMap` |
| Zdraví baterie (BSOH) | `BatteryManager.semGetValuesAsLong(107)` (`SEM_BATTERY_PROPERTY_BSOH`), `div-int/lit8 v0, v0, #100`, formátováno `Utils.formatPercentage` |
| Kapacita baterie | `BatteryInfoCapacityPreferenceController` + `supportBatteryCapacity()` (váže se na `ABOUTITEM_STATUS_BATTERY_CAPACITY` a `SEC_FLOATING_FEATURE_SETTINGS_CONFIG_BRAND_NAME`) |
| Baterie bez IC | `BatteryManager.semGetValueAsBoolean(106)` a `BatteryInfoUtils.mBatteryCount` (počítá se z existence `/sys/class/power_supply/sec_auth*/qr_code` a `sbp-fg*/qr_code`) |

`BatteryInfoUtils.mBatteryCount` a `mBatteryType` se plní ve statickém inicializátoru z existence těch `qr_code` uzlů; `mIsCountryUnderEcoRegulatory` z CSC. To je důvod, proč hodnoty „svítí" i po odemknutí — čtou se v procesu `com.android.settings`, který na EFS právo má.

### Gesto v rohu pro otevření asistenta – NEFUNGUJE (analýza 2026-11-07)

**Nezkoušet znovu.** Tažení z dolního rohu obrazovky pro otevření asistenta (Gemini / Bixby) se na S23 Ultra obnovit nedá, i když se podaří odemknout všechny tři brány v SystemUI. Blokuje to Samsung launcher na úrovni InputDispatcheru, kam LSPosed hook v SystemUI nedosáhne.

**Tři brány, které šly odemknout** (`NavBarHelper.updateAssistantAvailability()` v SystemUI):

| # | Brána | Původně | Po hooku |
| :-- | :--- | :--- | :--- |
| 1 | `NavBarHelper.mAssistantAvailable` | `false` | ✅ `true` |
| 2 | `NavBarHelper.mLongPressHomeEnabled` | `false` | ✅ `true` |
| 3 | `QuickStepContract.isAssistantGestureDisabled()` | `true` | ✅ `false` |

Zdroj hodnot (dekompilace `SystemUI.apk` → `classes2.dex`, `com.android.systemui.navigationbar.NavBarHelper`):
- `mAssistantTouchGestureEnabled` = `Settings.Secure.getIntForUser("assist_touch_gesture_enabled") != 0` (na S23 je `1`)
- `mLongPressHomeEnabled` = `Settings.Secure.getIntForUser("assist_long_press_home_enabled") != 0` (na S23 je `1`, ale pole přesto zůstávalo `false`); hodnotu dále modifikuje větev `BasicRune.NAVBAR_ENABLED` / `BasicRune.SUPPORT_AI_AGENT`
- `mAssistantAvailable` = `AssistUtils.getAssistComponentForUser() != null` **&&** `mAssistantTouchGestureEnabled` **&&** `!<boolean z resources>` **&&** `(BasicRune.SUPPORT_AI_AGENT ? (getNavigationBarSPluginFlags() & FLAG_NAVSTAR_ASSISTANT_ENABLED) == 0 : true)` **&&** `QuickStepContract.isGesturalMode(mNavBarMode)`
  - poznámka: nastavení `Settings.Secure navigationbar_splugin_flags = 8` bránu naopak **zavře** (`and-int 8` → `if-eqz` → false), proto se v testu nechal `null`
- `CornerGestureHandler.updateIsEnabled()` přiloží `InputMonitor` jen když je `mAssistantAvailable == true`, a v `onTouchEvent` navíc kontroluje `QuickStepContract.isAssistantGestureDisabled(sysUiFlags)`

Test proběhl tak, že se v `updateAssistantAvailability()` po `chain.proceed()` forceovala pole `mAssistantAvailable=true` a `mLongPressHomeEnabled=true` (reflexe), `isAssistantGestureDisabled()` vracelo `false` a v `CornerGestureHandler.updateIsEnabled()` se po `proceed()` nastavilo `allowGesture=true`.

Po odemknutí všech tří bran a restartu SystemUI:
- log z hooků: `Assistant: availability forced on NavBarHelper@…`
- `dumpsys activity service com.android.systemui/.SystemUIService` → `mAssistantAvailable=true`, `longPressHomeEnabled=true`
- `dumpsys input` → `[Gesture Monitor] CornerGestureMonitor` existuje, `responsive=true`, `ownerUid=1000`

**Proč to přesto nefunguje** – dotyk corner handleru sebere launcher:

```
InputDispatcher: Channel [Gesture Monitor] swipe-up is stealing input gesture for device -1
                 from […, [Gesture Monitor] CornerGestureMonitor]
input_cancel:    [[Gesture Monitor] CornerGestureMonitor, reason=input channel stole pointer stream]
```

`[Gesture Monitor] swipe-up` vlastní **`com.sec.android.app.launcher`** (HoneySpace, `ownerUid=10165`), ne SystemUI. Samsung launcher má vlastní frameworkový gesture monitor s vyšší prioritou („swipe up" pro hledání / Recents) a má `touchableRegion` přes celou obrazovku, takže vyhraje nad monitorem corner handleru. Gesto se tedy zaregistruje, ale nikdy nedostane event.

**Co by to teoreticky vyřešilo (a proč jsme to nedělali):**
- hook přímo v `com.sec.android.app.launcher` na potlačení `swipe-up` stealu v oblasti rohu → riziko rozbití swipe-up gest launcheru (Recents, hledání), výrazně vyšší riziko než ostatní featury
- změna priority / `touchableRegion` gesture monitoru v `system_server` → ještě invazivnější

**Pročištění po testech:** `HookEntry.hookAssistantCorner()`, `forceBooleanField()`, konstanta `PREF_ASSISTANT_CORNER`, přepínač v `MainActivity` i řetězce byly z kódu odstraněny; `Settings.Global s23enh_pref_system_assistant_corner` smazán; `Settings.Secure navigationbar_splugin_flags` vrácen na `null` (původní stav) a `assist_long_press_home_enabled` ponechán na `1` (původní hodnota). Po restartu SystemUI je stav zpět `mAssistantAvailable=false`, `longPressHomeEnabled=false`.

### Odstraněné funkce (záměrně, na žádost)
24 MPx režim, APV kodek, 3D LUT, Auto HDR, zvuk závěrky, blesk při slabé baterii, neomezené video, nulová prodleva závěrky, Knox bypass (S Health / Notes / SmartThings), SMS→MMS, sémantické vyhledávání v Galerii, barevná korekce Log videa, Vulkan renderer, varování o hlasitosti, hooky pro Zprávy / Fotoeditor / Knox aplikace.

> **Gesto v rohu pro asistenta** bylo vyzkoušeno 2026-11-07 a odstraněno – tři brány v SystemUI šly odemknout, ale dotyk sebere `swipe-up` gesture monitor Samsung launcheru (viz sekce výše).
>
> **Quick Share s iPhony, Now brief a Now nudge** byly 2026-11-05 z nabídky odstraněny také. Quick Share UI (řádek „Sdílet se zařízeními Apple“) se podařilo odemknout, ale reálný přenos na iPhone neprojde – GMS Nearby na S23 nemá AWDL medium (`libwifi-hal-qcom.so` neobsahuje `awdl`, `pm list features` nabízí jen `android.hardware.wifi.aware`) a Java hook chybějící firmware nenahradí. Funguje jen QR kód / odkaz. Now brief / Now nudge sice v Nastavení → Galaxy AI zobrazí řádek, ale obsah potřebuje Personal data intelligence (PDE), které na S23 není nainstalované – funkce tedy jen „svítí“, nic nedělá.
>
> Historická analýza: APV na S23 selhává, protože Qualcomm Chi ISP produkuje `YCbCr_420_SP_VENUS_UBWC`, který softwarový `c2.android.apv.encoder` neumí načíst (`getPlaneLayout()` → `C2_BAD_VALUE`). 24 MPx vyžaduje ISP pipeline S24/S25, na S23 shodí náhled. Proto byly obě funkce z nabídky odstraněny úplně.

---

## 4. Komponentová vrstva One UI (`ui.oneui`)

UI není postavené na XML+Spinner, ale na vlastních komponentách, které se chovají jako One UI a přitom nevyžadují AndroidX/Compose (build zůstává čistě AAPT2 + javac).

| Třída | Role |
| :--- | :--- |
| `OneUiTheme` | Design tokeny – barvy (`#000000`, `#1C1C1E`, `#27292E`, `#8E8E93`, `#2388FF`), velikosti písma, `dp()`/`sp()` |
| `OneUiSwitch` | Vlastní `View` – 52×32 dp track, 13 dp jezdec, `ValueAnimator` 160 ms, API kompatibilní s `CompoundButton.OnCheckedChangeListener` |
| `OneUiPreferenceRow` | Řádek s přepínačem: titulek, popis, klik kamkoliv, 1px oddělovač s 18dp odsazením |
| `OneUiSelectRow` | Řádek s hodnotou a chevronem (výběr profilu / timeoutu) |
| `OneUiInfoRow` | Read-only řádek pro detailní karty: label nahoře, šedá hodnota pod ním (stejný pattern jako Samsung „Stav baterie / Nabíjí se (USB)"). Bez ripple a bez chevronu. `setValue()` zobrazí prázdnou hodnotu jako `—`, `setValueAccent()` obarví hodnotu akcentně |
| `OneUiPreferenceGroup` | Zaoblená karta (26dp); poslednímu dítěti automaticky skryje oddělovač |
| `OneUiSectionHeader` | Modrý nadpis sekce |
| `OneUiDeviceCard` | Hero karta zařízení se stavovou kapslí (zelená = podporované zařízení) |
| `OneUiRadioDot` | Vlastní radio indikátor v dialogu |
| `OneUiDialog` | `showSingleChoice()` a `showInput()` – tmavý 28dp dialog, `Cancel` řádek, IME pro vlastní hodnotu |

**Pravidlo pro tento build pipeline:** každý vlastní `View` **musí** mít konstruktor `(Context, AttributeSet)`, který předává `attrs` do `super(...)`. Pokud ne, `LayoutInflater` použije jednoargumentový konstruktor, zahodí atributy a `android:id` z XML zmizí (`findViewById` vrátí `null`).

---

## 5. Souborová struktura

```
<repo-root>\
├── README.md / CHANGELOG.md / NOTES.md   # dokumentace (NOTES = živý log)
├── build_and_install.ps1                 # wrapper -> assembleRelease -> adb install + grants
├── debug.keystore                        # výchozí podpisový klíč (viz bezpečnostní poznámka níže)
├── libxposed-api-102.jar                 # compileOnly, v CI staženo z Maven Central
├── .github\workflows\ci.yml              # validace resources/scope + JVM testy
├── S23_LSPosed_Enhancer.apk              # výsledná podepsaná APK (ignorováno gitem)
├── S23_Custom_Enhancer\                  # původní Magisk/KernelSU modul (historická reference)
├── jadx_*\, cam_dex\, *.apk, *.jar       # reverse-engineering materiál (ignorováno gitem)
└── S23_LSPosed_Module\
    ├── gradlew[.bat] + gradle\wrapper\   # Gradle 9.9.1 (pinovaný wrapper)
    └── app\src\
        ├── main\
        │   ├── AndroidManifest.xml
        │   ├── java\com\s23\enhancements\
        │   │   ├── HookEntry.java             # vstupní bod + kamera, Settings, system_server
        │   │   ├── SystemUiHooks.java         # status bar, notifikace, ikony, gesta
        │   │   ├── StatusBarActions.java      # akce tap/long-press + haptika
        │   │   ├── ChargingInfoHooks.java     # nabíjecí údaje (lock screen + AOD)
        │   │   ├── RecentsMenuHooks.java      # vlastní položky v Recents menu
        │   │   ├── AppUpdater.java            # GitHub Releases + integrita APK
        │   │   ├── UpdateInstallReceiver.java
        │   │   ├── PermissionGuard.java       # diagnostika WRITE_SECURE_SETTINGS / appops
        │   │   ├── SettingsMirror.java        # jediný kanál do Settings.Global (s23enh_*)
        │   │   └── ui\MainActivity.java, ui\OutdoorModeTileService.java,
        │   │       ui\oneui\OneUiDialog.java  # původních 10 ui.oneui tříd zrušeno při přechodu na SESL9
        │   ├── resources\META-INF\xposed\     # module.prop, scope.list, java_init.list
        │   └── res\                           # layout/drawable/values (en + cs), xml/meta_998_sesl_app.xml
        ├── test\...\ModuleLogicTest.java     # 5 čistých JVM testů
        └── androidTest\...\                   # 2 instrumentační smoke testy (mirror + updater)
```

---

## 6. Sestavení a nasazení

### Požadavky
- Android SDK platforma `android-37` (`compileSdk = 37`), `ANDROID_HOME`; `minSdk = 30`, `targetSdk = 37`
- **JDK 24+** (SESL9 AAR mají classfile 68) – skript preferuje Adoptium JDK 25/24
- Gradle **9.9.1** je pinovaný v `S23_LSPosed_Module/gradle/wrapper` (žádný ruční Gradle už není potřeba)
- `gh auth` / `GPR_TOKEN` (`GITHUB_TOKEN`) pro čtení SESL9 balíčků z GitHub Packages
- `libxposed-api-102.jar` v kořeni repozitáře (v CI se stáhne jako `classes.jar` z `io.github.libxposed:api:102.0.0` AAR na Maven Central – GitHub Releases projektu `libxposed/api` už neexistují)
- ADB + připojené zařízení (nepovinné při `-NoInstall`)

### Příkaz
```powershell
powershell -ExecutionPolicy Bypass -File "<repo-root>\build_and_install.ps1"
# pouze build bez instalace:
powershell -ExecutionPolicy Bypass -File "<repo-root>\build_and_install.ps1" -NoInstall
# pouze testy:
.\S23_LSPosed_Module\gradlew.bat -p S23_LSPosed_Module :app:testDebugUnitTest
```

Současný pipeline: `gradlew -p S23_LSPosed_Module :app:assembleRelease` (AGP 9.5.1, R8 + shrink resources, podepsání `debug.keystore` nebo env `RELEASE_*`) → kopie `S23_LSPosed_Enhancer.apk` do kořene → `adb install -r` → `pm grant ... WRITE_SECURE_SETTINGS` + `appops set ... WRITE_SETTINGS allow`.

**Starý postup (AAPT2 → javac → D8 `--min-api 31` → 7-Zip → zipalign → apksigner) je mrtvý** – byl nahrazen v 2.3 a v NOTES zůstává jen jako historie. D8 `--min-api 31` neodpovídá aktuálnímu `minSdk = 30`.

**CI** (`.github/workflows/ci.yml`): Python kontrola shody EN/CS klíčů a formátovacích specifikátorů, shoda `scope.list` s `arrays.xml`, zákaz `PrefProvider`, sken tokenů/privátních IP; nově také `setup-java 25` + Android SDK 37 + stažení libxposed API + `./gradlew :app:testDebugUnitTest`. Instrumentační testy se v CI nespuští (vyžadují emulator), lze je spustit ručně `:app:connectedDebugAndroidTest`.

---

## 7. Aktuální stav

| Komponenta | Stav | Poznámka |
| :--- | :--- | :--- |
| **HookEntry + SystemUiHooks + StatusBarActions + ChargingInfoHooks + RecentsMenuHooks** | ✅ Hotovo | ~6 900 řádků Java; HookEntry má ~48 hooků a 80 `catch` bloků (většina selhání je tichá – viz sekce 10) |
| **SESL9 UI vrstva** | ✅ Hotovo | Původních 10 `ui.oneui` tříd zrušeno při přechodu na nativní SESL9 (zbyla `OneUiDialog` jako utility pro dialogy) |
| **Karta Baterie** | ✅ Hotovo | Read-only, 12 řádků, živě z `ACTION_BATTERY_CHANGED` |
| **Podrobné informace o baterii** | ✅ Hotovo | Gate `BatteryInfoUtils.isAvailableBatteryRegulatory`; hodnoty čtou controllery uvnitř `com.android.settings` |
| **MainActivity** | ✅ Hotovo | 11 sekcí, programově vytvořené preference, live battery card, export/import JSON, EN/CS; nově i panel oprávnění |
| **Scope modulu** | ✅ 12 položek | `system`, `android`, Kamera, Nastavení, SystemUI, InCallUI, Dialer, TelephonyUI, Phone, **AODService, DressRoom, Launcher** |
| **Build pipeline** | ✅ Funkční | Gradle wrapper 9.9.1 + AGP 9.5.1, R8 → 3,42 MB APK; ověřeno `:app:assembleRelease` 2026-11-28 |
| **Testy** | ✅ Částečné | 23 JVM testů + 2 instrumentační smoke testy; CI nyní spouští JVM testy (dříve jen Python kontroly) |
| **Ověření na S23 Ultra** | ✅ | SM-S918B, One UI 9.0; kanál `s23enh_*` v `Settings.Global` ověřen (4K60 přepínač i Log Video se propisují, bez restartu) |
| **Kandidáti K1–K8** | 🔍 Průzkum | Ověřeno na zařízení 2026-11-14 (sekce 9); K2 a K4 rozpracované (viz níže) |
| **K4 – 4K120 slow-motion / front 4K60 AF** | ✅ Implementováno | Hook feature map `e5.g`/`e5.f` podle signatury; 21:9 `3840×1644` přidáno; `reloadCamPrefs()` opravuje pozdní načtení prefů |
| **Skip post-processing** | ✅ Funkční | Dvojí gate (master + přepínač v kameře) ověřen na zařízení 2026-11-29; vizuální rozdíl výstupu potvrzen uživatelem (detaily v sekci 13) |
| **K2 – aux objektivy** | 🟡 Připraveno, neaktivní | `vendor.camera.aux.packagelist` + restart `cameraserver` vyžaduje reboot → zakázané |
| **Rozcestí `Settings.Global`** | ✅ Opraveno | Dříve selhávalo kvůli framework contextu (`Package android does not belong to <uid>`); `systemContext()` preferuje app kontext |
| **Quick Share / Now brief / Now nudge / corner gesture / 8K HDR** | ❌ Mrtvé | Detaily v sekcích 9.3 a 11 – nezkoušet znovu bez nového hardwaru/firmware |
| **K3 – 8K lens switching** | ❌ Vráceno | #22 přidáno, #23/#24 odstraněno – viz sekce 11 |
| **Řádek S23 Enhancer v Nastavení** | ✅ Funkční | `SettingsHomeRowHook`; samostatná karta mezi účtem Samsung a *Warranty and care*, ověřeno na SM-S918B 2026-12-11 (viz sekce 51) |
| **Zakázání systémových aktualizací + formát data** | ✅ Implementováno | přepínač a picker v System tweaks; OTA přes root/Shizuku `pm disable-user`, datum přes `Settings.System date_format`; build + JVM testy prošly 2026-12-11, ruční ověření na zařízení zatím neproběhlo (viz sekce 52) |

---

## 8. Kritická provozní upozornění
- 🔴 **Zařízení se nesmí restartovat!** Root je v tethered / nestálém režimu; restart by znamenal ztrátu rootu.
- 🟡 Po reinstalaci modulu stačí pro načtení změn **vynutit ukončení cílové aplikace** (`am force-stop com.sec.android.app.camera` / `com.android.settings`), restart systému není potřeba.
- 🟡 Změna v aplikaci se do hooků propíše okamžitě (zrcadlo `s23enh_*` v `Settings.Global`), ale cílová aplikace si hodnotu načte při svém startu.

---

## 9. Kandidáti na další odemčení (průzkum 2026-11-14, wireless ADB)

Průzkum proběhl na živém zařízení přes `adb connect <device-ip>:<port>`. Shell z ADB **není root** (`uid=2000(shell)`, `/system/bin/su` neexistuje, `/data/adb` = Permission denied) — KernelSU (`me.weishu.kernelsu`) je nainstalovaný, ale ADB shell nemá root práva. Vše níže je proto ověřené jen čtením props / `dumpsys` / `/optics` / `/vendor/etc`, ne zápisem.

**Základní fakta o zařízení**

| Vlastnost | Hodnota |
| :--- | :--- |
| Build | `CP2A.260605.016.S918BXXUAGZIF`, Android 17, One UI `90000` |
| Produkt | `dm3qxxx` / `SM-S918B` |
| CSC | **`TPA` (Panama)**, `ro.csc.country_code=PANAMA` |
| SIM1 | Vodafone CZ (230-03), LTE band 3, 20 MHz, `isNrAvailable=false` |
| eSIM / UWB / satelit | `nfc.product.support.esim=1`, `android.hardware.uwb`, `android.hardware.telephony.satellite` + `persist.radio.support.satellite=1` |
| IMS | `persist.radio.is_vonr_enabled_0/1=false`, `ril.ims.ltevoicesupport=1,0`, IWLAN `registrationState=UNKNOWN` |

### 9.1 Co už na zařízení je (tag-injection nemá cenu)

`/system/etc/floating_feature.xml` (331 řádků / 656 tagů) + `/vendor/etc/floating_feature.xml` (213 řádků / 420 tagů) už obsahují téměř všechny „flagship" tagy, takže cesta „přidat řádek do floating_feature" je vyčerpaná:

| Tag | Hodnota |
| :--- | :--- |
| `COMMON_SUPPORT_DESKTOP_WINDOWING` | `TRUE` |
| `COMMON_CONFIG_DYN_RESOLUTION_CONTROL` | `WQHD,FHD,HD` |
| `FRAMEWORK_SUPPORT_EAGLE_EYE` | `TRUE` |
| `SYSTEMUI_SUPPORT_BRIEF_NOTIFICATION` | `TRUE` |
| `FRAMEWORK_CONFIG_SCREEN_RECORDER_ITEM` | `-pip` |
| `SETTINGS_SUPPORT_FUNCTION_KEY_MENU` | `TRUE` |
| `COMMON_SUPPORT_WEARABLE_GLASSES` / `COMMON_SUPPORT_AI_AGENT` | `TRUE` |
| `FRAMEWORK_CONFIG_AGENT_WITH_PDE` / `FRAMEWORK_CONFIG_NOW_NUDGE_VERSION` | `0` (PDE chybí → Now brief mrtvý, viz 3.G) |

Chybějící tagy: `COMMON_CONFIG_MULTIWINDOW_TRAY`, `WLAN_SUPPORT_SECURE_WIFI`, `COMMON_SUPPORT_HIGH_PERFORMANCE_MODE`, `FRAMEWORK_SUPPORT_SMOOTH_SCROLL`, `COMMON_CONFIG_DEX_MODE` / `COMMON_SUPPORT_DEX_*` (DeX přesto funguje, takže absence tagu ≠ vypnutá funkce).

### 9.2 Kandidáti (seřazeno podle poměru přínos / riziko)

| # | Funkce | Zjištěná branka | Jak | Riziko |
| :-- | :--- | :--- | :--- | :--- |
| K1 | **VoWiFi / VoNR / VoLTE pro lokální síť** | CSC `TPA`; `persist.radio.is_vonr_enabled_0/1=false`; IWLAN `registrationState=UNKNOWN` (žádné Wi-Fi calling); `preferred_network_mode1=9` | hook `SemCscFeature.getString` na `CscFeature_RIL_SupportVolte`, `CscFeature_Common_SupportWifiCall`, `CscFeature_RIL_SupportVoNr` + `Settings.Global` přepínače (stejná technika jako nahrávání hovorů) | Střední — modem carrier policy nemusí NR/IWLAN pustit;pravděpodobně restart RIL / IMS |
| K2 | **Aux objektivy pro 3rd-party appky** (0,6x / 3x / 10x) | `vendor.camera.aux.packagelist=org.codeaurora.snapcam` — jen Snapcam; HAL zná ID `52` (tele), `54` (tele2), `56` (wide), `58` (uw), logická `20` | `setprop`/`resetprop` rozšíření packagelist, nebo hook v `cameraserver` | Nízké (jen rozšíří seznam), ale prop je `vendor.*` → potřeba root |
| K3 | **8K HDR10 / 8K na všech objektivech — NEMOŽNÉ, zamítnuto** (viz poznámka) | stock `camera-feature.xml`: `BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_7680X4320` má `hdr10="false"`, `physical-zoom-supported="false"`; dřívější overlay měl `hdr10="true"`, `physical-zoom-supported="true"` | injektáž do mapy camcorder resolutions (`CameraResolution`/`Le5`), stejný pattern jako 4K60 | Střední — teplo/bitrate, 8K60 nepodporuje HW |
| K4 | **4K120 v slow-motion + 120fps aspect varianty** | stock `..._3840X2160_120FPS` má `supported-mode="pro_video"` (bez `slow_motion`); overlay přidával `3840X1644_120FPS`, `1920X824_120FPS`, `1920X1080_240FPS` s `hdr10="true"` | stejná injektáž do resolution mapy + `supported-mode` | Střední |
| K5 | **Přední kamera 4K60 s HDR / touch AF** | stock `FRONT_CAMCORDER_RESOLUTION_FEATURE_MAP_3840X2160_60FPS`: `touch-af="false"`, `external-storage-support="false"`; overlay `2320X1080` vs stock `2336X1080` | injektáž do front mapy | Nízké |
| K6 | **Přepínač rozlišení FHD/HD (úspora baterie)** | tag `COMMON_CONFIG_DYN_RESOLUTION_CONTROL=WQHD,FHD,HD` existuje, ale `settings get system display_resolution` = `null` a Nastavení řádek nenabízí → gate je v `Rune`/controlleru | odemknout `SecDisplayResolutionPreferenceController` (availability) | Nízké |
| K7 | **„Enhanced processing" (výkonový režim)** | chybí `COMMON_SUPPORT_HIGH_PERFORMANCE_MODE` i `SYSTEM_SUPPORT_ENHANCED_CPU_RESPONSIVENESS` | injektáž tagu + `getAvailabilityStatus` v Battery settings | Střední (throttling/teplo) |
| K8 | **Screen recorder bez PiP / s vyšším rozlišením** | `FRAMEWORK_CONFIG_SCREEN_RECORDER_ITEM=-pip` (PiP už vypnuté) | zbývá jen 1080p/60 a bitrate — hook `ScreenRecorderConfig` | Nízké |

**K3 – proč 8K HDR10 nefunguje:** `hdr10="true"` v mapě se propíše (log `Map query BACK_CAMCORDER_RESOLUTION_FEATURE_MAP_7680X4320 … -> patched=true`), ale výsledný soubor je pořád SDR — naměřeno na staženém klipu z 8K30 (`20261128_213201.mp4`, 60 174 425 B): `hevc, profile=Main, pix_fmt=yuv420p, color_transfer=bt709, color_primaries=bt709, 7680x4320@30, 78.6 Mb/s`, kodér `c2.qti.hevc.encoder`. Samsung tedy desetibitovou cestu v HAL/encoderu nemá a flag jen odemyká UI; přepínač byl proto z buildů zase odstraněn. Pokus o **8K optical lens switching** (#22, 2026-11-28) byl taktéž vrácen v #23/#24 – viz sekce 11; 8K tedy aktuálně není v modulu vůbec.

### 9.3 Co je mrtvé (nezkoušet)

- **Now brief / Now nudge** — `FRAMEWORK_CONFIG_AGENT_WITH_PDE=0`, PDE na S23 není (potvrzeno znovu 2026-11-14).
- **Satelitní SOS** — `android.hardware.telephony.satellite` je deklarovaný a `persist.radio.support.satellite=1`, ale Snapdragon 8 Gen 2 nemá NTN modem; `dumpsys telephony.registry` hlásí `isUsingNonTerrestrialNetwork=false` a `satelliteTechnology=NT_RADIO_TECHNOLOGY_UNKNOWN`.
- **CSC soubory jako zdroj pravdy** — `/optics/configs/carriers/single/<CSC>/conf/system/cscfeature.xml` je na tomto firmwaru **binární/komprimovaný** (TPA má 487 B, neplaintext) a firmware obsahuje jen americké CSC (ANC, ARO, BVO, …), žádné EU (XEZ/ETL/O2C/VDC). Pro srovnání „co má EU navíc" je potřeba CSC z jiného firmwaru.

---

## 10. Známé nefunkční a rizikové oblasti (audit 2026-11-28)

Tato sekce je vědomě „seznamem vad“. Slouží k tomu, aby se žádná zjištěná slabina neztratila a každý věděl, co je ještě otevřené.

### 10.1 Co bylo v auditu nalezeno a **opraveno** (2026-11-28)

| Nález | Oprava | Soubor |
| :--- | :--- | :--- |
| `setAppPackageName()` voláno nepodmíněně, ale API je 31+ a `minSdk = 30` → na Androidu 11 by instalace update ticho selhala | Podmínka `SDK_INT >= S` | `AppUpdater.java` |
| Update APK se neověřoval; důvěra stála jen na TLS + allowlist hostitelů | Stažení do cache, volitelné SHA-256 z asset `digest`, **vždy** kontrola podpisu proti certifikátu instalované aplikace (`installedSignatureSha256` / `apkSignatureSha256`), dočasný soubor se maže. Zůstává výchozí debug keystore (viz 10.2). | `AppUpdater.java` |
| Bez `WRITE_SECURE_SETTINGS` aplikace vypadala funkční a mirror ticho selhával | `PermissionGuard` + `SettingsMirror`; jednorázový dialog s ADB příkazy a tlačítkem Copy, trvalý řádek se statusem v sekci Device, throttlovaný toast při selhání zápisu | `PermissionGuard.java`, `SettingsMirror.java`, `MainActivity.java`, `strings.xml` |
| `RecentsMenuHooks` recykloval Samsung thumbnail (kopie jen pro `HARDWARE`) | Vždy vlastní `ARGB_8888` kopie + `recycle()` jen pokud bitmapa není recyklovaná | `RecentsMenuHooks.java` |
| Nabíjecí tick se trvale zastavil, když `refreshNow()` vrátil false (displej off, ještě se nenabíjí) | Tick se vždy znovu naplánuje; navíc `ContentObserver` na `s23enh_pref_lockscreen_charging_info` znovu spustí monitoring po změně preference | `ChargingInfoHooks.java` |
| CI kontroloval jen texty, ne Java; žádný wrapper | Přidán wrapper Gradle 9.9.1, CI spustí `:app:testDebugUnitTest`, přidány 2 instrumentační smoke testy | `gradlew*`, `ci.yml`, `app/src/androidTest` |
| NOTES byly „zmrazené“ a neobsahovaly neúspěchy | Přepsány na živý log (tato sekce + sekce 11/12) | `NOTES.md` |

### 10.2 Co zůstává **otevřené / riskantní**

| # | Oblast | Problém | Stav |
| :-- | :--- | :--- | :--- |
| 1 | Import nastavení | `MainActivity.importSettings()` přijímá libovolné klíče a typy bez validace; `Number` se ukládá jako `putFloat`, takže pozdější `getInt()` vyhodí `ClassCastException`. `allowBackup="true"` bez `dataExtractionRules` navíc umožňuje obnovu škodlivých dat. | ❌ Neopraveno (záměrně mimo zadání oprav) |
| 2 | Podpis updateru | Kontrola podpisu nyní existuje, ale release build stále defaultuje na **veřejný debug keystore**. Útočník se znalostí `android`/`debug` může podepsat „kompatibilní“ APK; GitHub TLS + platformní kontrola signerů je jediná další obrana. Žádný cert pinning. | 🟡 Částečně zmírněno |
| 3 | Oprávnění | `WRITE_SECURE_SETTINGS` a app-op `WRITE_SETTINGS` jdou udělit jen přes ADB/root mimo aplikaci. Dialog to nyní vysvětluje, ale bez grantu je modul funkčně mrtvý. | 🟡 Známé, zdokumentované |
| 4 | Kamera | Hook `EnumMap.put` běží pro každý enum v procesu kamery; `isSkipPostProcEnabled()` volá `SharedPreferences.getAll()` na každém `enableNodeChain`; tlumič hledá bool pole dle názvu `p` v `a8.v`. Vše je extrémně vázané na konkrétní build. | 🟡 Funguje, křehké |
| 5 | SystemUI | Compose internals (`$$ExternalSyntheticLambda0`, `f$3`, `measure-3p2s80s`), substring heuristiky, globální hook `Resources#getInteger`, konfliktní limit ikon (`want` vs `Integer.MAX_VALUE`), `sInstalled`/`sInitDone` nastaveny před koncem inicializace. | 🟡 Funguje, křehké |
| 6 | Burn-in | `IndicatorMarqueeGardener.updateMarqueeValues` vrací `null` bez `proceed()` (záměr: blokovat marquee). Pokud se metoda v nové verzi stane návratovou, může SystemUI narušit. | 🟡 Nutno ověřit při update |
| 7 | Status bar akce | Hidden API (`goToSleep`, `injectInputEvent`, `statusbar` service) – tlačítko Test v companion app může selhat, i když hook v SystemUI funguje; `sTorchOn` se přepisuje pro libovolné camera ID; konstanta `ACTION_APP` nemá větev v dispatcheru. | 🟡 Funguje částečně |
| 8 | Recents | Re-entrant `LayoutInflater#inflate` hook spoléhá na dedup podle tagů; fallback cíle přes `getRecentTasks()` je pro third-party nefunkční; `TaskIconView#c` je obfuskované jméno; akce vyžadují `su`. | 🟡 Funguje, křehké |
| 9 | ChargingInfo | Heuristika proudu (S23-specifický práh 20 000, extras v µA vs BatteryManager) a napětí (`>100 ? /1000`) může dát špatné hodnoty; `isInteractive()` fail-open při výjimce. Tick už se obnovuje, ale hodnoty nejsou univerzální. | 🟡 Funguje na S23 |
| 10 | Tiché selhání | Desítky `catch (Throwable)` v hookách jen logují. Funkce se „neprojeví“ bez jasného signálu pro uživatele. | 🟡 Známý design |
| 11 | Dokumentace | README uvádí 2–3 řádky lockscreen widgetů, kód dovoluje 2–4. NOTES dříve obsahovaly řadu zastaralých údajů (sekce 3/9 jsou původní výzkum, ne aktuální stav). | 🟡 Postupně opravováno |
| 12 | Testování | Instrumentační testy existují, ale CI je nespouští (není emulator job). Na API 30 (Android 11) nic neověřeno, přestože je to `minSdk`. | 🟡 Pokrytí neúplné |
| 13 | Restart SystemUI | `restartSystemUiNow()` hlásí úspěch dřív, než je ověřeno; `su killall` nemusí být dostupné a FAB se nikdy nevrátí na `GONE`. | 🟡 Kosmetické / UX |
| 14 | Prerelease verze | `parseParts()` odstraňuje příponu za `-`, takže `2.7-beta` se považuje za `2.7` a uživatel beta buildu nedostane výzvu na stabilní vydání. | ❌ Neopraveno |

---

## 11. Slepé uličky a vrácené experimenty (nezkoušet znovu bez nových důvodů)

| Experiment | Proč nefunguje / proč byl vrácen | Datum / zdroj |
| :--- | :--- | :--- |
| Gesto v rohu pro asistenta | Všechny tři SystemUI brány jdou odemknout, ale Samsung launcher (uid 10165, `[Gesture Monitor] swipe-up`) krade pointer stream na InputDispatcher úrovni. Kód i přepínač byly odstraněny. | 2026-11-07, sekce 3 výše |
| Quick Share s iPhony | UI jde odemknout, ale v `libwifi-hal-qcom.so` chybí AWDL médium; k dispozici je jen Wi-Fi Aware → maximálně QR/link. | 2026-11-14, sekce 9 |
| Now brief / Now nudge | `FRAMEWORK_CONFIG_AGENT_WITH_PDE=0` – Personal Data Intelligence na S23 absentuje. | 2026-11-14 |
| 8K HDR10 | `hdr10="true"` jen odemkne UI; výstup z `c2.qti.hevc.encoder` je 8-bit SDR bt709. Změřeno na souboru `20261128_213201.mp4`. | 2026-11-28 |
| **8K optical lens switching** | #22 přidalo `PREF_CAM_8K_LENSES` a patch `physical-zoom-supported`; #23 odstranilo přepínač a logiku, #24 dočistilo zbytky. Přínos nebyl prokázaný a kód se během jednoho dne vrátil. | #22/#23/#24, 2026-11-28 |
| **UHD 60 physical-zoom override** | #12 přidáno, #19 vráceno – stejná cesta jako výše, bez stabilního přínosu. | 2026-11-28 |
| Aux objektivy pro 3rd-party (K2) | `vendor.camera.aux.packagelist` + restart `cameraserver` vyžaduje root a **reboot**, což je zakázané pravidlo provozu. Připravené, ale neaktivní. | 2026-11-14 |
| Satelitní SOS | Flag y jsou v buildu, ale Snapdragon 8 Gen 2 nemá NTN modem (`satelliteTechnology=NT_RADIO_TECHNOLOGY_UNKNOWN`). | 2026-11-14 |
| CSC XML jako zdroj pravdy | Soubor je na firmwaru binární/komprimovaný a obsahuje jen US CSC; EU varianty v něm nejsou. | 2026-11-14 |
| Injekce chybějících floating-feature tagů | Většina flagship tagů už v XML je; absence tagu ≠ vypnutá funkce (DeX funguje bez `COMMON_CONFIG_DEX_MODE`). Cesta je vyčerpaná. | 2026-11-14 |
| APV kodek | Qualcomm Chi ISP produkuje `YCbCr_420_SP_VENUS_UBWC`, které `c2.android.apv.encoder` neumí číst. | 2026-11-11 |
| 3D LUT, Auto HDR, low-battery flash, unlimited video, zero shutter lag, Knox bypass, SMS→MMS, semantic gallery search, Log color correction, Vulkan, volume warning, Messages/Photo Editor/Knox hooky | Odstraněno záměrně na žádost / jako nefunkční; viz původní seznam v sekci 3. | 2026-11-11 až 14 |
| No-root warning toast | Přidán v #14, vrácen v #15 – uživatele zbytečně znervózňoval. | 2026-11-28 |
| Ruční AAPT2/D8 build pipeline | Nahrazen Gradlem v 2.3; `d8 --min-api 31` neodpovídá `minSdk 30`. Starý postup v sekci 6 je historie. | 2026-11-25 |
| `PrefProvider` ContentProvider | Odstraněn v 2.8 kvůli bezpečnosti; CI nyní jeho návrat zakazuje. Jediný kanál je `Settings.Global`. | 2026-11-27 |
| **Vypnutí Now Bar média + návrat starého media playeru** | ❌ Mrtvý konec (2026-12-11): dvě slabiky dobrá zpráva neplatí – vypnout chip šlo (Settings.System `key_now_bar_servicebox_music=0`, `SettingsHelper.isMediaOngoingAllowed()`), ale návrat starého media playeru nešel: brána `media_controls_lock_screen=1` neexistuje cestou `MediaCarouselController`/`KeyguardMediaController` ani přes `Neo`-proces, klasický carousel na zamykací obrazovce se neobjevil; AOD cestu malují `com.samsung.android.app.aodservice`/`dressroom`, floating-feature přepínač pro Now Bar na S23U neexistuje. Prototyp `NowBarMediaHook` kompletně vrácen, nastavení na zařízení obnoveno. | 2026-12-11 |

---

## 12. Jak psát tento soubor

Pravidlo: **každý pokus sem patří, i když selhal.** Neúspěch se nemaže – přepíše se na `❌` s důvodem, aby se neopakoval.

```markdown
### YYYY-MM-DD – název pokusu / opravy
- Co se zkoušelo:
- Výsledek: ✅ funguje / 🟡 funguje částečně / ❌ nefunguje / 🔍 průzkum
- Důkazy: logcat, dumpsys, soubor, screenshot, ffprobe, commit
- Proč to nefunguje / co zbývá vyzkoušet:
- Verze / commit:
```

Při změně kódu věnujte pár řádků i tomu, **co jste zkoušeli a rozhodli se nechat být**. Sekce 10 (otevřené problémy) a 11 (slepé uličky) se aktualizují dřív, než se podobný experiment zopakuje. Uživatelské shrnutí patří do README/CHANGELOG, syrové poznatky sem.

---

## 13. Audit: Skip post-processing (2026-11-29)

Rozsah: `HookEntry.java:49-60, 681-882`, `MainActivity.java:72, 184, 413, 720`, `strings.xml:25-26`, CHANGELOG/README a DEX z `SamsungCamera.apk`. auditing statický – **na zařízení neověřeno**.

### Tok funkce

```
App: pref_camera_skip_postproc (default false)
  -> Settings.Global["s23enh_pref_camera_skip_postproc"]
  -> HookEntry.isSkipPostProcFeatureEnabled() (čte app kontextem)
  -> injekce SwitchPreferenceCompat "s23enh_skip_postproc" do Camera Settings
  -> kliknuti uloží Boolean do SharedPreferences kamery
  -> isSkipPostProcEnabled() = master AND kamerový přepínač
  -> NodeChain.enableNodeChain(false) pro názvy v POST_PROC_CHAINS
```

### Ověřeno ze shipping DEX (`SamsungCamera.apk`)

- `NodeChain`, `NodeChain$Key`, `NodeChainKeyContainer` a `enableNodeChain` existují (`classes3.dex`) → cíl hooku je na tomto firmware správný.
- Z 25 názvů v `POST_PROC_CHAINS` je v DEX přítomných **24**; **`AI_ISP_ZOOM` chybí ve všech čtyřech dex** → mrtvý záznam (viz níže).
- `sc/p1` v DEX neexistuje → fallback v `resolveCameraSettingsFragmentClass` (`HookEntry.java:725`) je na tomto firmware mrtvý; funguje jen primární cesta přes pole typu `PreferenceFragmentCompat` v `CameraSettingActivity`.
- Řetězcový literál `com.sec.android.app.camera_preferences` v DEX není → název souboru preferencí se pravděpodobně skládá za běhu, ale **staticky potvrzen není**.

### Zjištění

| # | Zjištění | Závažnost | Stav |
| :-- | :--- | :--- | :--- |
| A1 | `AI_ISP_ZOOM` v firmware neexistuje; seznam má reálně 24 aktivních položek, dokumentace říká 25 | Nízká | ❌ Neopraveno |
| A2 | `isSkipPostProcEnabled()` volá při každém `enableNodeChain` reflexi `currentApp()` a `SharedPreferences.getAll()` celé mapy – zbytečná alokace ve foto hot path | Střední | ❌ Neopraveno |
| A3 | Název preference souboru kamery ověřen jen nepřímo | **Vysoká** | ✅ **Vyvráceno na zařízení** – soubor `com.sec.android.app.camera_preferences.xml`, klíč se ukládá jako String i Boolean, kód oba stavy čte správně |
| A4 | Injekce používá `OnPreferenceClickListener` na `SwitchPreferenceCompat`, nikoli `OnPreferenceChangeListener` | Střední | ✅ **Funguje na zařízení** – kliknutí přepne UI, zapíše hodnotu a vyvolá log |
| A5 | `hookAllMethods(..., "enableNodeChain")` nerozlišuje overloady; při jiné signatuře by `proceed(new Object[]{false})` vyhodil výjimku a následný `chain.proceed()` by metodu spustil podruhé | Střední | ❌ Neopraveno |
| A6 | Všechny chyby v hooku jsou tiše pohlceny (`catch (Throwable ignored)`); uživatel neví, že se přepínač neobjevil nebo že se chain nepodářilo vypnout | Nízká | ❌ Neopraveno |
| A7 | Dokumentace (NOTES §3, #17) uvádí `sc.p1#onCreatePreferences` jako hlavní cestu, ale kód ji má jen jako fallback a fallback je na tomto firmware mrtvý | Nízká | ❌ Neopraveno |
| A8 | Funkce nemá žádný test dvojího gate (master + lokální pref, Boolean i String hodnota) | Nízká | ❌ Neopraveno |
| A9 | Videa záměrně neovlivněna (pouze still pipeline) – sedí s dokumentací | — | ✅ OK |
| A10 | Dvojí gate je v UI popsán správně (`desc_camera_skip_postproc`: „Unlocks the switch inside Camera Settings“) | — | ✅ OK |

### Výsledek testu na zařízení (2026-11-29, SM-S918B / Android 17)

Kompletně otestováno přes ADB, **bez restartu zařízení**:

1. `settings get global s23enh_pref_camera_skip_postproc` → `1` (master zapnutý).
2. Nastavení fotoaparátu (gear v quick controls) → řádek **Skip post-processing** se reálně zobrazuje, výchozí stav OFF.
3. Kliknutí na přepínač → `checked="true"`, v souboru `com.sec.android.app.camera_preferences.xml` se hodnota změní na `<boolean name="s23enh_skip_postproc" value="true" />` a v logcatu je `Camera settings: skip post-processing = true`.
4. Pořízená fotka (`20261129_075812.jpg`, 4000×3000, 1 081 791 B) → v logcatu 5 řetězců: `SUPER_NIGHT`, `LOCAL_TM`, `FACE_RESTORATION`, `BEAUTY`, `SELFIE_CORRECTION`.
5. Vypnutí přepínač a druhá fotka (`20261129_075836.jpg`, 4000×3000, 6 485 225 B) → **žádný** `Post-processing chain skipped` log. Rozdíl velikosti ~6× je nepřímý důkaz, že se výstup liší.
6. `settings put global s23enh_pref_camera_skip_postproc 0` → po znovuotevření nastavení kamery se řádek **neobjeví** (master gate funguje). Hodnota byla vrácena na `1`.

Poznámka k A1: při tomto testu se ozvalo jen 5 chainů, ne 24/25 – hook loguje pouze řetězce, které kamera skutečně zapne. To **neznamená**, že ostatní položky seznamu jsou zbytečné, ale znamená, že reálné pokrytí je nutné měřit z logcatu, ne z délky seznamu.

Stav po testu: master `1`, lokální přepínač `false` (původně byl uložen jako String `"false"`, nyní jako Boolean `false` – funkčně ekvivalentní).

#### Doplňkové fotky 08:00–08:03 (žádost o „další 2 testovací fotky“)

| Čas | Soubor | Režim | Skip | Velikost | Log `Post-processing chain skipped` |
| :--- | :--- | :--- | :--- | ---: | :--- |
| 08:00:37 | `20261129_080037.jpg` | PHOTO | OFF | 4 115 899 B | žádný |
| 08:01:06 | `20261129_080106.jpg` | PHOTO | ON | 4 214 167 B | žádný |
| 08:02:16 | `20261129_080216.jpg` | NIGHT | ON | 4 143 238 B | žádný |
| 08:03:10 | `20261129_080310.jpg` | NIGHT | OFF | 1 938 122 B | žádný |

Závěr z logů: v těchto čtyřech snímcích se hook neprojevil, přestože v prvním testu (07:58) se projevil pěti chainy. Scéna se mezitím změnila (světlá místnost místo tmy) a v nočním režimu logcat ukazuje `PppNodeController: configureSuperNightNodeChain: superNightNode chain is enabled`, ale žádný náš skip log.

**Rozhodující validace (2026-11-29): uživatel vizuálním srovnáním fotek potvrdil, že funkce funguje.** Absence `Post-processing chain skipped` v logcatu tedy **není** důkazem nefunkčnosti – znamená jen, že se v dané scéně příslušné chainy buď neaktivovaly, nebo je kamera zapne cestou, u které se náš log nevypíše. Logování je tedy neúplný indikátor; vizuální výsledek má přednost.

| # | Nové zjištění | Závažnost | Stav |
| :-- | :--- | :--- | :--- |
| A11 | V nočním režimu se `SUPER_NIGHT` konfiguruje jinou cestou, u které se náš skip log neobjeví | Střední | 🟡 Otevřené k prozkoumání – **výsledek je vizuálně správný**, nejasná je jen cesta zápnutí chainu |
| A12 | Log `Post-processing chain skipped` se neobjevil ve všech testovaných snímcích | Nízká | ✅ **Vizuálně vyvráceno jako chyba funkce** – log není spolehlivý indikátor, uživatel potvrdil rozdíl ve výstupu |
| A13 | **Pád fotoaparátu v 50 MP i 200 MP režimu se zapnutým skipem** (potvrzeno uživatelem i logem) – `AI_HIGH_RES` je v seznamu vypínaných chainů, takže se do `SefNode`/SEF insertion dostane RAW10 místo YUV/JPEG → `AssertionError: not supported image format - RAW10`, `PostProcessThread` padá | **Kritická** | 🟡 **200 MP vyřešeno gateem; 50 MP ponecháno + varování** (2026-11-29) |

#### A13 – proč fotoaparát spadl (logcat 08:06–08:13, 6 stejných pádů)

Řetězec důkazů z jedné události (08:12:58–08:12:59, PID 16211):

```
I S23Enhancer: Post-processing chain skipped: AI_HIGH_RES
I S23Enhancer: Post-processing chain skipped: LOCAL_TM
I S23Enhancer: Post-processing chain skipped: FACE_RESTORATION
I S23Enhancer: Post-processing chain skipped: BEAUTY
I S23Enhancer: Post-processing chain skipped: SELFIE_CORRECTION
I PppNodeController: configureNodeChain: [AI_HIGH_RES(AiHighResNodeBase) - ENCODER(ImageCodecNodeBase, SefNode)]
I SefNode: processPicture ... ImageInfo[size=8160x6120  ... format=RAW10], DirectByteBuffer cap=62668800  format=RAW10   (50 MP)
I SefNode: processPicture ... ImageInfo[size=16320x12240 ... format=RAW10], DirectByteBuffer cap=399513600 format=RAW10   (200 MP)
I PostSavingModuleSefInsertToFile: runModule E
E SEFInterface: addSefInFile is failed - invalid format : RAW10
E AndroidRuntime: FATAL EXCEPTION: PostProcessThread
E AndroidRuntime: java.lang.AssertionError: not supported image format - RAW10
   at com.samsung.android.camera.core2.node.SEFInterface.d(...)
   at com.samsung.android.camera.core2.processor.postSaving.module.PostSavingModuleSefInsertToFile.runModule(...)
```

Stejný pád se opakoval v 08:06:39, 08:06:54, 08:07:15, 08:09:42, 08:12:27, 08:12:38 a 08:12:59 – vždy se zapnutým skipem (`s23enh_skip_postproc=true`, aktuálně uloženo jako String). Uživatel potvrdil, že se to děje **v 50 MP i 200 MP režimu**; v 12 MP režimu je výstup vizuálně v pořádku. V adresáři jsou dva soubory o velikosti **399 513 600 B** (`20261129_080636.jpg`, `20261129_080712.jpg`) – nekomprimovaný RAW10 buffer 16320×12240 (200 MP) zapsaný pod příponou `.jpg`, nikoli skutečná fotka. Pro 50 MP by odpovídal buffer 8160×12240 → 62 668 800 B, který je v logu taktéž patrný.

**Mechanismus:** `POST_PROC_CHAINS` vypne i `AI_HIGH_RES` (a potenciálně `HIGH_RES`/`FUSION_HIGH_RES`/`SR`), které v normální pipeline převádějí RAW10 na zpracovatelný YUV/JPEG. Když se při high-res snímku vypnou, `SefNode` dostane RAW10 a `SEFInterface.addSefInFile()` to neumí zapsat → AssertionError v vlákně `PostProcessThread` → pád procesu.

**Možné opravy (neimplementováno):**
1. Odstranit `AI_HIGH_RES`, `HIGH_RES`, `FUSION_HIGH_RES` (příp. `*SR*`) z `POST_PROC_CHAINS` – nejjednodušší, ale high-res fotky pak nebudou „přeskočené“.
2. Detekovat high-res/200 MP snímek a pro něj skip vůbec neaplikovat (gate v `isSkipPostProcEnabled()` podle velikosti/stream option).
3. Hooknout `SEFInterface.addSefInFile` / `PostSavingModuleSefInsertToFile` a při RAW10 vložení SEF přeskočit (nebo deaktivovat `SefNode` v encoder chainu). Varianta 2 je nejbezpečnější.

#### Oprava A13 (2026-11-29, na přání uživatele)

- **200 MP**: skip se **neaplikuje vůbec**. `isSkipPostProcEnabled()` čte `back_camera_resolution` z preferencí kamery (hodnota `145`) a vrátí `false`; do logu se jednou napíše `Skip post-processing disabled for 200 MP (unsupported)`.
- **50 MP**: skip **zůstává zapnutý**, ale u přepínače se zobrazí varování „⚠ 50 MP může fotoaparát spadnout (RAW10/SEF).“ / „⚠ 50 MP may crash the Camera app (RAW10/SEF).“ Stejné varování je i v popisku master přepínače v aplikaci (EN + CS).
- Mapování indexů rozlišení: **12 MP = 108, 50 MP = 134, 200 MP = 145** (ověřeno v UI kamery).
- Nová třída `CameraResolutionGate.java` (bez Xposed závislosti) + 7 unit testů porovnání String/Number hodnot. `:app:testDebugUnitTest` a `:app:assembleRelease` prošly.
- **Ověření na zařízení**: po instalaci nové APK, skip `true`, rozlišení nastaveno na 200 MP, pořízen snímek → **žádný pád**, žádné `Post-processing chain skipped`, v logu je záznam o gate. Rozlišení vráceno na 12 MP (`108`). Poznámka: při tomto 200 MP testu se do DCIM neuložil nový JPEG (media DB zůstala na posledním souboru z 08:12) – snapshot proběhl (`Capture completed`, `onPictureSaved`), ale výsledek se neprojevil v galerii; není jasné, zda jde o vedlejší efekt režimu nebo uložení, **`Pád už nenastal`**.

Stav zařízení po testu: master `1`, lokální přepínač `true`, rozlišení `108` = 12 MP. U 50 MP nadále hrozí pád – varování je v UI, ale oprava nebyla požadována.

#### A13–pokračování: pád i při 12 MP (2026-11-29, 13:16–13:23)

Logcat ukázal, že i při zvoleném rozlišení 12 MP (`back_camera_resolution=108`, capture stream 4000×3000) kamera interně zpracovává **16320×12240 RAW10** buffer (200 MP) a těsně před pádem vypne `AI_HIGH_RES`:

```
13:16:54.451 S23Enhancer: Post-processing chain skipped: AI_HIGH_RES
13:16:54.458 SecImageCodecNode: processPicture ... size=16320x12240, format=RAW10
13:16:54.459 SefNode: processPicture ... format=RAW10
13:16:55.108 SEFInterface: addSefInFile is failed - invalid format : RAW10
FATAL EXCEPTION: PostProcessThread
```

Samotný gate podle zvoleného rozlišení (200 MP = 145) tedy nestačí – `AI_HIGH_RES` je konverzní chain, která RAW10 převádí dál, a nesmí být v `POST_PROC_CHAINS`. Oprava: `AI_HIGH_RES` ze seznamu odstraněn (přidán komentář s důvodem). **Ověřeno na zařízení**: po instalaci a nové snímku se chainy `SUPER_NIGHT`, `LOCAL_TM`, `FACE_RESTORATION`, `BEAUTY`, `SELFIE_CORRECTION` stále skipují, crash buffer je prázdný a vznikl normální JPEG (`20261129_132312.jpg`, 999 138 B). Při prvním snímku po studeném startu se ještě objevil `.dng` (35 MB) – po zahřání pipeline už JPEG; je to nutné sledovat, ale pád už nenastal.

**Re-enable 50/200 MP (2026-11-29, 13:28–13:34):** protože RAW10 už nepřichází do SEF (AI_HIGH_RES zůstává zapnutý), odstraněn i gate podle zvoleného rozlišení a varovné texty. `CameraResolutionGate.java` a jeho test byly smazány jako mrtvý kód. **Ověřeno na zařízení**: se zapnutým skipem a rozlišením 200 MP (`back_camera_resolution=145`) vznikl JPEG `20261129_132853.jpg` (15 882 246 B), crash buffer prázdný. 50 MP nebylo možné v tuto chvíli ověřit, protože obrazovku zabíral prohlížeč a kamera si při startu přepsala preferenci zpět na 108; mechanismus je ale stejný jako u 200 MP. Visuální rozdíl oproti vypnutému skipu je nyní menší – `AI_HIGH_RES` (převod/remosaic 200→12 MP) se záměrně nevypíná, takže část zpracování zůstává.

**Kolečko „zpracovává se“ u 50/200 MP (2026-11-29, 14:02):** potvrzeno na zařízení. Snímek se nakonec uložil, ale `PostSavingStateManager` strávil ~20 s ve stavu `DRAFT` + `recovery` (`updateRecoveryTryCountToRecoveryFile` 1→2). V logu jsou u toho `V2/SecAiHighResNode: setGlobalToneMap failed because global tone map is null`, `MFP30IF SetPropertyValue ... input error` a `snpe Failed to read property ro.hardware.chipname` – tedy AI model (SNPE) v `AI_HIGH_RES` běží déle a post-saving čeká. U 12 MP se `makeAiHighRes` vůbec nevolá a snímek je hotový do ~2 s. Závěr: pomalé zpracování je vlastnost cesty 50/200 MP, ne nového hooku. Experimentální `loadDummyModel` hook je **vypnutý** (`TRY_AI_HIGH_RES_DUMMY_MODEL = false`), protože se při něm zpracování zaseklo úplně. Rozlišení vráceno na 12 MP (`108`).

---

## 14. Co dál přidat / backlog (stav 2026-11-29)

Seřazeno podle poměru přínos / riziko. Nic z toho není implementováno.

| Priorita | Položka | Proč | Náročnost |
| :-- | :--- | :--- | :--- |
| 1 | **Validace importu nastavení** (whitelist klíčů + typů, limit velikosti, `allowBackup=false` / `dataExtractionRules`) | `MainActivity.importSettings()` přijme libovolný klíč a typ; `Number` → `putFloat` pak vyhodí `ClassCastException` při `getInt()`. Bezpečnostní i stabilitní riziko, původně vynechaná oprava #2 | Malá |
| 2 | **Diagnostika tichých selhání hooků** – přehled stavu hooků místo desítek `catch (Throwable)` | ✅ **Implementováno 2026-11-29** – viz samostatný odstavec níže | Střední |
| 3 | **Cache stavu skip-postproc + `OnSharedPreferenceChangeListener`** | `isSkipPostProcEnabled()` volá `currentApp()` + `getAll()` na každém `enableNodeChain` (foto hot path) | Malá |
| 4 | **Opravit seznam chainů a filtrovat overloady hooku** – smazat mrtvý `AI_ISP_ZOOM`, `hookAllMethods` omezit na `enableNodeChain(boolean)` | Zbytečný záznam + riziko dvojího `proceed()` při jiné signatuře (A1, A5) | Malá |
| 5 | **50 MP pád – definitivní oprava** (gate jako u 200, nebo hook `SEFInterface.addSefInFile` pro RAW10) | Uživatel si výslovně přál ponechat 50 MP s varováním; termín opravy záleží na něm | Střední |
| 6 | **Sjednotit `minSdk` / updater a prerelease verze** | `parseParts()` zahazuje `-beta`, takže beta nedostane stabilní update (A14 v sekci 10.2) | Malá |
| 7 | **CI: spustit instrumentační smoke testy na emulatoru** | Testy existují, ale CI je jen zkompiluje, nespustí | Střední |
| 8 | **Oprava prerelease / install-permission flow v updateru** | Po udělení oprávnění instalace se proces neobnoví; uživatel musí znovu kliknout | Malá |
| 9 | **Dokumentační dočištění**: README uvádí 2–3 řádky widgetů, kód dovoluje 2–4; NOTES §3 stále popisuje `sc.p1` jako hlavní cestu (A7) | Malé rozpory, které matou | Malá |
| 10 | **Release key + migrační průvodce** | Při přechodu z veřejného debug klíče na release key nelze aktualizovat stejný package; nutný uninstall / nové applicationId + export/import | Střední |

### Implementace diagnostiky hooků (2026-11-29)

- Nová třída `HookDiagnostics.java`: zapisuje do `Settings.Global` klíče `s23enh_hooks_<subsystem>` (`1` = OK, `2` = selhání), `s23enh_hooks_updated_at`, `s23enh_hooks_errors`, `s23enh_hooks_last_error`.
- `HookEntry` hlásí subsystémy `camera`, `settings`, `systemui`, `aod`, `recents`, `system_server`, `telephony`; vnější `catch` v `onPackageReady` / `onSystemServerStarting` inkrementuje počítadlo chyb a ukládá poslední chybu. Zápis je **asynchronní** (`Handler` na main looperu, až do 10× po 500 ms), protože v `onPackageReady` ještě neexistuje `currentApplication()` a framework context nemá právo zapisovat do `Settings.Global`.
- `MainActivity` má v sekci Device řádek **Hook diagnostics** → dialog s přehledem stavů, počtem chyb, poslední chybou a časem poslední aktualizace. EN/CS lokalizováno.
- **Ověřeno na zařízení**: po instalaci a spuštění kamery se objevily klíče `s23enh_hooks_camera=1`, `s23enh_hooks_settings=1`, `updated_at`; UI zobrazuje `camera ✅ · settings ✅` a dialog detail (`camera: OK`, `settings: OK`, ostatní `unknown`, `0 error(s)`).

Kandidáti mimo tento seznam (kamera, SystemUI, Recents, Charging) jsou podrobně v sekci 10.2 a v auditních sekcích výše; většinou jde o křehkost vůči verzím One UI, ne o funkční chyby.

---

## 15. Automatické udělení oprávnění (root / Shizuku) – 2026-11-29

- Dialog oprávnění má nové tlačítko **Grant automatically / Udělit automaticky**; původní **Copy ADB commands** je nyní druhé tlačítko dialogu (přes nové přetížení `OneUiDialog.showConfirm` s negativním `Runnable`).
- Priorita: **Shizuku/Sui** → **root `su`** → vyžádání Shizuku oprávnění (`Shizuku.requestPermission`), pokud je binder dostupný → jinak toast s pokynem použít ADB.
- Shizuku 13.1.5 už nemá veřejné `Shizuku.newProcess()`, takže se používá oficiální **UserService**: `IGrantService.aidl` + `GrantService.java` (běží v shell/root procesu Shizuku a spouští `pm grant` a `appops set`). Zapnutí AIDL přes `buildFeatures.aidl = true`; ProGuard keep pro `GrantService`, `IGrantService$Stub` a `rikka.shizuku.**`.
- Přidány dependency `dev.rikka.shizuku:api/provider:13.1.5` a `ShizukuProvider` do manifestu (`${applicationId}.shizuku`).
- Po úspěchu aplikace zavolá `recreate()`, aby se obnovil stav panelu oprávnění.

**Oprava pádu po úspěšném grantu (2026-11-29):** `finishGrant()` volal `recreate()`, ale při obnově aktivity se `SettingsFragment` vytvořil uvnitř `super.onCreate()` dřív, než se v `MainActivity.onCreate()` přiřadilo `mPrefs` → `NullPointerException` v `SettingsFragment.switchPref()` (`getBoolean` na null). Opraveno lenient inicializací v `prefs()`: pokud je `host().mPrefs == null`, vytvoří se z `getSharedPreferences(PREF_NAME, MODE_PRIVATE)`. Ověřeno: opakované kliknutí na „Grant automatically“ po udělení oprávnění už nepádne, aktivita zůstává ve foreground.

**Kdy se ptát na Shizuku oprávnění (doplněno 2026-11-29):**
- Při startu aplikace – pokud je Shizuku binder živý, oprávnění není uděleno a uživatel nezvolil „deny and don't ask again“ (`shouldShowRequestPermissionRationale()`), zavolá se `Shizuku.requestPermission()`.
- Při stisku „Grant automatically“ – když Shizuku běží, ale není autorizován, vyžádá se oprávnění znovu (i kdyby byl dostupný root). Po udělení listener zavolá grant, nebo jen zobrazí „Shizuku access granted“, jsou-li už systémová oprávnění v pořádku.

**Ověření na zařízení (SM-S918B)**: oprávnění byla záměrně odebrána (`pm revoke ... WRITE_SECURE_SETTINGS`, `appops set ... WRITE_SETTINGS default`), v aplikaci se objevil dialog, tlačítko „Grant automatically“ vyvolalo Shizuku žádost o přístup. Po „Allow all the time“ se v logu objevily oba příkazy s exit 0 a stav byl `WRITE_SECURE_SETTINGS: granted=true`, `WRITE_SETTINGS: allow`. Startovní vyžádání bylo ověřeno po odebrání autorizace v Shizuku → po spuštění aplikace se okamžitě objevila Shizuku žádost. Root větev nebyla na tomto zařízení ověřena (aplikace nemá v KernelSU udělený root), kód je ale připraven.

---

## 16. Po vydání 3.2 – co dál přidat (2026-11-29)

Stav položek ze sekce 14: **#2 (diagnostika hooků) hotovo**, ostatní níže. Nové položky jsou označeny „NOVÉ“.

| Priorita | Položka | Proč | Náročnost |
| :-- | :--- | :--- | :--- |
| 1 | **Validace importu JSON** (sekce 14 #1) | ✅ **Implementováno** – `SettingsImportValidator`, whitelist klíčů/typů, limit 1 MB, `allowBackup=false` | Malá |
| 2 | **Rozšířit hook diagnostics o vnitřní `catch` bloky** | ✅ **Implementováno** – `HookEntry#reportIssue()` volaná z vybraných catchů v `HookEntry`, `SystemUiHooks`, `RecentsMenuHooks`, `ChargingInfoHooks` | Střední |
| 3 | **Cache skip-postproc + `OnSharedPreferenceChangeListener`** (#3) | ✅ **Implementováno** – cache v `HookEntry`, refreshes přes listener na kamerové prefs a `ContentObserver` na master `Settings.Global` | Malá |
| 4 | **Smazat `AI_ISP_ZOOM`, filtrovat overload `enableNodeChain(boolean)`** (#4) | Mrtvý záznam a riziko dvojího `proceed()` | Malá |
| 5 | **Definitivní oprava 50 MP** (#5) | Teď jen varování; uživatel rozhodne, zda gateovat i 50 MP | Střední |
| 6 | **CI emulator job pro instrumentační testy** (#7) | Testy existují, CI je jen sestaví | Střední |
| 7 | **Prerelease verze + install-permission flow** (#6, #8) | Beta nedostane stabilní update; po udělení oprávnění instalace se flow neobnoví | Malá |
| 8 | **Release key + migrační průvodce** (#10) | Přechod z veřejného debug klíče vyžaduje uninstall nebo nové `applicationId` | Střední |
| 9 | **Updater: preferovat pojmenovaný asset** (NOVÉ) | Po vydání 3.2 je asset `S23_LSPosed_Enhancer_v3.2.apk`; logika `fetchLatest()` bere první `.apk`, což je OK, ale měla by dát přednost tomuto vzoru | Malá |
| 10 | **Zobrazit stav Shizuku autorizace v panelu oprávnění** | ✅ **Implementováno** – `MainActivity.shizukuStatus()` v summary i dialogu | Malá |

Doporučené pořadí: **1 → 3/4 → 7 → 6**. Položku 5 ponechat, dokud uživatel nezmění požadavek „50 MP nechat“.

**Aktuální stav (2026-11-29): položky 10, 3, 2 a 1 implementovány a ověřeny buildem + 7 JVM testy.** Konkrétně: `shizukuStatus()` zobrazuje stav v panelu i dialogu; `HookEntry` cachuje efektivní skip-postproc stav a refreshuje jej přes `OnSharedPreferenceChangeListener` + `ContentObserver`; `HookEntry#reportIssue()` posílá vnitřní selhání camera/SystemUI/AOD/Recents do hook diagnostics; `SettingsImportValidator` (čistá mapová vrstva + JSON parser) odmítá neznámé klíče a špatné typy, omezuje soubor na 1 MB a manifest má `allowBackup="false"`. Změny jsou v `Unreleased` CHANGELOGu – ještě nejsou vydány jako release.

### Jak ověřit na zařízení

1. Zapnout master v aplikaci, otevřít Nastavení fotoaparátu – musí se objevit „Skip post-processing“.
2. Zapnout přepínač, udělat fotku a v logcatu hledat `Post-processing chain skipped: …`; mělo by jít vidět 20+ různých názvů.
3. Zkontrolovat soubor preferencí: `adb shell ls -l /data/data/com.sec.android.app.camera/shared_prefs/` a hledat klíč `s23enh_skip_postproc` (root / `run-as` podle situace).
4. Porovnat výslednou fotku se zapnutým a vypnutým přepínačem (HDR/AI rozdíl) – potvrdí, že se nejedná o no-op.

### Doporučené opravy (pořadí)

1. Opravit A3 – najít skutečný název souboru preferencí z DEX (`getSharedPreferences` v kamerových třídách) nebo přepnout uložení do `Settings.Global` (stejný kanál jako master), čímž se odstraní závislost na interním formátu kamery.
2. Odstranit `AI_ISP_ZOOM` (A1) a doplnit reálně existující názvy z `NodeChainKeyContainer`.
3. Zavést cache + `OnSharedPreferenceChangeListener` místo `getAll()` na každé snímku (A2).
4. Přepínač řešit přes `OnPreferenceChangeListener` a filtrovat hook podle signatury `enableNodeChain(boolean)` (A4, A5).
5. Přidat unit test pro čistou logiku dvojího gate (A8) a aktualizovat NOTES §3 (A7).

---

## 17. Cesta snímku od sejmutí po uložení (analýza 2026-11-29)

Mapa sestavená z `SamsungCamera.apk` (dexdump `camera_classes3.dex`) a z logcatu:

1. **Shutter / HAL**: `BlockingImageReader` registruje `FIRST_COMPRESSED_PICTURE` (JPEG), `FIRST_UNCOMPRESSED_PICTURE` (YUV_420_888), `FIRST_RAW_PICTURE` (RAW10), `SECOND_RAW_PICTURE` (RAW_SENSOR), `THUMBNAIL`. `Unihal.uni_configure_streams` nastaví streamy; `Camera3-Device.getJpegBufferSize` počítá buffer (např. 19 444 498 B pro 4000×3000).
2. **PostProcessRequest**: `PostProcessThread` drží `ProcessSequenceStack` (ReentrantLock), volá `processInComplete()` → `PostProcessorThreadCallback.onSequenceCompleted(resultFile, camCapability, ProcessResult, int)`.
3. **Node chains**: `PppNodeController.configureNodeChain()` postaví 4 skupiny: `PREPROCESSOR`, `MULTIFRAME` (podle `DynamicShotMode`), `POSTPROCESSOR` (LOCAL_TM, FACE_RESTORATION, BEAUTY, UW/WIDE_DISTORTION, SELFIE_CORRECTION, BOKEH, FILTER, WATERMARK…), `ENCODER` (ImageCodecNode + SefNode). Náš hook vypíná vybrané chainy přes `NodeChain.enableNodeChain(false)`.
4. **AI_HIGH_RES / SEF**: u 50/200 MP (a někdy i 12 MP) běží `SecAiHighResNodeBase.makeAiHighRes()` → nativní `NATIVE_COMMAND_MAKE_AI_HIGH_RES`, výstup `ResultBuffer` se zabalí do `ImageBuffer` s `ImageInfo` vstupu. `SefNode.processPicture` a `SEFInterface.addSefInFile` vkládají metadata. Když je RAW10 v invalidním formátu, `SEFInterface.d()` hodí `AssertionError` → pád `PostProcessThread` (příčina dřívějších pádů).
5. **Post-saving**: `PostProcessor$1.onSequenceCompleted()` volá `PostSavingStateManagerGroup.runComplete(ppSequenceId, imageBuffer, extraBundle, consumer)`. Stavy: `IDLE → DRAFT → (RECOVERY) → COMPLETE`. Moduly v `PostSavingStateDraft.runComplete()`: `ValidationCheck → SefInsert → ImageWrite → MpUpdate → ScanFile → NotifyingComplete → RemoveTemp`. `ValidationCheck` kontroluje, zda `ImageBuffer` není null/released; `PostSavingState.runModules()` chytá výjimku, loguje `runModules is failed - recovery start` a vrací false → `DRAFT.recovery()`.
6. **Recovery**: `PostSavingStateRecovery.checkNeedDraftRecoveryProcess()` rozhoduje podle `needEncode`, `needFilterRecovery`, `needWatermarkRecovery` (formát výstupu vs očekávaný JPEG). Přidá `PostSavingModuleDraftRecoveryProcess` (přes `DraftRecoveryNodeChainAccessor`), znovu `SefInsert`, `Recovery`, `NotifyingComplete`, `RemoveTemp`. To je zdroj ~20 s kolečka u 50/200 MP.
7. **Finish**: `sendBroadcastNewPicture` → `content://media/external_primary/images/media/<id>`, `PostSavingStateManager clear`, `onStateDone`.

Důkazy v logu: `20261129_140215.jpg` (50 MP) se uložil, ale `DRAFT→RECOVERY` trval 14:02:27–14:02:38; u 12 MP je `DRAFT→COMPLETE` do ~2 s a `makeAiHighRes` se nevolá.

### Doplnění – odpovědi na otevřené otázky (2026-11-29, 14:17–14:19)

**Otázka 1 (co spouští recovery):** čerstvý 50 MP snímek v 14:17 vůbec nedošel do post-savingu. `PostProcessThread` se zasekl v:

```
PostProcessThread - waitPendingRequest await for pendingRequest(AI_HIGHR
ES_LLS)
```

(opakovaně pro 3 `RESOURCE_IMAGE` žádosti; `dsMode AI_HIGHRES_LLS`). `waitPendingRequest()` v DEXu volá `Condition.awaitUninterruptibly()` **bez timeoutu** – čeká, než maker označí pending request za aktivní. Žádný post-saving modul tedy výjimku nehodil; `PostSavingStateManager` zůstal v `IDLE→DRAFT` a nic dalšího. U studeného 12 MP snímku (14:18:57) byl problém jiný a je v logu přesně:

```
setSequenceResultToError(ERROR, ppSequenceId 0, processCount 1/11,
  dsMode SUPER_NIGHT_HANDHELD): IllegalArgumentException:
  processResult data must be null when currentProcessCount is less than totalProcessCount
errorSequence → PostSavingStateManagerGroup.recovery → DRAFT->RECOVERY
checkNeedDraftRecoveryProcess : (needEncode : false, needFilterRecovery : false,
  needWatermarkRecovery : false)
loadBufferFromDraftImageFile ... format=JPEG
RECOVERY->COMPLETE → 20261129_141857.jpg (4 496 804 B)
```

Tedy: spouštěčem recovery není modul v `runModulesInternal()`, ale **chyba v PostProcessThread dřív, než se vytvoří finální `PostProcessRequest`**. `PostSavingState.runModules()` je jen obecný záchranný mechanismus pro případy, kdy výjimku hodí přímo modul (např. `ValidationCheck` s `Invalid imageBuffer`).

**Otázka 3 (občasné zaseknutí u 12 MP):** ke stejnému stavu vede `SUPER_NIGHT_HANDHELD` (`dsMode 0x50`) – multi-frame sekvence 11 resource images. Pokud náš skip vypne `SUPER_NIGHT`/`LL_HDR` chain, maker přesto očekává data z 11 snímků a dostane nekonzistentní `ProcessResult` → error → recovery z draft JPEG. Snímek se nakonec uloží, ale kolečko se točí, než se recovery dokončí.

**Otázka 2 (lze `needEncode` uspokojit bez AI modelu?): ANO.** `PostSavingStateRecovery.recovery()` používá `DraftRecoveryNodeChainAccessor` s jediným klíčem `NODE_CHAIN_KEY_DRAFT_RECOVERY`. Jeho chain obsahuje jen `decodeImageCodecNode → NonDestructionNode → SecFilterNode → WatermarkNode → encodeImageCodecNode → SefNode` – žádný `aiHighRes`/SNPE uzel. `PostSavingModuleDraftRecoveryProcess.runModule()` předá `configureNodeChain(..., null)` (bez `NodeChainConfiguration`), zavolá `getNodeChain().o(imageBuffer, extraBundle)` a výsledek uloží; výjimky jen loguje a pokračuje. `PostSavingModuleRecovery.runModule()` už jen mění příponu, píše `ContentValues` do SecMp/MediaProvider, `FileUtils.saveToFile`, případně `MotionPhotoManager.composeMotionPhotoPpp` a `scanFile`. Šest `NODE_CHAIN_KEY_DRAFT_PROCESSING_*` chainů z `DraftJpegNodeChainAccessor` (dual/single bokeh, original draft, filter, watermark, encoder) se v recovery nepoužívá. `needEncode` se tedy řeší běžným `ImageCodecNode` v DRAFT_RECOVERY chainu, **ne** znovu spuštěným AI_HIGH_RES. Důsledek: pomalost 50/200 MP není nutná kvůli recovery; je v maker pipeline (`waitPendingRequest` / `makeAiHighRes`) před ní.

**Implementace varianty 2 a ověření (2026-11-29, 14:28–14:30):** `SUPER_NIGHT` a `LL_HDR` odstraněny z `POST_PROC_CHAINS`. Studený 12 MP snímek už nevyhodil `setSequenceResultToError(SUPER_NIGHT_HANDHELD)` ani recovery – stav přešel `IDLE→DRAFT→COMPLETE` za ~6 s a vznikl `20261129_142852.jpg` (3 576 738 B). Skip stále vypíná `LOCAL_TM`, `FACE_RESTORATION`, `BEAUTY`, `SELFIE_CORRECTION`. 50 MP pořád čeká v `waitPendingRequest(AI_HIGHRES_LLS)` – ale **stejně i se skipem vypnutým** (`s23enh_pref_camera_skip_postproc=0`), takže jde o stock chování kamery v tmavé scéně, ne o regress našeho modulu. Varianta 5 (vlastní encode přes DRAFT_RECOVERY) je tedy **proveditelná** – Samsung ji sám používá a výsledkem je uložený JPEG – ale její přímé vyvolání z hooku by vyžadovalo další práci (získat instanci `PostSavingStateManagerGroup` a sequence id); nativní cesta je ověřena DEXem i logem `checkNeedDraftRecoveryProcess → loadBufferFromDraftImageFile → RECOVERY→COMPLETE`.

**Varianta 5 implementována a otestována (2026-11-29, 15:09):** `HookEntry#hookDraftRecoverySave()` hookuje `PostSavingStateManagerGroup#runComplete` a když je skip aktivní, zavolá `recovery(ppSequenceId)` místo normálního uložení (`TRY_DRAFT_RECOVERY_SAVE = true`). Log potvrdil kompletní cestu:

```
S23Enhancer: DRAFT_RECOVERY save forced for ppSequenceId 0
PostSavingStateManagerGroup: recovery : ppSequenceId 0, state DRAFT
PostSavingStateManager: DRAFT->RECOVERY
PostSavingStateRecovery: checkNeedDraftRecoveryProcess (needEncode:false, needFilter:false, needWatermark:false)
PostSavingStateRecovery: loadBufferFromDraftImageFile ... format=JPEG, lim=1045951
PostSavingStateManager: RECOVERY->COMPLETE, onStateDone
```

Výsledek `20261129_150936.jpg`: platný JPEG 4000×3000, 1 045 951 B. Srovnání se stejnou scénou bez skipu (`20261129_151045.jpg`, 2 943 766 B) ukázalo průměrnou jasnost 0,9 vs 6,8 – tedy reálné „přeskočení“ zesilování/HDR. U 50 MP varianta 5 nepomůže, protože kamera visí dřív v `waitPendingRequest(AI_HIGHRES_LLS)` ještě před post-savingem. Přepínač `TRY_DRAFT_RECOVERY_SAVE` lze snadno vypnout, pokud by byl výsledek příliš tmavý.

**Retest s viditelnou scénou (2026-11-29, 15:14–15:16):** 12 MP dvojice ze stejného místa:
- skip ON `20261129_151433.jpg`: 4 022 433 B, průměrná jasnost RGB 81/71/68
- skip OFF `20261129_151447.jpg`: 1 728 391 B, průměrná jasnost RGB 105/96/93

Vizuálně je skip ON výrazně tmavší a méně „vyhlazený“ (méně Samsung HDR/AI zpracování), skip OFF jasnější s vice detaily v distribuci jasu – přesně očekávaný efekt. Log potvrdil `DRAFT_RECOVERY save forced for ppSequenceId 2`. 50 MP i v této osvětlené scéně znovu uvízlo v `waitPendingRequest(AI_HIGHR ES_LLS)` a žádný soubor nevznikl → varianta 5 ani varianta 2 50 MP neopraví; je to mimo náš post-saving hook. Zařízení vráceno na 12 MP, master skip `1`.

**Finalizace (2026-11-29, 15:29–15:30):** varianta 5 už není kompilační flag, ale volitelná preference `pref_camera_aggressive_skip` (mirror do `Settings.Global` jako `s23enh_pref_camera_aggressive_skip`), výchozě **vypnutá**, s varováním v EN i CS strings. Varianta 2 (`SUPER_NIGHT`/`LL_HDR` vyřazeny) zůstává hlavní výchozí chování. Hook `hookDraftRecoverySave()` se nyní vždy instaluje, ale zasáhne jen když je skip ON **a** aggressive ON. Ověřeno na zařízení:
- aggressive **OFF** (`s23enh_pref_camera_aggressive_skip=0`): log jen `Post-processing chain skipped: LOCAL_TM/FACE_RESTORATION/BEAUTY/SELFIE_CORRECTION`, žádný DRAFT_RECOVERY, snímek `20261129_152941.jpg` normální cestou.
- aggressive **ON** (`=1`): `Aggressive skip: DRAFT_RECOVERY save for ppSequenceId 1`, stav `DRAFT->RECOVERY->COMPLETE`, snímek `20261129_153000.jpg`.

Poznámka: aapt2 odmítl apostrof v `Samsung's` v řetězci -> `Invalid unicode escape sequence`; opraveno jako `Samsung\'s`. Zařízení ponecháno na aggressive `0`, skip `1`, 12 MP; žádný reboot, žádný nový release.

## 18. My Files – shrnutí souborů přes LSPosed bridge do Samsung Notes (2026-11-29, 16:35–17:05)

**Otázka:** jde „Show file summaries" v My Files zprovoznit čistě přes LSPosed, bez patchování APK? **Odpověď: ano, klientská i AI část ano – ale jen přejímáním SCS identity z Notes.** Žádný dex patch už není potřeba.

### Co se ověřilo v DEXu (My Files 15.6.03.3)
- `mh/h.smali:1138–1158`: My Files volá `AiServices.getExtractor()` a staví `AppInfo` **jen** s `setRequestType(ONDEVICE)`. V celém dexu není žádný 64-hex api-key – cloud identita v My Files neexistuje.
- `AiServices.getExtractor()` je jen `new Extractor(ctx)` → snadno hookovatelné.
- `AppInfo$Builder` má výchozí `requestType=CLOUD`, My Files ho přepisuje na ONDEVICE.
- Brány: `SettingHome.shortSummaryOffCondition()` (Language Core), `ck/c#a()` (on-device capability `KeywordExtraction`), `hv.c#G()` (pref), `z5.u.m` (live-translation flag), `tl/a0.a()` spouští extrakci až při otevření souboru a jen když `wg.a.d(type)` vrátí true.
- `AuthHeader.generateHeaderMap()` dělá `package-name` z `context.getPackageName()`; ostatní hlavičky z `AppInfo`.

### Notes jako zdroj identity
- `SCSTools.makeAppInfo(RequestType, boolean)` v `classes10.dex` (`notes-dec/.../SCSTools.smali:758–899`) vrací plně postavený `AppInfo` s apiKey, signingKey, appId, accessToken, serverUrl a accountType z vlastního SA SDK stacku (`RequestToSamsungAccountManager.getAccessToken()`).
- Hook `makeAppInfo` zachytí výsledek pro `CLOUD`, serializuje pole do `Settings.Global["s23enh_notes_scs_appinfo"]`. Notes má `WRITE_SECURE_SETTINGS` granted, takže zápis prosedl.
- Na zařízení zachyceno: `appId=n9s985jz7n`, `accountType=B2C`, `serverUrl=eu-auth2.samsungosp.com`, živý token. Notes cloudové shrnutí zároveň prošlo `scs.Scs/ScsLanguageStream`.

### PRÁVĚ SLOUPENEC: CLOUD EXTRACTION neprojde
- Po přepsání `AppInfo` na Notes CLOUD identitu a `package-name=com.samsung.android.app.notes` SCS konečně přijal autentizaci (žádné 2603/2602/2200), ale odpověděl:
  ```
  errorCode: 1025, errorMessage: Invalid request data: Client requested unsupported service-params
  service type: EXTRACTION, category: MYFILES_KEYWORD_EXTRACTION
  ```
- Notes credentials jsou tedy oprávněné pro **SUMMARIZATION**, nikoli pro **EXTRACTION**. Původní patch `getSummarizer()` byl pro My Files irelevantní – My Files nevolá Summarizer – ale po tomto zjištění je právě Summarizer tou správnou branou.

### Fungující řešení
`HookEntry` nyní hookuje oba balíčky:
- **Notes:** `SCSTools.makeAppInfo` → capture identity do `Settings.Global`.
- **My Files:** `AppInfo.Builder.build` → doplní Notes identitu + `CLOUD`; `AuthHeader.generateHeaderMap` → `package-name=Notes`; `SettingHome.shortSummaryOffCondition`, `ck.c#a`, `hv.c#G` a `z5.u.m` → bypass Language Core; `wg.a#d` → true, aby i `.txt` spustil extrakci; `Extractor.extract` → delegace na `Summarizer.summarize(..., MORE_BRIEFLY, ARTICLE, ...)`; `ck.a#a` → zabalí plain text do `{"overview":..., "keywords":[...]}` (alespoň 3 slova, jinak `INVALID_RESULT`).

Log z posledního úspěšného běhu (17:02):
```
S23Enhancer: My Files extraction delegated to Summarizer (SUMMARIZATION)
SIS@ScsSingleModalRequestExecutor: service type: SUMMARIZATION, caller package: com.samsung.android.app.notes
BriefExtractor: Task completed successfully
S23Enhancer: Wrapped Summarizer content into My Files brief JSON (3 keywords)
SecMediaFilesUpdateUtils: updateBriefToSearchTable()] mediaId : 73124, summary : ..., keyword : ...
```
→ kompletní cesta od otevření souboru po zápis do search tabulky funguje.

### Provozní limity a rizika
- Notes i My Files musí být v **scope modulu**; scope byl přidán přímo do `/data/adb/lspd/config/modules_config.db`, následoval `kill lspd` + `daemon --force` + `setprop ctl.restart zygote` (soft reboot, ne plný reboot).
- `onPackageReady` běží před `Application.onCreate`, takže se instalace hooků přesouvá do `Application.onCreate` – jinak se preference přečetla jako vypnutá.
- Token expiruje; obnoví se jen když v Notes znovu spustíte cloudové shrnutí.
- **Token je v `Settings.Global` čitelný pro každou aplikaci** – experimentální, ne pro produkci.
- Hook je za preferencí `pref_myfiles_cloud_summary` (výchozí OFF, varování v EN/CS).
- `Summarizer` vrací jiný text než původní `MYFILES_KEYWORD_EXTRACTION`; výsledek je funkční shrnutí, ne Samsung „overview + keywords" ve stejné kvalitě.

### Pokus o refresh tokenu přímo v My Files (2026-11-29, 17:44–17:53) – NEFUNGUJE, vráceno zpět
Otázka: šlo by se obejít bez Notes a nechat My Files obnovit token samo? My Files má SA SDK (`im/e#d`, `zi/b`, `zi/a#onReceiveAccessToken`, Bundle klíč `access_token`), takže token technicky získá – ale **nelze ho použít**:
- Podstrčení cizího `package-name` v `ISAService.registerCallback` → `SamsungAccount: registerCallback - packageName is invalid`.
- Ponechání vlastního balíčku + Notes appId → `callback is null`, `requestAccessToken -> false` (dynamicský `Proxy` neníBinder; `zi/a` je skutečný `ISACallback$Stub`, takže po přepisu na `zi/e.a` a hooku `ISAService$Stub$Proxy#registerCallback` token přece jen přišel).
- Token byl ale pro My Files (`Package = app.myfiles`), nikoli pro Notes. Po použití s Notes apiKey/signingKey/appId a `package-name=Notes` SCS odpověděl `401 / 2200 Failed to validate Samsung Account`.
- My Files navíc nemá `WRITE_SECURE_SETTINGS`, takže token nelze zapsat do `Settings.Global` (`Permission denial`) – musel by zůstat v paměti procesu, což po restartu aplikace ztratí výhodu.
Závěr: refresh „ve Files" by vyžadoval falšovat identitu volajícího přímo v Samsung Account službě (hook system_server), což je výrazně hlubší a křehčí než hook do Notes. Experimentální SA hooky byly z kódu odstraněny; ověřená cesta přes Notes (`Captured Notes SCS cloud identity` → `delegated to Summarizer` → `updateBriefToSearchTable`) byla po návratu znovu potvrzena v 17:53.

**Pokračování 18:11–18:18:** zkusil jsem token My Files spárovat s vlastním appId (`kpvpbospnn`/`gc4z299bi4`) a ponechat `package-name=Notes` (api-key je registrovaný pro Notes). SCS odpověděl `403 / 2201 Invalid authentication parameter` – tedy ani kombinace „vlastní token + vlastní appId + cizí package" neprojde. Token z My Files je tedy nepoužitelný bez server-side bypassu. Experiment byl znovu odstraněn a stabilní cesta přes Notes znovu ověřena v 18:18 (`updateBriefToSearchTable()` pro `summary_test2.txt` s reálným shrnutím).

**Hook Samsung Account (18:30–18:33) – NEFUNGUJE:** našel jsem přesné místo kontroly v `SamsungAccount.apk` (`com/samsung/android/samsungaccount/authentication/aidl/AIDLInterfaceBinder.smali:1240`, volá `CallingPackageUtil.a(Context,String)` a při false loguje `packageName is invalid`). Přidal jsem `com.osp.app.signin` do scope a hook `CallingPackageUtil#a` → true pro Notes balíček. Kontrola skutečně zmizela a `registerCallback` prošel, **ale SA služba dál vydávala token s `Package = app.myfiles`** – identitu odvozuje z volajícího UIDu, ne z řetězce parametru. Takže ani tento hook nevyrobí Notes-bound token z My Files. Experiment (hook i refresh v My Files) byl odstraněn; ve scope zůstal jen neškodný záznam pro `com.osp.app.signin`. Stabilní cesta přes Notes zůstává jediná funkční.

**Pokračování 18:41:** zkusil jsem v SamsungAccount hooknout i `CallingPackageUtil.c(Context)` (který rovněž volá `Binder.getCallingUid()` a vrací balíčky pro UID) a vracet `{"com.samsung.android.app.notes"}`. Hook se **vůbec nevyvolal** a token zůstal `Package = app.myfiles` – takže i když `a()` projde, token se váže k UIDu na jiném místě (pravděpodobně v registration/AccessTokenRunnable vrstvě, nikoli přes `c()`). Globální hook `Binder.getCallingUid()` by byl příliš invazivní. Experiment znovu odstraněn; stabilní verze obnovena.

**Důležitá oprava 18:48:** v SA AIDL cestě **není žádná kontrola podpisu volajícího**. Jediná brána je `CallingPackageUtil.a()` (UID ↔ předaný balíček) a `ClientIdManager.b()` jen čte metadata `b2b.CLIENT_ID` z předaného balíčku. Hook `ISAService$Stub$Proxy#registerCallback` se skutečně spustil (`SA registerCallback hit, args=4`) a token byl zachycen, ale SA pořád logoval `Package = app.myfiles` – takže se balíček pro token neodvozuje z argumentu registerCallback, ale z UIDu volajícího na jiném místě. „Vypnout kontrolu podpisu" tedy není ten správný pákový bod; ani helper s cizím package by bez falšování UIDu nedostal Notes token. Stabilní verze obnovena.

## 19. Varianta A – automatický refresh tokenu přes Notes (2026-11-29, 18:55–19:04)
Implementováno a otestováno:
- `NotesMyFilesBridge.installNotes()` hookuje `MemoListActivity#onCreate` **i `#onResume`** (studený start vs. běžící aktivita) a na intent s extra `s23enh_refresh_token` zavolá `SCSTools.makeAppInfo(CLOUD, false)`, uloží výsledek (včetně `Settings.Global["s23enh_notes_scs_appinfo_at"]`) a okamžitě `finish()` aktivitu. `sNotesRefreshHandled` brání dvojímu refreshi.
- `maybeRefreshToken()` v My Files kontroluje stáří tokenu (30 min) a při starém/missing tokenu spustí Notes skrytým intentem (`FLAG_ACTIVITY_NEW_TASK | NO_ANIMATION`); volá se jednou při instalaci hooků a znovu z `Extractor.extract()` (poprvé může být background start zablokován).
- **Výsledek:** při běžícím/inicializovaném Notes se token obnovil (`main-thread refresh -> OK`, nový timestamp `1795975387910`), focus zůstal v My Files (aktivita se zavřela). Následné shrnutí `summary_test4.txt` proběhlo: `delegated to Summarizer` → `Task completed successfully` → `updateBriefToSearchTable()` s reálným textem.
- **Limita:** studeně spuštěný Notes (po `am force-stop`) `makeAppInfo` vrací `null`, protože `TokenManager.requestAuthInfo()` selhává; přímé `RequestToSamsungAccountManager.getAccessToken()` je také prázdné. Refresh tedy funguje jen když byl Notes už dříve použit. Při expiraci po dlouhé nečinnosti může být první pokus neúspěšný a uživatel musí jednou spustit cloudové shrnutí v Notes.
- Preference zůstala `s23enh_pref_myfiles_cloud_summary=1`, aby bylo chování na zařízení aktivní; v UI je výchozí OFF s varováním.

## 20. Notification Highlights – shrnutí a prioritizace (2026-11-29, 19:25–19:35)
- Přidány dva nové toggles v `MainActivity`: `pref_noti_highlights_summary` a `pref_noti_priority` (výchozí OFF, varování EN/CS), zařazené do `ALL_KEYS` a `defaultFor()`.
- Nová třída `NotificationSummaryBridge.java` se instaluje výhradně z `onSystemServerStarting` (větev `onPackageReady("android")` měla špatný classloader a byla odstraněna). Preference se kontrolují **až při volání hooku** (lazy), protože při startu system_server ještě nejsou načtené.
- SCS SDK třídy (`AppInfo$Builder`, `AuthHeader`) nejsou v booot classloaderu system_server. Řešení: hook konstruktoru `com.android.server.notification.sec.summarize.NotiSummarizer`; z jeho pole `mScsAiAppInfo` se vezme skutečný ClassLoader, přes něj se postaví nový `AppInfo` s Notes identitou a `RequestType.CLOUD`, uloží se zpět do pole a jednou se hookne `AuthHeader.generateHeaderMap` na `package-name=Notes`. `NotiSummarizer.detect()` zároveň volá `maybeRefreshToken()` ze Varianty A.
- Prioritizace: hook `PriorityNotiScenarioManager.shouldSkip() → false` a `checkAddScenario() → true`, gated příslušnou preferencí.
- Ověřeno na zařízení po soft rebootu:
  ```
  Installing notification bridge (lazy preference checks)
  Hooked NotiSummarizer constructors for notification summaries
  Forced PriorityNotiScenarioManager to process notifications
  ```
- Pokus o vyvolání shrnutí přes `cmd notification post -S bigtext ...` nespustil Samsungovu sumarizační cestu (žádné `NotiSummaryManager` logy), takže **end-to-end průchod přes SCS zatím neověřen**. Hooky jsou ale nainstalované a gated.
- Obě nové preference ponechány na `0` (výchozí vypnuté) kvůli neověřenému runtime chování; uživatel je může zapnout v aplikaci.

## 21. Bixby backend (2026-11-29, 19:45–20:06) – POC, NEFUNKČNÍ
- Nová třída `BixbySummaryBridge.java`: hook do `com.samsung.android.bixby.agent` (přidán do scope), `rs/l#c` → zachycení instance interního SDK (`sdk.a`), hook konstruktoru `ConversationMessagesPageResultData` → zachycení `messages`, `BixbyApplication#onCreate` → `ContentObserver` na `Settings.Global["s23enh_bixby_request"]`. Odeslání přes `TextRequest` + `sdk.a.A()`, výsledek zpět do `Settings.Global["s23enh_bixby_result"]`.
- Konzumentská strana: `requestAndWait()` zapíše požadavek a čeká na výsledek; My Files v `Extractor.extract()` může při zapnuté preferenci vrátit hotový `Task` z `TaskCompletionSource` s `Result(Bundle{"content": ...})` – tedy **bez SCS/Notes**.
- Přidán toggle `pref_bixby_summary` (výchozí OFF, varování EN/CS).
- Ověření na zařízení: hooky se nainstalovaly (`Hooked Bixby SDK provider rs.l#c`, `Hooked Bixby ConversationMessagesPageResultData`, `Hooked Bixby Application#onCreate`, `Bixby request observer registered`), požadavek se odeslal a Bixby odpověděl – ale:
  ```
  BixbyConversationLogger: # UnsupportedVivResponse
  ```
  i na prosté „hello". Hook `ConversationMessagesPageResultData` se nevyvolal, takže se žádný text nepodařilo zachytit; `s23enh_bixby_result` obsahoval prázdný text.
- Závěr: plumbing (požadavek → Bixby → kanál výsledku) funguje, ale **Bixby neposkytuje použitelnou odpověď pro libovolný text**. Je nutné najít podporovaný utterance/capsule nebo jiný zdroj odpovědi (např. `BixbyResultStream`/`VivResponse` třídy). Ponecháno jako POC s vypnutým toggle; Bixby agent vrácen do původně disabled stavu.

### Opravy nálezů 1–6 (2026-11-29, 22:00–22:08)
- `LocalSummaryProvider.call()` nově volá `callerAllowed()` – povolen je jen `system_server` (UID 1000), vlastní UID a UID balíčku `com.sec.android.app.myfiles`; ostatní dostanou `ok=false, error=caller not allowed`. Ověřeno z adb shell (UID 2000): `Bundle[{ok=false, error=caller not allowed}]`. My Files shrnutí po whitelistu stále funguje (`Local summary produced`, `served by local`, `updateBriefToSearchTable` pro `audit_fix.txt`).
- `summarizeAi()` sleduje `RES_OK`; při selhání vrací `null` a hook padne zpět na Samsung, místo aby uložil error string.
- `MainActivity` registroval `OnBackPressedCallback`; hardwarový Back z otevřené složky vrací na root (ověřeno screenshotem).
- `ALL_STRING_KEYS` rozšířen o `AiApiClient.KEY_*` – import zálohy už AI klíče/prompt neodmítne.
- Bixby položka přejmenována na „Bixby (unavailable)" a při výběru zobrazí toast + vrátí předchozí backend.
- `build.gradle.kts`: `ndk { abiFilters += listOf("arm64-v8a") }` – APK z 145,6 MB na **34,9 MB** (přibyly jen arm64 knihovny MediaPipe).
- Build + 7 testů prošly, APK nainstalováno, backend ponechán `local`.

### Optional nálezy 7–12 vyřešeny (2026-11-29, 22:10–22:15)
- Odstraněn diagnostický log `Backend check` z `NotesMyFilesBridge`.
- Javadoc přesunut z `appContext()` na `systemContext()` v `HookEntry`.
- Smazán mrtvý kód: `LocalSummaryProvider.METHOD_AI_STATUS` + jeho větev v `call()`, `BixbySummaryBridge.PREF_USE_BIXBY`.
- `AiApiClient.geminiBody()` – `systemInstruction` už nepoužívá `role: "user"` (pole `role` vynecháno).
- AI API preferenční řádky přesunuty z `MainActivity` do nové `ui/AiApiSettings.java`; MainActivity klesla na 2 147 řádků. `HookEntry` (2 223 řádků) zůstává – rozdělení hook hubu je samostatný rizikový refactor, ne auditní oprava (zdůvodněné odložení).
- Nové jednotkové testy v `ModuleLogicTest`: `testSummaryBackendValues` (4 backendy) a `testAiApiKeysSurviveImportValidation` (AI klíče projdou whitelistem, neznámý klíč selže). Celkem 9 testů, build prošel, APK nainstalováno, UI složka AI API ověřena.

## 37. Wireless ADB přes VPN + sdílení APK z detailu aplikace (2026-11-30, 11:30–12:15)
### Wireless ADB bez Wi-Fi
- Z AOSP/Samsung frameworku: `WirelessDebuggingEnabler.onSwitchToggled()` a `WirelessDebuggingPreferenceController.onPreferenceChange()` odmítají zapnutí bez `isWifiConnected()`; `AdbDebuggingManager$AdbDebuggingHandler$mBroadcastReceiver.onReceive()` vypíná `adb_wifi_enabled` při `WIFI_STATE_CHANGED`/`NETWORK_STATE_CHANGED`; `getCurrentWifiApInfo()` vrací null bez Wi-Fi a `verifyWifiNetwork()` odmítá neznámý BSSID.
- Nová třída `AdbVpnHook` (instalovaná z `HookEntry.onSystemServerStarting`) hookuje přesně tyto tři body, pokud je `s23enh_pref_adb_vpn=1`: potlačí Wi-Fi broadcasty, vrátí syntetickou `AdbConnectionInfo("VPN","VPN")` a `verifyWifiNetwork → true`. Preference je v sekci Systém (default OFF). **Účinné až po restartu system_serveru** – reboot nebyl proveden.
- Druhá (okamžitá) možnost: řádek *Enable ADB on TCP 5555 now* → `setprop service.adb.tcp.port 5555; setprop ctl.restart adbd` přes root `su`, fallback na typovanou metodu AIDL `IGrantService.configureAdbTcp(boolean)` ve Shizuku user service. Po spuštění se je třeba znovu připojit na VPN IP:5555. Na zařízení jsem tuto akci nevyvolal, aby se nepřerušilo aktuální ADB spojení.
- Původní nastavení `adb_enabled` / `adb_wifi_enabled` z dlaždic zůstává.

### Sdílení APK z detailu aplikace (opraveno podle zadání)
- Původně jsem udělal picker v aplikaci – **smazáno** (`ApkShareActivity`, dynamický shortcut, řádek v nastavení). Správně má být tlačítko v **nastavení → podrobnosti aplikace**.
- Rozbor `SecSettings.apk` (118 MB, 4 DEX): detail aplikace je `com.android.settings.applications.appinfo.AppInfoDashboardFragment` (pole `mPackageName`, metoda `onCreatePreferences(Bundle,String)`), preference třídy `androidx.preference.Preference` / `PreferenceScreen`.
- Nová třída `AppInfoShareHook`: hook `onCreatePreferences` přidá na konec obrazovky `Preference` s klíčem `s23enh_share_apk` a titulkem z našich resources (`createPackageContext`). Kliknutí zavolá `LocalSummaryProvider.call("share_apk")` → provider zkopíruje `sourceDir` (+ `splitSourceDirs`) vybrané aplikace do vlastního cache a vrátí `content://com.s23.enhancements.fileprovider/shared_apks/...` URI přes `androidx.core.content.FileProvider`; hook pak spustí ACTION_SEND / SEND_MULTIPLE s `FLAG_GRANT_READ_URI_PERMISSION`.
- Provider kvůli tomu povoluje volajícího `com.android.settings`; manifest obsahuje FileProvider + `res/xml/file_paths.xml`.
- Dvě chyby při implementaci: (1) Samsung R8 přejmenoval `Preference$OnPreferenceClickListener` na `Preference$a` – listener se teď hledá dynamicky podle signatury `boolean onPreferenceClick(Preference)`; (2) `cl.loadClass("androidx.preference.Preference")` načetl **naši** SESL třídu místo Settings verze – opraveno použitím `screen.getClass().getClassLoader()`.
- **Umístění upraveno podle připomínky**: Open/Uninstall/Archive/Force stop nejsou seznam preferencí, ale spodní `BottomNavigationView` (`com.google.android.material.bottomnavigation.BottomNavigationView`). Původní řádek na konci seznamu jsem nechal jen jako skrytý fallback. Hlavní řešení vkládá položku `Share APK` přímo do menu lišty jako index 1 → pořadí **Open | Share APK | Uninstall | Force stop**. Bylo třeba: číst pole `menu` (ne `getMenu()`), vložit do `mItems` na index 1, nastavit `setShowAsAction(ALWAYS)` (jinak se položka duplikovala v „More"), zvýšit `mMaxItemCount`/`collapsedMaxItemCount` na menuView a zavolat `update()`.
- Ověřeno na zařízení: po `am force-stop com.android.settings` a otevření detailu aplikace se v liště zobrazí `Open | Share APK | Uninstall | Force stop`, žádné „More". Kliknutí na Share APK → `Prepared 1 APK URI(s) for com.s23.enhancements` → chooser s `com.s23.enhancements_0.apk` (Quick Share, WhatsApp, Total Commander, Gmail…).
- Připojení přes `<vpn-ip>:5555` funguje – okamžitá varianta ADB přes TCP port 5555 je tím ověřená.
- **Launcher (po screenshotu uživatele)**: Samsung Home (TouchWizHome_2017 18.0.07.53, HoneySpace) má kontextovou nabídku přes `com.honeyspace.ui.common.quickoption.GlobalOptionView` se spodní řadou `global_option_item` (Select/Remove/Uninstall/Widgets). `LauncherShareHook` hookuje metodu `updateGlobalOptionLayoutSize()` (spouští se až po inicializaci všech akcí), získá pole `globalOptionContainer`, zjistí název aplikace z `quickoption_title_text`, vyhledá balíček podle labelu a přidá položku přes `QuickOptionPopup.inflateAndAdd(R.layout.global_option_item, container)` – tím má identický styling jako ostatní. Přepsání `initializeGlobalOption` vedlo k tomu, že se ostatní tlačítka ztratila, proto byl hook přesunut na `updateGlobalOptionLayoutSize()`.
- Ověřeno na zařízení (Vivaldi): v popupu je `Vivaldi / New tab / New private tab / Scan QR code / Select / Remove / Uninstall / Widgets / Share APK`. Funkční kliknutí nebylo ověřeno, protože se mezitím zařízení odpojilo z ADB (port 5555 i ostatní známé porty přestaly odpovídat). Implementace používá provider `share_apk`, který je v detailu aplikace ověřený.
- Build + 11 testů + lint prošly.

## 42. README – čitelnost funkcí (2026-12-04)
- Původní jedna obrovská tabulka `Feature | Preference Keys` rozdělena na šest srozumitelných sekcí s ikonami: Camera, Display & Lock Screen, Status Bar, Notifications & Summaries, System & Security, ADB/Tiles/Sharing. Každý řádek = lidský popis + klíče v `monospace` pro automation.
- Doplněny chybějící funkce: App Lock, PD bypass, Samsung Wallet CSC, černé pozadí v jedné ruce, výška stavové lišty, restart všech hookovaných aplikací.
- Instalační scope rozepsán do tabulky skupin; poznámka o rebootu rozlišuje system_server hook (VPN ADB) a živou výšku lišty / okamžitou TCP 5555 akci.

## 41. Oprava dvou Required nálezů z re-analýzy (2026-12-04)
- `GrantService`: každá AIDL metoda (`grantPermissions`, `configureAdbTcp`, `restartPatchedApps`) teď volá `callerAllowed()`, která porovnává `Binder.getCallingUid()` s UID balíčku `com.s23.enhancements` (přes `ActivityThread.getSystemContext()` → `PackageManager.getPackagesForUid`). Přímé volání v procesu aplikace je také povoleno. Cizí volající dostane `-1` a log `Blocked AIDL caller uid=…`. Poznámka: Shizuku user service běží jako shell/root, ale Binder forwarding by měl nést UID volající aplikace (podle Shizuku-API issue #8); pokud by v nějakém prostředí nesl UID shellu, Shizuku fallback by se zablokoval – primární root cesta zůstává funkční.
- `PdBypassReceiver`: nebezpečná akce `PD_BYPASS_DISABLE` přesunuta do nového `PdBypassDisableReceiver`, který má v manifestu `android:permission="com.s23.enhancements.permission.PD_BYPASS_CONTROL"` (nová `signature` permission + `uses-permission`). PendingIntent v notifikaci cílí na nový receiver;vlastní signature aplikace ji opravňuje. Původní `PdBypassReceiver` už zpracovává jen `PD_BYPASS_STATE` (spoofnutí maximálně ovlivní notifikaci/tile). Přidán keep rule v proguard.
- Ověřeno: `dumpsys package` ukazuje `prot=signature` a `granted=true`; broadcast `am broadcast -a com.s23.enhancements.PD_BYPASS_DISABLE` z adb shell se zablokoval (žádný log z aplikace). Build + 19 testů + lint prošly, APK nainstalováno.

## 40. Re-analýza projektu po v3.7 (2026-12-04)
Stav: HEAD `a7a9e42 chore(release): 3.7`, pracovní strom čistý kromě NOTES.md. 42 Java souborů, **14 772 řádků** (největší: MainActivity 2744, HookEntry 2211, SystemUiHooks 1587, RecentsMenuHooks 890, NotesMyFilesBridge 598, AppUpdater 493, AppInfoShareHook 485, StatusBarActions 483, LocalSummaryProvider 478, AppLockHook 380). Build + 19 JVM testů + lintRelease prošly.

### Nové funkce od minulé analýzy (v3.5–3.7)
- v3.5: Samsung Wallet CSC spoof (`SamsungWalletCscHook`, regiony EUX/CZ, DE, GB, FR, XAA/US), share APK z detailu aplikace a launcheru, Wireless ADB bez Wi-Fi, status bar height, Bixby POC odstraněn (`BixbySummaryBridge` je jen `completedTask()` + mazání starých klíčů).
- v3.6: App Lock (`AppLockHook`/`AppLockPolicy`/`AppLockActivity`, BiometricPrompt, nonce přes explicitní broadcast do SystemUI, re-lock mód until screen off / on leave), černé pozadí v jedné ruce (`OneHandedModeHook`), „restartovat všechny hookované appky" (`PatchedAppRestarter` + `IGrantService.restartPatchedApps`).
- v3.7: PD Charging Bypass (`PdBypassHook`/`Policy`/`Controller`/`Receiver`/tile), globální `Settings.System.pass_through`, notifikace s akcí „Turn off".

### Nálezy (podle závažnosti)
**Required**
1. `GrantService` AIDL metody (`grantPermissions`, `configureAdbTcp`, `restartPatchedApps`) **nekontrolují `Binder.getCallingUid()`**. Shizuku user service může bindnout libovolná aplikace s Shizuku oprávněním; ta pak může udělit WRITE_SECURE_SETTINGS našemu balíčku, přepnout adbd na 5555 nebo `am force-stop` libovolného balíčku (validace názvu existuje, ale neomezení na náš scope). Oprava: na začátku každé metody `if (Binder.getCallingUid() != Process.myUid()) return -1;` (u Shizuku volání přichází s UID volající aplikace).
2. `PdBypassReceiver` je v manifestu `exported="true"` bez permission. Kdokoliv může poslat `com.s23.enhancements.PD_BYPASS_DISABLE` a vypnout bypass, nebo spoofnout `PD_BYPASS_STATE` a ovládat notifikaci/tile. Oprava: deklarovat signature-level permission a dát ji na receiver (PendingIntent z naší aplikace ji splní), případně validovat `getCallingPackage` přes `PendingIntent` extra.

**Optional**
3. `com.osp.app.signin` je v `scope.list` i v `arrays.xml`, ale `HookEntry` pro něj nemá žádný hook – modul se zbytečně injektuje do Samsung Accountu (větší attack surface, overhead). Odebrat ze scope.
4. `com.sec.android.app.camera:QrTileService` dostává kompletní camera hooky (vidět v logu zařízení). `HookEntry` filtruje sekundární procesy jen pro SystemUI. Doporučení: obecný filtr sekundárních procesů (`mProcessName != null && !pkg.equals(mProcessName)` → přeskočit hooky) albo explicitně pro camera.
5. `README.md` feature tabulka neobsahuje App Lock, PD Bypass, Samsung Wallet CSC, One-handed black background ani status bar height; architektura neuvádí nové hooky. Dokumentační drift.
6. `proguard-rules.pro` má keep jen pro část nových tříd (`AppLockHook`, `PdBypassHook`, `OneHandedModeHook`, …), chybí např. `SamsungWalletCscHook`, `AdbVpnHook`, `StatusBarHeightHook`, `AppInfoShareHook`, `LauncherShareHook`, `NotesMyFilesBridge`, `NotificationSummaryBridge`, `LocalSummaryProvider`. R8 je zatím zachová jako reachable z `HookEntry`, ale explicitní keep je bezpečnější.
7. `AppLockHook.isForegroundTask()` Reflexe na `isVisible`/`isFocused` může na Samsung buildu selhat → fallback `true` (může vést k častějším promptům). Nejde o chybu, ale o místo, kde se project spoléhá na AOSP pole.
8. `PdBypassHook` záměrně opětovně zapisuje `pass_through=1` při změně (cooldown 500 ms) – pokud systém hodnotu aktivně resetuje, vznikne „přetahování". Známé riziko, ne chyba.

**Pozitivní zjištění**
- Samsung Account token není přímo dostupný (provider kontroluje signaturu volajícího proti serveru) – modul ho správně získává přes hook v Notes a drží v paměti provideru s allowlistou.
- App Lock unlock broadcast má `setPackage("com.android.systemui")`, jednorázový nonce a 1,5 s debounce; nastavení je chráněno BiometricPromptem.
- `PatchedAppRestarter.buildRootShellScript()` i AIDL varianta validují názvy balíčků a vylučují `system`, `android`, `phone`, self.
- `BixbySummaryBridge` už neposílá uživatelský text do `Settings.Global` – původní POC vyčištěn.
- Status bar height funguje za běhu přes `SystemBarUtils` + `refreshStatusBarHeight()`; v system_server je hook pro insets po rebootu.

## 39. Podrobný rozbor Samsung Account (2026-12-04)
### Samotná aplikace (zařízení)
- Balíček `com.osp.app.signin`, verze **15.7.01.4** (versionCode 1570104100), UID 10126, APK `/system/priv-app/SamsungAccount/SamsungAccount.apk` (48,8 MB, 3 DEX). Na účtu je `com.osp.app.signin` typ účtu `teres4n@email.cz` a B2B authenticator (`B2bAuthenticatorService`, výchozí `enabled` podle resource).
- Úložiště tokenů: Room DB `com.samsung.android.samsungaccount.authentication.data.accesstoken.AccessTokenDataBase` + `AccessTokenDao` + entita `AccessTokenData` s poli `clientId`, `accessToken`, `accessTokenExpiresIn`, `accessTokenIssueTime`, `refreshToken`, `refreshTokenExpiresIn`, `scope`. Migrace přes `AccessTokenMigration`.
- API povrch (z manifestu / DEX):
  - `OspAuthenticationService` a `B2bAuthenticatorService` – standardní `android.accounts.AccountAuthenticator`, exportované.
  - `AccountManagerProvider`, autorita `com.samsung.android.samsungaccount.accountmanagerprovider`, chráněná permission `com.samsung.android.samsungaccount.permission.ACCOUNT_MANAGER` (v manifestu `protectionLevel=normal`, ale uvnitř `call()` dělá `SignatureCheckUtil.b()` / `B2bSignatureCheckUtil.a()` podle `getCallingPackage()` a accountType – takže pro cizí balíček bez registrované signatury vrací `result_code=1` a hlášku „The signature of this application is not registered with the server."). Provider má metody přes `AccountMethodExecutorFactory` / `B2cAccountMethodExecutor` / `B2bAccountMethodExecutor`.
  - `OpenContentProvider` (`com.msc.openprovider.openContentProvider`) s read permission `com.msc.openprovider.OpenContentProvider.READ_CONTENT`; `OspContentProvider` (`com.osp.contentprovider.ospcontentprovider`) s `com.osp.contentprovider.OSPContentProvider.READ_CONTENT`, `exported=false`.
  - `SemsAidlService`, `SupportPassManagerService`, `SignatureCheckProvider`, `SamsungPasskeyProvider` (ten chráněný `SAMSUNG_PASSKEY`).
- Závěr: **přímé čtení tokenu z naší aplikace není možné** – AccountManagerProvider i OSP provider kontrolují signaturu volajícího proti seznamu z serveru. Proto modul token získává nepřímo přes hookovaný proces Samsung Notes, který je Samsung-signed a má oprávnění.

### Tok identity v našem modulu
1. **Zachycení v Notes** (`NotesMyFilesBridge.installNotes()`): hook `com.samsung.android.support.senl.nt.base.common.ai.scs.SCSTools.makeAppInfo(RequestType, boolean)`. Pouze pokud výsledek má `RequestType == CLOUD` a neprázdný `getAccessToken()`, skeleton reflection přečte `apiKey`, `signingKey`, `appId`, `accessToken`, `userId`, `serverUrl`, `accountType`, `streaming` a uloží JSON přes `storeIdentity()` do provideru. Nikdy se neloguje hodnota tokenu, jen appId/accountType.
2. **Úložiště** (`LocalSummaryProvider`): pole `mScsJson` / `mScsAt` v paměti procesu aplikace; metody `put_scs` / `get_scs`. `callerAllowed()` povoluje `system_server`, vlastní UID, My Files, Notes, Bixby agenta, Settings (a launcher jen pro `share_apk`). Starý řádek `s23enh_notes_scs_appinfo` v `Settings.Global` se při zápisu i čtení maže (byl world-readable).
3. **Obnovení** (`maybeRefreshToken()`): My Files kontroluje, zda je identity null nebo starší 30 min, a zda proces Notes běží (`getRunningAppProcesses()` obsahuje `com.samsung.android.app.notes`) – nikdy ho nespouští. Pak pošle broadcast `com.s23.enhancements.REFRESH_SCS` s `setPackage("com.samsung.android.app.notes")`. Notes má v `MemoApplication.onCreate` registrovaný receiver (API 33+ `RECEIVER_NOT_EXPORTED`) a zavolá `refreshTokenInNotes()`: znovu `makeAppInfo(CLOUD,false)`, případně fallback přes `RequestToSamsungAccountManager.Companion.getAccessToken()` + `getApiServerUrl()`. Výsledek aktualizuje `accessToken`/`serverUrl` v provideru.
4. **Použití**: v My Files hook `AppInfo$Builder#build` nastaví všechny pole z JSON, vynutí `RequestType.CLOUD`, accountType default `B2B`; v `NotificationSummaryBridge` default `B2C`. `AuthHeader.generateHeaderMap` přepíše `package-name` na Notes. Protože Notes credentials mají oprávnění pro `SUMMARIZATION` ne `EXTRACTION` (server 1025), `Extractor.extract()` se deleguje na `Summarizer.summarize(..., MORE_BRIEFLY, ARTICLE)` a výsledek se zabalí do hotového SCS `Task`.
5. **Selhání**: token expiruje, Notes neběží → refresh se neprovede; SCS ONDEVICE bez credentials → 2603/2602/2200; EXTRACTION s Notes identity → 1025; provider process zabit → paměť ztracena, dokud Notes znovu nezavolá makeAppInfo.

### Bezpečnostní zhodnocení
- Token je v paměti našeho procesu, ne v souboru ani v `Settings.Global`; allowlist provideru omezuje čtení. Je to výrazně lepší než původní stav, ale stále jde o živý credenciál sdílený mezi procesy – při kompromitaci Notes/My Files/Settings ho lze přečíst přes `get_scs`.
- `put_scs` přijímá libovolný JSON od povolených volajících (není ověřena signatura tokenu ani čas vydání), takže špatně hookovaná aplikace by mohla identity přepsat. Provozně to ale vyžaduje LSPosed hook v jedné z těchto aplikací.
- Refresh broadcast je `RECEIVER_NOT_EXPORTED` a `setPackage`, takže ho nemůže poslat cizí aplikace.

## 38. Výška stavové lišty + oprava sdílení APK (2026-12-01)
- Uživatel hlásil `APK prepare failed` v launcheru; mezitím si to sám opravil v `AppInfoShareHook.share()` přesunem přípravy APK na background vlákno (`s23enh-apk-share`) a `Handler` pro UI – vidět v pracovním stromě. Moji rozpracovanou `ShareApkActivity` jsem zrušil, aby se nezdvojovalo řešení.
- Nová preference `pref_sb_height_dp` (int, default -1 = systémová) v sekci *Notifications & status bar*, dialog `OneUiDialog.showSlider` 16–64 dp, summary se synchronizuje v `syncStatusBarSummaries()`, ukládání mirroruje do `s23enh_pref_sb_height_dp` a označuje restart SystemUI.
- `StatusBarHeightHook` (instalován v `onPackageReady` pro `com.android.systemui`) hookuje `Resources.getDimensionPixelSize(int)` a pokud id odpovídá `status_bar_height` z `android` nebo `com.android.systemui`, vrátí `dp * density`. Hook se aktivuje jen když je preference > 0.
- **Experimentální**: WMS pořád počítá insets z původní framework dimensze, takže se může překrývat obsah – přesně jak popisuje NXP vlákno. Je nutné ověřit na zařízení a případně doplnit i override pro insets.
- **Runtime ověřeno** po připojení na `<vpn-ip>:5555`: po `su -c killall com.android.systemui` se v logu objevilo `Hooked Resources.getDimensionPixelSize for status bar height`; po `settings put global s23enh_pref_sb_height_dp 40` a restartu SystemUI se výška aplikovala (`status_bar_height override: 40dp -> 150px`, logovaná jen jednou). Hodnota byla vrácena na `-1` a SystemUI restartován – override se už neobjevil.
- Logování bylo omezeno na změnu hodnoty (jinak se hook volal desítkykrát za vteřinu).
- **Uživatel hlásí, že vizuálně změna není vidět.** Pravděpodobně Samsung nežene výšku view z `getDimensionPixelSize(status_bar_height)`, ale z vlastního layoutu. Doplnil jsem proto přímý zásah do `com.android.systemui.statusbar.window.StatusBarWindowView`: hook `View.onMeasure` + `View.setLayoutParams` (filtrováno na třídu) nastaví measured height i layoutParams.height na `dp * density`. Build prošel. Ověření na zařízení zatím nebylo možné (port 5555 i ostatní známé porty znovu neodpovídají).
- Screenshoty s 48 dp a s výchozí hodnotou se pouhým okem jevily identické, ale rozbor SystemUI.apk ukázal cestu: `StatusBarWindowControllerImpl.refreshStatusBarHeight()` počítá `mBarHeight` přes `SystemBarUtils.getStatusBarHeight(Context)` a volá `apply()` – **za běhu**. Proto přibyl `StatusBarHeightHook.installLive()` v SystemUI:
  - hook `com.android.internal.policy.SystemBarUtils.getStatusBarHeight*` vrací `dp * density`,
  - hook konstruktoru `StatusBarWindowControllerImpl` si drží instanci,
  - `ContentObserver` na `s23enh_pref_sb_height_dp` po změně zavolá `refreshStatusBarHeight()` reflectivně.
- **Ověřeno na zařízení (bez rebootu)**: po jednom restartu SystemUI (nutném k nahrání nového kódu modulu) se po `settings put global s23enh_pref_sb_height_dp 48` v logu objevilo `status bar height forced to 180px` a `refreshStatusBarHeight invoked`. Pixlové srovnání screenshotů ukázalo rozdíl pouze v horních ~120 řádcích (y=80: průměrný rozdíl 21, y>=160: 0) – tedy se změnila **pouze stavová lišta**, zbytek UI zůstal stejný. Po návratu na `-1` se vše vrátilo.
- Původní dimen hook v system_server (`onSystemServerStarting`) ponechán pro správné insets po rebootu; pro okamžité zobrazení ale stačí SystemUI cesta výše.
- Minimum slideru výšky lišty zvýšeno z 16 na **24 dp** (jednotka, ve které je nastavení v UI; 24 dp ≈ 90 px při hustotě 3.75). Ukládaná hodnota se také ořezává na `max(24, value)`. build + install proběhly.
- Build + 11 testů + lint prošly, locale EN/CS konzistentní.

## 36. Podrobný rozbor Bixby (2026-11-30, 11:00–11:30)
Staženo z device: `com.samsung.android.bixby.agent` (92 645 142 B, 4 DEX, versionName 4.1.25.2 / 4.1.15.4, user 0 enabled). REA Android decompiler není v tomto prostředí dostupný (`REA_JADX_MCP_JAR` chybí), takže jsem použil `dexdump -d -n` z Android SDK 37 a vlastní DEX parser.

### Proč současný POC selhává
- `BixbySummaryBridge.onRequest()` posílá text přes `com.samsung.android.bixby.agent.core.sdk.TextRequest(text, null, CoreInputMethodType$ActionButton.INSTANCE, null, 0)` a volá `sdk.a.A(IConversationRequest)` (instance získaná hookem `rs.l#c`).
- Z DEX: `core/sdk/TextRequest` **extends** `IConversationRequest$InternalSubmissionRequest`. Tedy Bixby dostane text jako *interní utterance* (jako by ho uživatel napsal do Bixby). Následuje NLU/capsule routing; pro „Summarize the following text…" neexistuje capsule → SDK vrátí `connection/response/UnsupportedVivResponse`.
- `UnsupportedVivResponse` je datová třída (`rawEvent: VivResponse` protobuf, `requestId: long`, `environment`), ne výjimka z našeho kódu – je to *event* z Bixby connection. Proto se nikdy nevyvolal hook konstruktoru `ConversationThreadResultData$ConversationMessagesPageResultData` a výsledek byl prázdný.
- Vedle toho existuje `IConversationRequest$TextRequest` extends `ExternalSubmissionRequest` (pole `capsuleContext`, `conversationId`, `launchMethod`, `priorRequestId`, `text`, `locationUpdatePolicy`) – externí submission z jiné app. Ani ta ale neřeší „chci shrnutí libovolného textu", jen jiný vstupní kanál do stejného NLU.

### Co je v Bixby APK použitelné
- `com.samsung.android.sdk.scs.ai.extension.lts.LongTextSummarizer` – veřejná třída, `ILongTextSummarizer` rozhraní: `process(String): boolean`, `addOnCompleteListener(OnCompleteListener)`, `stop()`. Interně vytváří `AppInfo.Builder().setRequestType(ONDEVICE).build()`, volá `Summarizer.getTokenCount()`, dělí text na chunky (Line/Paragraph strategie, 30% margin), limit 4096 tokenů, 120 s `CompletableFuture`, výsledek `LtsResult(content, isSuccess, …)`.
- `com.samsung.android.sdk.scs.ai.language.Summarizer` (verze v Bixby) má veřejné metody:
  - `summarize(AppInfo, String, SummarizeLevel, SummarizeSubTask[, Map]) : Task`
  - **`summarizeOnDevice(AppInfo, String, SummaryOnDeviceType[, Map]) : Task`**
  - `getTokenCount(...)`, `release()`
  - konstruktor `Summarizer(Context)`, feature `FEATURE_AI_GEN_SUMMARY`, interně `OnDeviceServiceExecutor`.
- `SummaryOnDeviceType` enum: `ACTION_POINT`, `NOTE`, `ST_ENERGY`, `ST_SOUND`, `TITLE`, `VOICE_RECORDER_KEYWORDS`. Pro shrnutí textu je kandidát `NOTE`.
- `Task.addOnCompleteListener(OnCompleteListener)`; listener má `onComplete(Task)`; `Task.isSuccessful()`, `getResult()` → `com.samsung.android.sdk.scs.ai.language.Result.getContent()`.
- `core/sdk/a` je rozhraní s metodami `A(IConversationRequest)`, `B(List)`, `C(Uri,…)`, `E/F(Supplier)`, `G(IExecutionRequest,…)` – `rs.l#c` vrací jeho implementaci.

### POC – přímé SCS volání z Bixby procesu (ověřeno na zařízení)
- `BixbySummaryBridge.onRequest()` přepraven: místo `TextRequest`/`sdk.a.A` Reflection volá `Summarizer(Context)` → `AppInfo.Builder().setRequestType(ONDEVICE).build()` → `summarizeOnDevice(appInfo, text, SummaryOnDeviceType.NOTE)` a výsledek bere z `Task.addOnCompleteListener` proxy → `Result.getContent()`. Do provider allowlistu přidán i Bixby agent (pro případné B2B identity).
- Spuštěno: `monkey -p com.samsung.android.bixby.agent 1` → hooky se nainstalovaly (`Bixby SCS on-device submitted: poc1`).
- Výsledek:
  ```
  ScsApi@Feature: FEATURE_AI_GEN_SUMMARY : 0
  ScsApi@Feature: FEATURE_AI_ONDEVICE_SUMMARY_EXTRA_PROMPT : 0
  ScsApi@AppInfo: B2B account is not set
  SIS@OnDeviceRequestExecutor: service type: summarize
  AiCoreLLMSdk@TaskRunnable: NullPointerException: IOnDeviceService...
  SIS@DataResponseObserver2: errorCode: 500, errorMessage: SERVICE EXCEPTION
  Bixby SCS on-device failed: ResultErrorException: SERVICE EXCEPTION
  ```
- Zkusil jsem i doplnit B2B identitu z Notes provideru (`setAppId/setAccessToken/setApiKey/setSigningKey/setServerUrl/setAccountType`), ale identity nebyla v provideru dostupná (Notes ji po purge znovu nezachytila). I tak je ale chyba `SERVICE EXCEPTION` z on-device služby (AiCore), ne z chybějících přihlašovacích údajů – `FEATURE_* : 0` navíc značí, že feature není na tomto firmwaru pro tento proces dostupná.
- Zajištěno, že se chyba nikdy neuloží jako shrnutí: `requestAndWait()` zahazuje odpověď začínající `SCS error:` (stejná politika jako u `summarizeAi()`).
- Po experimentu vráceno: backend `ai_api`, request/result global klíče smazány, build + 11 testů + lint prošly, My Files znovu vrací `served by AI API backend` + české shrnutí.

### Závěr
Bixby jako NLU asistent pro shrnutí nefunguje – bez podporované capsule dostane `UnsupportedVivResponse`. Alternativní on-device SCS cesta uvnitř Bixby procesu je v DEX přítomná, ale na tomto S23/One UI 9 firmwaru selhává na straně Samsung služby (`SERVICE EXCEPTION`, AiCore NPE). Bixby proto zůstává v UI jako nedostupný. POC kód ponechán v `BixbySummaryBridge` jako zdokumentovaný pokus, je ale aktivní pouze při ručním nastavení backendu `bixby` (UI to nedovolí) a chyby neprodává jako shrnutí.

## 35. Long-press na Quick Settings dlaždicích (2026-11-30, 10:00–10:15)
- Přidána `TilePreferencesActivity` s intent-filterem `android.service.quicksettings.action.QS_TILE_PREFERENCES` a `android:permission="android.permission.BIND_QUICK_SETTINGS_TILE"` (podle docs: aktivita pro nastavení dlaždice, systém jí předá `Intent.EXTRA_COMPONENT_NAME` s komponentou dlaždice). Na zařízení se `cmd package resolve-activity -a ...` ukázalo, že Samsung má pro tuto akci vlastní `QSTileLongPressGatewayActivity`, která forwarding zvládá – naše aktivita funguje.
- Mapování: `OutdoorModeTileService` → `MainActivity` s `EXTRA_FOLDER=display` (otevře se složka Display i s přepínačem Outdoor Mode); `AdbTileService` a `WirelessAdbTileService` → `Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS`. U wireless se nejdřív zkusí `android.settings.WIRELESS_DEBUGGING_SETTINGS`, ale na S23/One UI 9 se neresolvuje, takže se použije fallback na Developer options.
- `MainActivity` nově čte `EXTRA_FOLDER` z intentu (v `onCreate` i `onNewIntent`) a `SettingsFragment.applyFolder()` přepne na příslušnou `PreferenceScreen`. Při opětovném spuštění funguje díky `CLEAR_TOP | SINGLE_TOP`.
- Ověřeno na zařízení přes `cmd statusbar add-tile` + `input swipe x y x y 1500` (dlouhé podržení):
  - Outdoor → `S23 Enhancer / Display / Outdoor Mode`,
  - ADB → `com.android.settings / Developer options`,
  - Wireless ADB → `com.android.settings / Developer options`.
- Build + 11 testů + lintRelease prošly (build trval 11 min kvůli vytížení hostitele, ne kvůli chybě).

## 34. Opravy Critical + Required z auditu (2026-11-30, 09:10–10:00)
Pokračování sekce 31. Všechny níže uvedené změny jsou v pracovním stromě **po v3.4.1**, build + 11 JVM testů + lintRelease prošly.

### Bezpečnost
- **API klíč už není v `Settings.Global`.** `ALL_STRING_KEYS` v `MainActivity` je teď pouze mirror whitelist pro hooky; AI klíče/prompt/URL/model a `pref_ai_test_result` jsou v `LOCAL_STRING_KEYS` (pouze import z vlastní zálohy) respektive `LOCAL_ONLY_KEYS` (vůbec se neexportují). Při startu aplikace `SettingsMirror.delete()` maže staré řádky `s23enh_pref_ai_*`, `s23enh_pref_ai_test_result`, `s23enh_bixby_request/result` a `s23enh_notes_scs_appinfo(_at)`. Na zařízení jsem před opravou přímo viděl `s23enh_pref_ai_api_key` v plaintextu – po opravě je ověření pending, protože se ztratilo wireless ADB (viz níže).
- **Samsung token přes provider.** `NotesMyFilesBridge.storeIdentity/loadIdentity/identityTimestamp` ukládají JSON do procesové paměti `LocalSummaryProvider`; `callerAllowed()` nově povoluje i `com.samsung.android.app.notes`. Čtení starého Global řádku ho rovnou smaže (one-time migrace). Všechny 4 čtecí/zapisovací stránky (Notes capture, refresh, My Files `readIdentity`, `NotificationSummaryBridge.readIdentity`) přepnuty. Riziko: pokud není aplikace spuštěná, provider call ji nastartuje – volání ale probíhají jen při akci uživatele, ne při bootu.
- **Export/import**: `exportSettings` přeskočí `LOCAL_ONLY_KEYS`, `KEY_PERM_WARNED`, `KEY_AUTO_UPDATE`, `KEY_LAST_UPDATE_CHECK`; import whitelist už nepřijímá `pref_permissions_warned`. `SettingsImportValidator` překládá `JSONException` na `IllegalArgumentException` → uživatel vidí „Neplatný soubor", ne „Soubor se nepodařilo načíst". Přidán `toast_settings_too_large`.
- **Updater**: SHA-256 z GitHubu je teď povinný, kontroluje se package name, versionCode a celý signer set (`TreeSet` hashů) před `PackageInstaller`.
- **GrantService**: AIDL `exec(String)` nahrazen typovanou `grantPermissions()` s pevnými command arrays a pevným package name; výstup příkazu se loguje jen při chybě a je ořezaný.

### Funkční opravy
- `HookEntry.reloadCamPrefs()` načítá všech 6 flagů a gated je na `currentApp() != null` (dřív `systemContext() == null` nikdy neprojde). Volá se z `forcedBooleanTag`, `forcedFloatTag` a všech tří JPEG hooků.
- `HookDiagnostics` přešel na per-PID klíče; agregace v aplikaci čte `Settings.Global.CONTENT_URI` (dotaz `LIKE` SettingsProvider nepodporuje – ověřeno na zařízení), worst-status-wins, součet error countů, spojení posledních chyb. Legacy klíče se jednou smažou. Přidány 2 testy.
- `LocalSummaryProvider`: model path z `ctx.getFilesDir()` (work profile), loguje jen délku shrnutí, typed `getParcelable` pro API 33+ s fallbackem.
- `BixbySummaryBridge`: `publish(ctx, id, messages)` nese id požadavku; `requestAndWait` odmítá main thread.
- Nový preference `pref_csc_all_country_iso` (výchozí zapnuto) v sekci Systém, hook `hookCscFeatures` je za ním.
- Lint chyby (8) vyřešeny: VIBRATE permission v manifestu, `tools:ignore="ProtectedPermissions"` pro WRITE_SECURE_SETTINGS, `@SuppressLint` pro Samsung hidden-API volání s komentářem, `RECEIVER_NOT_EXPORTED` na API 33+, version guard pro typed `getParcelable`. `.github/workflows/ci.yml` nově běží `:app:assembleRelease :app:lintRelease` a má `packages: read`.

### Ověřování / stav
- Build + 11 testů + lintRelease: `BUILD SUCCESSFUL`.
- Testy odhalily a opravily skutečnou chybu v agregaci diagnostiky: `matches()` zapomněl odstranit podtržítko z `_<pid>` suffixu, takže by se žádné per-PID záznamy nepočítaly. Opraveno. Druhý test narážel na stub `org.json` v JVM – překlad `JSONException` vytěžen do čisté metody `invalidJson()`.
- Také opraveno zdvojení prefixu při mazání: `KEY_NOTES_APP_INFO` a `BixbySummaryBridge.KEY_*` už obsahují `s23enh_`, `SettingsMirror.delete()` nyní prefixuje jen pokud chybí.
- Wireless ADB se po dřívějším `ctl.restart zygote` přesunul z 39767 na **44161** (sken 30000–45000 našel ještě 37473/43623, ale to nebyly adbd). Po připojení:
  - APK nainstalováno, aplikace spuštěna bez pádu.
  - `content query --uri content://settings/global`: **žádné** `pref_ai_api_key`, `pref_ai_prompt`, `pref_ai_url/model/dialect`, `pref_ai_test_result`, `notes_scs_appinfo`, `bixby_request/result` – staré řádky byly smazány.
  - Regress-test My Files: `AI API call -> Bundle[...]` → `My Files summary served by AI API backend` → `updateBriefToSearchTable()` s českým shrnutím. AI backend tedy po všech zásazích funguje.
  - Diagnostika nemá nové řádky, protože běžící `system_server` stále používá staré hooky (bez rebootu se nenačte nový kód); po příštím rebootu se per-PID klíče začnou zapisovat.
  - Token v provideru zatím není runtime ověřený, protože backend je `ai_api` a Samsung/SCS cesta se nepoužívá. Po přepnutí na `samsung` bude třeba otevřít Notes, aby se identita znovu zachytila do provideru.
- `CHANGELOG.md` má novou sekci Unreleased; duplicitní `### Added` u 3.4 přejmenována na `### Added (continued)`. Změny jsou nezařazené do release, pracovní strom je upravený.

## 33. Notification summary – oprava přepínání backendu (2026-11-30, 09:00–09:10)
- Původní chyba: `NotificationSummaryBridge.installSummaries()` instaloval lokální/AI `summarize` hook jen podle backendu aktivního v době konstrukce `NotiSummarizer` (tj. při startu `system_server`). Po přepnutí na `ai_api` se AI hook nenainstaloval vůbec a cesta zůstala na Samsung/SCS.
- Oprava: oba hooky se instalují vždy; výběr backendu se kontroluje uvnitř každého volání (`LocalSummaryProvider.isEnabled()` / `SummaryBackend.is(...)`). Přidány logy `Noti summary served by local backend` a `... by AI API backend`.
- Build + 9 testů prošly, APK nainstalováno. Měkký restart zygote (`ctl.restart zygote`) proběhl, ale `onSystemServerStarting` se u modulu nespustil (`s23enh_hooks_system_server=null`, žádné logy), takže běžící `system_server` má staré hooky. Runtime ověření notifikační cesty tedy **nebylo možné** bez plného rebootu, který uživatel zakázal (tethered root). Staticky je oprava správná; po příštím rebootu se projeví.
- Složka AI API i My Files cesta jsou ověřené (sekce 32).

## 32. Ověření AI API backendu na zařízení a oprava (2026-11-30, 08:49–08:53)
- Přestože `s23enh_pref_summary_backend=ai_api`, My Files backend **nepoužíval**. Log z 08:49:
  ```
  AI API call failed: android.os.BadParcelableException: ClassNotFoundException when unmarshalling: jo
  My Files extraction delegated to Summarizer (SUMMARIZATION)
  ```
  Příčina: `ResultReceiver` (anonymní, R8 přejmenovaná třída `jo`) se serializuje z hookovaného My Files procesu do procesu naší aplikace; výchozí ClassLoader Bundleu třídu nevyřešil.
- Oprava: v `LocalSummaryProvider.call()` před `getParcelable(ARG_RESULT_RECEIVER)` nastavit `extras.setClassLoader(getContext().getClassLoader())`.
- Ověření po opravě (08:52): `AI API call -> Bundle[mParcelledData.dataSize=48]` → `My Files summary served by AI API backend` → `updateBriefToSearchTable()` s českým shrnutím „Samsung vydal aktualizaci, která zlepšuje fotoaparát i výdrž baterie…" (dříve by výsledek nesl Samsung/Notes styl s divnými znaky).
- Build + reinstall proběhly; změna je **po v3.4** v pracovním stromě (nevydaná).

## 31. Kompletní audit aplikace (2026-11-30, po v3.4)
Tři paralelní audity (hooky, UI, síť/build) + nezávislá kontrola repozitáře. Rozsah: 10 888 řádků Java, všech 19 tříd, manifest, gradle, strings, testy, CI, release v3.4. Níže konsolidováno podle závažnosti. **Nic z toho nebylo opraveno v rámci auditu.**

### Critical
1. **API klíč a AI konfigurace v `Settings.Global` (vlastní regress z naší auditní opravy).** `MainActivity.java:232-236` zařadil `AiApiClient.KEY_URL/MODEL/API_KEY/PROMPT` a `AiApiSettings.KEY_TEST_RESULT` do `ALL_STRING_KEYS` proto, aby prošly importem; `syncAllPrefsToGlobal()` (`:623-628`) je ale zároveň zapisuje do `s23enh_pref_ai_api_key` atd. `Settings.Global` může číst **libovolná aplikace bez oprávnění** – klíč je tedy veřejný. Žádný hook tyto global hodnoty nečte (`AiApiClient.config()` čte `SharedPreferences`), takže je to čistý únik bez přínosu. Stejně tak `NotesMyFilesBridge.java:95-114` ukládá do `s23enh_notes_scs_appinfo` živý Samsung Account token + apiKey/signingKey; riziko je v UI popsáno, ale pořád reálné. → **Oprava:** oddělit „import/export whitelist" od „mirror whitelist", AI klíče a token z mirroru vyndat a staré global řádky smazat; pro cross-process použití signature-permission provider, ne `Settings.Global`.
2. **Debug keystore jako fallback release podpisu.** `build.gradle.kts:34-41` bez env proměnných podepisuje veřejným AOSP debug klíčem a `AppUpdater.java:287-294` považuje stejný podpis za důvěryhodný. Toto je **uživatelsky vědomě přijaté rozhodnutí** (stejný klíč od 3.0, kvůli in-place update), nikoli nový nález – ale je třeba si uvědomit, že integrita updateru tím je oslabena.

### Required
3. **Camera preference cache se obnovuje jen částečně a se špatnou podmínkou.** `HookEntry.java:539-544` načte 6 flagů; `reloadCamPrefs()` (`:624-632`) obnovuje jen 3 a gated je na `systemContext() == null`, který ale vrací ne-null framework context už před `Application#onCreate`. `mCamLogVideo`, `mCamJpeg100`, `mCamShutterMute` zůstávají po celý život procesu na výchozích `true`. Uživatel je vypne a pořád se aplikují. → jeden `reloadCamPrefs()` pro všechny flagy, gated na `currentApp() != null`.
4. **Diagnostika sdílí klíče napříč procesy a inkrementuje neatomicky.** `HookDiagnostics.java:31-50`: get-increment-put bez zámku; `dressroom` i `aodservice` píší stejný `aod`; každý proces přepisuje `KEY_UPDATED_AT`. UI může ukázat falešné OK / ztracené chyby. → klíče per PID + agregace v doprovodné aplikaci, nebo atomický inkrement v provideru.
5. **Bixby bridge – 20 s blocking poll, globální single-slot korelace.** `BixbySummaryBridge.java:49-84,159-204` volaný synchronně z `NotesMyFilesBridge.java:323-337`; `sActiveId`/`sLastMessages` jsou dvě globální proměnné – druhý požadavek přepíše prvnímu výsledek. ANR riziko, pokud `extract` běží na main. → per-request state, asynchronní Task/callback.
6. **AIDL `GrantService.exec(String)` přijímá libovolný shell příkaz.** `GrantService.java:13-38`: `sh -c <command>` bez validace, celý příkaz i výstup se loguje. Shizuku je vnější brána, ale rozhraní je root-ekvivalentní. → nahradit typovanými operacemi s pevnými command arrays a validací balíčku.
7. **Update APK nekontroluje package name.** `AppUpdater.java:290-302`: jen podpis, na API 30 ani `setAppPackageName()`. → `getPackageArchiveInfo()` + kontrola package a versionCode před instalací; SHA-256 nesmí být volitelné, porovnat celý signer set.
8. **Export/import zálohy přenáší tajemství a interní flagy.** `MainActivity.java:783-795,812-819`: export `getAll()` v plaintext; import může nastavit `pref_permissions_warned=true` (potlačí úvodní vysvětlení oprávnění) a injectnout cizí AI endpoint+klíč. → explicitně oddělit lokální/tajné klíče z exportu, import whitelist stavět z jedné deklarativní registrace.
9. **Malformed JSON import hlásí špatnou chybu.** `SettingsImportValidator.java:21-25` vyhazuje `JSONException`, `MainActivity.java:835-840` ji chytá jako `Throwable` → hláška „Could not read or write the file". → překlad na `IllegalArgumentException`, oddělit chybu velikosti.
10. **CI nestaví release a nelintuje.** `.github/workflows/ci.yml:96-101` jen `:app:testDebugUnitTest`; R8 keep pravidla, AIDL, manifest merge ani signing se v CI neověřují. → přidat `:app:assembleRelease :app:lintRelease` s CI keystore.
11. **Model path hardcoded na user 0.** `LocalSummaryProvider.java:146-152`: `/data/user/0/...`; ve work profilu nefunguje. → brát cestu z `getContext().getFilesDir()`.
12. **Logování soukromého obsahu.** `LocalSummaryProvider.java:69`: `Bundle.toString()` do logcatu; `GrantService` loguje celé shell příkazy. → logovat jen stav/délku.
13. **Gated chybí u globálního CSC hooku.** `HookEntry.java:1226-1240` vrací TRUE pro `CscFeature_Common_SupportAllCountryIso` v **každém** hookovaném procesu. → dát za preference a instalovat jen tam, kde je třeba.

### Optional
14. `SystemUiHooks.java:329-392` dělá 2–3 `isPref()` (binder čtení) na hot path; `:1454-1477` globální observer přepočítává ~20 preferencí při jakémkoli zápisu do Settings.Global. → dát do existujícího pref cache, filtrovat `s23enh_*` URI.
15. `RecentsMenuHooks.java:351-369` dělá screenshot až po `dismissMenuPopup()`, karty mohou být recyklovány; `:643-652` fallback na 60 s starý package. → zachytit bitmapu/pozici před zavřením menu, vázat cíl na řádek.
16. ADB tiles (`AdbTileService`, `WirelessAdbTileService`) neobservují externí změny `adb_enabled`/`adb_wifi_enabled`; → ContentObserver jako v `OutdoorModeTileService`.
17. `AiApiClient.java:64-65,150-175` přijímá `http://` (klíč v cleartextu) a neomezenou odpověď; → HTTPS-only (kromě explicitního localhost), size cap.
18. `LocalModelDownloader.java:35-38` následuje redirecty bez allowlistu (integrita je pořád SHA-pinned).
19. `AppUpdater.java:261-278` bez limitu velikosti a zapisuje přímo finální soubor; `:122,327` loguje surové exception zprávy s URL.
20. Feature flag `TRY_AI_HIGH_RES_DUMMY_MODEL = false` (`HookEntry.java:84`) dělá `hookAiHighRes()` a `mAiHighResDummyLoaded` nedosažitelné; `KEY_SB_HIDDEN_ICONS` se mirroruje, ale hook ho nečte; `SettingsMirror.canWrite()` nemá volající; řetězce `perm_message`, `fab_restart_systemui`, `title_local_summary*`, `title_bixby_summary*` jsou nepoužité. Před smazáním je třeba potvrzení.
21. Dokumentační drift: README (v3.4) nepopisuje 4 backends, dlaždice ani složky; LSPosed scope v README neobsahuje `com.samsung.android.app.notes`, `com.sec.android.app.myfiles`, `com.samsung.android.bixby.agent`. CHANGELOG 3.4 má dvě po sobě jdoucí `### Added` sekce a NOTES 22–30 jsou v obráceném pořadí.

### Vyvrácený nález (false positive)
- Audit sítě tvrdil, že `.litertlm` nelze použít s `com.google.mediapipe:tasks-text` (`TextSummarizer` údajně čeká `.task`). **Empiricky vyvráceno na zařízení 2026-11-29 21:12**: `MediaPipe TextSummarizer initialized` → `Local summary produced (48 chars)` → `My Files summary served by local model` → `updateBriefToSearchTable()`. Model card a dokumentace workflows se liší, ale konkrétní build `tasks-text:1.2.3` + tento artifact funguje.

### Stav
Audit proveden po vydání v3.4, pracovní strom je čistý, žádné změny z auditu neaplikovány.

## 30. Trvalý výsledek AI testu (2026-11-30, 08:20–08:30)
- Pod tlačítko *Test AI API* přidán nevybratelný řádek *Last test result*, který se ukládá do `pref_ai_test_result` (zařazen do `ALL_STRING_KEYS`, takže prochází import/export). Po kliku se nastaví „Testing…", po dokončení „OK: …" nebo „Error: …".
- Původní `summarizeAi()` záměrně vrací `null` při selhání (viz audit), takže výpis zobrazoval jen „no response". Přidáno `summarizeAiDetailed()` → `AiResult(ok, text)`; hooky dál volají `summarizeAi()`, výpis volá detailed. Text je ořezán na 240 znaků a zbaven prefixu „AI API error: ".
- Ověřeno na zařízení: `pref_ai_test_result` obsahoval `Error: AI API error: HTTP 503: { … high demand … }` (před ořezem), po opravě build + 9 testů OK a APK reinstallováno. Chyba pochází z Gemini API, ne z modulu.

## 29. AI API self-test (2026-11-30, 08:15–08:20)
- Do `AiApiSettings` přidán řádek *Test AI API* – na pozadí zavolá `LocalSummaryProvider.summarizeAi(ctx, "Summarize in one sentence: …")` a výsledek (nebo chybu) zobrazí toastem; tlačítko je během volání disabled.
- Ověřeno na zařízení s nastaveným klíčem: `AI API call -> Bundle[{ok=true, async=true}]`,然后 Gemini vrátil `HTTP 503: This model is currently experiencing high demand`. Aplikace chybu korektně odmítla (`AI API summary rejected`), žádný pád, nic zapsáno do search tabulky. Chyba je na straně externího API, ne v modulu.
- Build + 9 testů prošly, APK nainstalováno.

## 28. Quick Settings dlaždice ADB / Wireless ADB (2026-11-30)
- Nové `AdbTiles.java` (čtení/zápis `Settings.Global`) a dvě `TileService`: `ui.AdbTileService` (`adb_enabled`), `ui.WirelessAdbTileService` (`adb_wifi_enabled`). Ikony `ic_adb.xml`, `ic_wifi_adb.xml`; popisky EN/CS.
- Dlaždice zobrazují stav (ACTIVE/INACTIVE) a při kliku přepnou příslušný global klíč; při selhání zápisu zobrazí toast. Žádné přepínače v aplikaci (dle požadavku).
- Ověřeno: build + 9 testů OK, APK nainstalováno, `dumpsys package` ukazuje obě služby s `BIND_QUICK_SETTINGS_TILE`, `WRITE_SECURE_SETTINGS: granted=true`.
- **Neověřeno úmyslně:** skutečné přepnutí ADB na zařízení – vypnutí `adb_enabled` by ukončilo naše wireless ADB spojení na <vpn-ip>:39767. Logika je nicméně ta samá jako u ostatních global klíčů, které modul zapisuje.

## 47. Hodiny na AOD jako na zamykací obrazovce (2026-12-04)

Přepínač *AOD clock like lock screen* / *Hodiny na AOD jako na zamykací obrazovce* (`pref_aod_clock_weight` / `PrefKeys.AOD_CLOCK_WEIGHT`) v sekci Lock screen. Cíl: na AOD mít stejně tlustý tah hodin jako na zamykací obrazovce (styl S24 Ultra), ale bez tapety na AOD.

- **Mechanismus (finální):** tloušťka tahu je vázaná na floating-feature příznaky `SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_FULLSCREEN` a `SEC_FLOATING_FEATURE_LCD_CONFIG_AOD_BRIGHTNESS_ANIMATION`; z nich `aod.ha6.<clinit>` počítá `ha6.K0` a `ha6.J0`. `AodClockWeightHook#install` (volaný z obou větví `HookEntry`: `com.android.systemui` i `com.samsung.android.app.aodservice`) hookuje `com.samsung.android.feature.SemFloatingFeature#getInt` a pro oba klíče vrací `1`, dokud je přepínač zapnutý. Žádný zápis do souborů, žádný mount, žádná změna `Settings.System`.
- **Vedlejší efekt animace jasu:** `…AOD_BRIGHTNESS_ANIMATION=1` zapíná i animaci jasu AOD, kterou stock používá jen s celoobrazovkovým AOD; uživatel je na to upozorněn v popisu přepínače (EN i CS).
- **Tapeta se nechává být:** `MainActivity#applyAodClockWeight` už nepřepisuje `aod_show_lockscreen_wallpaper` (dřív vynucoval `0`), jen restartuje `com.samsung.android.app.aodservice`, protože příznaky se čtou při startu služby. Silný tah tahu funguje s tapetou i bez ní.
- **Proč ne Unsafe zápis `ha6.K0`:** `aod.*` třídy nejsou v SystemUI classloaderu (`ClassNotFoundException: aod.ha6`), v aodservice `getDeclaredField("K0")` selhalo (`NoSuchFieldException`, `getMessage()` null) — pole sice v obou APK (data 8.9.67.3 i stub 8.9.65.90) existuje, ale třída se v okamžiku hooku ještě nenačetla. Navíc i úspěšný zápis by neřešil jas AOD (tapeta by se vykreslila na 0 nitů). Forcing getteru je bezpečnější a stačí.
- **Zamítnutá varianta (reference dtechterminal/s23-ultra-tweaks):** bind-mount upraveného `/system/etc/floating_feature.xml` (`ff_set LCD_CONFIG_AOD_FULLSCREEN 1`) + statický RRO `aodbright` plnící `config_autoBrightnessLevels_doze` / `config_autoBrightnessDisplayValuesNits_doze` (na S23 jsou prázdné, proto je tapeta na AOD neviditelná). Vyžaduje mount a restart frameworku; pro nás zbytečné, protože tapetu nezapínáme.
- **Ověření na SM-S918B (R5CW62DSS8D):** `settings put global s23enh_pref_aod_clock_weight 1`, `aod_show_lockscreen_wallpaper=0`; po `killall com.android.systemui` (pid 21178) logy `Hooked SemFloatingFeature#getInt for AOD clock weight` (SystemUI i aodservice), při zhasnutí `ImageWallpaper… onDisplayStateChanged: OFF -> AOD_WITHOUT_WALLPAPER`, `mWakefulness=Dozing`; tlustý tah potvrzen vizuálně. Screencap AOD je vždy černý (13 013 B), takže vizuál posuzuje uživatel.

## 46. Vynucení Vulkan rendereru (2026-12-04)

Přepínač *Force Vulkan renderer* v sekci System & maintenance (`pref_system_vulkan_renderer` / `PrefKeys.SYSTEM_VULKAN_RENDERER`).

- **Mechanismus:** Android vybírá HWUI backend podle systémové vlastnosti `debug.hwui.renderer`. Nestavená = OpenGL ES (`skiagl`), hodnota `skiavk` = Skia/Vulkan. Na stock S23U je vlastnost prázdná, `ro.hardware.vulkan` = `adreno` (platforma `kalama`), takže Vulkan je k dispozici, jen se nepoužívá. Vlastnost čte každý proces při startu, proto se změna projeví až po restartu aplikací a po restartu telefonu se resetuje (je to `debug.*` prop, ne persistentní nastavení).
- **Zápis:** aplikace nesmí `setprop` (SELinux), takže přepínač jde přes root (`su -c "setprop debug.hwui.renderer skiavk"`) nebo přes Shizuku user service – nová typovaná metoda `IGrantService.setVulkanRenderer(boolean)` v `GrantService` (spouští jen pevné `setprop`, žádný volný příkaz). Vypnutí zapisuje prázdnou hodnotu.
- **Ověření na zařízení (SM-S918B):** `dumpsys gfxinfo com.s23.enhancements | grep Pipeline=` → stock `Pipeline=Skia (OpenGL)`, po přepnutí + restartu aplikace `Pipeline=Skia (Vulkan)`, po vypnutí zpět OpenGL. `grep -c vulkan /proc/<pid>/maps` je 4 v obou režimech, takže jako důkaz backendu nestačí.
- **Pozor:** Vulkan backend je experimentální – některé aplikace (hlavně Samsung) mohou po přepnutí vykreslovat černě nebo padat; vypínač je proto opt-in a výchozí stav je OpenGL.

## 45. Force deep Doze + výjimky (2026-12-04)

Nový přepínač *Force deep Doze* (`pref_battery_force_doze`) a vícevýběr *Doze exclusions* (`pref_battery_doze_exclusions`) v sekci Battery.

- **Jak se Doze vynutí:** `DeviceIdleInternal` žádnou force-metodu nemá (jen whitelist a `exitIdle`). Skutečný přepínač je pole `mForceIdle` v `com.android.server.DeviceIdleController`; po jeho nastavení stačí zavolat `becomeInactiveIfAppropriateLocked()`. `DeviceIdleController$LocalService` je nevnitřní třída se syntetickým polem `this$0`, takže z `system_server` se k živému controlleru dostaneme přes `LocalServices.getService(DeviceIdleInternal.class)` → `this$0` (reflexe, žádný nový hook).
- **Kdy se to spustí:** `ForceDozeHook.install(this, cl)` se volá v `HookEntry#onSystemServerStarting` vedle `AdbVpnHook`, ale receiver se registruje až z **konstruktoru `com.android.server.DeviceIdleController`**. V `onSystemServerStarting` ještě neběží ActivityManager a `registerReceiver` tam spadne na `IActivityManager.registerReceiverWithFeature … on a null object reference` (ověřeno na zařízení). Z konstruktoru se zároveň binduje controller (`mForceIdle`, `becomeInactiveIfAppropriateLocked`). Na `ACTION_SCREEN_OFF` se synchronizují výjimky a nastaví `mForceIdle = pref`; na `ACTION_SCREEN_ON` se uvolní. **Proto se přepínač projeví až po restartu zařízení** – system_server se hookuje jen při bootu.
- **Naměřeno (SM-S918B, `dumpsys battery unplug`):** přepínač ON + vypnutí obrazovky → `mState=QUICK_DOZE_DELAY` hned, `IDLE` (hluboký Doze) po ~40 s; probuzení → `ACTIVE`. Přepínač OFF → po 50 s jen `QUICK_DOZE_DELAY`, žádný `IDLE`. Whitelist: log `Doze whitelist + com.x8bit.bitwarden`, `Force Doze armed`.
- **Výjimky:** whitelist se udržuje přes binder `IDeviceIdleController.addPowerSaveWhitelistApp/removePowerSaveWhitelistApp`; volající uvnitř `system_server` má uid 1000 a tím i `DEVICE_POWER`, takže žádná permission navíc není potřeba. Aplikovaný seznam se ukládá do `Settings.Global["s23enh_state_doze_exclusions"]`, aby se diffovaly jen změny.
- **UI:** `ui/MainActivity.java` – `switchPref` pro přepínač + `actionPref` řádek otevírající `OneUiDialog.showMultiChoice` (seznam spustitelných aplikací, stejný helper jako App Lock); summary `doze_exclusions_none` / `doze_exclusions_count`.
- Ověřeno na zařízení: řádky se zobrazují, multi-select uložil `com.x8bit.bitwarden` (summary „1 app(s) excluded“, `settings get global s23enh_pref_battery_doze_exclusions` = `com.x8bit.bitwarden`), přepínač mirroruje `s23enh_pref_battery_force_doze`, vlastní Doze i whitelist ověřeny (viz naměřeno výše).

## 44. Akce "Na začátek" v liště (2026-12-04)
- Nová akce `StatusBarActions.ACTION_SCROLL_TOP = "scroll_top"` (label `sb_act_scroll_top`, EN "Go to top" / CS "Na začátek") v seznamu `ACTION_IDS`, takže se objeví v každém pickeru klepnutí i dlouhého stisku v liště.
- Implementace: `scrollToTop()` na vlastním vlákně (`s23-scroll-top`) injektuje 3 rychlé swipy dolů (`injectSwipe`, 8 kroků za 60 ms, od 28 % do 62 % výšky displeje), takže prohlížeč/feed odflinguje na začátek stránky. Tři opakování pokryjí i dlouhé stránky.
- **Oprava injekce vstupu:** `InputManager.getInstance()` na Androidu 17 neexistuje (`NoSuchMethodException` v logu, akce Zpět/Nedávné/Screenshot tiše nedělaly nic). `StatusBarActions.injectEvent` teď volá `android.hardware.input.InputManagerGlobal.getInstance().injectInputEvent(...)`; `injectKey` je přepsaný na tuto cestu.
- Ověřeno na zařízení (SystemUI pid 362): `tapBattery=scroll_top`, klik na pilulku v prohlížeči → log `StatusBar gesture target=battery action=scroll_top`, stránka Wikipedie skočila z patičky na začátek článku.
- Pozor: akce funguje jen v SystemUI procesu (drží `INJECT_EVENTS`); v aplikaci tlačítko "Test" swipe neprovede.

## 43. Refresh rate v úspoře energie (2026-12-04)
- Cíl: přepínač 90/120 Hz, když je zapnutá úspora energie (Samsung jinak drží 60 Hz). Pref `pref_battery_psm_refresh_rate` (`PrefKeys.BATTERY_PSM_REFRESH_RATE`), řádek v Battery složce `KEY_BATTERY_PSM_REFRESH_RATE`, hodnoty 0 (stock 60) / 90 / 120.
- Mechanismus v `services.jar`: `DisplayModeDirector$SettingsObserver#updateLowPowerModeSettingLocked()` při `low_power=1` a `pms_settings_refresh_rate_enabled=1` vloží `Vote.forPolicyRate(1.0f, 60.0f)` na prioritu 23 a `updateLowPowerModeAllowedModesLocked()` navíc `Vote.forSupportedRefreshRates(…lowPowerSupportedModes)` na prioritu 22.
- **Bez restartu:** Samsungův strop se skládá ze dvou votů v `DisplayModeDirector`: `PRIORITY_LOW_POWER_MODE_RENDER_RATE` (max 60) a `PRIORITY_REFRESH_RATE_MODE`. Samotné `refresh_rate_mode=1` při skutečně běžící úspoře NESTAČÍ (změřeno: `primary=physical: (10.0 60.0)`, `baseModeId=3`) – dřívější měření platilo jen pro `low_power` flag bez reálně aktivní úspory.
- **Funkční kombinace (ověřeno na zařízení, Android 17):** `Settings.Global.pms_settings_refresh_rate_enabled=0` (zruší Samsung cap 60), `Settings.Secure.refresh_rate_mode=1`, `Settings.System.peak_refresh_rate` = smazat pro 120 / `"96.0"` pro 90. Naměřeno: 120 → `baseModeId=1 primary=(10.0 120.0)`, 96 → `baseModeId=2 primary=(10.0 96.0)`, stock → `baseModeId=3 primary=(10.0 60.0)`.
- Implementace v `SystemUiHooks.applyPsmRefreshRate` (SystemUI, ne system_server): když je PSM zapnutá a pref > 0, zapíše `pms_settings_refresh_rate_enabled=0`, `refresh_rate_mode=1` a `peak_refresh_rate`; při vypnutí vrátí uložené původní hodnoty (`s23enh_state_psm_rate` / `_prev_mode` / `_prev_peak` / `_prev_pms` v `Settings.Global`). Spouští se z observeru na `Settings.Global` (pokrývá `low_power` i pref klíče) a při startu SystemUI.
- Čisté mapování `PsmRefreshRate.effectiveRate` (0/60/-1/144 → 0, 90/96 → 96, 120 → 120), test `testPsmRefreshRateMapping`. Panel nemá 90 Hz režim (jen 120/96/60/48/30/24/10).
- Pozor: i s override může Samsung passive/LFD stáhnout na 60 Hz (nízký jas, `BrightnessState mPassive=true`). Rozhodující je `mDisplayModeSpecs primary=…` v `dumpsys display`, ne `activeMode`.
- Ověřeno na zařízení end-to-end (SystemUI s hooky): PSM OFF → `restored to stock` (pms=1, mode=0, applied=0, displej 60), PSM ON → `applied: 120 Hz` (pms=0, mode=1, displej 10–120), přepnutí prefu na 90 → `applied: 96 Hz` (`peak=96.0`, displej 10–96). Průchod přes UI přepínač (Battery složka) zatím ne.

## 27. Animace přechodu mezi stránkami nastavení (2026-11-30)
- `SettingsFragment.navigateTo()` nahrazuje přímé `setPreferenceScreen()` při otevření složky, Back řádku i hardwarovém Back. Dělá 110 ms fade-out + směr posunu 24 dp, pak `setPreferenceScreen(target)`, pak 150 ms fade-in z opačné strany.
- Směr: otevření složky posouvá doleva, návrat doprava. Používá `ViewPropertyAnimator` na kořenovém view fragmentu; při `!isAdded()` fallback na okamžité přepnutí.
- Build + 9 testů prošly, APK nainstalováno na <vpn-ip>:39767, otevření i hardwarový Back ověřeny screenshoty, žádný pád našeho modulu.

## 26. SESL9 migrace (2026-11-30)
- Projekt už SESL9 používal (9 modulů), ale audit odhalil dvě mezery:
  1. `sesl.androidx.fragment:fragment:1.9.0+1.0.6-sesl9+rev2` – verze **neexistuje na GitHub Packages** (POM HTTP 404), build fungoval jen z lokální Gradle cache. Změněno na reálně publikovanou `rev1` (maven-metadata `latest`).
  2. `configurations.configureEach` vylučoval `androidx.viewpager`, `viewpager2`, `swiperefreshlayout`, `slidingpanelayout`, ale nebyly nahrazeny SESL9 ekvivalenty. Doplněny:
     - `sesl.androidx.viewpager:viewpager:1.1.0-beta01+1.0.1-sesl9+rev0`
     - `sesl.androidx.viewpager2:viewpager2:1.1.0+1.0.5-sesl9+rev1`
     - `sesl.androidx.swiperefreshlayout:swiperefreshlayout:1.2.0-alpha01+1.0.2-sesl9+rev1`
     - `sesl.androidx.slidingpanelayout:slidingpanelayout:1.2.0+1.0.2-sesl9+rev0`
- Ověřeno: `gh api` na maven-metadata pro 12 modulů (všechny ostatní verze sedí s README badge). Čistý build `--refresh-dependencies` s `GPR_USER`/`GPR_TOKEN` z `gh auth` prošel (bez refresh by se chyba neodhalila). `:app:dependencies` ukazuje nové moduly v resolution graphu (vč. překvapivé transitive vazby `slidingpanelayout → fragment rev2 → rev1`, což potvrzuje nutnost opravy).
- Instalace na `<vpn-ip>:39767` úspěšná, UI (hlavní seznam + složka AI API) ověřeno screenshotem. Pád v logcat patřil jiné aplikaci (`cz.pidodjezdy`), ne našemu modulu.
- Poznámka pro build: GitHub Packages vyžaduje `GPR_USER`/`GPR_TOKEN` (nebo `GITHUB_ACTOR`/`GITHUB_TOKEN`) v prostředí; `gh auth token` je lze do shellu dočasně exportovat.

## 25. Audit změn od v3.3 (2026-11-29, 21:50+)
Rozsah: `git diff v3.3` (9 tracked souborů, +499/−11) + 7 nových Java tříd. Build + 7 testů prošly, UI ověřeno na zařízení. Níže nálezy seřazené podle závažnosti.

### Critical
1. **Exported provider bez autorizace volajícího** — `AndroidManifest.xml` `com.s23.enhancements.localsummary` má `android:exported="true"` a `LocalSummaryProvider.call()` (ř. 153) neprovádí žádnou kontrolu UID. Libovolná aplikace může zavolat `summarize_ai` a **spálit uživatelův API klíč** / nechat odeslat svůj text na cizí endpoint; může i číst `ai_status`. PR, ze kterého jsem vycházel, výslovně omezuje bridge na `system_server` (UID 1000) a vlastní aplikaci. → nutné přidat whitelist UID (1000, vlastní UID, My Files) nebo permission.

### Required
2. **Chyba AI API se ukládá jako shrnutí** — `LocalSummaryProvider.summarizeAi()` (ř. 98, 110) vrací `out[0]` i když `RES_OK=false`; My Files pak error string (`AI API error: …`) zabalí do `{"overview":…}` a zapíše do search tabulky. → při selhání vrátit `null` a nechat fallback na Samsung.
3. **Tlačítko Back v složkách funguje, hardwarové Back ne** — `MainActivity` přepíná `setPreferenceScreen()` ručně (ř. 710, 939, 948), ale neoverrideuje `onBackPressed()`. Z otevřené složky uživatel hardwarovým tlačítkem opustí aplikaci. → doplnit návrat na `mRootScreen`.
4. **Nové klíče chybí v import/export whitelistu** — `SettingsImportValidator` dostává `ALL_STRING_KEYS`; `pref_summary_backend` tam je, ale `pref_ai_url/model/api_key/prompt/dialect` (AiApiClient.KEY_*) ne. Export je obsahuje, import je odmítne jako `Unknown key`. → přidat do `ALL_STRING_KEYS`.
5. **Bixby je v UI nabízen, ale nefunguje** — `BixbySummaryBridge` vrací `UnsupportedVivResponse`; volba je v radio dialogu (4. položka). → buď ji skrýt, nebo označit jako nedostupnou; jinak uživatel ztrácí funkci.
6. **APK vzrostl z ~3,5 MB na ~145 MB** — `tasks-text:1.2.3` přibalil 8 nativních knihoven pro 4 ABI (141 MB). Zařízení je arm64. → přidat `abiFilters += listOf("arm64-v8a")` (→ cca 35 MB) a zvážit samostatnou optional APK.

### Optional / Consider
7. `NotesMyFilesBridge.java:297` ponechán diagnostický log `Backend check: …` v produkčním kódu.
8. `HookEntry.appContext()` má nad sebou Javadoc určený pro `systemContext()` — drobná dokumentační nepresnost.
9. `LocalSummaryProvider.METHOD_AI_STATUS` (ř. 50, 159) není z žádného volání použit; `BixbySummaryBridge.PREF_USE_BIXBY` (ř. 35) je mrtvá konstanta. Před odstraněním je třeba potvrzení (dead-code hygiene).
10. Gemini `systemInstruction` používá `role: "user"`; API očekává `role: "system"` nebo vynechané pole. Fungovat může, ale je to sémanticky nesprávné.
11. `MainActivity` má 2 178 řádků a `HookEntry` 2 223; nové funkce byly přilepeny do已有 velkých souborů. Další rozšiřování by mělo jít do samostatných tříd.
12. Bez nových testů pro 4 backends, ContentProvider a import nových klíčů; mutations by testy neodhalily.

### Ověřené funkce (bez nálezu)
- Notes/SCS bridge + automatický refresh přes broadcast (reálný token + `updateBriefToSearchTable`).
- Lokální model: anglické shrnutí, čeština pouze echo (zdokumentováno).
- My Files + notifikační toggles, prioritizace, radio backend, složky nastavení, download/delete model UI.
- AI API: UI a konfigurace; reálné API volání neověřeno bez klíče.
- Notifikace: hooky se nainstalovaly, koncový SCS průchod přes umělé notifikace nevyvolán.

## 24. Čtvrtý backend – AI API (2026-11-29, 21:30–21:40)
- Inspirováno https://github.com/Furkan-Tsc/Samsung-NotiHighlights-AI a open PR #1 `fix: Gemini 400 and module hardening` (FoxxoOwO). Převzato: postupné zjednodušování `generationConfig` u Gemini (3/4 `thinkingLevel`, 2.5 `thinkingBudget`, pak bez teploty), rozlišení 400 kvůli neplatnému klíči, anglické chybové zprávy, asynchronní doručení výsledku přes `ResultReceiver` místo blokování Binder vlákna.
- Nová třída `AiApiClient.java`: `config()` čte `pref_ai_dialect/url/model/api_key/prompt` ze `s23_preferences`; podporuje Gemini (`x-goog-api-key`, `{model}` v URL) a OpenAI-kompatibilní (`Authorization: Bearer`, `choices[0].message.content`); sanitizace markdown fences; HttpURLConnection 15/30 s.
- `LocalSummaryProvider` nově umí `METHOD_SUMMARIZE_AI` a `METHOD_AI_STATUS`; `summarizeAi()` v konzumentovi čeká na `ResultReceiver` (až 45 s). Hooky v My Files i notifikacích mají větev `SummaryBackend.AI_API`, která vrací hotový `Task` s lokálním shrnutím.
- `SummaryBackend.VALUES` rozšířeno o `ai_api`; radio dialog má 4 položky. Nová složka *AI API* v nastavení s `ListPreference` (Gemini / OpenAI-compatible), URL, model, API key (maskovaný) a system prompt. Ověřeno v UI na zařízení.
- Reálné API volání **neověřeno** – na zařízení není nastaven API klíč. Backend zůstává volitelný; výchozí stav se nezměnil.
- **Jazyky lokálního modelu (2026-11-29, 21:45+):** model card ani MediaPipe docs neuvádějí seznam jazyků. Praktický test přes provider:
  - anglicky → `Samsung released a new software update..., which improves camera processing and extends battery life...` (reálné zkrácení),
  - česky → `Samsung vydal novou aktualizaci. Zlepsuje fotky a baterii...` (model text pouze zopakoval, neshrnul).
  → model je fakticky **anglický**; pro češtinu použít AI API backend se systémovým promptem v češtině nebo Samsung/SCS backend.

## 23. Rozdělení nastavení do složek (2026-11-29, 21:19–21:25)
- Hlavní obrazovka má 5 složek: Device & permissions, Camera, Display & lock screen, Notifications & status bar, System & maintenance. Rozdělení v `onCreatePreferences`: device → `addDeviceSection`, camera → `addCameraSection`, display → `addDisplaySection` + `addLockScreenSection`, notifications → `addStatusBarSection` + `addStatusBarTapsSection` + `addNotificationsSection` + `addRecentsSection`, system → `addBatterySection` + `addSystemSection` + `addBackupSection`.
- SESL `PreferenceScreen` se při kliku sám nepřepíná, takže `folder()` nastavuje `OnPreferenceClickListener` → `setPreferenceScreen(folder)` a přidává řádek „← Back" → `setPreferenceScreen(mRootScreen)`.
- Ověřeno na zařízení: složka se otevře, zobrazí položky (SM-S918B, Permissions, Hook diagnostics, My Files summary…) a Back vrátí na hlavní seznam.

## 22. Lokální model – MediaPipe TextSummarizer 200M (2026-11-29, 20:20–20:40)
- Model ověřen na https://huggingface.co/litert-community/MediaPipe-TextSummarizer-200M: `summarization_quant_200m_2modes.litertlm`, 117,587,968 B, SHA-256 `8b2d4ef09236adb9ead3127325526ba1aa5a59feb7c5de2d3f5958f27479de59`, režimy `TLDR` / `KEYPOINTS`, RAM cca 200–350 MB.
- Není to čistý LiteRT-LM chat, ale **MediaPipe Tasks `TextSummarizer`** → závislost `com.google.mediapipe:tasks-text:1.2.3` (0.10.29 je stará a třídu neobsahuje). API: `TextSummarizerOptions.builder().setModelPath(...).setMode(TLDR).build()`, `TextSummarizer.createFromOptions(ctx, options)`, `summarize(text).getSummary()`.
- `LocalSummaryProvider.java`: exportovaný ContentProvider v procesu naší aplikace (`content://com.s23.enhancements.localsummary`), metody `status` a `summarize`. Model čte z `filesDir`, inicializuje lazy na single-thread executoru, výsledek vrací přes Bundle. Hooky v cizích procesech hanya volají `ContentResolver.call()` – model a jeho RAM tedy běží mimo My Files/system_server.
- Nový toggle `pref_local_summary` (výchozí OFF, varování EN/CS). My Files i notifikace při zapnutém toggle a dostupném modelu vracejí hotový `Task` s lokálním shrnutím (obaleným do `{"overview":…,"keywords":[…]}` pro My Files parser).
- Build + 7 testů prošly, APK nainstalováno, provider odpoví `Bundle[{available=false}]`, dokud model není na zařízení. Podle skillu model nestahuji v agent session – uživatel ho musí nahrát:
  ```
  adb push summarization_quant_200m_2modes.litertlm /data/local/tmp/
  adb shell run-as com.s23.enhancements cp /data/local/tmp/summarization_quant_200m_2modes.litertlm files/
  ```
  Pak `adb shell content call --uri content://com.s23.enhancements.localsummary --method status` → `available=true`.
- Runtimeinference (reálné shrnutí souboru/notifikace) **OVĚŘENO 2026-11-29 21:12** po nahrání modelu uživatelem:
  ```
  Backend check: backend=local, modelAvailable=true
  MediaPipe TextSummarizer initialized
  Local summary produced (115 chars)
  Local summary call -> Bundle[mParcelledData.dataSize=264]
  My Files summary served by local model
  updateBriefToSearchTable() mediaId : 73629, summary : The update adds local verification...
  ```
- Opravy provedené během ověřování:
  1. `modelAvailable()` nesmí volat `File.isFile()` v hostitelském procesu (cizí data adresář je neviditelný) – nyní se ptá přes `ContentResolver.call(uri,"status")`.
  2. R8 odstranil konstruktor `TextSummarizerResult(String)`, který volá nativní JNI → pád `NoSuchMethodError`; přidán `-keep class com.google.mediapipe.tasks.text.textsummarizer.** { *; }` a keep pro native metody.
  3. Automatický refresh tokenu už nespouští Notes UI – místo aktivity se z `MemoListActivity` přesunulo na `BroadcastReceiver` v `MemoApplication` a My Files posílá broadcast `com.s23.enhancements.REFRESH_SCS`; navíc jen když Notes proces už běží.
- Notifikace přes lokální model zatím neověřeny (Samsung sumarizační alarm se při umělých notifikacích nevyvolal).
- **Přepracováno na radio backend (2026-11-29, 20:50)::** samostatné toggles pro Bixby a lokální model odstraněny; nový string key `pref_summary_backend` (default `samsung`, hodnoty `samsung`/`bixby`/`local`) zapsaný do `ALL_STRING_KEYS` + `defaultStringFor`. Řádek *Summary backend* otevírá `OneUiDialog.showSingleChoice` se třemi volbami. Při výběru `local` bez modelu se zobrazí potvrzovací dialog; Zrušit vrátí předchozí backend, Stáhnout spustí download. Smazání modelu přepne backend na `samsung`. Toggles `pref_myfiles_cloud_summary`, `pref_noti_highlights_summary` a `pref_noti_priority` zůstávají. Hooky čtou backend přes `SummaryBackend.current()` z `Settings.Global["s23enh_pref_summary_backend"]`. Build + testy prošly, APK nainstalováno.
- **UX doplněno:** přepínač lokálního modelu má vlastní listener. Při zapnutí bez přítomného modelu zobrazí `OneUiDialog.showConfirm` s „Stáhnout" / „Zrušit"; Zrušit ponechá přepínač vypnutý, Stáhnout spustí `LocalModelDownloader` (HttpURLConnection na HF URL, kontrola velikosti 117 587 968 B a SHA-256, do `filesDir/model.tmp` → rename). Dialog má i negativní callback, takže se toggle skutečně vrátí zpět. Nový řádek *Smazat model pro shrnutí* soubor smaže a toggle vypne. Build + testy prošly, APK nainstalováno, provider hlásí `available=false`. Stažení modelu agent nespustil (podle skillu jej má udělat uživatel v aplikaci).

---

## 16. Hardening a úklid (2026-12-04)

- **`PrefKeys` – jediný zdroj pravdy pro `Settings.Global` klíče.** Vzniklo `app/src/main/java/com/s23/enhancements/PrefKeys.java` s 82 konstantami (dřív 134 deklarací roztroušených po 20 třídách, často duplikovaných: `AppUpdater.KEY_AUTO_UPDATE` vs `MainActivity.KEY_AUTO_UPDATE`). Žádný holý literál `"pref_…"` už nezůstal; `ModuleLogicTest.testNoRawPrefLiteralsOutsidePrefKeys` skenuje `src/main/java` a build spadne, pokud se literál vrátí.
- **`LocalSummaryProvider#callerAllowed`** rozdělen na čistou statickou variantu `callerAllowed(String method, int uid, int myUid, CallerLookup lookup)` + tenký wrapper čtoucí `Binder.getCallingUid()`. Umožnilo JVM testy allowlistu (vlastní UID, `system`, My Files, Notes, Bixby, Settings, launcher jen pro `share_apk`).
- **`NotesMyFilesBridge#identityStale(hasIdentity, capturedAt, now)`** – čistá funkce pro 30minutovou expiraci SCS identity, otestovaná na hranici 30 min.
- **`PdBypassReceiver` už nevěří extra `bypass_active`.** Receiver je `exported="true"` bez permission (odesílatelem je hook v `system_server`, takže signature permission by ho rozbila), proto si stav recomputuje z live battery sticky intentu přes `PdBypassController.isDirectPowerActiveNow(context)`.
- **`HookEntry#hookSettings`** (335 řádků) rozdělen na osm metod: `hookEad`, `hookUnlockFonts`, `hookScreenModes`, `hookScreenTimeout`, `hookAccessibilityTimeout`, `hookOutdoorModeSettings`, `hookWifiPasswords` (+ stávající `hookBatteryInfo`); `hookSettings` je nyní seznam volání.
- **`targetSdk` 35 → 37**, `versionCode 39`, `versionName "3.7.1"`; `:app:lintVitalRelease` prošel bez nových chyb.
- **Úklid pracovní složky:** 9,5 GB → 4,3 GB. Historie APK, ZIPy, rozbalené `jadx_*` stromy, systémové APK/JAR, `.probe` a velké logy/dumpy z `.tools` přesunuty do `D:/repositories/s23ultimate-artifacts/` (mimo repo, nic se nemazalo). Zůstaly `V4_Lite/` a `V4.2_Debloated_Alireza/` (odkazované firmware stromy) a `.tools` skripty.

---

## 50. 200 MP v Pro režimu – průzkum a vrácený experiment (2026-12-06)

- **Zadání:** „zkus zprovoznit 200mp v pro modu". Zařízení SM-S918B, One UI 9 / Android 16–17, Fotoaparát `17.0.00.43`.
- **Výchozí stav:** v Photo režimu je v nabídce rozlišení `200M / 50M / 12M`; v Pro režimu je pouze toggle `12M ↔ 50M`. V `camera-feature.xml` je `BACK_CAMERA_PRO_RESOLUTION_HIGH_RESOLUTION=8160x6120` (50 MP) a `BACK_CAMERA_RESOLUTION_ULTRA_HIGH_RESOLUTION=16320x12240` (200 MP). `SensorPixelMode` má `MODE_AUTO_RES_200M` (kód 102).
- **Zkoušené hooky (postupně, vše reinstallováno a otestováno fotkou):**
  1. `EnumMap.put` – nahrazení hodnot `BACK_CAMERA_PRO_PICTURE_SIZE_HIGH` / `_TOGGLE_MENU` objektem z `BACK_CAMERA_PICTURE_SIZE_ULTRA_HIGH` + vynucení stringu `16320x12240` + un-clamp `BACK_CAMERA_PRO_PICTURE_SIZE` → 3. Výsledek: logy hlásily úspěch (`Un-clamped … -> 3`), ale snímek byl pořád **8160×6120 (50 MP)**.
  2. Hook `e5.i#d` vracející `16320x12240` pro `BACK_CAMERA_PRO_RESOLUTION_HIGH_RESOLUTION` (protože `e5.f.p1()` čte string přímo odtud, ne z EnumMap). Výsledek: Pro režim přepnul na `12M` a fotka byla **4000×3000 (12 MP)** – fallback. Navíc to **rozbilo výběr 200M v Photo režimu** (tap na `200M` se ignoroval). Hook byl odstraněn.
  3. Hook `h9.y#p` pro aplikaci příkazu `BACK_CAMERA_PICTURE_SIZE_ULTRA_HIGH` po přepnutí rozlišení v Pro. Hook se **vůbec nevolal** (žádný diag log), takže třída není v tomto buildu na této cestě použitá.
  4. Hook `d8.q#a` nahrazující příkaz `BACK_CAMERA_PRO_PICTURE_SIZE_HIGH` za `BACK_CAMERA_PICTURE_SIZE_ULTRA_HIGH`. Také se **nevolal**; snímek zůstal 50 MP.
- **Závěr:** v Pro režimu Samsung nekonfiguruje 200 MP stream. `d8.r` staticky mapuje `BACK_CAMERA_PRO_PICTURE_SIZE_TOGGLE_MENU` jen na `NORMAL`/`HIGH` (hodnoty 1/2) a v `h9.y#p` neexistuje větev pro `ULTRA_HIGH`; změna čísla na 3 ani změna resolution stringu nový stream nevytvoří. Bez úpravy samotného APK/firmware (nová položka menu + stream config) to přes LSPosed hooky na existujících metodách nejde.
- **Nová informace pro příště:** `e5.f.p1()` čte hodnoty rozlišení přes `e5.i.d(name)` přímo z načteného `camera-feature.xml`, nikoli z EnumMap – hook na EnumMap proto na rozlišení neúčinkuje. `camera-feature.xml` lze vytáhnout z `/system/cameradata/camera-feature.xml`. 200 MP v Photo režimu se dá vybrat tapsem na střed položky z `uiautomator dump` (např. `[432,265][592,425]`), nikoli podle pozice textu na screenshotu.
- **Stav:** celý experiment (přepínač `pref_camera_pro_200mp`, hooky, stringy, UI řádek, restart mapping, test count 95→96) **vrácen zpět**. Build + 27 testů prošlo, APK v4.1 bez této volby nainstalováno, `Settings.Global` klíč smazán. Nic nebylo commitnuto ani pushnuto.

---

## 51. Řádek S23 Enhancer na domovské obrazovce Nastavení (2026-12-11)

- **Zadání:** „Přidej možnost zobrazit enhancer v nastavení mezi účtem a warranty“ (m00002), následně „přidej to jako možnost do samotného s23 enhancer“ (m00232) – čili ne trvale, ale jako přepínač v aplikaci modulu.
- **Výsledek:** ✅ funguje. Nová volba **System tweaks → „Řádek S23 Enhancer v Nastavení“** (`pref_system_settings_home_row`, default `false`).
- **Implementace:** nová třída `S23_LSPosed_Module/app/src/main/java/com/s23/enhancements/SettingsHomeRowHook.java`, hook `com.android.settings.homepage.TopLevelSettings#onResume` (po `proceed()`).
  - Přepínač zapnutý → najde `top_level_warranty_care`, přečte jeho živé `getOrder()` a vloží `HomepagePreference` na `warrantyOrder - 2` plus `SecInsetCategoryPreference` na `warrantyOrder - 1`.
  - Přepínač vypnutý → obě preference odebere.
  - Třídy se načítají přes `screen.getClass().getClassLoader()` (SESL preference třídy patří Nastavení, ne modulu).
  - `HomepagePreference#setOrder()` je no-op, když `Rune.supportGoodSettings()`; proto se volá i `setOrderByGoodSettings()` (reflexivně, `NoSuchMethodException` ignorována) a pak `setOrder()`.
  - Řádek nemá click listener – stačí `setIntent(new Intent().setClassName("com.s23.enhancements", "...ui.MainActivity").addFlags(FLAG_ACTIVITY_NEW_TASK))`, framework řádky s intentem spouští sám.
- **Proč `onResume` a ne `onCreatePreferences`:** `TopLevelSettings` nedeklaruje `onCreatePreferences` (řádky skládá `DashboardFragment`), a `hookAllMethods` prochází jen `getDeclaredMethods()`, takže zděděnou metodu hookovat nelze. `onResume` je deklarovaný a běží při každém návratu na obrazovku → synchronizace musí být idempotentní (kontrola `findPreference(KEY)`).
- **Pozice/karta:** první pokus s pevným `order = -620001` skončil **uvnitř karty Samsung účtu** (řádek se vykreslil nad účtem, ne pod ním). Druhý pokus s `-690000` skončil ve **společné kartě s Warranty**. Řešení: číst order z `top_level_warranty_care` za běhu a přidat inset kategorii – teprve to dá samostatnou kartu.
  - Pořadí v `res/xml/top_level_settings.xml` (`.tools/secset/toplevel.xml`): `top_level_samsung_account -800000`, `top_level_buds_unite_top_inset_category -700000`, `top_level_buds_unite -660000`, `top_level_buds_unite_top_inset_category2 -640000`, `top_level_warranty_care -620000`, `top_level_warranty_care_bottom_inset_category -610000`.
  - `TopLevelSettings` (`.tools/secset/out2/sources/com/android/settings/homepage/TopLevelSettings.java:826`) při GoodSettings layoutu **odstraňuje všechny `SecInsetCategoryPreference`** kromě footeru a skipping sad, a chybějící insety doplňuje z `map2` (order × 10). Proto se order nesmí počítat z XML konstant, ale číst živě.
- **Doplňky:** `PrefKeys.SYSTEM_SETTINGS_HOME_ROW`, konstanta v `MainActivity` (sekce System & Updates, zařazeno do restart-cílů – `RestartRequirements`), řetězce `title_settings_home_row`/`desc_settings_home_row` v `values` i `values-cs`, instalace v `HookEntry`, test `ModuleLogicTest` 106 → 107 klíčů, README + CHANGELOG (`[Unreleased]`, anglicky).
- **Důkazy:** `adb shell uiautomator dump` na `com.android.settings/.homepage.SettingsHomepageActivity` – zapnuto: `S23 Enhancer` bounds `[256,1610]`, `Warranty and care` `[256,1785]`, `Connections` `[256,2026]`; tap na řádek → `mCurrentFocus=com.s23.enhancements/.ui.MainActivity`. Vypnuto: `S23 Enhancer` v dumpu není, `Warranty and care` se posune na `[256,1561]`.
- **Ověření na zařízení:** SM-S918B, One UI 9, release APK. Build `:app:assembleRelease` + JVM testy prošly.
- **Poznámka k testování:** `adb exec-out screencap` občas zachytí AOD/zámek místo Nastavení; spolehlivější je `am start` + `uiautomator dump`. Zámek displeje (Bouncer) blokuje dump – pomohlo `input keyevent KEYCODE_SLEEP` + `WAKEUP` a swipe.
- **Zbývá / riziko:** na buildech bez `top_level_warranty_care` (jiné CSC/One UI) se použije fallback konstanta `ORDER = -690000`, která řádek umístí pod kartu účtu, ne nad *Warranty*.

---

## 52. Zakázání systémových (OTA) aktualizací + formát data celého systému (2026-12-11)

- **Zadání:** „Přidej možnost zakázat systémové aktualizace" a „Přidej možnost změnit formát data system wide".
- **Rozhodnutí uživatele:** OTA = vypnout OTA balíčky (ne blokovat v `PackageInstaller`/`system_server`, ne hook v updatecenter); datum = sada Systém + CZ + ISO + US, bez vlastního patternu.
- **Proč ne stávající blokátor:** `pref_system_block_auto_update` blokuje jen tiché `PackageInstaller` session vybraných aplikací z Obchodu Play/Galaxy Store. Firmware OTA stahuje `com.samsung.android.app.updatecenter` (a `com.sec.android.soagent`) vlastním downloaderem, takže přes `PackageInstaller` session neprochází a blokátor na ni nestačí.
- **OTA — implementace:** `PrefKeys.SYSTEM_DISABLE_OTA_UPDATES` (`pref_system_disable_ota_updates`, výchozí vypnuto, `RestartRequirements: live`). Přepínač v sekci System tweaks s `afterSave` callbackem existujícího `switchPref` overloadu. Aplikace kopíruje vzor `applyVulkanRenderer`: root `su -c "pm disable-user --user 0 <pkg> && pm disable-user --user 0 <pkg>"` (resp. `pm enable` při vypnutí přepínače), fallback pevná Shizuku operace `IGrantService#setOtaUpdatesDisabled(boolean)` v `GrantService` (pevný seznam balíčků, žádný caller-supplied příkaz). Toasty `toast_sys_ota_disabled/enabled/fail`. Poznámka: obrazovka Aktualizace softwaru v Nastavení může po dobu zakázání hlásit chybu (balíček je zakázaný pro uživatele 0).
- **Datum — implementace:** `PrefKeys.SYSTEM_DATE_FORMAT` (`pref_system_date_format`, výchozí `""`). Picker řádek v System tweaks (vzor `pickWalletRegion`/`OneUiDialog.showSingleChoice`): hodnoty `""` (Systém – klíč se smaže), `dd.MM.yyyy`, `dd/MM/yyyy`, `MM/dd/yyyy`, `yyyy-MM-dd` (`DATE_FORMAT_VALUES` v `MainActivity`). Aplikace: `Settings.System.putString(..., "date_format", hodnota)` přímo z companion apky; pro systémovou variantu `putString(..., null)` + ověření `getString(...) == null` (`Settings.System.delete` v SDK chybí). Při selhání fallback root `settings put/delete system date_format`. Klíč je v `LOCAL_STRING_KEYS` (exportovatelný, nemirrorovaný – žádný hook ho nečte; zrcadlo by jen duplikovalo stav `Settings.System`).
- **Doplňky:** klíče v `ALL_KEYS` (OTA) / `LOCAL_STRING_KEYS` (datum) + `defaultFor`/`defaultStringFor` v `MainActivity`, řetězce `title_sys_disable_ota_updates`/`desc_sys_disable_ota_updates`/`toast_sys_ota_*`/`row_sys_date_format`/`desc_sys_date_format`/`date_format_system`/`toast_date_format_fail` v `values` i `values-cs`, test `ModuleLogicTest` 107 → 109 klíčů, CHANGELOG `[Unreleased]` (anglicky).
- **Ověření:** `:app:testDebugUnitTest` + `:app:assembleRelease` prošly 2026-12-11 (JDK 25), release APK nainstalován na SM-S918B (`adb install -r` Success). Ruční ověření přepínačů na zařízení (toast + skutečné zakázání balíčků / změna `date_format`) zatím neproběhlo.
- **Představovaná rizika:** bez rootu ani Shizuku přepínač jen zobrazí toast o selhání (stav v prefs se zapíše před pokusem o aplikaci – při příštím spuštění se OTA znovu neaplikuje automaticky, ruční přepnutí znovu zkusí); `pm disable-user` na systémových balíčcích může na některých buildech vyžadovat root a selhat i přes Shizuku shell.


---

## 53. Now Bar vypnutí média + návrat starého media playeru – mrtvý konec (2026-12-11)

- **Zadání:** „Přidej možnost vypnout Now Bar a vrátit starý media player" (10. 12.).
- **Výsledek:** ❌ **Nefunguje / mrtvý konec.** Do modulu se žádný přepínač nedostal; prototyp byl kompletně vrácen a nastavení na zařízení obnoveno do stock stavu ještě před uzavřením tohoto záznamu.
- **Co fungovalo (ale samo o sobě nestačilo):**
  - Vypnutí media chipu v status baru: `Settings.System[key_now_bar_servicebox_music] = 0` – čteno `SettingsHelper#isMediaOngoingAllowed()` (`INDEX_MEDIA_ONGOING`, SYSTEM/INT default `1`). Chování se projevilo živě (SettingsHelper nastavuje posluchač), později ověřeno živým dumpом: text „Collapsed" zmizel.
  - `Settings.Secure[media_controls_lock_screen] = 1` se přes `MediaCarouselController`/`MediaPipelineRepository` jen přečte; přepínání hodnoty nic nezměnilo – na zamykací obrazovce se klasický media carousel neobjevil. Stejný výsledek i přes Neo-proces, přes který část cesty měla vést. `Klíč` sám je jen podmínkou pro zobrazení, ne voličem starého AOSP playeru.
- **Proč to nejde:**
  - Na One UI 9 je lockscreen media cesta přestavěná (Compose `KeyguardMediaViewModel`, `MediaElementProvider`/`MediaCarouselElement`); starý AOSP `MediaCarouselController`/`KeyguardMediaController` buď není na této cestě vůbec nasazen, nebo je jeho viditelnost odvozená jinak. Žádné nastavení ani floating-feature flag (`SEC_FLOATING_FEATURE_*`, `NotiRune`, `LsRune`) pro „klasický media player" na S23U v `floating_feature.xml` neexistuje – ověřeno grepem (`SEC_FLOATING_FEATURE_FRAMEWORK_CONFIG_NOW_NUDGE_VERSION` je jediný nalezený „now" klíč a jen určuje verzi Now nudge), žádný `ScRune`/`LsRune` media flag také neexistuje.
  - Now Bar karty na AOD kreslí `aodservice` (`nowbar_card_container`, `prefsShowNowbar`), tedy proces mimo SystemUI – i kdyby chip v status baru šlo vypnout přes SystemUI hook, AOD cesta by zůstala. `now_bar_aod_enabled` (Settings.System) ovlivňuje jen AOD zaškrtávací pole, ne status-bar chip.
- **Prototyp a revert:** rozšíření v `NowBarMediaHook.java` (hook `SettingsHelper#isMediaOngoingAllowed` + zápisy obou klíčů) bylo smazáno, pref klíče, řetězce, `RestartRequirements` položky i testy vráceny; žádný commit/PR nevznikl. Na zařízení: `key_now_bar_servicebox_music` `0 → 1`, `now_bar_aod_enabled` `0 → 1`, `media_controls_lock_screen` už byl stock `1` (nedotčen), globální `s23enh_nowbar_*` a obě zrcadla prefů smazána, SystemUI PID se nezměnil (SettingsHelper změny pozoruje živě, `killall` nebyl potřeba).
- **Závěr:** nezkoušet znovu bez nové cesty (např. nového Samsung flagu v budoucím firmwaru). Pokud se někdy vrátí požadavek „starý media player", musí se nejdřív najít skutečná brána v Compose cestě (`KeyguardMediaViewModel`/`MediaCarouselInteractor`), ne nastavení výše.

---

## 54. Lze přístup z My Files sumarizace použít na NL Settings search a Now Nudge? (2026-12-11)

- **Zadání:** „dal by se stejný přístup jako u My Files sumarizace použít i na Natural-language Settings search a now nudge?"
- **Co je „přístup z My Files" přesně:** zachytit v Notes plnou SCS CLOUD identitu (`SCSTools.makeAppInfo` → apiKey/signingKey/appId/accessToken/serverUrl; dnes uloženo v paměti našeho provideru, ne v `Settings.Global`), v cílovém balíčku vynutit `AppInfo.Builder` = Notes identita + `RequestType.CLOUD` + `AuthHeader package-name=Notes` a službu delegovat na **SUMMARIZATION** – jedinou, pro kterou Notes credentials server pustí (pro EXTRACTION vrací `1025 unsupported service-params`, sekce 18). Token je vázaný na balíček/UID volajícího: cílův vlastní token s Notes apiKey dostane `401/2200` resp. `403/2201`, SA služba odvozuje `Package` z UID, ne z parametru (sekce 18, pokusy 17:44–18:48). Pozdější backendy (lokální MediaPipe, AI API) delegují tentýž `Summarizer` call site na náš provider místo SCS.
- **Krátká odpověď:** doslovný transplant Notes identity nepomůže u ani jedné funkce. Širší pattern (hook cíle + vlastní backend) dává smysl jen u Settings search, a i tam je backend jiný (lokální SSE/AppSearch, ne SCS cloud). U Now Nudge chybí celý PDE subsystém.

### Natural-language Settings search – machinery běží, settings korpus chybí

- Samsung NL search v One UI 7 S23 oficiálně neměl (jen S24/Fold6/Tab S10). V aktuálním buildu One UI 9 (SecSettings 17, 118 MB) nejsou v dexu ani resources žádné `NaturalLanguage`/`Summarizer`/`AiServices` stringy – implementace žije v `com.android.settings.intelligence` (SecSettingsIntelligence 20 MB): `search/sse/SSESearchManager`, `SSEIndexingTask` (+Worker), `SSEResultTask`, `SSECursorToSearchResultConverter`, `initSemanticSearchSupported()`/`getSupportSemanticSearch()` dotaz přes `ContentProviderClient`, embedding/AppSearch index (lokální, žádný SCS cloud).
- Funkční test na zařízení (11. 12.): v Nastavení → Hledat dotaz **`my eyes are tired`** (Samsungův vlastní příklad). Log `Semantic/SSESearchManager` spustil sémantický dotaz (`description`, `minimum_length=4`, `threshold=0.5f`, `limit=10`, `registerQuery() status: 0 took 64` ms), ale UI vrátilo **jen 3 výsledky v kategorii Apps** (My Files – App info, My Vodafone+ – App info, Device care – App info). Žádné nastavení typu Eye comfort shield / Brightness. Klasické hledání kategorií přitom běží („Results (3)" + návrhy klíčových slov).
- Závěr: brána/indexace pro S23 settings stránky do SSE indexu nebere (ekvivalent „NS pro S23" z tabulky Samsungu). Není žádný `AppInfo`/`Summarizer` call site, na který by šel nasadit Notes identitu.
- Možná cesta (stejný pattern, jiný backend): přidat `com.android.settings.intelligence` do scope modulu (zatím tam není, jen `com.android.settings` – scope změna znamená restart zygotu), hooknout `SSEIndexingTask` Worker / support check a zaindexovat settings korpus, případně hooknout `buildSSESearchResult` a přimíchat vlastní rankování. Vlastní backend by mohl být náš AI API (česky umí) – lokální MediaPipe je prakticky jen EN a na rankování se nehodí. Odhad: střední reverzní práce, ne transplant identity.

### Now Nudge – chybí PDE, ne identita

- Now Nudge (One UI 8.5+, původně S26) potřebuje **Personal Data Engine**: on-device knowledge graph nad Samsung appkami, notifikacemi a screenshoty, KEEP-šifrované úložiště osobních dat a screen recognition; zpracování je on-device, jazykově bez češtiny, vyžaduje Samsung Account.
- Na zařízení: `SEC_FLOATING_FEATURE_FRAMEWORK_CONFIG_AGENT_WITH_PDE=0`, `..._NOW_NUDGE_VERSION=2`. V SecSettings je jen `NowNudgesGalaxyAIController` (`supportsNowNudges`/`checkNowNudgeVersion`) – UI řádek. Klíče `now_nudge_enabled=1`/`now_nudge_setting=1` jsou zapnuté, ale za přepínačem nic není. `com.sec.android.app.personalization` existuje, ale je to jen **87 KB stub APK** (`/system/app/Personalization/Personalization.apk`) – žádný PDE engine ani modely.
- Notes SUMMARIZATION identita nepomůže: není volatelná služba ani call site, který by suggestiony vyráběl – chybí subsystém (PDE graph + KEEP data). Vynucení flagu by jen rozsvítilo UI, stejný mrtvý konec jako 8K HDR / Quick Share s iPhony (sekce 9.3/11).
- Jediná alternativa je vlastní reimplementace od nuly (OCR/accessibility nad obrazovkou + naše AI API + UI nad klávesnicí) – jiný projekt, citlivý na soukromí, ne „stejný přístup".
- **Stav:** jen průzkum + živý test vyhledávání; nic se neměnilo v kódu, nic commitnuto/pushnuto. V recent searches v Nastavení zůstal testovací dotaz „my eyes are tired“.

---

## 55. Settings search přes AI API – implementováno a ověřeno na zařízení (2026-12-11)

- **Zadání:** „zkus udělat settings search přes AI api" (navazuje na sekci 54).
- **Výsledek:** ✅ **Funguje.** Dotaz `my eyes are tired` → Results (8): Display (Enhanced comfort, Eye comfort shield, Turn on as scheduled, Dark mode schedule, White balance, Screen mode) + Apps. Kontrola `oled uscet sis` → Screen mode, Adaptive color tone, Eye comfort shield, Brightness, Adaptive brightness.
- **Klíčové zjištění – proč stock SSEResultTask vůbec neběžel:** `SecSearchFeatureProviderImpl.getSearchQueryTasks()` přidává SSE úlohu jen když `Rune.supportInAppAssist()` = `SUPPORT_SEARCH_IN_APP_ASSIST && Utils.isDQASupportedLanguage() && Rune.getSupportSemanticSearch()` (poslední z provideru `content://com.samsung.android.smartsuggestions.search`, metoda `is_semantic_search_supported`). Na S23 vrací false → úloha nevznikne → hook na `SSEResultTask.query` se nikdy nevolá. Aplikace z UI (Apps výsledky) pocházela z keyword úloh, sémantický JSON v logu je jen `InputUI.onQueryTextChanged → registerQuery`. Bridge proto hookuje i `supportInAppAssist() → true` (jen při zapnuté preferenci).
- **Scope:** `com.android.settings.intelligence` přidán do `scope.list`, ale LSPosed scope.list sám nezapíše do DB – na zařízení enroll přes root: do `modules_config.db` tabulky `scope` vložen řádek (sqlite3 z `/data/adb/s23tweaks/payload/airdrop/sqlite3`), pak `lspctl stop` + start `daemon --force` + `setprop ctl.restart zygote` (po potvrzení uživatele). Bez restartu zygotu nový scope neplatí a ručně startovaný daemon se nepřipojí k běžícímu system_serveru (`Modules: 0 installed`). Na čerstvé instalaci musí scope povolit uživatel v LSPosed manageru. Pozn.: `su` přes adb teď funguje (KernelSU, uid=0) – tvrzení v sekci 9 o nefunkčním su pro tenhle build neplatí.
- **Implementace (`SettingsSearchAiBridge`):** hook `SSEResultTask.query()` → stock → augment. Korpus se při prvním dotazu načte přímo z `prefs_index` DB intelligence procesu (1860–1872 položek, 282 obrazovek, jen `enabled=1`). AI řazení je **dvoustupňové** (obrazovky → položky), protože přímý dotaz s celým korpusem (197k znaků) Groq free odmítl HTTP 413. Volání jde přes nový provider `METHOD_AI_COMPLETE` (allowlist: intelligence jen pro tuto metodu) + `AiApiClient.complete(prompt, text)`. Návrat přes fabrikované `SSESearchResult` → stock `queryInternalIndexData("prefs_index", …)` vyrobí pravé `SearchResult` (titul, intent, enabled filtr). Debounce 600 ms + min. délka dotazu 8 + cache v paměti procesu. Agregátor čeká na úlohu jen 2 s (`FutureTask.get(2000, MILLISECONDS)`, jinak „Could not retrieve result in time: 24" a výsledek zahodí) → pro task id 24 prodloužen timeout na 8000 ms (hook `FutureTask.get`, podmínky: třída SearchQueryTask, mId=24, timeout=2000).
- **Integrace:** pref `pref_settings_search_ai` (PrefKeys 109→110, obě count asserce v testech upraveny), řádek v System tweaks (EN/CS stringy), `RestartRequirements` = LIVE (čte se per dotaz; načtení hooku po instalaci vyžaduje restart procesu intelligence), test allowlistu rozšířen o intelligence × METHOD_AI_COMPLETE.
- **Limity:** 2 AI volání na dotaz (latence ~2–3 s, výsledky až po dokončení úlohy; mezidoteky při pomalém psaní mohou spustit vlastní volání), vyžaduje nakonfigurovaný AI API klíč a síť, cache je jen v paměti procesu (po restartu procesu se první dotaz počítá znovu), task id 24 a názvy metod jsou build-specifické.
- **Stav:** kód v pracovním stromě (11 souborů + nový bridge), build + 39 testů prošlo, APK nainstalováno, na zařízení po testu mirror `s23enh_pref_settings_search_ai` smazán (zapíná se přepínačem v appce). **Nic commitnuto ani pushnuto.**

---

## 56. Ověření tagů: Motion Photo extras / Document scan COLOR_ENHANCE / Portrait distortion correction (2026-12-11)

- **Zadání:** „zkusit, zdali něco udělají tyto tagy" — Motion Photo extras (auto-trim, shutter-sound timing/type, VDIS, extra capture mód), Document scan COLOR_ENHANCE, Portrait distortion correction. Postup: statická analýza (dexdump Camera 17 classes2/4, floating_feature.xml, camera-feature.xml) + živé A/B na SM-S918B s dočasným testovacím buildem (vynucení tagů), pak revert a kontrola stock baseline.
- **Motion Photo extras — ✅ FUNGUJE (živě prokázáno A/B):**
  - Všechny tagy jsou `e5.d` booleany plněné builderem v `e5.f` z floating features; na S23 mají stock hodnotu **false** (log testovacího buildu: `false -> true`): `SUPPORT_MOTION_PHOTO_AUTO_TRIM_MODE` ← `SEC_..._SUPPORT_MOTIONPHOTO_AUTO_TRIM_MODE` (chybí ve floating_feature), `SUPPORT_MOTION_PHOTO_CAPTURE_MODE` ← `SEC_..._CONFIG_MOTIONPHOTO_CAPTURE_MODE="[[3,1]]"` (JSONArray length 1 → false), `SUPPORT_MOTION_PHOTO_SHUTTER_SOUND_TIMING/TYPE` ← `SEC_..._SUPPORT_MOTIONPHOTO_SOUND_TIMING/TYPE` (chybí; default hodnoty přitom existují: timing=`recording_finishes`, type=`motion_photo`), `SUPPORT_MOTION_PHOTO_VDIS` ← `SEC_..._SUPPORT_VDIS_ON_MOTIONPHOTO` (chybí). `SUPPORT_MOTION_PHOTO` je hardcoded true a `SUPPORT_POST_PROCESSING_MOTION_PHOTO=true` už ve stocku.
  - S vynuceným true: dlaždice Motion Photo v Quick controls se rozbalí na **OFF / AUTO / ON** (stock jen přepíná OFF↔ON; rozhoduje `d8.r` clinit podle AUTO_TRIM), AUTO zachycení vyrobilo funkční motion photo (4,35 MB vč. vestavěného videa), a obrazovka Nastavení → Motion photos získá řádky **Motion capture range** (Before and after shutter / Before shutter only), **Audio feedback** (Camera shutter sound / Recording finished sound) a **Timing** (When picture is taken / When recording finishes). Po revertu ověřeno zpět na toggle bez AUTO.
  - VDIS sub-tag (`MOTION_PHOTO_VDIS_INFO_CALLBACK` v maker callbackech) se vizuálně A/B neověřoval (statická scéna) – staticky je to maker callback pro VDIS info k motion videu.
- **Document scan COLOR_ENHANCE — ⚠️ Není to Java tag, forcing nedává smysl:**
  - V `e5.d` žádný COLOR_ENHANCE support tag neexistuje (prohledáno classes2 i classes4). `TASK_COLOR_ENHANCEMENT_{AUTO,BW,GRAY,LIGHT}` + `TASK_DEFAULT_COLOR_ENHANCEMENT` jsou konstanty scanner SDK (`DocumentScanRectify$SSParam`, `SmartScanRectify$SSParam`) a `CAPABILITY_DEFAULT_COLOR_ENHANCEMENT` je hodnota capability enumu vexfwk frameworku.
  - Podporu rozhoduje nativní engine: `DocumentScanRectify.getSupportedTaskList()` se ptá `nativeGetTaskSupportStatus(id)` pro id 0..10; SmartScanRectify používá `nativeInitTask/nativeGetProperty`. Java/LSP forcing nativní schopnost nepřidá (stejná třída mrtvého konce jako 8K HDR flag).
  - Stock S23: `smart_scan.samsung.v2` je v `SEC_..._CONFIG_VENDOR_LIB_INFO`, `SEC_..._DOCUMENTSCAN_SOLUTIONS=AI_DEWARPING,SHADOW_REMOVAL,DEBLUR,OBJECT_REMOVAL`, takže `SUPPORT_SMART_SCAN` i `SUPPORT_DOCUMENT_SCAN_OBJECT_REMOVAL` jsou true už stock. Jestli nativní engine hlásí color-enhancement úlohy jako podporované, se nepodařilo živě spustit (skener se při focení tašky na stole neinicializoval, žádné DocScan logy) – je to vlastnost nativní knihovny, ne tagu.
- **Portrait distortion correction — 🟡 Java strana ano, nativní efekt neprokázán:**
  - Stock: `SEC_FLOATING_FEATURE_CAMERA_CONFIG_SINGLE_PORTRAIT_DISTORTION_CORRECTION` v obou floating_feature.xml **chybí** → `FeatureProvider.e()` vrací `""` → `SecSelfieCorrectionNode` má `HAS_DUAL_PIXEL_FEATURE=false`, `HAS_LIGHT_MAP_FEATURE=false` (clinit testuje `contains("DPD")` / `contains("LIGHTMAP")`) a `SecSingleBokehNode.onInitialized` posílá prázdný string přes `NATIVE_COMMAND_SET_BOKEH_SELFIE_CORRECTION_FEATURE` do nativního uzlu. UW/WIDE distortion přitom stock mají hodnoty (system: `0,109,2,22011703,4000,3000,1,0,60,0`, resp. wide `...0,150,60,0`; vendor wide je nulový).
  - S vynuceným `"DPD,LIGHTMAP"`: log `SEC_..._SINGLE_PORTRAIT_...:  -> DPD,LIGHTMAP` při inicializaci portrétního uzlu, `SecSingleBokehNode` se zinicializoval normálně, živý blur i 2 portrétní fotky vznikly bez pádu. Java booleany tím pádem překlápí na true a string jde do nativního příkazu.
  - Ale skutečný formát hodnoty na zařízeních, která ji mají, není známý (UW/WIDE mají číselné parametry) – nativní `single_bokeh.samsung.v2` s vymyšleným token-stringem nemusí distortion reálně aplikovat. Vizuální A/B na statické scéně nebylo průkazné. Samotné vynucení stringu tedy není důkaz funkční korekce; pravděpodobně by bylo potřeba správný device-specific parametr (např. z jiného modelu).
- **Stav po průzkumu:** testovací úpravy v `HookEntry` (vynucení 5 motion tagů + portrait floating + DocScan/SmartScan sondy) **vráceny** (`git checkout`), stock build z commitu `06603f8` reinstalován a baseline ověřena (Motion Photo jen toggle OFF↔ON, žádné forced logy). Pracovní strom čistý (jen dřívější netrackované `docs/`). Nic nového necommitnuto. Motion Photo tagy jsou kandidátem na trvalou funkci (prokázaně fungují), ale implementace vyžaduje vlastní pref a rozhodnutí uživatele.

---

## 57. Motion Photo extras – implementováno jako preference (2026-12-11)

- **Zadání:** „implementuj Motion Photo extras" (navazuje na sekci 56).
- **Implementace:** nová preference `pref_camera_motion_photo_extras` (výchozí **vypnuto**, jako ostatní experimentální zásahy do kamery). `HookEntry`: pole `CAM_MOTION_PHOTO_TAGS` (AUTO_TRIM_MODE, CAPTURE_MODE, SHUTTER_SOUND_TIMING, SHUTTER_SOUND_TYPE, VDIS) vynucena na true v `forcedBooleanTag()` jen při zapnuté preferenci; čtení v `hookCamera` i `reloadCamPrefs` (nové pole `mCamMotionExtras`, přidané i do logu „Camcorder prefs loaded"). UI: řádek v sekci Camera photo (EN/CS stringy `title/desc_camera_motion_photo_extras`), `ALL_KEYS` + `defaultFor=false`, `RestartRequirements` = camera balíček (process-start read). Počty klíčů v testech 110→111 (obě asserce).
- **Ověření na zařízení:** build + 39 testů OK (čerstvý běh). Po instalaci a `settings put global s23enh_pref_camera_motion_photo_extras 1`: log `motionExtras=true` a všech 5 tagů `false -> true`; nabídka Motion Photo obsahuje chipy OFF/**AUTO**/ON. Po testu mirror smazán – zapíná se přepínačem v appce (po zapnutí restartovat Fotoaparát).
- **Stav:** kód v pracovním stromě (8 souborů + tato poznámka), **necommitnuto** (čeká na pokyn uživatele, stejně jako sekce 56).

---

## 58. aptX / aptX HD – stav na S23 a v s23-ultra-tweaks (2026-12-11)

- **Zadání:** „šel by zprovoznit aptx? koukni sem D:\repositories\s23-ultra-tweaks".
- **aptX HD už je v tweaks repu hotový** (tweak #50 `aptxhd`): Samsung dodává aptX HD enkodér v `libbluetooth_jni.so`, ale `isSupportedCodecSs()` vrací false pro codec type 3 („Disable APTX HD"). Patch 1 bajtu (`cmp w8,#3 -> #7`, offset 9804017) + `aptx_hd` v `persist.bluetooth.samsung.a2dp_offload.cap`; patched kopie se bind-mountuje přes APEX knihovnu. Ověřeno v repu na SM-S918BXXSAGZK4 (registrace v `codecConfigOffloading`, MD5 stock `c4064afd…` == zařízení 11. 12.).
- **Na tomto zařízení teď aktivní není:** `aptxhd` není v `/data/adb/s23tweaks/choices`, žádný bind mount (`mount | grep bluetooth_jni` prázdný), cap prop je `sbc-aptx-ssc-hifi` bez `aptx_hd`. Aktivace = vybrat aptxhd v modulu (webroot/installer), pak v Developer options → Bluetooth audio codec → aptX HD se sluchátky aptX HD; Separate app sound (MultiSound) musí být vypnutý pro HW offload.
- **aptX classic už funguje stock:** `dumpsys bluetooth_manager` hlásí `aptX: 3001` (typ 2, priorita 3001), `aptX HD: -1`, `LDAC: 5001`; offload cap obsahuje token `aptx`. V knihovně je plný aptX enkodér (`a2dp_vendor_aptx_encoder.cc`, „name: aptX").
- **aptX Lossless přes tento patch nepůjde:** v A2DP codec výpisu žádný lossless typ není (jen LE-Audio aptX Adaptive stringy/things v Samsung HAL typu `SehAptxAdaptive*` pro jinou cestu); lossless by vyžadoval podporu přímo ve stacku/offload firmwaru, ne jen Java/native gate.
- Nic se neaplikovalo ani neměnilo na zařízení (jen čtení MD5/props/dumpsys + stažení knihovny do /tmp pro strings analýzu).

---

## 59. aptX HD v Enhanceru – implementováno jako root-apply přepínač (2026-12-11)

- **Zadání:** „šel by přidat do enhanceru?" → zvolena varianta A (root apply přepínačem, bez nového scope a bez ruční DB úpravy).
- **Implementace:** nová třída `AptxHdUnlock` (pattern podle `CcFeatureUnlock`/`applyNetworkModeUnlock`): přes root (`ShellExec`, mount přes `runSuM`) ověří MD5 stock/patchnuté knihovny, zkopíruje stock `libbluetooth_jni.so`, zapatchuje 1 bajt na offsetu 9804017 (`printf '\035'` = 0x1D, `cmp #3→#7`), ověří patched MD5, bind-mountne přes APEX cestu, doplní `aptx_hd` do `persist.bluetooth.samsung.a2dp_offload.cap` (původní hodnota se zálohuje do `/data/adb/s23enh/aptxhd/cap.undo` a při vypnutí obnoví). Jen pro S918BXXSAGZK4 (MD5 gated). Přepínač v Connectivity (`pref_aptx_hd`, výchozí off, LIVE restart requirement, EN/CS stringy + toast hlášky), volá se z `afterSave` switch handleru; import nastavení ho také aplikuje. Po rebootu se mount obnoví při otevření aplikace (kontrola v `onCreate` jako u network-mode unlocku), pokud je pref zapnutý.
- **Dva reálné problémy nalezené při ověření na zařízení:**
  1. Runtime bind-mount sám o sobě nestačí: zygote dává BT procesu vlastní APEX mount nad bind (BT pak mapuje stock inode a dál loguje „Disable APTX HD"). Funguje až po restartu zygotu (mount v init ns je pak vrchní, stejně jako při boot-apply v tweaks modulu) — `apply()` proto po nové montáži dělá `setprop ctl.restart zygote` (měří se přes inode v `/proc/<btpid>/maps` vs stat cílové cesty).
  2. Reflexe `SystemProperties.get` vrací v našem (neprivilegovaném) procesu prázdno → cap prop se původně ořízl jen na `aptx_hd`. Hodnota se teď čte přes `getprop` binárku a `ensureCap` při podezřelé hodnotě bez `sbc` opravuje z undo souboru.
- **Ověření na zařízení:** build + 40 testů OK (nový test cap tokenu). Po aplikaci: cap = `sbc-aptx-ssc-hifi-aptx_hd`, MD5 cílové cesty = patched, inode v maps BT procesu sedí, log stacku už nehlásí „Disable APTX HD" a registruje offloading capability `APTX_HD (44100/48000 Hz, stereo, 24 bit)`. Dumpsys priorita aptX HD zůstává −1 (uložená priorita ze stock éry) — skutečná volba vyžaduje připojené aptX HD sluchátka v Developer options (MultiSound vypnutý pro HW offload), což bez receiveru nejde živě otestovat. Stejné důkazy jako u tweaks modulu.
- **Stav:** kód v pracovním stromě (nový `AptxHdUnlock` + PrefKeys/MainActivity/RestartRequirements/stringy/testy + poznámky sekcí 56–59), **necommitnuto**. Na zařízení je aptX HD aplikované (pref v lokálních prefs true z testu, mount aktivní).

---

## 60. Audit restart požadavků (RestartRequirements) – opravené klasifikace (2026-12-11)

- **Zadání:** „zkontroluj, jestli všechny funkce mají správně nastavené tagy co restartovat při vypnutí/zapnutí". Metoda: pro každý klíč se ověřilo, kde/kdy se čte (install-time gate vs per-call `isPref` vs ContentObserver vs přímý zápis/actions) a porovnalo s třídou LIVE/PACKAGES/ZYGOTE.
- **Špatně (funkčně vadné) – opraveno:**
  - `SYSTEM_VULKAN_RENDERER`: bylo LIVE, je **ZYGOTE**. `applyVulkanRenderer` jen nastaví prop `debug.hwui.renderer`; HWUI ji čte při inicializaci procesu, běžící aplikace se nepřepnou. Zygote restart je praktická cesta (jako u hotspotu).
  - `AOD_CLOCK_WEIGHT/WALLPAPER`: bylo ZYGOTE, je **PACKAGES(lockscreen)**. Hodnoty se počítají v `aod.ha6.<clinit>` z `SemFloatingFeature.getInt` — stačí restart AOD služby (tu `applyAodClock` při přepnutí stejně killalluje), celý zygote není potřeba.
- **Zbytečné restarty odstraněny (PACKAGES→LIVE, hooky instalované bezpodmínečně + per-call čtení):** `DISPLAY_ONEHAND_BLACK_BG` (per-call helper v EasyOneHand), `SYSTEM_SHOW_WIFI_PASSWORDS` + `SYSTEM_APP_INFO_DETAILS` + `SYSTEM_FP_IMPROVE_ACCURACY` (per-call v Settings hoocích/controllers), `LOCKSCREEN_CHARGING_INFO` (ContentObserver na mirroru), `LOCKSCREEN_WIDGET_ROWS` (per-call `getIntPref` v `getRow/isBiggerSize`), `RECENTS_*` ×4 (per-call při tvorbě menu v `insertBelowAnchor`), `GALAXY_STORE_NO_ADS` a `QUICKSHARE_TAP_TO_SHARE` (per-call `isPref` v hoocích). Tyto přepínače už nevyvolají Apply restart.
- **Ponecháno záměrně:**
  - `CAMERA_*` PACKAGES(camera) – hodnoty se latchují v `reloadCamPrefs` (process-start čtení).
  - `DISPLAY_ACTION_TIMEOUT/ADAPTIVE_COLOR_TONE/SCREEN_MODE/SCREEN_TIMEOUT/UNLOCK_FONTS` PACKAGES(settings) – původní záměrný pin (test `testAllPrefKeysCoveredByExportImportAndRestartTargets`), byť hooky vypadají per-call; bezpečnější varianta, restart Nastavení je levný.
  - `SYSTEM_BATTERY_INFO` PACKAGES(settings) – `hookBatteryInfo` při vypnuté preferenci vůbec neinstaluje hooky (early return).
  - `TELEPHONY_CALL_RECORDING`, `NETWORK_MODE_UNLOCK`, `SYSTEM_SAMSUNG_WALLET_*` PACKAGES – CSC/hodnoty čtené při startu procesů + carrier file mount.
  - `WIFI_HOTSPOT_6GHZ` ZYGOTE (props vč. `ro.product_ship` zmrazeného v Build při initu zygotu).
  - `CSC_ALL_COUNTRY_ISO` LIVE – CSC hook sám per-call vrací TRUE; spotřebitelé jsou UI kontroly běhové dostupnosti. (Kdyby nějaký proces hodnotu snapshotoval při preload, bylo by potřeba ZYGOTE — u tohoto klíče není známý takový konzument.)
  - Zbytek LIVE ověřen jako per-call (`SB_*`/`NOTIF_*`/`SHADE_LAG_FIX` vč. observerů, `ADB_VPN`, summary backendy, `SETTINGS_SEARCH_AI`, `APTX_HD` jako akce při přepnutí, přímé zápisy do Settings jako `SYSTEM_DATE_FORMAT`) nebo jako interní stavové klíče.
- **Testy:** asserce v `testEveryPreferenceHasRestartRequirement` rozšířeny o auditované klíče (Vulkan ZYGOTE, AOD PACKAGES+balíček, AdaptiveTone PACKAGES+settings, BatteryInfo PACKAGES, MotionExtras PACKAGES, AptxHd LIVE). Build + 40 testů OK, APK nainstalováno, aplikace startuje. Změny necommitnuté (sedí s předchozími sekcemi 56–59).

---

## 61. Neustálé restarty zygotu – příčina v aptX re-apply kontrole (2026-12-11)

- **Zadání:** „co způsobuje neustálé zygote restarty na telefonu".
- **Příčina (v našem kódu):** `MainActivity.onCreate` při zapnuté `pref_aptx_hd` volá re-apply, pokud `AptxHdUnlock.isApplied()` vrátí false. `isApplied()` (původně) spoléhal na porovnání inode souboru z `stat` v našem mount namespace s inode v `/proc/<btpid>/maps` — stejný soubor ale přes APEX dm mount a přes bind mount vykazuje různá inode čísla, takže kontrola vracela false **i v korektně aplikovaném stavu**. Následný `apply()` pak přes patched větev volal `restartZygote()` při každém otevření aplikace (log „aptX HD: restarting zygote…", např. 21:53:19, 21:55:46, 21:56:52 — pokaždé těsně po startu MainActivity).
- **Oprava:** `btLoadedPatched()` místo inode porovnání ověřuje MD5 přímo přes namespace BT procesu (`md5sum /proc/<pid>/root<apex cesta>`) pro všechny pidy z `pidof com.android.bluetooth`; `isApplied()` navíc vyžaduje `sbc` token v cap prop (oprava případné ořízlé hodnoty z dřívějšího bugu s reflexí). Po opravě se re-apply v ustáleném stavu nespouští.
- **Ověření:** po instalaci opraveného buildu zůstal PID zygotu64 při dvou po sobě jdoucích spuštěních aplikace stabilní (žádné nové „restarting zygote" logy), cap je `sbc-aptx-ssc-hifi-aptx_hd`, BT má patchnutou knihovnu namapovanou. Build + 40 testů OK; změny (sekce 60 + tento fix) zatím necommitnuté.

---

## 62. aptX HD podle standardního ZYGOTE toku (Apply → potvrzení → restart) (2026-12-11)

- **Zadání:** „pokud funkce potřebuje restart zygote, tak to udělej jako u ostatních: zápis do tabulky → tlačítko apply → dotaz na restart → restart" (navazuje na sekci 61).
- **Změna toku:** `pref_aptx_hd` přeřazena z LIVE do **ZYGOTE** v `RestartRequirements` (přepínač nese suffix „(Restart)", změna zapíše pending zygote flag přes `noteRestartTargets`). `AptxHdUnlock` už sám nikdy nerestartuje: `prepareApply()` jen připraví patched kopii + mount + cap, `prepareRemove()` jen odmontuje a obnoví cap; skutečný restart dělá až `restartZygoteNow()` v Apply toku, který před spuštěním restartovacího skriptu volá `prepareForRestart(pref)` (přípravu podle aktuální hodnoty přepínače — mount tedy vznikne/obnoví se vždy těsně před restartem, i po rebootu). Po rebootu se při otevření aplikace příprava obnoví a pending zygote restart se označí (FAB), ale **nerestartuje** — čeká na ruční Apply (tím je smyčka ze sekce 61 odstraněná konstrukčně, ne jen lepší kontrolou). `btLoadedPatched()` (root-md5 přes `/proc/<pid>/root`) zůstal jen pro `isApplied()` detekci při startu.
- **Další nalezený bug při ověření:** toybox `mountpoint -q` hlásí false i pro platný file bind mount nad APEX cestou → kontroly vázané na mountpoint mount vídávaly jako nepřítomný a vrstvily další mounty a `umount` pak nestačil. `isMounted()` teď čte `/proc/self/mountinfo` (su -M capture), `prepareRemove()` odmontovává ve smyčce (max 3×), dokud mountpoint z mountinfo nezmizí.
- **Ověření celého cyklu přes UI na zařízení:** ON: přepínač zapnut → příprava (cap doplněn, mount aktivní, zygote PID beze změny) → Apply → dialog „Restart zygote?" → Restart → po restartu BT registruje `APTX_HD` capability, log „Disable APTX HD" chybí. OFF: přepínač vypnut → příprava (stock MD5 zpět, cap obnoven na `sbc-aptx-ssc-hifi`, zygote PID beze změny) → Apply → potvrzení → restart → stack opět loguje „Disable APTX HD", priorita −1, MD5/cap stock. Build + 40 testů OK; na zařízení necháno ve stavu OFF (přepínač vypnutý). Změny necommitnuté (se sekcemi 60–61).

---

## 63. Měření QS lagu a posílení Shade Lag Fixu (2026-12-12)

- **Zadání:** „zkus sám nyní změřit, co způsobuje quick settings lag a jak ho snížit" + „restartuj systemui, počkej 30 sekund a proveď všechny testy znovu".
- **Metoda:** `dumpsys gfxinfo` (framestats per window), `simpleperf` na SystemUI, opakované cykly panelu (hudba přes Gladix/Echo session běžela). Starý fix bez hudby ≈ stock (janky 5,5 % vs 4,8 %) — bez přehrávání wave neběží a fix nemá co řezat.
- **Co QS lag skutečně stojí:** expanze panelu — špičky `PerformTraversals` a RenderNode prepare (Compose QS panel) na začátku otevření; simpleperf je rozptýlený (RenderNode/Compose layout/skia pipeline), žádný single hotspot v našich hoocích. p99 framů ~48–57 ms v obou polohách fixu — tohle je stock náklad panelu, ne wave.
- **Kontaminace měření:** jeden běh ukázal falešných 20 % janky — AP teplota 59,9 °C (throttling) + churn po pádu LSPosed daemonu (sám se zvedl přes emulated soft reboot). Nesouvisející `com.samsung.android.app.galaxyregistry` běžel trvale ~96 % CPU (pozorování, ne náš modul).
- **Hlavní nalezený waste (stock):** po zavření panelu `NotificationShade` dál kreslí ~120 fps (612–726 framů/6 s) při hrající hudbě — wave řetěz běží na display rate i při zavřeném panelu. Starý replay navíc volal `postInvalidateOnAnimation()`, takže ani s fixem řetěz neustal (jen byla levnější cesta).
- **Změny v `ShadeLagFixHook`/`ShadeLagFixPolicy` (necommitnuté):**
  - `WAVE_FPS_CAP` 60 → **30**.
  - Pacing replaye: `postInvalidateDelayed(33 ms)` místo per-vsync — při zavřeném panelu řetěz umře (idle **3 framy/6 s** místo 726), při otevřeném panelu wave dál animuje (~30 fps).
  - Nový hook `ValueAnimator#setDuration`: QS/shade animátory (stack-sniff `quicksetting`/`.shade.`/`NotificationPanel`, bez `toLowerCase` alokací, limit 24 framů) se škálují na **0,6×** délky → méně expanzních framů.
- **Ověření (`cmd statusbar` cykly, hudba hraje, build s pacingem):** ON: 1927 framů, janky 6,38 %, slow UI 120, slow issue 34, p95 27 ms vs OFF: 2290 framů, 6,81 %, 151, 50, p95 25 ms. Mírné zlepšení napříč metrikami; jasný přínos je hlavně eliminace idle wave. Čistý rerun předchozího buildu (cap 30 + anim scale, bez pacingu) byl ON/OFF statisticky shodný — měření má vysoký šum.
- **Poznámky k měření:** `input swipe` z launcheru přestal spolehlivě otevírat shade (použit `cmd statusbar expand-settings/collapse`); na zařízení vrácen `screen_off_timeout=120000` a `pref_shade_lag_fix=1`. Build + unit testy OK.

---

## 64. Enhanced processing / high-performance mode (2026-12-14, necommitnuté)

- **Zadání:** z read-only průzkumu zařízení vybrat jeden kandidát a přidat ho („přidej jenom 5"). Bod 5 = „Enhanced processing" (výkonový režim), v NOTES §9 jako K7.
- **Recon před implementací:** oba floating-feature tagy na S23 opravdu chybí (`COMMON_SUPPORT_HIGH_PERFORMANCE_MODE`, `SYSTEM_SUPPORT_ENHANCED_CPU_RESPONSIVENESS` — ověřeno čtením `floating_feature.xml`). Scan dexu `com.samsung.android.lool` (Device care) našel všechny tři relevantní klíče (`…_HIGH_PERFORMANCE_MODE`, `…_ENHANCED_CPU_RESPONSIVENESS`, `…_ENHANCED_PROCESSING`) plus třídy `PerformanceProfileProcessor`, `EnhancedCpuTile`, `ProcessingSpeedTile` a res klíče `key_battery_advanced_menu_enhanced_cpu` / `dc_enhanced_processing`.
- **Implementace (názvy podle existujících vzorů):**
  - `PrefKeys.SYSTEM_HIGH_PERFORMANCE_MODE = "pref_system_high_performance_mode"`, default **false** (opt-in; teplo/spotřeba).
  - `HookEntry.hookFloatingFeatures`: v `SemFloatingFeature.getBoolean/getString/getInt` vrací při zapnuté preferenci pro klíče obsahující `HIGH_PERFORMANCE_MODE` / `ENHANCED_CPU_RESPONSIVENESS` / `ENHANCED_PROCESSING` hodnoty `true`/`"TRUE"`/`1`. Jednorázový log marker „Forcing high-performance floating feature: …" (pole `sHighPerfTagLogged`).
  - `RestartRequirements`: **PACKAGES(com.samsung.android.lool)** (Device care cachuje dostupnost při startu procesu).
  - Scope: přidán `com.samsung.android.lool` do `scope.list` i `arrays.xml`. **Pozor:** u existující instalace se scope z APK sám nepřevezme — potvrzeno čtením LSPosed DB (`modules_config.db`, tabulka `scope` lool neobsahovala). Uživatel musel scope povolit ručně v LSPosed manažeru; bez toho se modul do loolu nenačte.
  - UI: přepínač v sekci System tweaks (`title_sys_high_performance_mode` / `desc_…`, EN+CS), `KEY_SYSTEM_HIGH_PERFORMANCE_MODE` v ALL_KEYS i default-false seznamu. Testy: počty klíčů 122 → 123 (2 místa). CHANGELOG `[Unreleased]` (včetně chybějícího bulletu k Shade Lag Fixu ze sekce 63).
- **Ověření na zařízení (SM-S918B, CSC TPA):**
  - Build + unit testy OK, APK nainstalován. Po ručním povolení scope: `onPackageReady pkg=com.samsung.android.lool` v logu a při zapnuté preferenci marker „Forcing high-performance floating feature: SEC_FLOATING_FEATURE_COMMON_SUPPORT_HIGH_PERFORMANCE_MODE". A/B: s pref OFF marker není. Na zařízení ponechán pref **OFF** (výchozí).
  - **UI plochy prověřeny beze změny:** stránka Baterie v Nastavení (čerstvý proces Settings) řádek Performance/Enhanced nemá; lool `BatteryActivity` ukazuje jen profily Light/Standard; `BatteryAdvancedMenuActivity` jen položky nabíjení. Přímý start `EnhancedProcessingActivity` hlásí „class does not exist" — deklarace je v manifestu, ale třída v S23 buildu loolu chybí (vyčištěno R8), takže obrazovku nelze injekcí tagů zobrazit.
  - Zbývající neověřená cesta: QS dlaždice `EnhancedCpuTile` / `ProcessingSpeedTile` (třídy v dexu jsou) — dostupnost v editačním seznamu QS dlaždic se zařízením neověřila (uživatel může zkusit dlaždici přidat ručně).
- **Závěr:** injekce tagů funguje na API úrovni a je připravená; viditelný efekt závisí na povrchu, který Samsung v S23 buildu loolu ponechal (aktivita chybí). Riziko chování při zapnutí = teplo/spotřeba, proto default OFF. Změny necommitnuté (včetně sekce 63).

---

## 65. RE: Device care (lool) — co tagy skutečně dělají; oprava sekce 64 (2026-12-14)

- **Oprava sekce 64:** `EnhancedProcessingActivity` v loolu **existuje** (class_def + kód přítomen; `am start` přes komponentu selhal kvůli permission/exportu, přes akci `com.samsung.android.sm.ACTION_ENHANCED_PROCESSING` padá na `SecurityException: requires com.samsung.android.sm.permission.ACCESS_PROCESSING_SPEED`). Tvrzení „třída chybí" bylo špatně.
- **Metoda:** vlastní dex xref + ruční disassembly (REA jadx nástroje nedostupné — chybí `REA_JADX_MCP_JAR`; hostí jadx CLI padá na vadném záznamu v `~/.jadx` plugins.json). APK: `com.samsung.android.lool` (29 MB, 10260 tříd).
- **Gate metody (obfuskované názvy, ověřeno kódem):**
  - `Lbf/e;->c()Z` = `SemFloatingFeature.getBoolean("…_ENHANCED_PROCESSING")` (nová generace).
  - `Lbf/c;->c()Z` = `getBoolean("…_ENHANCED_CPU_RESPONSIVENESS")` (legacy).
  - `Lre/c;->f(Context)String` = `"1"` když `HIGH_PERFORMANCE_MODE` && `DYN_RESOLUTION_CONTROL` neprázdné && `isMainUser`, jinak `"0"`.
  - `Lke/b0;->c()Z` = `getBoolean("…_ENHANCED_APP_LAUNCH_RESPONSIVENESS")` (ZLA/RamUtils; modul neforsuje).
- **HIGH_PERFORMANCE_MODE → legacy Boost Mode:** jediný konzument je `Lre/c;->b(Context)` (init v loolu), který výsledek zapisuje jako JVM property `System.setProperty("setting.performance.mode", "1"/"0")` (a při `"1"` dál čte `DEF_PERFORMANCE_MODE`). `BootCompletedService` pak čte property `setting.performance.mode.defhigh` + SharedPreferences `performancemode/first_boot` a broadcastuje `BOOST_MODE_NOTIFICATION` do Settings. Na One UI 9 je Boost Mode mrtvá větev — žádný viditelný efekt.
- **ENHANCED_PROCESSING → tri-state režim:** `Lbf/e;->d(I)V` (validace 0..2) zapisuje `Settings.Global enhanced_processing=<0/1/2>` a synchronně `sem_enhanced_cpu_responsiveness=<0/1>` (1 pokud >0), plus synchronizuje QS dlaždici přes `StatusBarManager` (`re/d.q/r`). Stavy dle logů v `BootCompletedService`: OPTIMIZED (0) / MAXIMUM (2); při prvním bootu s podporou nastaví MAXIMUM. `Lbf/c;->a(Z)` je legacy binární varianta (pouze statusbar tile sync, klíč `sem_enhanced_cpu_responsiveness`).
- **Dostupnost (entry pointy při gate=true):** (1) `SettingsDevicecareSearchProvider.h()` přidá do indexu řádek s `EnhancedProcessingActivity` (Settings search); (2) QS dlaždice `EnhancedCpuTile` volí bridge: gate true → `bf/d` (nový, tri-state přes `enhanced_processing`, detailní RemoteViews se 3 přepínači), gate false → `bf/b` (legacy, binární přes `sem_enhanced_cpu_responsiveness`); `ProcessingSpeedTile` používá `bf/d` vždy; (3) Routines SDK `isSupported` + akce; (4) dashboard Device care (`ui/i` observuje oba Global klíče + `sem_low_heat_mode`).
- **Spotřebitelé klíčů mimo lool:** v loolu jen výše uvedení (UI/Routines/boot-restore tile stavu). Vlastní perf efekt (CPU governor apod.) by musel číst framework — v loolu není; na S23 byl stav klíčů `enhanced_processing=null`, `sem_enhanced_cpu_responsiveness=0`, `sem_low_heat_mode=0`.
- **Živé ověření:** marker v logu potvrzuje vynucení při ON. Settings search s ON výsledek „Enhanced processing" **neukázal** (index Settings Intelligence je cachovaný; force-stop intelligence nepomohl). QS dlaždice `ProcessingSpeedTile` přidaná do `sysui_qs_tiles` (na začátek seznamu) se po restartu SystemUI nevykreslila (komponenta pravděpodobně disabled na S23 buildu; test přerušen zamykací obrazovkou — Bouncer/PIN). Po testu QS dlaždice přesně obnoveny (1575+ znaků původní seznam), modul pref OFF, Global klíče beze změny.
- **Závěr:** vynucení tagů má reálný kódový efekt (property `setting.performance.mode=1`, gate pro search indexaci a výběr tile bridge), ale na S23 buildu jsou entry pointy buď cachované (search index), nebo nedostupné (disabled tile komponenta, activity za signature permissioní) — bez rebuild indexu/re-enablu komponenty z toho uživatel nic neuvidí. Případný další krok by byl re-enable komponent dlaždic + rebuild search indexu (mimo scope modulu přes hooky).

---

## 66. Enhanced processing odstraněno z aplikace (2026-12-14, necommitnuté)

- **Zadání:** „přepínač z aplikace odstran" (po RE v sekci 65, kdy se ukázalo, že funkce nemá na S23 dosažitelný efekt).
- **Odstraněno kompletně (bod 5 ze sekce 64):** `PrefKeys.SYSTEM_HIGH_PERFORMANCE_MODE`, větve v `HookEntry.hookFloatingFeatures` (+ helper `isHighPerformanceFloatingKey`, marker pole `sHighPerfTagLogged`), `RestartRequirements` položka PACKAGES(lool), `com.samsung.android.lool` ze scope (`scope.list` + `arrays.xml`), UI přepínač v MainActivity (KEY konstanta, ALL_KEYS, default-false seznam, `switchPref` řádek), stringy EN/CS, CHANGELOG `[Unreleased]` bullet. Počty klíčů v testech zpět 123 → 122. Grep na `HIGH_PERFORMANCE|high_performance` v `app/src` = 0 nálezů.
- **Ověření:** build + unit testy OK, APK nainstalován. Vyhledávání v aplikaci modulu na „Enhanced processing" → „No matching settings". Osiřelý mirror klíč `s23enh_pref_system_high_performance_mode` na zařízení smazán (`settings delete`, hodnota null). Global klíče `enhanced_processing`/`sem_enhanced_cpu_responsiveness` nikdy nebyly zapsány (stále null/0).
- **Poznámka ke scope:** modul se do loolu stále načítá, protože ručně povolené scope v LSPosed DB (uživatel, sekce 64) převládá nad APK scope — vynucovací marker už nepadá (kód větví pryč). Pro úplné vyřazení loolu stačí odebrat scope v LSPosed manažeru; není nutné.
- Změny necommitnuté (včetně sekcí 63–65).

---

## 67. Vypnutí auto memory cleaning v Device care (2026-12-14, necommitnuté)

- **Zadání:** „přidej možnost vypnout auto memory cleaning v device care".
- **RE nálezy (dex xref + disassembly loolu, viz sekce 65 metoda):**
  - Funkce = „Advanced cleanup memory" v AutoOptimization (`ki.b` = AutoOptimizationRepo, fragment `ki.a` hostí `AutoOptimizationActivity`).
  - Stav: SharedPreferences `pref_sm_security.xml`, klíč `auto_opt_advanced_cleanup_memory` (int; zařízení: **1 = zapnuto**, navíc `last_7_day_clean_count=106`). Žádný Settings.Global klíč.
  - `ki.b.c()Z` = rozhodnutí/UI: `1` → true jen před polednem (hodinová podmínka), `0` → false, unset → true. Volá ho fragment (stav přepínače, `onResume`/`onClick` toggle logika) a exekutor `e()` (výsledek se tam dál nepoužívá — jen log „CleanUpMemory check").
  - Exekutor: `AutoOptimizationService.onHandleIntent(ACTION_AUTO_OPT_SERVICE)`: `d()` (`auto_opt_enabled` master) → `a()` (obrazovka vypnutá) → `e()` provede čištění (vh/b úkol 1003, Chimera swap po poledni, broadcast disk defrag) → `f(d())` přeplánuje. `e()` je jediný vstup exekuce z této cesty; ruční QuickCleanService jde jinudy.
  - CSC větev `DISABLEAUTOCLEAN` (sekce 65) míří na property `storage.junk.autoclean` — v loolu žádný konzument (JVM property pro framework junk cleaner), pro memory cleaning nepoužito.
- **Implementace:**
  - `PrefKeys.SYSTEM_DISABLE_AUTO_MEMORY_CLEANING = "pref_system_disable_auto_memory_cleaning"`, default false.
  - `HookEntry.hookAutoMemoryCleaning` (instalován pro balíček `com.samsung.android.lool` v `onPackageReady`): hookuje `ki.b.c()Z` → při zapnuté preferenci `false`, a `ki.b.e()V` → při zapnuté preferenci přeskočí tělo (return null). Jednorázový marker „Auto memory cleaning disabled (Device care gate forced off)".
  - `RestartRequirements`: **LIVE** (per-call `isPref`, hook instalován bezpodmínečně).
  - Scope: `com.samsung.android.lool` vrácen do `scope.list` + `arrays.xml` (v DB manažeru už byl povolený ze sekce 64, takže na tomto zařízení funguje okamžitě po instalaci).
  - UI: přepínač v sekci Privacy & system tweaks (EN/CS), počty testů 122 → 123, CHANGELOG `[Unreleased]`.
- **Ověření:** build + testy OK, APK nainstalován. V loolu log „Hooked ki.b auto-clean gates" (instalace potvrzena), s pref OFF marker „disabled" nepadá. Naživo marker nevyvolán — všechny trigger cesty ze shellu jsou zamčené signaturními permissiony (`AutoOptimizationActivity`/`AutoOptimizationService` not exported, `DcDumpService` vyžaduje `WRITE_SM_DATA`, Settings search index obsahuje jen staré položky); důkaz funkčnosti stojí na RE řetězci volání (service → `e()`, fragment → `c()`).
- **Stav zařízení po testu:** testovací mirror klíč smazán (pref OFF), QS dlaždice ani Global klíče `enhanced_processing`/`sem_enhanced_cpu_responsiveness` nedotčeny (null/0). Změny necommitnuté (včetně sekcí 63–66).

