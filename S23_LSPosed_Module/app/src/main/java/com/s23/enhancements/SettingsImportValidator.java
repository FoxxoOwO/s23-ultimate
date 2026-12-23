package com.s23.enhancements;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Strict validation for settings backup files before they touch SharedPreferences. */
public final class SettingsImportValidator {

    public static final long MAX_FILE_SIZE = 1024L * 1024L;
    public static final String KEY_LAST_UPDATE_CHECK = PrefKeys.APP_LAST_UPDATE_CHECK_MS;

    private SettingsImportValidator() {
    }

    /** Parses JSON and delegates to the pure map validator. */
    public static Map<String, Object> validate(String json,
                                               Set<String> booleanKeys,
                                               Set<String> intKeys,
                                               Set<String> stringKeys) throws JSONException {
        final JSONObject in;
        try {
            in = new JSONObject(json);
        } catch (JSONException e) {
            // JSONException is not an IllegalArgumentException; without this translation a
            // corrupt backup falls into the generic IOException branch in the UI.
            throw invalidJson(e);
        }
        Map<String, Object> raw = new LinkedHashMap<>();
        Iterator<String> it = in.keys();
        while (it.hasNext()) {
            String key = it.next();
            raw.put(key, in.get(key));
        }
        return validate(raw, booleanKeys, intKeys, stringKeys);
    }

    /** Kept separate so the error translation can be unit-tested without real org.json. */
    static IllegalArgumentException invalidJson(JSONException cause) {
        return new IllegalArgumentException("Invalid settings file", cause);
    }

    /**
     * Pure validation of already parsed values.
     *
     * @throws IllegalArgumentException for unknown keys or values of the wrong type
     */
    public static Map<String, Object> validate(Map<String, Object> raw,
                                               Set<String> booleanKeys,
                                               Set<String> intKeys,
                                               Set<String> stringKeys) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (booleanKeys.contains(key)) {
                if (!(value instanceof Boolean)) {
                    throw new IllegalArgumentException("Expected boolean for " + key);
                }
                result.put(key, value);
            } else if (KEY_LAST_UPDATE_CHECK.equals(key)) {
                if (!(value instanceof Integer || value instanceof Long)) {
                    throw new IllegalArgumentException("Expected integer for " + key);
                }
                result.put(key, ((Number) value).longValue());
            } else if (intKeys.contains(key)) {
                if (!(value instanceof Integer || value instanceof Long)) {
                    throw new IllegalArgumentException("Expected integer for " + key);
                }
                long rawInt = ((Number) value).longValue();
                if (rawInt < Integer.MIN_VALUE || rawInt > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("Out-of-range integer for " + key);
                }
                int intVal = (int) rawInt;
                if (PrefKeys.SYSTEM_VOLUME_STEPS.equals(key)) {
                    intVal = AudioTweaksPolicy.stepIndexForVolumeSteps(intVal);
                } else if (PrefKeys.APPLOCK_TIMEOUT_MINUTES.equals(key)) {
                    intVal = AppLockPolicy.normalizeTimeoutMinutes(intVal);
                } else if (PrefKeys.APPLOCK_MODE.equals(key)) {
                    intVal = Math.max(0, Math.min(2, intVal));
                } else if (PrefKeys.BATTERY_CHARGE_LIMIT.equals(key)) {
                    intVal = ChargeLimitController.normalizeLimit(intVal);
                } else if (PrefKeys.BATTERY_PSM_REFRESH_RATE.equals(key)) {
                    intVal = (intVal == 90 || intVal == 120) ? intVal : 0;
                } else if (PrefKeys.LOCKSCREEN_WIDGET_ROWS.equals(key)) {
                    intVal = (intVal == 2 || intVal == 3) ? intVal : 0;
                } else if (PrefKeys.SB_HEIGHT_DP.equals(key)) {
                    intVal = intVal <= 0 ? -1 : Math.max(24, Math.min(64, intVal));
                } else if (PrefKeys.SB_EDGE_SPACE_DP.equals(key)) {
                    intVal = Math.max(0, Math.min(32, intVal));
                } else if (PrefKeys.SB_EDGE_SPACE_MODE.equals(key)) {
                    intVal = Math.max(0, Math.min(2, intVal));
                } else if (PrefKeys.SB_ITEM_SPACING.equals(key)) {
                    intVal = intVal < 0 ? -1 : Math.max(0, Math.min(12, intVal));
                } else if (PrefKeys.SB_BATTERY_PILL_WIDTH.equals(key)) {
                    intVal = intVal < 0 ? -1 : Math.max(0, Math.min(100, intVal));
                } else if (PrefKeys.SB_MAX_NOTIF_ICONS.equals(key)) {
                    intVal = intVal <= 0 ? 0 : Math.max(1, Math.min(10, intVal));
                } else if (PrefKeys.SB_TAP_VIBRATE_STRENGTH.equals(key)) {
                    intVal = Math.max(0, Math.min(2, intVal));
                } else if (PrefKeys.MAPS_SPEEDING_CHIME.equals(key)) {
                    intVal = Math.max(0, Math.min(3, intVal));
                } else if (PrefKeys.PAUSE_POINT_SECONDS.equals(key)) {
                    intVal = PausePointPolicy.normalizeSeconds(intVal);
                } else if (PrefKeys.PAUSE_POINT_COOLDOWN_MINUTES.equals(key)) {
                    intVal = PausePointPolicy.normalizeCooldownMinutes(intVal);
                } else if (PrefKeys.PAUSE_POINT_PHOTO_MODE.equals(key)) {
                    intVal = PausePointPolicy.normalizePhotoMode(intVal);
                }
                result.put(key, intVal);
            } else if (stringKeys.contains(key)) {
                if (!(value instanceof String)) {
                    throw new IllegalArgumentException("Expected string for " + key);
                }
                String str = (String) value;
                if (PrefKeys.SYSTEM_DATE_FORMAT.equals(key)
                        && !OtaDatePolicy.isKnownDateFormat(str)) {
                    throw new IllegalArgumentException("Invalid date format for " + key);
                }
                if (PrefKeys.SUMMARY_BACKEND.equals(key)) {
                    if (!str.isEmpty()
                            && !Arrays.asList(SummaryBackend.SAMSUNG, SummaryBackend.BIXBY,
                                    SummaryBackend.LOCAL, SummaryBackend.AI_API).contains(str)) {
                        throw new IllegalArgumentException("Invalid summary backend for " + key);
                    }
                    if (SummaryBackend.BIXBY.equals(str)) {
                        str = SummaryBackend.SAMSUNG;
                    }
                }
                if (PrefKeys.SYSTEM_SAMSUNG_WALLET_REGION.equals(key)
                        && !str.isEmpty()
                        && !Arrays.asList(SamsungWalletCscHook.REGION_CODES).contains(str)) {
                    throw new IllegalArgumentException("Invalid wallet region for " + key);
                }
                if (PrefKeys.AI_URL.equals(key)
                        && !str.isEmpty()
                        && !AiApiClient.isAllowedEndpointUrl(str)) {
                    throw new IllegalArgumentException("Invalid AI URL for " + key);
                }
                if (PrefKeys.AI_DIALECT.equals(key)
                        && !str.isEmpty()
                        && !AiApiClient.DIALECT_GEMINI.equals(str)
                        && !"openai".equals(str)) {
                    throw new IllegalArgumentException("Invalid AI dialect for " + key);
                }
                if (PrefKeys.PAUSE_POINT_PERSON_ID.equals(key)
                        && !str.isEmpty()
                        && !PausePointPhotos.isValidPersonKey(str)) {
                    throw new IllegalArgumentException("Invalid person key for " + key);
                }
                if (PrefKeys.AI_MODEL.equals(key)
                        && !str.isEmpty()
                        && !AiApiClient.isValidModelName(str)) {
                    throw new IllegalArgumentException("Invalid AI model for " + key);
                }
                result.put(key, str);
            } else {
                throw new IllegalArgumentException("Unknown key: " + key);
            }
        }
        return result;
    }
}
