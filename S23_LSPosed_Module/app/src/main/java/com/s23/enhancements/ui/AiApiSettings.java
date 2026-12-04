package com.s23.enhancements.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.s23.enhancements.PrefKeys;
import com.s23.enhancements.AiApiClient;
import com.s23.enhancements.LocalSummaryProvider;
import com.s23.enhancements.R;

/** AI API backend configuration rows, kept out of the already-large MainActivity. */
public final class AiApiSettings {

    public static final String KEY_TEST_RESULT = PrefKeys.AI_TEST_RESULT;

    private AiApiSettings() {
    }

    public static void add(PreferenceScreen screen, Context ctx, SharedPreferences prefs) {
        ListPreference dialect = new ListPreference(ctx);
        dialect.setKey(AiApiClient.KEY_DIALECT);
        dialect.setTitle(R.string.title_ai_dialect);
        dialect.setEntries(new CharSequence[]{
                ctx.getString(R.string.ai_dialect_gemini),
                ctx.getString(R.string.ai_dialect_openai)});
        dialect.setEntryValues(new CharSequence[]{
                AiApiClient.DIALECT_GEMINI, "openai"});
        dialect.setPersistent(false);
        dialect.setIconSpaceReserved(false);
        String d = prefs.getString(AiApiClient.KEY_DIALECT, AiApiClient.DIALECT_GEMINI);
        dialect.setValue(d);
        dialect.setSummary(d);
        dialect.setOnPreferenceChangeListener((p, v) -> {
            String picked = String.valueOf(v);
            prefs.edit().putString(AiApiClient.KEY_DIALECT, picked).apply();
            dialect.setSummary(picked);
            return true;
        });
        screen.addPreference(dialect);

        addText(screen, ctx, prefs, AiApiClient.KEY_URL, R.string.title_ai_url,
                AiApiClient.DEFAULT_GEMINI_URL, false);
        addText(screen, ctx, prefs, AiApiClient.KEY_MODEL, R.string.title_ai_model,
                AiApiClient.DEFAULT_MODEL, false);
        addText(screen, ctx, prefs, AiApiClient.KEY_API_KEY, R.string.title_ai_key, "", true);
        addText(screen, ctx, prefs, AiApiClient.KEY_PROMPT, R.string.title_ai_prompt,
                AiApiClient.DEFAULT_PROMPT, false);

        Preference test = new Preference(ctx);
        test.setTitle(R.string.row_test_ai_api);
        test.setSummary(R.string.desc_test_ai_api);
        test.setPersistent(false);
        test.setIconSpaceReserved(false);
        Preference resultRow = new Preference(ctx);
        resultRow.setTitle(R.string.title_ai_test_result);
        resultRow.setPersistent(false);
        resultRow.setSelectable(false);
        resultRow.setIconSpaceReserved(false);
        String stored = prefs.getString(KEY_TEST_RESULT, "");
        resultRow.setSummary(stored.isEmpty()
                ? ctx.getString(R.string.ai_test_no_result) : stored);

        test.setOnPreferenceClickListener(p -> {
            test.setEnabled(false);
            resultRow.setSummary(R.string.ai_test_running);
            new Thread(() -> {
                LocalSummaryProvider.AiResult result = LocalSummaryProvider.summarizeAiDetailed(
                        ctx, ctx.getString(R.string.ai_test_prompt));
                new Handler(Looper.getMainLooper()).post(() -> {
                    test.setEnabled(true);
                    boolean ok = result.ok;
                    String text = result.text == null || result.text.isEmpty()
                            ? "no response" : result.text.replace("AI API error: ", "");
                    if (text.length() > 240) text = text.substring(0, 240) + "…";
                    String label = ctx.getString(ok
                            ? R.string.ai_test_ok_detail : R.string.ai_test_fail_detail, text);
                    prefs.edit().putString(KEY_TEST_RESULT, label).apply();
                    resultRow.setSummary(label);
                    Toast.makeText(ctx, ctx.getString(ok
                            ? R.string.ai_test_ok : R.string.ai_test_fail,
                            text.length() > 120 ? text.substring(0, 120) + "…" : text),
                            Toast.LENGTH_SHORT).show();
                });
            }, "s23-ai-test").start();
            return true;
        });
        screen.addPreference(test);
        screen.addPreference(resultRow);
    }

    private static void addText(PreferenceScreen screen, Context ctx, SharedPreferences prefs,
                                String key, int titleRes, String def, boolean secret) {
        EditTextPreference pref = new EditTextPreference(ctx);
        pref.setKey(key);
        pref.setTitle(titleRes);
        pref.setPersistent(false);
        pref.setIconSpaceReserved(false);
        String value = prefs.getString(key, def);
        pref.setText(value);
        pref.setSummary(mask(value, secret));
        pref.setOnPreferenceChangeListener((p, v) -> {
            String text = String.valueOf(v);
            prefs.edit().putString(key, text).apply();
            pref.setSummary(mask(text, secret));
            return true;
        });
        screen.addPreference(pref);
    }

    private static String mask(String value, boolean secret) {
        if (!secret) return value;
        return value == null || value.isEmpty() ? "not set" : "••••••••";
    }
}
