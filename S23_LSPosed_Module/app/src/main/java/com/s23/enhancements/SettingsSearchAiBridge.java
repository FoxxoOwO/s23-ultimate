package com.s23.enhancements;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;

import io.github.libxposed.api.XposedInterface;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * EXPERIMENTAL: natural-language Settings search backed by the user's AI API.
 *
 * Samsung's semantic path (SSEResultTask -> SSESearchManager) only returns entries from its
 * bundled DeviceQnA corpus, which on the S23 contains app-info rows but no settings screens,
 * so "my eyes are tired" never surfaces Eye comfort shield. This bridge keeps the stock
 * pipeline intact and only adds results: on every SSEResultTask query it asks the AI API
 * (through LocalSummaryProvider) which prefs_index entries match the wording, fabricates
 * SSESearchResult rows for those keys and lets the stock queryInternalIndexData() materialise
 * genuine SearchResult objects (title, intent, enabled-filtering) from the settings index.
 *
 * The candidate corpus is read from the intelligence app's own prefs_index table, so no
 * settings list has to be hardcoded. The query and the settings titles are sent to the
 * configured AI API endpoint - that is why this is behind an explicit opt-in preference.
 */
public final class SettingsSearchAiBridge {

    private static final String TAG = "S23Enhancer";
    private static final String PREF_KEY = "s23enh_" + PrefKeys.SETTINGS_SEARCH_AI;

    private static final String TASK_CLS =
            "com.samsung.android.settings.intelligence.search.query.SSEResultTask";
    private static final String SSE_RESULT_CLS =
            "com.samsung.android.settings.intelligence.search.sse.SSESearchResult";
    private static final String INDEX_HELPER_CLS =
            "com.android.settings.intelligence.search.indexing.IndexDatabaseHelper";

    private static final String TABLE = "prefs_index";
    private static final int MAX_RESULTS = 5;

    private static final String SYSTEM_PROMPT =
            "You rank Samsung phone Settings entries for a natural-language settings search. "
            + "The user describes what they want in their own words, often as a complaint or a "
            + "goal, in any language. Given the list of settings entries, pick at most 5 entries "
            + "whose settings screen would solve the user's need. Prefer the exact setting the "
            + "user would open or toggle. Return ONLY a JSON array of up to 5 entry keys (the "
            + "exact key strings from the list), best first, e.g. [\"key_one\",\"key_two\"]. "
            + "Return [] when nothing fits. No explanation, no markdown.";

    private static final String ACTIVITY_CLS =
            "com.android.settings.intelligence.search.SearchActivity";

    private static Class<?> sTaskCls;
    private static ClassLoader sCl;
    private static volatile HookEntry sEntry;
    private static volatile boolean sActivityHookRegistered;
    private static volatile Context sActivityContext;

    private static volatile Map<String, Entry> sByKey;
    private static volatile String sCorpusText;
    private static volatile Map<String, List<Entry>> sByScreen;
    private static volatile String sScreenText;
    private static volatile Map<String, String> sScreenByLower;
    private static volatile String sLastQuery;
    private static volatile long sLastChangeMs;
    private static final ConcurrentHashMap<String, List<String>> sRankCache =
            new ConcurrentHashMap<>();

    private SettingsSearchAiBridge() {
    }

    private static final class Entry {
        final String key;
        final String authority;
        final String screen;
        final String line;

        Entry(String key, String authority, String screen, String line) {
            this.key = key;
            this.authority = authority;
            this.screen = screen;
            this.line = line;
        }
    }

    private static XposedInterface.Hooker makeQueryHooker() {
        return chain -> {
            Object stock = chain.proceed();
            try {
                return augment(chain.getThisObject(), stock);
            } catch (Throwable t) {
                Log.w(TAG, "Settings AI search augment failed: " + t.getMessage());
                return stock;
            }
        };
    }

    /** The package-ready classloader may not be the one the search UI classes were loaded by;
     * if it differs, re-register the query hook through the activity's loader. */
    private static void registerFromActivity(Object activity) {
        if (activity instanceof Context) sActivityContext = (Context) activity;
        if (activity == null || sActivityHookRegistered || sEntry == null) return;
        synchronized (SettingsSearchAiBridge.class) {
            if (sActivityHookRegistered) return;
            try {
                ClassLoader actCl = activity.getClass().getClassLoader();
                Class<?> taskCls2 = actCl.loadClass(TASK_CLS);
                if (taskCls2 != sTaskCls) {
                    sEntry.hookAllMethods(taskCls2, "query", makeQueryHooker());
                }
                sActivityHookRegistered = true;
            } catch (Throwable t) {
                Log.w(TAG, "Settings AI search activity registration failed: "
                        + t.getMessage());
            }
        }
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        sCl = cl;
        sEntry = entry;
        try {
            sTaskCls = cl.loadClass(TASK_CLS);
            entry.hookAllMethods(sTaskCls, "query", makeQueryHooker());
            // SecSearchFeatureProviderImpl only adds SSEResultTask when
            // Rune.supportInAppAssist() is true, which the S23 fails. Force it while our
            // preference is on so the stock task (and therefore the hook above) exists.
            try {
                Class<?> runeCls = cl.loadClass(
                        "com.samsung.android.settings.intelligence.Rune");
                entry.hookAllMethods(runeCls, "supportInAppAssist", chain -> {
                    Context ctx = sActivityContext != null ? sActivityContext
                            : (sEntry != null ? sEntry.appContext() : null);
                    if (ctx != null && enabled(ctx)) return Boolean.TRUE;
                    return chain.proceed();
                });
            } catch (Throwable t) {
                Log.w(TAG, "Settings AI search: Rune gate hook failed: " + t.getMessage());
            }
            // The aggregator only waits 2 s per task (FutureTask.get(2000, MILLISECONDS));
            // an AI round-trip cannot fit that. Extend the wait for the SSE task (id 24) only.
            try {
                Class<?> futureTaskCls = Class.forName("java.util.concurrent.FutureTask");
                entry.hookAllMethods(futureTaskCls, "get", chain -> {
                    Object self = chain.getThisObject();
                    if (self != null && "com.android.settings.intelligence.search.query.SearchQueryTask"
                            .equals(self.getClass().getName())) {
                        Object id = getFieldValueQuiet(self, "mId");
                        List<Object> args = chain.getArgs();
                        if (Integer.valueOf(24).equals(id) && args.size() == 2
                                && Long.valueOf(2000L).equals(args.get(0))) {
                            return chain.proceed(new Object[]{8000L, args.get(1)});
                        }
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                Log.w(TAG, "Settings AI search: FutureTask timeout hook failed: "
                        + t.getMessage());
            }
            Class<?> actCls = cl.loadClass(ACTIVITY_CLS);
            entry.hookAllMethods(actCls, "onCreate", chain -> {
                Object r = chain.proceed();
                registerFromActivity(chain.getThisObject());
                return r;
            });
            Log.i(TAG, "Installed Settings AI search bridge");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to install Settings AI search bridge: " + t.getMessage());
        }
    }

    private static boolean enabled(Context ctx) {
        if (ctx == null) return false;
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), PREF_KEY, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Object augment(Object self, Object stockObj) throws Exception {
        if (self == null || !(stockObj instanceof List)) return stockObj;
        Object ctxObj = getFieldValue(self, "mContext");
        if (!(ctxObj instanceof Context)) return stockObj;
        Context ctx = (Context) ctxObj;
        if (!enabled(ctx)) return stockObj;

        Object queryObj = getFieldValue(self, "mQuery");
        if (!(queryObj instanceof String)) return stockObj;
        String query = ((String) queryObj).trim();
        if (query.length() < 8) return stockObj;

        sLastQuery = query;
        sLastChangeMs = System.currentTimeMillis();

        List<String> keys = sRankCache.get(query);
        if (keys == null) {
            // Debounce: only spend an AI call once typing has been quiet for a bit and this
            // query is still the latest one; superseded intermediate queries return stock.
            while (System.currentTimeMillis() - sLastChangeMs < 600) {
                if (!query.equals(sLastQuery)) return stockObj;
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return stockObj;
                }
            }
            if (!query.equals(sLastQuery)) return stockObj;
            keys = aiRank(ctx, query);
            if (keys == null) return stockObj;
            if (sRankCache.size() > 64) sRankCache.clear();
            sRankCache.put(query, keys);
        }
        if (keys.isEmpty() || sByKey == null) return stockObj;

        Class<?> sseCls = sCl.loadClass(SSE_RESULT_CLS);
        Constructor<?> ctor = sseCls.getDeclaredConstructor(String.class, String.class,
                String.class, Float.TYPE, Integer.TYPE, Integer.TYPE, String.class);
        ctor.setAccessible(true);
        List<Object> fake = new ArrayList<>();
        Map<String, Integer> orderByKey = new HashMap<>();
        int order = 0;
        for (String key : keys) {
            Entry e = sByKey.get(key);
            if (e == null) continue;
            float score = 1.0f - order * 0.1f;
            fake.add(ctor.newInstance(e.key, e.authority, query, score, keys.size(), order, e.key));
            orderByKey.put(e.key, order);
            order++;
            if (order >= MAX_RESULTS) break;
        }
        if (fake.isEmpty()) return stockObj;

        Method internal = sTaskCls.getMethod("queryInternalIndexData", String.class, List.class);
        internal.setAccessible(true);
        Object extraObj = internal.invoke(self, TABLE, fake);
        if (!(extraObj instanceof Set) || ((Set<?>) extraObj).isEmpty()) {
            Log.i(TAG, "Settings AI search: qlen=" + query.length() + " keys=" + keys.size()
                    + " added=0 (internal index lookup empty)");
            return stockObj;
        }

        List<Object> extra = new ArrayList<>((Set<Object>) extraObj);
        extra.sort((a, b) -> {
            int oa = orderByKey.getOrDefault(String.valueOf(getFieldValueQuiet(a, "dataKey")), 99);
            int ob = orderByKey.getOrDefault(String.valueOf(getFieldValueQuiet(b, "dataKey")), 99);
            return Integer.compare(oa, ob);
        });

        Set<String> seen = new HashSet<>();
        for (Object r : (List<?>) stockObj) {
            seen.add(idOf(r));
        }
        List<Object> out = new ArrayList<>();
        int added = 0;
        for (Object r : extra) {
            if (seen.add(idOf(r))) {
                out.add(r);
                added++;
            }
        }
        out.addAll((List<?>) stockObj);
        Log.i(TAG, "Settings AI search: qlen=" + query.length() + " keys=" + keys.size()
                + " added=" + added);
        return out;
    }

    private static String idOf(Object searchResult) {
        return String.valueOf(getFieldValueQuiet(searchResult, "dataKey")) + "|"
                + String.valueOf(getFieldValueQuiet(searchResult, "authority"));
    }

    private static String completeWithRetry(Context ctx, String prompt, String userText) {
        String resp = LocalSummaryProvider.aiComplete(ctx, prompt, userText);
        if (resp == null) {
            // First calls right after boot/install can race provider startup ("unknown authority").
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            resp = LocalSummaryProvider.aiComplete(ctx, prompt, userText);
        }
        if (resp == null) {
            Log.w(TAG, "Settings AI search: AI completion failed");
        }
        return resp;
    }

    /** Parses a JSON string array from an AI response. Null = unparsable, empty = no match. */
    private static List<String> parseStringArray(String resp) {
        List<String> out = new ArrayList<>();
        try {
            int a = resp.indexOf('[');
            int b = resp.lastIndexOf(']');
            if (a < 0 || b <= a) return out;
            JSONArray arr = new JSONArray(resp.substring(a, b + 1));
            Set<String> dedup = new LinkedHashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) dedup.add(s);
            }
            out.addAll(dedup);
        } catch (Throwable t) {
            Log.w(TAG, "Settings AI search: unparsable AI response: " + t.getMessage());
            return null;
        }
        return out;
    }

    /**
     * Two-stage ranking: the full corpus (~1900 entries) is far too large for one AI call
     * (free-tier per-request token caps), so the AI first picks settings screens from the
     * short screen list, then concrete entries within those screens only.
     * Empty list = no match, null = failed.
     */
    private static List<String> aiRank(Context ctx, String query) {
        if (!ensureCorpus(ctx)) return null;

        String screenPrompt = "You pick Samsung phone Settings screens for a natural-language "
                + "settings search. The user describes what they want in their own words, often "
                + "as a complaint or a goal, in any language. Given the list of settings screen "
                + "names, pick at most 5 screens that would lead to the setting solving the "
                + "user's need. Return ONLY a JSON array of screen names exactly as listed, "
                + "best first. Return [] when nothing fits. No explanation, no markdown.";
        String resp1 = completeWithRetry(ctx, screenPrompt,
                "User query: " + query + "\n\nSettings screens:\n" + sScreenText);
        if (resp1 == null) return null;
        List<String> screenNames = parseStringArray(resp1);
        if (screenNames == null) return null;

        StringBuilder listed = new StringBuilder();
        int gathered = 0;
        for (String name : screenNames) {
            String canonical = sScreenByLower.get(name.toLowerCase(Locale.ROOT));
            if (canonical == null) continue;
            List<Entry> entries = sByScreen.get(canonical);
            if (entries == null) continue;
            for (Entry e : entries) {
                if (gathered >= 150) break;
                listed.append(e.line).append('\n');
                gathered++;
            }
            if (gathered >= 150) break;
        }
        if (gathered == 0) return new ArrayList<>();

        String resp2 = completeWithRetry(ctx, SYSTEM_PROMPT, "User query: " + query
                + "\n\nSettings entries (one per line: key | title | screen | summary | keywords):\n"
                + listed);
        if (resp2 == null) return null;
        List<String> raw = parseStringArray(resp2);
        if (raw == null) return null;
        List<String> keys = new ArrayList<>();
        for (String k : raw) {
            if (keys.size() >= MAX_RESULTS) break;
            if (sByKey.containsKey(k) && !keys.contains(k)) keys.add(k);
        }
        return keys;
    }

    private static boolean ensureCorpus(Context ctx) {
        if (sCorpusText != null) return true;
        synchronized (SettingsSearchAiBridge.class) {
            if (sCorpusText != null) return true;
            try {
                Class<?> helperCls = sCl.loadClass(INDEX_HELPER_CLS);
                Method getInstance = helperCls.getDeclaredMethod("getInstance", Context.class);
                getInstance.setAccessible(true);
                Object helper = getInstance.invoke(null, ctx);
                Method getDb = helperCls.getMethod("getReadableDatabase");
                SQLiteDatabase db = (SQLiteDatabase) getDb.invoke(helper);

                String[] cols = {"data_key_reference", "authority", "data_title",
                        "data_summary_on", "data_summary_off", "screen_title",
                        "data_breadcrumb", "data_keywords_ex"};
                Map<String, Entry> byKey = new HashMap<>();
                Map<String, List<Entry>> byScreen = new LinkedHashMap<>();
                Map<String, String> screenByLower = new HashMap<>();
                StringBuilder text = new StringBuilder();
                StringBuilder screenText = new StringBuilder();
                Cursor c = db.query(TABLE, cols, "enabled = 1", null, null, null, null);
                try {
                    int n = 0;
                    while (c.moveToNext()) {
                        String key = c.getString(0);
                        String title = c.getString(2);
                        if (key == null || key.isEmpty() || title == null || title.isEmpty()) {
                            continue;
                        }
                        String authority = c.getString(1);
                        String screen = c.getString(5) == null ? "" : c.getString(5).trim();
                        String line = key + " | " + clip(title, 60) + " | " + clip(screen, 40)
                                + " | " + clip(firstNonEmpty(c.getString(3), c.getString(4)), 60)
                                + " | " + clip(c.getString(7), 40);
                        Entry entry = new Entry(key, authority == null ? "" : authority,
                                screen, line);
                        byKey.putIfAbsent(key, entry);
                        if (!screen.isEmpty()) {
                            List<Entry> list = byScreen.get(screen);
                            if (list == null) {
                                list = new ArrayList<>();
                                byScreen.put(screen, list);
                                screenByLower.put(screen.toLowerCase(Locale.ROOT), screen);
                                screenText.append(screen).append('\n');
                            }
                            list.add(entry);
                        }
                        text.append(line).append('\n');
                        n++;
                    }
                    if (n == 0) {
                        Log.w(TAG, "Settings AI search: prefs_index corpus is empty");
                        return false;
                    }
                    sByKey = byKey;
                    sCorpusText = text.toString();
                    sByScreen = byScreen;
                    sScreenText = screenText.toString();
                    sScreenByLower = screenByLower;
                    Log.i(TAG, "Settings AI search corpus: " + n + " entries, "
                            + byScreen.size() + " screens, "
                            + sCorpusText.length() + " chars");
                    return true;
                } finally {
                    c.close();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Settings AI search corpus build failed: " + t.getMessage());
                return false;
            }
        }
    }

    private static String firstNonEmpty(String a, String b) {
        return (a != null && !a.isEmpty()) ? a : b;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static Object getFieldValue(Object target, String name) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object getFieldValueQuiet(Object target, String name) {
        try {
            return getFieldValue(target, name);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
