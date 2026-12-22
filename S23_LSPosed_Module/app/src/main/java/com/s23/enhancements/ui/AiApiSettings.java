package com.s23.enhancements.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.s23.enhancements.AiApiClient;
import com.s23.enhancements.AiKeyStore;
import com.s23.enhancements.LocalSummaryProvider;
import com.s23.enhancements.PrefKeys;
import com.s23.enhancements.R;

import java.lang.ref.WeakReference;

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
        dialect.setSummary(entryForValue(dialect, d));
        final String defaultUrl = AiApiClient.DIALECT_GEMINI.equals(d)
                ? AiApiClient.DEFAULT_GEMINI_URL : AiApiClient.DEFAULT_OPENAI_URL;
        EditTextPreference urlPref = addText(screen, ctx, prefs, AiApiClient.KEY_URL,
                R.string.title_ai_url, defaultUrl, false);
        dialect.setOnPreferenceChangeListener((p, v) -> {
            String picked = String.valueOf(v);
            prefs.edit().putString(AiApiClient.KEY_DIALECT, picked).apply();
            dialect.setSummary(entryForValue(dialect, picked));
            String oldDefault = AiApiClient.DIALECT_GEMINI.equals(picked)
                    ? AiApiClient.DEFAULT_OPENAI_URL : AiApiClient.DEFAULT_GEMINI_URL;
            String newDefault = AiApiClient.DIALECT_GEMINI.equals(picked)
                    ? AiApiClient.DEFAULT_GEMINI_URL : AiApiClient.DEFAULT_OPENAI_URL;
            String currentUrl = prefs.getString(AiApiClient.KEY_URL, "");
            if (currentUrl.isEmpty() || currentUrl.equals(oldDefault)) {
                prefs.edit().putString(AiApiClient.KEY_URL, newDefault).apply();
                urlPref.setText(newDefault);
                urlPref.setSummary(newDefault);
            }
            return true;
        });
        screen.addPreference(dialect);
        screen.removePreference(urlPref);
        screen.addPreference(urlPref);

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

        final Context appCtx = ctx.getApplicationContext();
        final WeakReference<Activity> activityRef = new WeakReference<>(unwrapActivity(ctx));
        final WeakReference<Preference> testRef = new WeakReference<>(test);
        final WeakReference<Preference> resultRowRef = new WeakReference<>(resultRow);

        test.setOnPreferenceClickListener(p -> {
            test.setEnabled(false);
            resultRow.setSummary(R.string.ai_test_running);
            new Thread(() -> {
                LocalSummaryProvider.AiResult result = LocalSummaryProvider.summarizeAiDetailed(
                        appCtx, appCtx.getString(R.string.ai_test_prompt));
                new Handler(Looper.getMainLooper()).post(() -> {
                    boolean ok = result.ok;
                    String text = result.text == null || result.text.isEmpty()
                            ? appCtx.getString(R.string.ai_test_no_response)
                            : result.text.replace("AI API error: ", "");
                    if (text.length() > 240) text = text.substring(0, 240) + "…";
                    String label = appCtx.getString(ok
                            ? R.string.ai_test_ok_detail : R.string.ai_test_fail_detail, text);
                    prefs.edit().putString(KEY_TEST_RESULT, label).apply();

                    Activity act = activityRef.get();
                    if (act == null || act.isFinishing() || act.isDestroyed()) return;
                    Preference tPref = testRef.get();
                    Preference rPref = resultRowRef.get();
                    if (tPref != null) tPref.setEnabled(true);
                    if (rPref != null) rPref.setSummary(label);
                    Toast.makeText(appCtx, appCtx.getString(ok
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

    private static EditTextPreference addText(PreferenceScreen screen, Context ctx,
                                              SharedPreferences prefs,
                                              String key, int titleRes, String def, boolean secret) {
        EditTextPreference pref = new EditTextPreference(ctx);
        pref.setKey(key);
        pref.setTitle(titleRes);
        pref.setPersistent(false);
        pref.setIconSpaceReserved(false);
        final Context appCtx = ctx.getApplicationContext();
        String value = secret ? AiKeyStore.get(appCtx) : prefs.getString(key, def);
        pref.setText(value);
        pref.setSummary(mask(appCtx, value, secret));
        if (secret) {
            pref.setOnBindEditTextListener(editText -> {
                editText.setInputType(
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                editText.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                if (editText.getText() != null) {
                    editText.setSelection(editText.getText().length());
                }
            });
        }
        pref.setOnPreferenceChangeListener((p, v) -> {
            String text = String.valueOf(v);
            if (secret) {
                AiKeyStore.set(appCtx, text);
            } else {
                prefs.edit().putString(key, text).apply();
            }
            pref.setSummary(mask(appCtx, text, secret));
            return true;
        });
        screen.addPreference(pref);
        return pref;
    }

    private static CharSequence entryForValue(ListPreference pref, String value) {
        int idx = pref.findIndexOfValue(value);
        CharSequence[] entries = pref.getEntries();
        if (idx >= 0 && entries != null && idx < entries.length) {
            return entries[idx];
        }
        return value;
    }

    private static Activity unwrapActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private static String mask(Context ctx, String value, boolean secret) {
        if (!secret) return value;
        return value == null || value.isEmpty() ? ctx.getString(R.string.ai_key_not_set) : "••••••••";
    }
}
