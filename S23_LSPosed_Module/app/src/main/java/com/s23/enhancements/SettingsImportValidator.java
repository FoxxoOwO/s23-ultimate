package com.s23.enhancements;

import org.json.JSONException;
import org.json.JSONObject;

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
                result.put(key, ((Number) value).intValue());
            } else if (stringKeys.contains(key)) {
                if (!(value instanceof String)) {
                    throw new IllegalArgumentException("Expected string for " + key);
                }
                result.put(key, value);
            } else {
                throw new IllegalArgumentException("Unknown key: " + key);
            }
        }
        return result;
    }
}
