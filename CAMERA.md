# Samsung Camera post-processing RE — findings log

Cíl: umožnit uživateli upravit si post-processing Samsung Camery na S23 Ultra (sharpening, denoise, contrast, shadows/highlights, saturation, tone/color) přes modul S23 Enhancer (LSPosed) nebo systémové override vrstvy.

## Prostředí
- **Zařízení:** SM-S918B (`dm3q`, `kalama`), build `CP2A.260605.016.S918BXXSAGZK4`, One UI 9 / Android 17 (SDK 37).
- **Root:** KernelSU (`uid=0`, `context=u:r:ksu:s0`).
- **Aplikace:** `com.sec.android.app.camera` v`17.0.00.43` (`versionCode=1700043000`), `/system/priv-app/SamsungCamera/SamsungCamera.apk` (`68,426,996` B).
- **Camera Assistant:** `com.samsung.android.app.cameraassistant` (`12,741,666` B).
- **Aktivní procesy:** `com.sec.android.app.camera`, `vendor.samsung.hardware.camera.provider-service_64`, `cameraserver`.
- **Existující overlaye na zařízení:** `/vendor/lib64/hw/com.qti.chi.override.so` a některé `eisv2`/`eisv3` knihovny jsou bind-mountované z `/dev/block/dm-70`.
- **Stav zařízení po RE:** čisté, žádné soubory ani system properties nebyly během tohoto průzkumu měněny (pouze čtení).

> **Legenda stavu ověření:**
> - **✅ Ověřeno v kódu / ASM / dumpsys** — přesná cesta, klíč nebo instrukce jsou potvrzené.
> - **⚠️ Přítomno v binárce, neověřený vizuální efekt** — vyžaduje řízený A/B test fotkou na `R5CW62DSS8D`.
> - **❌ Slepá ulička** — potvrzeno, že nemá použitelný parametr pro globální post-processing.

---

## 1. Celková mapa post-processing pipeline

| # | Vrstva | Proces / knihovna | Ovládání z LSPosed / rootu |
|---|--------|-------------------|----------------------------|
| 1 | Sensor + IFE (Bayer) | `camera.qcom.so` + `com.samsung.sensor.*.so` | Pouze `camxoverridesettings.txt` / Chromatix |
| 2 | **Qualcomm IPE (ASF351 / ASF30 / ASF331, CC13/131, LTM13, ANR14)** | `camera.qcom.so` (HAL) | **✅ Vendor tagy v `CaptureRequest`** (`sharpness`, `saturation`, `edge.mode`, `ltmDynamicContrast`, `contrast.level`) + **`samsung.android.edge.mode`** |
| 3 | **Samsung SwIsp / ATC / DATC / Tone / SWAIDenoiser** | `libcamxswispiqmodule.so`, `com.qti.node.swaidenoiser.so`, `libSwIsp_core.camera.samsung.so` | **⚠️ Live `persist.vendor.camera.camx.*` a `persist.swisp.modelfile` properties** |
| 4 | **UniPlugin AI Denoiser** | `com.samsung.node.uniplugin_capture.so` | **✅ `vendor.camera.aidenoiser.bypass`** + tag `samsung.android.control.enableAIDenoiser` |
| 5 | **Samsung Multi-Frame / Tetra Tuning tabulky** | `libMultiFrameProcessing30Tuning.camera.samsung.so`, `libTetraMFP10Tuning.camera.samsung.so` | Pouze binární patch / bind-mount (`.so` tabulky pro `S5KHP2`, `IMX564_dm3q`, `IMX754_dm3q`, `S5K3LU`) |
| 6 | **Core2 PostProcessor `NodeChain`** | `com.sec.android.app.camera` (Java) + `libnode-jni.so` | **✅ Hook `NodeChain.enableNodeChain`** (už aktivní v `HookEntry.java` pro 22 chainů!) |
| 7 | **Samsung `LocalTM` + `Personal`** | `SecLocaltmNode` → `libLocalTM_wrapper.so` → `libLocalTM_capture_core.so` (+ `libLocalTM_pcc.so`, `libPersonal_*.so`) | **✅ Java hook na `LocaltmInitParam`** + `CAMERA_LOCALTM_OPMODE` + OpenCL shader v `.so` |
| 8 | **Samsung `FilterMode.COLOR_TUNE` (GLES efektový engine)** | `MakerPrivateKey.P` (`"filter_info"`) → `SecFilterNode` → `libcamera_effect_processor_jni.so` | **✅ Podporuje 8 posuvníků** (`contrast`, `saturation`, `highlight`, `shadows`, `temperature`, `tint`, `grainPower`, `intensity`) |
| 9 | JPEG/HEIF encode (Quram) | `SecImageCodecNode` → native ImageCodec | ❌ Bez parametrů ostrosti/denoise/kvality |
| 10 | Gallery Remaster | `com.samsung.android.photoremasterservice` | Mimo proces kamery |

---

## 2. Největší nálezy (ověřeno v ARM64 ASM a DEX)

### 2.1 ✅ Přesný vzorec pro Samsung Picture Softening (`samsung.android.edge.mode`)
Řetězec z Camera Assistant až do hardwarového ASF351:
1. Camera Assistant zapisuje `SOFTEN_PICTURE`, `SOFTEN_PICTURE_V2`, `VIDEO_SOFTENING` přes `CameraSettingProvider`.
2. `SamsungCamera` (`classes2.dex`) předává hodnotu `0 / 1 / 2` do `MakerPublicKey.s0` → `SemCaptureRequest.D0` = **`"samsung.android.edge.mode"`** (`0x811f0000`, `int32`).
3. V `camera.qcom.so` @ `0xc901c0..0xc90488` je tag přečten (`[CHAMELEON][Soften] isSoftenMode = %d`).
4. V `camera.qcom.so` (`camxipeasf351.cpp` / `asf351interp`) @ **`0x15b95a0..0x15b97b0`** se aplikují dva násobitele na gain tabulky ASF35:
   - **`[x20 + 0x7c]` (`edgeMode == 2`, tj. `EDGE_MODE_HIGH_QUALITY`):** násobí ASF tabulky **`1.3×`** (double `0x3ff4cccccccccccd`), clamp **`7.9f`** (`0x40fccccd`).
   - **`[x20 + 0xb0]` (`soften_mode` z `samsung.android.edge.mode`):**
     - `0` (Off) → přeskočí škálování (**`1.00×`**)
     - `2` (Medium) → **`0.55f`** (`0x3f0ccccd`)
     - `1` (High) → **`0.10f`** (`0x3dcccccd`)
     - `>= 3` → spadne do defaultu **`1.00f`** (`cmp w23, #2; fcsel` → jen 3 diskrétní úrovně!)
   - **Závěr:** přes `samsung.android.edge.mode` + `android.edge.mode` lze bez patche HAL nastavit 4 úrovně ASF ostrosti: **10 %**, **55 %**, **100 %**, **130 %** (případně **0 %** při `EDGE_MODE_OFF`). Pro plynulý slider (0–200 %) je třeba vendor tag `sharpness.strength` (§2.2) nebo úprava ASF tabulek (§6).

### 2.2 ✅ Qualcomm CamX vendor tagy jsou REGISTROVANÉ i AKTIVNĚ ČTENÉ v IPE!
Všechny níže uvedené tagy jsou registrované v `dumpsys media.camera` **a zároveň** jsme v ARM64 kódu `camera.qcom.so` našli jejich zapisovatele (`0x9dcf90..0x9dd720`, `0xdc8470..0xdc8660`) **i skutečné čtečky** v IPE IQ modulech:

| Vendor tag | Tag ID | Typ | Offset ve structu | Ověření čtečky v `camera.qcom.so` |
|------------|--------|-----|-------------------|-----------------------------------|
| `org.codeaurora.qcamera3.sharpness.strength` | `0x80020000` | `int32` | `[x+0x3098]` (`float = strength / max`) | **11× čteno!** `camxipeasf30.cpp` (`0xba6ebc`), `camxipeasf331.cpp` (`0xbad5bc`, `0xbad624`, default `1.0f` pokud `0.0f`!) |
| `org.codeaurora.qcamera3.sharpness.range` | `0x80020001` | `int32` | `[x+0x2840..0x2848]` | Dělitel pro normalizaci `strength / max` (`0x9dd0b0: fdiv`) |
| `org.codeaurora.qcamera3.saturation.use_saturation` | `0x80d70000` | `int32` | `[x+0x308c]` | **7× čteno!** `camxipecolorcorrection13.cpp` (`0xbcc344`), `camxipecolorcorrection131.cpp` (`0xbcfd04`), `camxopecolorcorrection13.cpp` (`0xcfe6f4`), `camxifecafstats10.cpp` (`0xae5cd4`) |
| `org.codeaurora.qcamera3.saturation.range` | `0x80d70001` | `int32` | `[x+0x26a0]` | Rozsah pro saturaci |
| `org.codeaurora.qcamera3.contrast.level` | `0x80030000` | `int32` | — | Registrováno v `dumpsys` + logováno (`0x9ee4a4`), nutné ověřit přímý efekt v A/B testu |
| `org.quic.camera.ltmDynamicContrast.ltmDynamicContrastStrength` | `0x80630000` | `float` | `[x+0x30a0]` | **3× čteno!** `camxipeltm13.cpp` (`0xc4b19c`) |
| `org.quic.camera.ltmDynamicContrast.ltmDarkBoostStrength` | `0x80630001` | `float` | `[x+0x30a4]` | Čteno společně přes `ldr d0, [x9, #0x30a4]` v `camxipeltm13.cpp` (`0xc4b1a4`) |
| `org.quic.camera.ltmDynamicContrast.ltmBrightSupressStrength` | `0x80630002` | `float` | `[x+0x30a8]` | Čteno společně (`0xc4b1a4`) + `0x7fbbb0` |
| `org.quic.camera.CustomNoiseReduction.CustomNoiseReduction` | `0x80520000` | `byte` | — | Přítomno v `camera.qcom.so` i `com.qti.chi.override.so` |
| `android.edge.mode` | standard | `byte` | `[x+0x3090]` | **24× čteno!** `availableEdgeModes = [1, 2, 0, 3]` (`FAST`, `HIGH_QUALITY`, `OFF`, `ZSL`) |
| `android.noiseReduction.mode` | standard | `byte` | — | `availableNoiseReductionModes = [0, 1, 2, 3, 4]` (`OFF`, `FAST`, `HQ`, `MINIMAL`, `ZSL`) |
| `android.tonemap.mode` | standard | `byte` | — | `availableToneMapModes = [0, 1, 2]` (`CONTRAST_CURVE`, `FAST`, `HQ`), `maxCurvePoints = 64` |
| `android.colorCorrection.mode` | standard | `byte` | — | `availableModes = [0, 1, 2]` (`TRANSFORM_MATRIX`, `FAST`, `HQ`) |
| `samsung.android.control.enableAIDenoiser` | `0x81080032` | `int32` | — | V `dumpsys` výchozí `[0]`; čteno v `camera.qcom.so` (`0x8399a0`), `com.qti.chi.override.so`, `uniplugin_capture.so` |
| `samsung.android.control.personalPresetIndex` | `0x81080076` | `int32` | — | `SemCaptureRequest.X` → `SecLocaltmNode` |
| `samsung.android.control.specialImageQualityPolicy` | `0x81080061` | `int64` | — | `SemCaptureRequest.l0` |
| `samsung.android.control.colorSpaceMode` | `0x810800a3` | `int32` | — | `SemCaptureRequest.p`, `available = [0, 1]` |
| `samsung.android.control.colorTemperature` | — | `int32` | — | `SemCaptureRequest.q`, range `[2300, 10000]` |
| `samsung.android.control.wbLevel` | — | `int32` | — | `SemCaptureRequest.z0`, range `[-4, 4]` |

> **⚠️ Pozor:** `dumpsys media.camera` neukazuje statické hodnoty `sharpness.range` ani `saturation.range` — HAL je ale v `CaptureRequest` registruje. Je potřeba ověřit v LSPosed testu (`CaptureRequest.Builder.set(new CaptureRequest.Key<>("org.codeaurora.qcamera3.sharpness.strength", Integer.class), val)`), jestli `camera.unihal.default.so` / `com.qti.chi.override.so` tyto tagy z appky nefiltruje.

### 2.3 ✅ Oprava staršího nálezu: `MakerPrivateKey.P` = `"filter_info"` (`FilterMode.COLOR_TUNE`)!
Starší verze `CAMERA.md` uváděla, že `MakerPrivateKey` nemá žádný klíč pro barvu/kontrast/saturaci. To **neplatí** — přehlédli jsme **`MakerPrivateKey.P` (`"filter_info"`)** a **`FilterParameter`**!

V `classes2.dex` (`com.samsung.android.camera.core2.container.FilterParameter`):
```java
contrast     // int
saturation   // int
highlight    // int
shadows      // int
temperature  // int
tint         // int
grainPower   // int
intensity    // int
```
Všechny tyto Makery už **přímo registrují** `MakerPrivateKey.P`:
- `AutoPhotoMaker`, `AiHighResPhotoMaker`, `MidHighResPhotoMaker`, `ProPhotoMaker`, `ProLitePhotoMaker`, `DualBokehPhotoMaker`, `SingleBokehPhotoMaker`, `PortraitZoomPhotoMaker`, `SaliencyFoodPhotoMaker`.
- `ProPhotoMaker` používá `FilterMode.COLOR_TUNE` (v UI jako `MANUAL_COLOR_TUNE`: `CONTRAST`, `SATURATION`, `HIGHLIGHT`, `SHADOW`, `TINT`).
- `FilterNodeChainComposerNotSupportingNonD`, `DraftFilterNodeChainComposer`, `DraftRecoveryNodeChainComposer` a `FilterProcessorFactory` **všechny** už obsahují podporu pro `FilterMode.COLOR_TUNE`.
- **✅ Závěr:** v LSPosed modulu lze přes `MakerPrivateKey.P` (nebo odemčením `MANUAL_COLOR_TUNE` mimo Pro režim) získat **nativní, GPU-akcelerované, real-time i capture posuvníky** pro **Contrast, Saturation, Highlight, Shadows, Temperature, Tint, Grain**! Jediné, co `FilterParameter` neumí, je sharpening a denoise.

---

## 3. Live `system properties` nalezené v vendor `.so` (⚠️ k A/B ověření)

### 3.1 `libcamxswispiqmodule.so` (Samsung ATC / DATC / Tone / SWAIDenoiser)
Obsahuje živé `property_get` klíče + vestavěné tabulky `atctuning_{rear,front}_{preview,capture,video}.h`:
- `persist.vendor.camera.camx.atc.enable`
- `persist.vendor.camera.camx.atc.bypass`
- `persist.vendor.camera.camx.atc.toggle`
- `persist.vendor.camera.camx.atc.addgain` (`float`)
- `persist.vendor.camera.camx.atc.gamma`
- `persist.vendor.camera.camx.atc.fvideo`
- `persist.vendor.camera.camx.atc.debug`
- `persist.vendor.camera.camx.datc.bypass`
- `persist.vendor.camera.camx.datc.mixratio` (`float`)
- `persist.vendor.camera.camx.tone.enable`
- `persist.vendor.camera.camx.tone.bypass`
- `persist.vendor.camera.camx.tone.litemode`
- `persist.vendor.camera.camx.tone.jpeglog`
- `persist.vendor.camera.trigger`

Navíc v `com.qti.node.swaidenoiser.so` je `SWAIDenoiser IQMODULE` s parametry:
`denoise_strength`, `color_saturation`, `tone`, `detail_enhancement`.

### 3.2 `camera.qcom.so`
- **`persist.vendor.camera.isp.AIStrength`** — přímý knob síly AI ISP!
- `persist.vendor.camera.apexiq.enable` / `.name`
- `persist.vendor.camera.setting.override`
- `vendor.camera.qtable.bypass`
- (Plus stejných 13 `persist.vendor.camera.camx.{atc,datc,tone}.*` klíčů!)

### 3.3 `com.samsung.node.uniplugin_capture.so`
- **`vendor.camera.aidenoiser.bypass`** — přímý bypass Samsung AI Denoiser pluginu (`[AIDenoiser] skip process`)!

### 3.4 `libSwIsp_core.camera.samsung.so`
- `persist.swisp.modelfile`
- `persist.swisp.modelfile_extreme`
- `persist.swisp.modelfile_front`
- `persist.swisp.modelfile_extreme_front`
- Ukazují na 4 `.dlc` denoise modely v `/vendor/saiv/swisp_1.0/db/` (~8 MB každý).

### 3.5 `libLocalTM_wrapper.so` & `libLocalTM_pcc.camera.samsung.so`
- `persist.log.tag.CAMERA_LOCALTM_OPMODE`
- `persist.log.tag.CAMERA_LOCALTM_LOGLEVEL`
- `persist.log.tag.CAMERA_LTM_AI_OPMODE` (`opmode 0` = bypass!)
- `persist.log.tag.CAMERA_LTM_AI_LOGLEVEL`

### 3.6 `libPersonal_capture.camera.samsung.so`
- `persist.vendor.personal_ais_off`
- `persist.vendor.personal_dump`

### 3.7 `com.qti.chi.override.so`
- `persist.vendor.camera.12bit.disable`, `persist.vendor.camera.aeb.enable`, `persist.vendor.camera.mfnrsc_en`, `persist.vendor.camera.mfnrvc_en`, `persist.vendor.camera.sfevideo.enable`, `persist.vendor.camera.yuv.dump`, `persist.vendor.camera.debug.level`.

---

## 4. `camxoverridesettings.txt` (`libcamxsettingsmanager.so`)

`libcamxsettingsmanager.so` (`53,592` B) prokazatelně hledá **`camxoverridesettings.txt`** v:
- `/vendor/etc/camera/camxoverridesettings.txt` (složka na ROM neexistuje)
- `/data/vendor/camera/camxoverridesettings.txt` (složka existuje, `drwxrwx--- camera system`, soubor tam teď není)

Loguje: `Opening override settings text file: %s` a dumpuje do `%s/camxsettingsdump.txt`.

Z **185** nalezených CamX nastavení (`name (0xHASH)`) v `camera.qcom.so` jsou nejdůležitější pro kvalitu obrazu:
- **Denoise / Temporal filter:**
  - `enableIPEAutoNoiseReduction (0x13160E95)`
  - `enableANRCommonIQModule (0xE721A2D1)`
  - `enableTFCommonIQModule (0x5E1C2120)`
  - `disableTFRefinement (0x6CA12FC1)`
  - `enableMCTF (0x5E6BCFF6)`, `enableDMEbasedMCTF (0x6302D3AC)`, `enableDMMbasedMCTF (0x6303D3AC)`
  - `forceBPSHNR (0x82ADBCB3)`, `forceBPSABF (0x82AD9927)`
- **Tone / Gamma / Color / Grain:**
  - `enableIFEBayerLTM (0x47267067)`
  - `enableMCXLTMExtraPass (0xDDDB7929)`
  - `forceBPSGTM (0x82AD83EC)`, `forceBPSGamma (0xB6053FCB)`, `forceBPSBGamma (0xCAC1F897)`
  - `ignoreChromatixRGammaFlag (0x821EA2C2)`, `useHardcodedGamma (0xA6ABB46E)`
  - `DisableManual3ACCM (0x64D3CD3F)`
  - `forceBPSCC (0x0C156C8B)`, `forceBPSWB (0x0C156E0A)`
  - `enableGRACommonIQModule (0xE7274611)` (grain)
- **IPE/IQ masky & diagnostika:**
  - `enableIPEIQModulesMask (0x61D815A5)`
  - `enableIPEIQLogging (0xB1C3F36A)` (live logování IQ parametrů!)
  - `enableIPEMetaDump (0x5D6FD723)`
  - `enableLTMDCStatsDump (0xEC5EB0C4)`
  - `IsOEMIQSettingEnable (0x4E099D1C)`, `IsICAIQSettingEnable (0x4ECFFD1C)`

---

## 5. `LocalTM` a `SecLocaltmNode` (tone, gamma, contrast, HSV saturace, skin tone)

V `classes2.dex` `SecLocaltmNode.createLocaltmInitParam(...)` plní `LocaltmNodeBase$LocaltmInitParam`:
- `personalPresetIndex` ← `SemCaptureResult.w0` = **`samsung.android.control.personalPresetIndex`**
- `personalizeParams` (`int[]`) ← `SemCaptureResult.N1` = **`samsung.android.statistics.3aExtraInfo`**
- `colorTemperature` ← `SemCaptureResult.G` = **`samsung.android.control.colorTemperature`**
- plus: `brightnessValue`, `cameraPhysicalType`, `cameraType`, `drcRatio`, `ev`, `faces`, `gain`, `jpegOrientation`, `lightCondition`, `overHeatHint`, `runType`, `sceneIndex`, `shootingMode`, `specialSceneAe`, `sunDetectionInfo`, `zoomRatio`.

V `libLocalTM_wrapper.so` se parametry promítají do:
`[LocalTM] clip: %.3f-> %.3f, gamma: %.3f->%.3f, contrast: %.3f->%.3f, facegamma: %.3f->%.3f, facecontrast: %.3f->%.3f, P value: %.3f->%.3f`

V `libLocalTM_capture_core.so` a `libLocalTM_pcc.camera.samsung.so` jsou čitelné **OpenCL shadery** (`GAMMA_VAL`, `GAMMA_CONTRAST`, `GAMMA_FVAL`, `GAMMA_FCONTRAST`, `PREFER_COLOR(h, s, v, ...)`, `LUT_2D_H/S/V`, dithering váhy).

---

## 6. Chromatix (`com.samsung.tuned.*.bin`) a Samsung `.so` tuning tabulky

### 6.1 Soubory v `/vendor/lib64/camera/`
- `com.samsung.tuned.lsi_s5khp2.bin` (`9,746,867` B) — 200 MP hlavní (HP2)
- `com.samsung.tuned.lsi_s5k3lu.bin` (`7,538,681` B) — selfie (3LU)
- `com.samsung.tuned.sony_imx564.bin` (`6,454,279` B) — ultra-wide (IMX564)
- `com.samsung.tuned.sony_imx754_x3.bin` (`5,014,579` B) — tele 3x
- `com.samsung.tuned.sony_imx754_x10.bin` (`4,343,827` B) — tele 10x

> **Stav loaderu:** řetězec `"com.samsung.tuned"` se nenachází v `camera.qcom.so`, `com.qti.chi.override.so`, `unihal_entry.so`, `libcamx*.so` ani `com.samsung.sensor.*.so`. `camera.qcom.so` obsahuje `CreateTuningDataManager` a parser `QTI Chromatix Header` (`mod_asf35`, `mod_anr14`, `mod_cv12`, `mod_tmc14`, `mod_gtm13`), ale přesný název souboru se pravděpodobně skládá dynamicky ze senzoru/modul dat (`camximagesensormoduledatamanager.cpp`). Bind-mount test 2026-12-27 prokázal, že se tento soubor při startu provideru čte a validuje trailing CRC32; viz §13. Přesná call-chain loaderu zůstává neznámá.

### 6.2 Anatomie Chromatix V3.5.1 (ověřeno na `lsi_s5khp2.bin`)
- **Hlavička:** `0x00` `"QTI Chromatix Header\0"`, `0x1c` `u32 size-4`, `0x20` `0x00050003` (v3.5.1), `0x58` jméno modulu, `0xa0` `u32 0xa8` (začátek symbol table).
- **Symbol table:** 36,849 × 60 B položek od `0xa8` (jméno 40 B přesahuje do dalších 20 B záznamu, pak `0xFFFFFFFF`, `offset`, `size`, `parent`, `id`), následovaná druhou tabulkou 1 273 calculator záznamů (`*_ipe_v2`/`*_bps_v2` apod., id od 1) — dohromady 38 122 záznamů, čímž je dřívější nesoulad 36 849 vs 38 122 vysvětlen. Data od `0x22e750`; vlastnictví regionů určuje pořadí záznamů (regiony uvnitř bloku `mod_<modul>_trigger_data`), offsety regionů se často opakují (sdílená data). Příklad: `gamma15` 111 regionů / jen 12 unikátních offsetů, `cv12` 171/9, `asf35` 369/126, `anr14` 446/246.
- **Hlavní moduly (71 celkem):**
  - `mod_asf35` (131×, region `4360` B) — **ostření**: jádro na float indexech **`998..1013`** (`-1.7, -0.5, 0.1, 0.9, 0.05, 0.25, 0.25, 0.65, 11, 12, 0.5, 2, 0.5, 1, 1, 1`).
  - `mod_anr14` (59×, region `8544` B) — **denoise** (kernel sizes, váhy, prahy v prvních ~230 floatech).
  - `mod_cv12` (167×, region `56` B) — **barvy / saturace / CCM váhy** (14 floatů).
  - `mod_tmc14` (89×, region `368` B) — **tone map control** (knee `[0.3, 0.55, 0.7, 0.8, 0.9, 1]`, luma koeficienty).
  - `mod_gtm13` (87×, region `1028` B) — **global tone map** (256-bodová 12-bit LUT).
  - dále `mod_ltm20`, `mod_tf22`, `mod_hnr11`, `mod_gamma15`, `mod_cc14/13`, `mod_gra10`.

### 6.3 Samsung kompilované tuning knihovny (`dm3q`)
- `/system/lib64/libMultiFrameProcessing30Tuning.camera.samsung.so` (`4.1` MB) — **127** `dm3q`/`S5KHP2`/`S5K3LU` tabulek, včetně:
  - `BayerSharpDemosaic_{S5KHP2,IMX564_dm3q,IMX754_dm3q}`
  - `PostGF_{S5KHP2,IMX564_dm3q,S5K3LU}` (guided filter denoise/detail)
  - `ToneMapGuide*_{S5KHP2,IMX564_dm3q,IMX754_dm3q,S5K3LU}`
- `/vendor/lib64/libTetraMFP10Tuning.camera.samsung.so` (`532` KB) — `BLSTetra_S5KHP2`, `RGBToneMapGuideTetraMFP_S5KHP2`, `PostDenoise_Default`, `kTuningMapS5KHP2`.
- `/system/lib64/libMPISingleRGB40Tuning.camera.samsung.so` (`3.4` MB) — `0` `dm3q`/`S5KHP2` symbolů (legacy modely).

---

## 7. Co už je v `S23_LSPosed_Module/HookEntry.java`
Existující hook `hookCameraPostProcessing` (`HookEntry.java:1575`) vypíná přes `NodeChain.enableNodeChain` těchto 22 chainů:
`AI_ISP`, `AI_ISP_ZOOM`, `AI_CLEAR_ZOOM`, `HIGH_RES`, `FUSION_HIGH_RES`, `SR`, `UW_SR`, `RAW_SR`, `MACRO_RAW_SR`, `TETRA_SR`, `MF_HDR`, `AEB_HDR`, `HYBRID_HDR`, `SS_HDR`, `HIFI_LLS`, `LOCAL_TM`, `DE_FLICKER`, `DE_FLICKER_HDR`, `SIE`, `FACE_RESTORATION`, `BEAUTY`, `SELFIE_CORRECTION`.
Navíc `hookDraftRecoverySave` umí vynutit uložení přes `DRAFT_RECOVERY` (bez AI).

---

## 8. ❌ Ověřené slepé uličky (neopakovat)
- `libpost_processor_jni.so` — pouze EGL kompozitor.
- `libquramresizer-jni.so` — pouze NV21 resize.
- `libSceneDetectorJNI.so` — jen klasifikace scény bez číselných knobů.
- `SecImageCodecNode` — neexponuje kvalitu ani ostření v Quram JPEG/HEIF enkodéru.
- `libMPISingleRGB40Tuning.so` — nemá žádné `dm3q` / `S5KHP2` tabulky.

---

## 9. Doporučený plán implementace (od nejčistšího po nejhlubší)

### Fáze 1 — Okamžitě proveditelné v `S23_LSPosed_Module` (bez zásahu do `/vendor`)
1. **Sharpening (4 stupně + test plynulého slideru):**
   - Přes `CaptureRequest.Builder.set` hookovat `samsung.android.edge.mode` (`1` = 10 %, `2` = 55 %, `0` = 100 %) + `android.edge.mode` (`0` = OFF, `2` = 130 %).
   - Současně otestovat **`org.codeaurora.qcamera3.sharpness.strength`** (`0x80020000`) — v `camera.qcom.so` přímo mění float `[x+0x3098]` čtený v `camxipeasf30.cpp` a `camxipeasf331.cpp`!
2. **Color / Contrast / Saturation / Highlights / Shadows / Tint (8 plynulých sliderů):**
   - Přes **`MakerPrivateKey.P` (`"filter_info"`)** s `FilterMode.COLOR_TUNE` a vlastním `FilterParameter(contrast, grainPower, highlight, intensity, saturation, shadows, temperature, tint)` aplikovaným i v normálním Photo režimu (`AutoPhotoMaker` ho už registruje!).
   - Jako bonus otestovat HAL tagy **`org.codeaurora.qcamera3.saturation.use_saturation`**, **`org.codeaurora.qcamera3.contrast.level`**, a **`org.quic.camera.ltmDynamicContrast.{ltmDynamicContrastStrength,ltmDarkBoostStrength,ltmBrightSupressStrength}`** (přímo čteny v `camxipecolorcorrection13/131` a `camxipeltm13`).
3. **Denoise (přepínač + režimy):**
   - `android.noiseReduction.mode` (`0` OFF, `3` MINIMAL, `1` FAST, `2` HQ, `4` ZSL).
   - `samsung.android.control.enableAIDenoiser` (`0` / `1`).
   - Doplnit granulární přepínače po jednotlivých `NodeChain` (místo jediného hrubého `POST_PROC_CHAINS` vypínače).

### Fáze 2 — Root systémové properties (KernelSU / companion app) — otestovat A/B!
1. `vendor.camera.aidenoiser.bypass` (`1` = vypne AI Denoiser plugin).
2. `persist.vendor.camera.isp.AIStrength` (síla AI ISP).
3. `persist.vendor.camera.camx.atc.*`, `datc.mixratio`, `tone.bypass` (ATC / DATC / Tone curve v `libcamxswispiqmodule.so`).
4. `persist.swisp.modelfile` (případná výměna `.dlc` denoise modelu v SwIsp).
5. `/data/vendor/camera/camxoverridesettings.txt` (`enableIPEAutoNoiseReduction=0`, `disableTFRefinement=1`, `enableIPEIQLogging=1` pro diagnostiku).

### Fáze 3 — Hluboký tuning (pokud by Fáze 1+2 nestačily)
- Bind-mount upraveného `com.samsung.tuned.lsi_s5khp2.bin` (floaty `998..1013` v `mod_asf35`, prvních 230 floatů v `mod_anr14`, `mod_cv12`, `mod_tmc14`) — nejprve ověřit `enableIPEIQLogging=1`, že se soubor skutečně načte.
- Případně binární úprava `BayerSharpDemosaic_*` / `PostGF_*` / `ToneMapGuide*` v `libMultiFrameProcessing30Tuning.camera.samsung.so`.

## 10. Otevřené otázky k dalšímu A/B testu na `R5CW62DSS8D`
1. Propustí `unihal_entry.so` / `com.qti.chi.override.so` tagy `org.codeaurora.qcamera3.{sharpness.strength, saturation.use_saturation, contrast.level}` a `org.quic.camera.ltmDynamicContrast.*` z `com.sec.android.app.camera`?
2. Jaký je přesný efekt `vendor.camera.aidenoiser.bypass=1` a `persist.vendor.camera.isp.AIStrength` na noční/1x snímky?
3. Čte `libcamxsettingsmanager.so` soubor `/data/vendor/camera/camxoverridesettings.txt` po restartu `vendor.samsung.hardware.camera.provider-service_64` a zapíše `camxsettingsdump.txt`?
4. Jaký je přesný loader/cesta pro `com.samsung.tuned.*.bin` (potvrdit A/B testem s extrémní změnou `mod_asf35` nebo `mod_cv12`)?
5. Funguje vložení `FilterMode.COLOR_TUNE` (`MakerPrivateKey.P`) v `AutoPhotoMaker` bez pádu a se zachováním HDR / motion photo / 50MP / 200MP?

## 11. Fáze 1 — implementace a ověření (2026-12-26)

Implementováno v `S23_LSPosed_Module` (master switch `pref_camera_image_tuning`, default vypnuto, stock/no-op defaulty): diskretní sharpening (off/10/55/100/130 %) + custom `sharpness.strength/range`, `noiseReduction.mode`, `enableAIDenoiser`, 3× LTM float tagy, a COLOR_TUNE slidery (intensity/contrast/saturation/highlight/shadows/temperature/tint/grain). UI v companion appu (Camera → Photo), EN+CS stringy, unit test `testCameraImageTuningMappingAndDefaults` prochází, release build nainstalován na `R5CW62DSS8D`.

Klíčové zjištění o injekčním bodu: samotný hook `setFilterInfo(FilterInfo)` na 10 makerech v normálním Photo režimu **nikdy neběží** — executor pro `MakerPrivateKey.P` se volá jen když je klíč přítomen v `makerPrivateKeys` mapě, a bez stock filtru tam chybí. Funkční injekce je v `NodeChainConfiguration.getFilterMode()` (private): hook po `proceed()` vloží `FilterInfo(COLOR_TUNE, "customcolor", FilterParameter)` do `makerPrivateKeys` (jen když je původní hodnota null/NONE/prázdný COLOR_TUNE — stock filtr ani Pro manual color tune se nepřepisuje) a vrátí `COLOR_TUNE`, takže `isFilterNodeChainNotSupportingNonDRequired()` zapne filter chain a composer si parametry přečte ze stejné mapy. Kanonické pořadí `FilterParameter` konstruktoru ověřeno z dexu: `intensity, temperature, tint, contrast, saturation, highlight, shadows, grainPower`.

A/B měření na zařízení (stejná scéna, 12 MP Photo, testovací hodnoty přes `Settings.Global`, po testu uklizeno):
- **COLOR_TUNE saturation −80** (intensity 100): průměrná HSV saturace 0,1497 → 0,1050 (−30 %). Funguje.
- **Diskretní sharpening**: mean |Δx| gradientu (středový crop) stock 7,169; 10 % → 6,972; 130 % → 7,173. Směr sedí, efekt malý (Samsung post-processing doostřuje dál).
- **Custom `sharpness.strength`** (range 100): 10 → 6,945; 200 → 7,228. Monotónní, tedy UniHAL/Chi tag z aplikace propouští; plynulý slider je reálný, ale rozsah efektu je skromný.

Doplňující A/B (2026-12-26, stejná scéna; gradientní energie stock ≈ 10,09):
- **`noiseReduction.mode` funguje silně**: OFF → 32,11 (JPEG 9,6 MB), MINIMAL → 28,58 (8,9 MB), HQ → 9,53, stock → 10,09. Nejúčinnější denoise páka fáze 1.
- **`enableAIDenoiser` 0 vs 1**: 10,108 vs 10,098 — bez měřitelného efektu v denním Photo režimu (možná jen low-light, nebo tag ignorován).
- **LTM tagy 0/0/0 vs 200/200/200**: 10,085 vs 10,077, mean/std prakticky totožné — tagy se buď nepropouštějí, nebo nemají v tomto režimu efekt. LTM slidery jsou zatím jen experimentální.

Zatím neověřeno: přesné UI rozsahy `FilterParameter`, chování COLOR_TUNE s HDR/motion photo/50MP/200MP, granulární NodeChain přepínače. Fáze 3 viz §13.

## 12. Fáze 2 — vendor properties (2026-12-26)

A/B (12 MP Photo, stejná scéna): nastavení properties za běhu bez restartu nemělo měřitelný efekt (gradient ~9,9 ve všech podmínkách). Po restartu camera provideru (`setprop ctl.restart sec-camera-provider`, init jméno ověřeno) se efekt objevil: **ATC bypass** gradient 5,94–6,13, **Tone bypass** 5,98–6,00, stock po restartu 6,42 — oba mírně zplošťují tónovou křivku/kontrast (Tone stddev 49,6 vs 50,7). **AI denoiser bypass** 6,52–6,56 bez jasného efektu; DATC/LocalTM AI/Personal AIS/AIStrength=0 testovány jen live a v kombinovaném bypassu (6,31 vs 6,58–6,68 clean), izolovaně s restartem ne. Pozor: samotný restart provideru snížil gradient z ~9,9 na ~6,4 při stejném ISO/expozici — příčina nevysvětlena (stav zpracování / scéna), porovnání platí jen uvnitř restartovaných sérií a pořadí podmínek může driftovat.

Implementace: `CameraPropTuning` + 7 přepínačů v Camera → Photo (ATC, Tone, AI denoiser bypass, DATC, LocalTM AI off, Personal AIS off, AIStrength=0; default vypnuto). Přepnutí přes root nastaví/smaže property (`resetprop -d` pro stock stav = nenastaveno) a restartuje camera provider + zavře Fotoaparát. `persist.*` přežijí reboot; `vendor.camera.aidenoiser.bypass` ne, proto se při otevření companion appu znovu aplikuje (bez restartu provideru). Unit test `testCameraPropTuningScript` prochází, release build nainstalován. Po testech properties i testovací fotky uklizeny.

## 13. Fáze 3 — Chromatix bind-mount test (2026-12-27)

Řízený test na `R5CW62DSS8D`, Photo 1× 12 MP, statická scéna, vždy warm-up + měřený snímek, po každé podmínce unmount + odstranění override + restart `sec-camera-provider` + ověření stock hashe. Override `/data/vendor/camera/camxoverridesettings.txt` obsahoval `enableIPEIQLogging=1;` (`camera:system`, 644, `vendor_camera_data_file`); `camxsettingsdump.txt` ani log `Opening override settings` / IPE IQ se nenašly, takže konzumace override zůstává neprokázaná.

- **Loader + integrita prokázány:** bind-mount nezměněné stock kopie z `/data/local/tmp` (root:root, 644, `vendor_file`) fungoval a fotil. ASF-zero i ASF-tiny (`-1.7 → -1.69` ve všech 369 regionech velikosti 4360 B) bez přepočtu integrity shodily provider při inicializaci (`ChiStartCSSAONUsecase() Invalid CSS`, `GetCameraInfo() failed`, `Creating CameraProviderHwl failed`, tombstone v `camera.qcom.so`).
- **Trailing CRC32:** poslední 4 B blobu jsou little-endian `zlib.crc32(file[:-4])`; stock `0x14670710`, hlavičkové `size-4` tomu odpovídá. Po přepočtu CRC upravené bloby provider normálně načte a fotí. Generátor: `.tools/camtest/chromatix_patch_variants.py`.
- **ASF efekt v tomto režimu nepozorován:** první 8 tapů (float indexy 998..1005) ve všech 369 regionech škálováno ×0,25, ~0 (sign-preserving ±0,001) i ×4. Všechny podmínky ISO 1250, expozice 0,0666696 s, f/1,7, 4000×3000, bez posunu scény. Center-crop `lap_std_small` / `edge_mean_small`: stock-mount 23,489 / 15,406; ×0,25 23,532 / 15,373; epsilon 23,410 / 15,304; ×4 23,360 / 15,229. Vizuálně cropy prakticky totožné. Tyto ASF tapy tedy v 12 MP Photo pipeline finální JPEG měřitelně neřídí (neaktivní trigger/mód, normalizace/clamp, nebo je přebije downstream Samsung zpracování); neprokazuje to, že jiné Chromatix moduly nemají efekt.
- Hashy: stock `91dee531…67240`; ASF ×0,25 + CRC `68c4712a…4cd6f8` (CRC `0x9b865074`); epsilon + CRC `471fd122…a355` (CRC `0x8f685bf1`); ×4 + CRC `3cd2c50b…938c3` (CRC `0x36bd4832`). Snímky a skripty v `.tools/camtest/` (`p3_stock*.jpg`, `p3_stockmount*.jpg`, `p3_asfquarter*.jpg`, `p3_asfepsilon*.jpg`, `p3_asfx4*.jpg`, `compare_p3.py`, `p3_crops_compare.png`).
- **Konečný stav:** žádný tuned bind-mount, override odstraněn, stock hash ověřen, provider i Fotoaparát běží. Žádná sepolicy změna. Další smysluplný krok není další ASF škálování, ale identifikace aktivního IQ modulu/triggeru pro 12 MP Photo (IPE IQ log / dump) nebo test jiného modulu až po správném parsování symbol table.
- **Pokračování (2026-12-27 večer): symbol table vyřešena + gamma15 efekt prokázán.** Struktura viz §6.2 (36 849 + 1 273 calculator záznamů = 38 122). `mod_gamma15` region (3084 B) obsahuje 3× 257bodovou gamma LUT na float indexech 51..307, 308..564 a 565..821 (0 → ~1023, jedna 0 → 4095). Škálování jen první LUT ×0,5 ve všech 12 unikátních gamma offsetech + přepočet CRC (blob `428f28de…31d25c`, CRC `0xd651a0b0`, generátor `.tools/camtest/chromatix_patch_gamma.py`) po bind-mountu a restartu provideru viditelně i měřitelně potlačilo červený kanál v preview i JPEG: RGB průměry stock 101,7/94,1/83,0 → gamma-half 19,8/103,6/83,2; full mean 95,08 → 76,23; JPEG 4 153 358 → 3 422 030 B. První gamma LUT je tedy R kanál a Chromatix IQ moduly v 12 MP Photo pipeline prokazatelně působí — ASF nulový výsledek je specifický pro testované ASF tapy/trigger, ne pro celý blob. Snímky `p3_gamma_stock*.jpg`, `p3_gammahalf*.jpg`, preview `p3_gammahalf_preview.png`, skripty `chromatix_modules.py`, `chromatix_gamma.py`, `p3_gamma.ps1`, `compare_gamma.py`. Po testu restore ověřen: žádný mount, override odstraněn, stock hash, provider i Fotoaparát běží.


## 14. Fáze 4 - ASF/ANR/TF/CV testy + gamma slider v modulu (2026-12-27)

Stejné podmínky jako §13 (Photo 1x 12 MP, statická scéna, warm-up + měřený snímek, po každé podmínce unmount + restart provideru), ale bez camx override. Patchují se jen unikátní data offsety (sdílené regiony jednou), vždy přepočet trailing CRC32. Baseline `p4_stock.jpg`: 4 072 402 B, mean 96,42, RGB 102,2/95,6/85,5, sat 0,2849, ISO 1250, 0,05822814 s. JPEG kvantizační tabulky prakticky totožné, rozdíly velikosti jsou entropie obrazu. Pozor: stock warm vs stock measured mean-abs diff 6,776 (šum/temporální zpracování), pixel-diff je slabý důkaz; silný signál jsou velikost JPEG a kanálové průměry.

- **ASF mimo tapy 998..1005 funguje:** vynulování strength/gain indexů 990..997 + 1012..1045 (126 unikátních offsetů) -> JPEG 2 363 464 B, mean 94,99 (měřený snímek ISO 1600, konfound); vynulování LUT 263..454 + 731..924 -> 2 312 066 B, mean 96,05; vynulování celého těla 51..1089 -> 2 306 075 B, mean 96,71. Všechny tři varianty vypadají podobně (mean/RGB/sat téměř stock, lap_std mírně nižší), takže alespoň jedna z těchto sad parametrů je operativní a silně snižuje vysokofrekvenční entropii (konzistentní s menším doostřením/zesílením šumu), ale která sada je zodpovědná, zatím izolováno není. Bloby `tuned_hp2_asf_strength0/lut0/allzero.bin`, generátor `.tools/camtest/make_variants.py`.
- **ANR14 celé tělo 51..2135 = 0** (246 offsetů): JPEG 5 260 127 B, mean 96,27, RGB téměř stock. Konzistentní s menším odšuměním (víc šumu = větší JPEG); lap_std nerostl, takže z té metriky samotné netvrdit víc.
- **TF22 celé tělo 51..1367 = 0** (238 offsetů): JPEG 1 958 051 B, mean 96,98. Hladší/plošší výstup; přesný mechanismus neurčen.
- **CV12:** jen 4 z 9 unikátních offsetů jsou plain float váhy (`0x98f76`, `0x11db93`, `0x12bfb7`, `0x2a7e03`); zbylých 5 obsahuje packed int/threshold pole. Škálování všech 9 jako floaty poškodí packed pole a provider nenastartuje kameru (CV zero/x4 takto selhaly). Opravené varianty jen na 4 float offsetech: x0,5 sat 0,2940, x2 sat 0,2920, x0 sat 0,2780 a mean 98,90 (stock sat 0,2849). Nejde o saturation control v této pipeline; role podobná chroma-denoise vahám je jen hypotéza.
- **Gamma kanály:** LUT1=R (§13), LUT2=G (x0,5: G 95,6 -> 12,0, B vzrostl na 121,1, zřejmě WB/AE kompenzace - hypotéza), LUT3=B (x0,5: B 85,5 -> 3,6). Všechny tři LUT x0,5: mean 23,81, RGB 25,1/23,7/20,4, JPEG 1 947 661 B, barevně vyvážené. Dřívější selhání gamma-all v první sekvenci byl timing/recovery po opakovaných restartech provideru, ne blob (identický blob při retestu prošel). Harness poučení: root-owned soubory v `/data/local/tmp` blokují další `adb push` (nejdřív root `rm`), a čekání 3-4 s na provider/kameru po opakovaných restartech nestačí.
- **Gamma slider v modulu (krok 4 hotov a ověřen na zařízení):** `ChromatixGamma.java` + slider 50-150 % (default 100) v Camera > Photo, klíč `pref_camera_gamma_scale` (Global `s23enh_pref_camera_gamma_scale`). Uložení: root zkopíruje stock blob do filesDir (app doména vendor blob kvůli SELinux přímo nepřečte), patchne všech 12 unikátních gamma15 offsetů x 3 LUT, přepočítá CRC, bind-mountne přes `su -M` a restartuje provider; 100 % unmountne a vrátí stock. Neprovázáno s rebootem (mount reboot nepřežije, reapply-on-open zatím není). Ověřeno přes UI: 50 % -> hash namountovaného blobu `58e7e0f1...25728` přesně shodný s python variantou `tuned_hp2_gamma_all_half.bin`, JPEG mean 21,00, RGB 22,1/21,0/17,6; 150 % -> hash `66c46ba3...20ec`, mean 169,49, RGB 176,1/169,6/151,1, bez pádu (LUT max ~1023 x1,5 tedy provider/hardware toleruje, aspoň v tomto režimu); zpět na 100 % (Reset) -> `Gamma restore rc=0`, žádný mount, stock hash `91dee531...67240`, override absent, provider běží, Fotoaparát foreground. Cestou opraveny 3 chyby: symbol-table layout v Javě (10x u32 + name[20] s pokračováním v dalším záznamu, f[6]=offset, f[7]=size, 36 849 záznamů), magic délka 20 ne 19 (`QTI Chromatix Header`), a `%%` v stringách. Unit testy procházejí (JDK 24; default JAVA_HOME je JRE 11, Gradle potřebuje 17+), release APK se builduje a instaluje; debug APK má jiný podpis než nainstalovaný release build (`debug.keystore` v rootu repa), proto vždy `assembleRelease`, neinstalovat debug přes release.
- **Konečný stav:** gamma 100 %, žádný tuned mount, stock hash, žádný override, žádná sepolicy změna, Fotoaparát funguje. Nic necommitnuto. Artefakty v `.tools/camtest/` (`p4_*.jpg`, `tuned_hp2_*.bin`, `chromatix_lib.py`, `inspect_regions.py`, `make_variants*.py`, `p4_*.ps1`, `compare_p4.py`).

## 15. Fáze 5 - ASF slider, reapply, ANR/TF izolace (2026-12-27)

### ASF35 izolace
- Zeroing subsets (126 unique offsets, PHOTO 1x 12M, warm+measured):
  strength scalars 990..997 -> JPEG 2.34 MB; LUT A 263..454 -> 3.00 MB;
  gain arrays 1012..1045 -> 4.33 MB; LUT B 731..924 -> 4.44 MB.
  First block had exposure drift (stock ISO 1250 vs variants ISO 800);
  within-block comparison is the valid one. Scalars are the main operative
  set, LUT A contributes partially, gain/LUT B zeroing does not reduce entropy.
- Scaling scalars 990..997 is monotonic in JPEG size: x0 2.34 MB,
  x0.5 3.22 MB, stock x1 4.00-4.38 MB, x2 4.84 MB, similar mean/RGB.
  Laplacian std barely moves (noise-dominated); claim is entropy-like.
- Stock scalar values across regions: 0.4..7.0.

### ASF slider v modulu
- ChromatixGamma generalized: one blob patches gamma15 LUTs + ASF35
  scalars 990..997 together; restore only when both are 100%.
  ASF range 0-200%, default 100%. Pref pref_camera_asf_scale.
- Reapply on app open if gamma or ASF != 100% (bind mount does not
  survive reboot; no boot receiver). Verified: manual umount +
  force-stop + relaunch re-mounted the ASF 0% blob.
- Device verification: ASF 0% via UI, destination SHA-256
  2905c522... identical to Python tuned_hp2_asf_scal0.bin; capture
  2.04 MB vs stock 4.00 MB, similar mean/RGB/saturation. Reset to
  100% restored stock hash, no mount, no override, Camera works.
- Unit tests + assembleRelease pass (JDK 24, offline). Installed via
  adb install -r (release signing; debug APK still incompatible).

### ANR14/TF22 izolace
- Half-split zeroing: ANR first half 51..1093 -> 5.09 MB (stock
  3.66-3.99 MB), second half 1094..2135 -> 3.93 MB. TF first half
  51..709 -> 1.67 MB, second half 710..1367 -> 4.13 MB. Operative
  parameters are in the first halves; second halves inert here.
- Scaling first halves as floats is NOT a clean slider: ANR x0.5
  5.84 MB (larger than x0 5.09 MB, non-monotonic, packed fields),
  ANR x2 3.52 MB; TF x0.5 1.64 MB (same as x0), TF x2 produced no
  capture (camera did not shoot; treat as unsafe).
- 1.0-valued gain arrays (ANR 465..584 + 999..1093, TF 313..392 +
  655..709) are inert: x0/x0.5/x2 all 3.84-4.18 MB, stock-like.
- No varying strength scalars found in ANR/TF first halves (values
  are constant 1.0/2.0 or thresholds/weights). A denoise slider
  needs threshold-structure decoding; a first-half zero toggle
  (ANR off / TF off) is feasible but untested in other modes/triggers.

### Stav
- Telefon stock: gamma 100%, ASF 100%, no mount, stock SHA-256
  91dee531...67240, override absent, Camera foreground. Nic necommitováno.

## 16. Fáze 6 - ANR/TF toggles, boot reapply, ANR denoise slider (2026-12-27)

- Commit fází 1-5: `2c0083e feat(camera): image tuning, vendor props, Chromatix gamma/ASF sliders` (11 souborů). Untracked `docs/` (cizí OTA plán) záměrně necommitnut.
- ANR/TF off toggles: nulují operativní první poloviny (ANR 51..1093, TF 51..709) ve všech unikátních regionech, kombinují se s gamma/ASF do jednoho blobu; restore jen když vše stock. UI ověřeno: ANR off capture 5,42 MB, TF off 1,50 MB (stock ~3,3-4 MB dle scény). Java nuluje přesnou nulou, Python generátor nechával denormální rezidua v packed-int polích (107 B rozdíl), Java blob je čistší.
- Boot reapply: rozšířen existující `SoftRebootBootReceiver` (BOOT_COMPLETED už registrovaný). Ověřeno simulovaným broadcastem jako root: po umountu receiver znovu namountoval TF-off blob (hash `5bb9bdf1...`). Skutečný reboot netestován.
- Threshold dekódování: ANR region = 2 sub-bloky po 534 floatech (51..584, 585..1093), TF podobně. Operativní pole jsou celočíselné prahy/váhy; hlavička (51..114) a 1.0 gain pole se škálovat nesmí (celá první polovina: nemonotónní, TF x2 rozbilo capture).
- Škálování jen celočíselných polí 2..4096 v ANR 115..464 + 649..998: monotónní (50 % 5,54 MB, stock 3,34 MB, 200 % 3,14 MB). TF ekvivalent (134..312 + 395..654): 50 % ~stock 3,41 MB, 200 % rozbilo capture (Kamera v popředí, žádná fotka; po restore capture zase fungoval). TF slider se proto nedělá, zůstává toggle.
- ANR denoise slider 25-200 % (`pref_camera_anr_scale`) implementován vč. boot/open reapply; UI ověřeno na 25 %: capture 5,69 MB, hash `bcbb800e...`, reset na 100 % vrátil stock hash bez mountu.
- Finální stav: všechny Chromatix pref stock (gamma/ASF/ANR 100 %, toggles off), žádný mount, stock SHA-256 `91dee531...67240`, Kamera funkční. Netestováno: kombinace všeho najednou, skutečný reboot, jiné režimy než 12 MP Photo.

## 17. Fáze 7 - idempotentní reapply, testy a ověření kombinace / Pro režimu (2026-12-30)

### Dokončení kódu
- **Idempotentní reapply (`ChromatixGamma.apply`)**: po úspěšném mountu se do app filesDir zapíše marker `s23_tuned_applied.txt` s fingerprintem parametrů (`gamma/asf/anrOff/tfOff/anr`, např. `80/50/0/1/150`). Při dalším volání (otevření companion appu, boot broadcast) se nejdřív přes root zjistí SHA-256 aktuálně namountovaného blobu (`grep` v `/proc/self/mountinfo` + `sha256sum`) a porovná s lokální patchnutou kopií `s23_tuned_gamma.bin`; pokud marker, parametry i hash sedí, apply se přeskočí a camera provider se nerestartuje. Restore marker smaže.
- **`CameraPropTuning` resetprop fallback**: vypínání props zkouší `/data/adb/ksu/bin/resetprop -p -d` (s `-p` maže i persistent storage, takže vypnuté `persist.*` props se po rebootu nevrátí) a při absenci cesty (Magisk/APatch) padá na `resetprop -p -d` v PATH.
- **UI toast** `toast_camera_gamma_applying` je generický ("Applying image tuning, restarting Camera…" / "Aplikuji ladění obrazu, restartuji Fotoaparát…"), protože se používá pro gamma, ASF, ANR i TF.
- **Unit testy (`ModuleLogicTest`)**: přibyly 3 testy (celkem 65, všechny zelené) se syntetickým blobem odpovídajícím ověřenému layoutu Chromatix v3.5.1: `testChromatixGammaPatchSyntheticBlob` (no-op při stock, gamma LUT ×0,5 ve všech 3 LUT a obou regionech, ASF scalars, ANR off, TF off, ANR scale 150 %, kombinace všeho, dedup offsetů, CRC), `testChromatixGammaRejectsMalformedBlobs` (magic, size field, module, CRC, zkrácený blob, nemonotónní LUT) a `testChromatixGammaReapplyHelpers` (signature, SHA-256 parsing, `isAlreadyApplied`, skripty mount/restore/probe).

### Ověření na zařízení (R5CW62DSS8D, release build z těchto změn, 2026-12-30)
- **Kombinace všeho najednou přes UI companion appu**: nastaveno gamma 80 %, ASF 50 %, ANR 150 %, TF off. Mountovaný SHA-256 `af5fd373...a253` přesně odpovídá nezávisle spočtenému Python generátoru (`expected.py`, stejné float32 operace + CRC); jednotlivé mezikroky také sedí (gamma 80 `6a1640a7...`, +ASF 50 `3410dd4b...`, +ANR 150 `a9d9367b...`), marker vždy odpovídá parametrům. Reset přes UI (Reset u sliderů, TF toggle off) → `Gamma restore rc=0`, žádný mount, stock SHA-256 `91dee531...67240`, `/data/local/tmp/s23_tuned_gamma.bin` i marker smazány.
- **Idempotentní reapply**: po force-stop + znovuotevření companion appu se provider PID nezměnil a log hlásí `Chromatix already applied (80/100/0/0/100), keeping mount`; mount zůstal aktivní bez restartu.
- **12 MP Photo A/B (stejná scéna, warm+measured)**: stock JPEG 3,97 MB, mean 76,5, lap_std 12,7, RGB 82,5/75,5/65,8 → kombinace 1,12 MB, mean 48,2, lap_std 8,1, RGB 51,5/48,0/41,3 (gamma darkening + ASF/TF smoothing; saturace ~stejná 0,293 → 0,285).
- **Pro režim 12 MP** (jiný pipeline než Photo): stock JPEG 3,22 MB, mean 80,4, lap_std 14,8 → kombinace 1,19 MB, mean 53,1, lap_std 9,8; capture funguje (JPEG + DNG), blob tedy působí i v Pro režimu.
- **Boot reapply**: nastaveno ANR off přes UI (hash `4a3d6ffa...`), poté simulován reboot (ruční umount + smazání `/data/local/tmp` kopie + restart provideru), root broadcast `BOOT_COMPLETED` na `SoftRebootBootReceiver` → receiver blob znovu namountoval (hash `4a3d6ffa...` shodný s Python expected) a obnovil marker. Skutečný reboot netestován (tethered root).
- **50 MP Photo**: capture se zasekne ve `PostProcessThread waitPendingRequest(AI_HIGHRES_LLS)` a JPEG se neuloží — i se stock blobem a vypnutým `skip_postproc`; jde o stávající chování mimo Chromatix (pravděpodobně interakce s některým existujícím camera hookem / Samsung pipeline), 50 MP tedy zůstává neověřené. 12 MP Photo a 12 MP Pro ověřeny.
- **Finální stav zařízení**: všechny Chromatix pref stock (gamma/ASF/ANR 100 %, toggles off), `pref_camera_skip_postproc` vrácen na 1, `pref_camera_aggressive_skip` 1, žádné vendor props, žádný mount, stock SHA-256, testovací fotky i `/data/sec/camera/native/20261230_*` uklizeny, Kamera zpět v Photo 12M.

## 18. UI redesign camera tuningu (2026-12-30)

- **Nová struktura v companion appce:** v `Camera` přibyl samostatný podsreen **Image tuning** (`sub_camera_image_tuning`) s kategoriemi:
  - **Sharpening** — slider Sharpening strength (Chromatix ASF 0–200 %, `pref_camera_asf_scale`).
  - **Denoise** — slider Denoise strength (Chromatix ANR 25–200 %, `pref_camera_anr_scale`), toggly Disable denoise (`pref_camera_anr_off`) a Disable temporal filter (`pref_camera_tf_off`).
  - **Colors** — Color intensity + Contrast / Saturation / Highlights / Shadows / Temperature / Tint / Grain (`pref_camera_color_*`).
  - **Brightness** — slider Brightness (gamma) (Chromatix gamma 50–150 %, `pref_camera_gamma_scale`).
  - **Advanced image tuning** (vnořený podsreen) — Capture-time tuning (master `pref_camera_image_tuning` + capture sharpening level/strength, NR mode, AI denoiser, LTM slidery) a Vendor properties (root) (7 props).
- **Photo & processing** obsahuje už jen capture volby (100% JPEG, shutter mute, skip postproc, aggressive skip, 200 MP Pro, Motion Photo extras).
- **Auto-zapnutí masteru:** při uložení jakékoli capture-time volby (barvy, capture sharpening/NR/AI/LTM) se `pref_camera_image_tuning` automaticky zapne (a zrcadlí do `Settings.Global`), pokud je některá hodnota non-stock; ruční vypnutí v Advanced zůstává možné. Stock hodnoty nic nedělají.
- **Popisky:** EN+CS stringy přepsány na uživatelsky srozumitelné (bez fází/Chromatix žargonu v hlavních sekcích), opraveny dvojité `%%` v popiscích bez formátovacích argumentů (nyní `formatted="false"` + jedno `%`).
- **Stavové klíče:** `camera_tuning` a `camera_tuning_advanced` přidány do `keyForScreen`/`screenForKey` pro obnovu navigace po zabití procesu.
- **Ověření (R5CW62DSS8D, release build):** EN/CS parita 852 stringů, unit testy 65/65, `assembleRelease` OK. Na zařízení: nový podsreen a všechny kategorie/Advanced/Photo se renderují, search „denoise“ najde Image tuning / Denoise strength / Disable denoise / AI denoiser / Bypass AI denoiser a naviguje na Image tuning; změna Saturation +20 → Save uložila `color_saturation=20` a automaticky `image_tuning=1`; Reset Saturation → 0; přes Advanced vráceny testovací Phase 1 hodnoty na stock (sharpness 0/100, NR -1, AI -1) a master vypnut. Sharpening strength 90 → Save mountnul blob `d1626198...f0a7` (marker `100/90/0/0/100`), Reset 100 → stock SHA-256 `91dee531...67240`, žádný mount, marker i `/data/local/tmp/s23_tuned_gamma.bin` smazané. Finální stav: všechny camera prefs na stock/default (`image_tuning=0`, Phase 1 stock, gamma/asf/anr 100, anr_off/tf_off 0, skip_postproc=1, aggressive_skip=1), žádné vendor props.
