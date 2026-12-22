package com.s23.enhancements;

import android.app.Application;
import android.content.ComponentName;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * EXPERIMENTAL bridge between Samsung Notes and My Files.
 *
 * My Files only ever builds an AppInfo with RequestType.ONDEVICE and no cloud credentials, so
 * forcing ExtractionCategory.MYFILES_KEYWORD_EXTRACTION to CLOUD ends in 2603/2602/2200 from SCS.
 * Notes, on the other hand, owns a working SCS cloud identity: SCSTools.makeAppInfo(CLOUD, ...)
 * returns an AppInfo that already contains the api key, signing key, B2B app id and a *live*
 * Samsung Account access token obtained through Notes' own SA SDK stack.
 *
 * Notes hook: capture that AppInfo after makeAppInfo() and hand it to our ContentProvider, whose
 * caller allowlist limits access to Notes, My Files and system_server. Settings.Global is readable
 * by every app, so no credentials are stored there any more.
 *
 * My Files hook: when the summary switch and a stored identity are present, fill AppInfo.Builder
 * with the captured values (including CLOUD), override the package-name header to Notes and
 * bypass all Language Core / SLC capability gates.
 *
 * The token is never logged and lives only in the provider process memory, never in a file or in
 * a world-readable system setting.
 */
public final class NotesMyFilesBridge {

    private static final String TAG = "S23Enhancer";

    /** Settings.Global key holding the JSON-serialised Notes AppInfo. */
    public static final String KEY_NOTES_APP_INFO = "s23enh_notes_scs_appinfo";
    /** When the captured token was written, so My Files can ask Notes to refresh it. */
    public static final String KEY_NOTES_APP_INFO_AT = "s23enh_notes_scs_appinfo_at";
    /** Broadcast sent to an already-running Notes process; never launches its UI. */
    public static final String ACTION_REFRESH = "com.s23.enhancements.REFRESH_SCS";

    /** Companion-app preference: enable the experimental cloud summary bridge. */
    public static final String PREF_MYFILES_CLOUD_SUMMARY = PrefKeys.MYFILES_CLOUD_SUMMARY;

    /** Store/load the SCS identity through our ContentProvider. Settings.Global is readable by
     * every app on the device and must never hold a live Samsung Account token. */
    public static void storeIdentity(Context ctx, JSONObject json) {
        if (ctx == null || json == null) return;
        try {
            Bundle extras = new Bundle();
            extras.putString(LocalSummaryProvider.ARG_SCS_JSON, json.toString());
            Bundle res = ctx.getContentResolver().call(LocalSummaryProvider.URI,
                    LocalSummaryProvider.METHOD_PUT_SCS, null, extras);
            if (res == null || !res.getBoolean(LocalSummaryProvider.RES_OK, false)) {
                Log.w(TAG, "Notes SCS identity not stored (provider unavailable)");
            }
            // Remove the old world-readable row if a previous release left one behind.
            ctx.getContentResolver().delete(
                    Settings.Global.getUriFor(KEY_NOTES_APP_INFO), null, null);
            ctx.getContentResolver().delete(
                    Settings.Global.getUriFor(KEY_NOTES_APP_INFO_AT), null, null);
        } catch (Throwable t) {
            Log.w(TAG, "Notes SCS identity store failed: " + t.getMessage());
        }
    }

    public static JSONObject loadIdentity(Context ctx) {
        if (ctx == null) return null;
        try {
            Bundle b = ctx.getContentResolver().call(LocalSummaryProvider.URI,
                    LocalSummaryProvider.METHOD_GET_SCS, null, null);
            String json = b == null ? null : b.getString(LocalSummaryProvider.ARG_SCS_JSON);
            if (json != null && !json.isEmpty()) return new JSONObject(json);
        } catch (Throwable ignored) {
        }
        // One-time migration from the legacy row; reading it also removes it from Global.
        try {
            String legacy = Settings.Global.getString(ctx.getContentResolver(), KEY_NOTES_APP_INFO);
            if (legacy != null && !legacy.isEmpty()) {
                JSONObject obj = new JSONObject(legacy);
                storeIdentity(ctx, obj);
                return obj;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static long identityTimestamp(Context ctx) {
        if (ctx == null) return 0L;
        try {
            Bundle b = ctx.getContentResolver().call(LocalSummaryProvider.URI,
                    LocalSummaryProvider.METHOD_GET_SCS, null, null);
            if (b != null) return b.getLong(LocalSummaryProvider.RES_SCS_AT, 0L);
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private static final String NOTES_SCS_TOOLS =
            "com.samsung.android.support.senl.nt.base.common.ai.scs.SCSTools";
    private static final String APP_INFO_BUILDER =
            "com.samsung.android.sdk.scs.ai.language.AppInfo$Builder";
    private static final String AUTH_HEADER =
            "com.samsung.android.sdk.scs.ai.language.service.AuthHeader";
    private static final String LIVE_TRANSLATION_TEXT =
            "com.samsung.android.livetranslation.text.a";

    private static final boolean DEFAULT_ALLOW_NOTES_REFRESH = true;
    private static final long REFRESH_COOLDOWN_MS = 60_000L;
    private static volatile boolean sMyFilesInstalled;
    private static final java.util.concurrent.atomic.AtomicLong sLastRefreshReqMs =
            new java.util.concurrent.atomic.AtomicLong(0L);
    private static final java.util.concurrent.atomic.AtomicLong sLastNotesRefreshMs =
            new java.util.concurrent.atomic.AtomicLong(0L);

    private NotesMyFilesBridge() {
    }

    private static Context currentApp() {
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------------ Notes side

    /** Hook SCSTools.makeAppInfo(RequestType, boolean) and keep the fully built CLOUD AppInfo. */
    // The legacy no-flag registerReceiver() branch is only reachable below API 33; the modern
    // branch uses RECEIVER_NOT_EXPORTED. This receiver is registered inside the Notes process.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    public static void installNotes(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> tools = cl.loadClass(NOTES_SCS_TOOLS);
            entry.hookAllMethods(tools, "makeAppInfo", chain -> {
                Object result = chain.proceed();
                try {
                    Object appInfo = result;
                    if (appInfo == null) return result;
                    Class<?> infoCls = appInfo.getClass();
                    Object requestType = infoCls.getMethod("getRequestType").invoke(appInfo);
                    if (requestType == null || !"CLOUD".equals(requestType.toString())) return result;
                    String token = (String) infoCls.getMethod("getAccessToken").invoke(appInfo);
                    if (token == null || token.isEmpty()) return result;

                    JSONObject json = new JSONObject();
                    json.put("apiKey", infoCls.getMethod("getApiKey").invoke(appInfo));
                    json.put("signingKey", infoCls.getMethod("getSigningKey").invoke(appInfo));
                    json.put("appId", infoCls.getMethod("getAppId").invoke(appInfo));
                    json.put("accessToken", token);
                    json.put("userId", infoCls.getMethod("getUserId").invoke(appInfo));
                    json.put("serverUrl", infoCls.getMethod("getServerUrl").invoke(appInfo));
                    json.put("accountType", infoCls.getMethod("getAccountType").invoke(appInfo));
                    json.put("streaming", infoCls.getMethod("isStreamingMode").invoke(appInfo));

                    Context ctx = currentApp();
                    if (ctx != null) {
                        storeIdentity(ctx, json);
                        Log.i(TAG, "Captured Notes SCS cloud identity "
                                + "(appId=" + json.optString("appId") + ", accountType="
                                + json.optString("accountType") + ")");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Notes AppInfo capture failed: " + t.getMessage());
                }
                return result;
            });
            Log.i(TAG, "Hooked Notes SCSTools#makeAppInfo for SCS identity bridge");
        } catch (Throwable t) {
            Log.w(TAG, "Notes SCS hook failed: " + t.getMessage());
        }

        // Dynamic receiver inside the already-running Notes process. Needs RECEIVER_EXPORTED on
        // API 33+ to accept explicit cross-UID broadcasts from My Files; rate-limited via
        // sLastNotesRefreshMs so repeat broadcasts cannot flood Samsung Account refresh.
        try {
            Class<?> app = cl.loadClass("com.samsung.android.app.notes.MemoApplication");
            entry.hookAllMethods(app, "onCreate", chain -> {
                Object result = chain.proceed();
                try {
                    Context ctx = (Context) chain.getThisObject();
                    BroadcastReceiver receiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent intent) {
                            if (intent == null || !ACTION_REFRESH.equals(intent.getAction())) return;
                            BixbySummaryBridge.runAsync(() -> refreshTokenInNotes(cl));
                        }
                    };
                    IntentFilter filter = new IntentFilter(ACTION_REFRESH);
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                    } else {
                        ctx.registerReceiver(receiver, filter);
                    }
                    Log.i(TAG, "Notes refresh receiver registered");
                } catch (Throwable t) {
                    Log.w(TAG, "Notes receiver registration failed: " + t.getMessage());
                }
                return result;
            });
            Log.i(TAG, "Hooked Notes MemoApplication#onCreate for refresh broadcast");
        } catch (Throwable t) {
            Log.w(TAG, "Notes Application hook failed: " + t.getMessage());
        }
    }

    private static void refreshTokenInNotes(ClassLoader cl) {
        long now = System.currentTimeMillis();
        long prev = sLastNotesRefreshMs.get();
        if (now - prev < REFRESH_COOLDOWN_MS || !sLastNotesRefreshMs.compareAndSet(prev, now)) {
            return;
        }
        Log.i(TAG, "Notes token refresh requested via broadcast");
        try {
            Class<?> tools = cl.loadClass(NOTES_SCS_TOOLS);
            Class<?> reqType = cl.loadClass(
                    "com.samsung.android.sdk.scs.ai.language.AppInfo$RequestType");
            Object cloud = Enum.valueOf((Class<Enum>) reqType, "CLOUD");
            Method make = tools.getMethod("makeAppInfo", reqType, boolean.class);
            Object info = make.invoke(null, cloud, false);
            Log.i(TAG, "Notes refresh -> " + (info != null ? "OK" : "null"));
            if (info == null) {
                new Thread(() -> {
                    try {
                        Class<?> outer = cl.loadClass(
                                "com.samsung.android.support.senl.nt.base.common.sync.RequestToSamsungAccountManager");
                        Object companion = outer.getField("Companion").get(null);
                        String token = (String) companion.getClass()
                                .getMethod("getAccessToken").invoke(companion);
                        String server = (String) companion.getClass()
                                .getMethod("getApiServerUrl").invoke(companion);
                        Context app = currentApp();
                        if (token != null && !token.isEmpty() && app != null) {
                            JSONObject json = loadIdentity(app);
                            if (json != null) {
                                json.put("accessToken", token);
                                if (server != null && !server.isEmpty()) {
                                    json.put("serverUrl", server);
                                }
                                storeIdentity(app, json);
                                Log.i(TAG, "Notes token refreshed directly from SA SDK");
                            }
                        } else {
                            Log.w(TAG, "Notes SA token empty");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Notes direct token refresh failed: " + t);
                    }
                }, "s23-notes-refresh").start();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Notes refresh call failed: " + t);
        }
    }

    // ---------------------------------------------------------------- My Files side

    /**
     * onPackageReady runs before Application#onCreate, so there is no usable app context to read
     * Settings.Global yet. Defer the actual installation until onCreate.
     */
    public static void installMyFiles(HookEntry entry, ClassLoader cl) {
        if (tryInstall(entry, cl)) return;
        try {
            entry.hookAllMethods(Application.class, "onCreate", chain -> {
                Object result = chain.proceed();
                tryInstall(entry, cl);
                return result;
            });
        } catch (Throwable t) {
            Log.w(TAG, "My Files deferred install failed: " + t.getMessage());
        }
    }

    private static boolean tryInstall(HookEntry entry, ClassLoader cl) {
        if (sMyFilesInstalled) return true;
        Context ctx = currentApp();
        if (ctx == null) return false;
        sMyFilesInstalled = true;
        try {
            int pref = Settings.Global.getInt(ctx.getContentResolver(),
                    "s23enh_" + PREF_MYFILES_CLOUD_SUMMARY, 0);
            if (pref == 0) {
                Log.i(TAG, "My Files cloud summary bridge disabled (pref=0)");
                return true;
            }
        } catch (Throwable t) {
            Log.i(TAG, "My Files cloud summary bridge disabled (pref read: " + t.getMessage() + ")");
            return true;
        }
        Log.i(TAG, "Installing My Files cloud summary bridge");
        maybeRefreshTokenAsync(ctx);

        // 1. z5.u.m gates the whole BriefExtractor feature; stock computes false on this build.
        forceBriefFlag(entry, cl);

        // 2. Fill AppInfo.Builder with the Notes identity and force RequestType.CLOUD.
        try {
            Class<?> builder = cl.loadClass(APP_INFO_BUILDER);
            entry.hookAllMethods(builder, "build", chain -> {
                JSONObject json = readIdentity();
                if (json == null) return chain.proceed();
                try {
                    Object b = chain.getThisObject();
                    call(b, "setApiKey", String.class, json.optString("apiKey"));
                    call(b, "setSigningKey", String.class, json.optString("signingKey"));
                    call(b, "setAppId", String.class, json.optString("appId"));
                    call(b, "setAccessToken", String.class, json.optString("accessToken"));
                    call(b, "setUserId", String.class, json.optString("userId"));
                    call(b, "setServerUrl", String.class, json.optString("serverUrl"));
                    call(b, "setAccountType", String.class, json.optString("accountType", "B2B"));
                    call(b, "setStreamingMode", boolean.class, json.optBoolean("streaming"));
                    Class<?> reqType = cl.loadClass(
                            "com.samsung.android.sdk.scs.ai.language.AppInfo$RequestType");
                    Object cloud = Enum.valueOf((Class<Enum>) reqType, "CLOUD");
                    call(b, "setRequestType", reqType, cloud);
                    Log.i(TAG, "My Files AppInfo switched to Notes CLOUD identity");
                } catch (Throwable t) {
                    Log.w(TAG, "AppInfo override failed: " + t.getMessage());
                }
                return chain.proceed();
            });
            Log.i(TAG, "Hooked My Files AppInfo$Builder#build for cloud identity");
        } catch (Throwable t) {
            Log.w(TAG, "My Files AppInfo hook failed: " + t.getMessage());
        }

        // 2b. Notes' SCS credentials are authorised for SUMMARIZATION but not for EXTRACTION
        //     (server returns 1025 "unsupported service-params"). Delegate the extraction call to
        //     Summarizer instead; both APIs return the same Result type with a content string.
        try {
            Class<?> extractor = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Extractor");
            Class<?> summarizer = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Summarizer");
            Class<?> appInfoCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.AppInfo");
            Class<?> levelCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.SummarizeLevel");
            Class<?> subCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.SummarizeSubTask");
            final Object level = Enum.valueOf((Class<Enum>) levelCls, "MORE_BRIEFLY");
            final Object subTask = Enum.valueOf((Class<Enum>) subCls, "ARTICLE");
            final java.lang.reflect.Constructor<?> ctor =
                    summarizer.getConstructor(Context.class);
            final java.lang.reflect.Method summarize = summarizer.getMethod("summarize",
                    appInfoCls, String.class, levelCls, subCls, java.util.Map.class);
            entry.hookAllMethods(extractor, "extract", chain -> {
                java.util.List<Object> args = chain.getArgs();
                // Only the (AppInfo, String, ExtractionCategory, Map) overload used by My Files.
                if (args.size() != 4 || !(args.get(1) instanceof String)) {
                    return chain.proceed();
                }
                Context app = currentApp();
                ClassLoader sdkCl = chain.getThisObject().getClass().getClassLoader();
                final Object arg0 = args.get(0);
                final String rawInput = (String) args.get(1);
                final String inputText = LocalSummaryProvider.clampText(rawInput);
                final Object arg3 = args.get(3);
                if (SummaryBackend.is(app, SummaryBackend.LOCAL)
                        || SummaryBackend.is(app, SummaryBackend.AI_API)) {
                    Object asyncTask = BixbySummaryBridge.runAsyncTask(sdkCl, () -> {
                        if (LocalSummaryProvider.isEnabled(app)
                                && LocalSummaryProvider.modelAvailable(app)) {
                            String summary = LocalSummaryProvider.summarize(app, inputText);
                            if (summary != null) {
                                Log.i(TAG, "My Files summary served by local model");
                                return wrapAsBrief(summary);
                            }
                        }
                        if (SummaryBackend.is(app, SummaryBackend.AI_API)) {
                            String answer = LocalSummaryProvider.summarizeAi(app, inputText);
                            if (answer != null) {
                                Log.i(TAG, "My Files summary served by AI API backend");
                                return wrapAsBrief(answer);
                            }
                        }
                        return null;
                    }, () -> {
                        maybeRefreshToken(app);
                        if (readIdentity() == null) return null;
                        try {
                            Object s = ctor.newInstance(currentApp());
                            return summarize.invoke(s, arg0, rawInput, level, subTask, arg3);
                        } catch (Throwable ignored) {
                            return null;
                        }
                    });
                    if (asyncTask != null) return asyncTask;
                }
                maybeRefreshTokenAsync(app);
                JSONObject json = readIdentity();
                if (json == null) return chain.proceed();
                try {
                    Object s = ctor.newInstance(currentApp());
                    Object task = summarize.invoke(s, args.get(0), args.get(1),
                            level, subTask, args.get(3));
                    Log.i(TAG, "My Files extraction delegated to Summarizer (SUMMARIZATION)");
                    return task;
                } catch (Throwable t) {
                    Log.w(TAG, "Summarizer delegation failed: " + t.getMessage());
                    return chain.proceed();
                }
            });
            Log.i(TAG, "Hooked Extractor#extract -> Summarizer delegation");
        } catch (Throwable t) {
            Log.w(TAG, "Extractor -> Summarizer hook failed: " + t.getMessage());
        }

        // 2c. My Files parses a JSON object with "overview" and "keywords". Wrap the plain
        //     summary text returned by Summarizer into that shape.
        try {
            Class<?> formatter = cl.loadClass("ck.a");
            entry.hookAllMethods(formatter, "a", chain -> {
                java.util.List<Object> args = chain.getArgs();
                if (args.size() != 1 || !(args.get(0) instanceof String)) return chain.proceed();
                String content = (String) args.get(0);
                if (content.contains("\"overview\"")) return chain.proceed();
                try {
                    JSONObject wrapped = new JSONObject();
                    wrapped.put("overview", content);
                    org.json.JSONArray keywords = new org.json.JSONArray();
                    String[] words = content.replaceAll("[^\\p{L}\\p{N} ]", " ")
                            .trim().split("\\s+");
                    int n = Math.min(3, words.length);
                    for (int i = 0; i < n; i++) {
                        if (words[i].length() > 1) keywords.put(words[i]);
                    }
                    wrapped.put("keywords", keywords);
                    Log.i(TAG, "Wrapped Summarizer content into My Files brief JSON ("
                            + keywords.length() + " keywords)");
                    return chain.proceed(new Object[]{wrapped.toString()});
                } catch (Throwable t) {
                    return chain.proceed();
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Brief result formatter hook failed: " + t.getMessage());
        }

        // 3. AuthHeader derives "package-name" from the host context; SCS validated the Notes
        //    identity only when that header said Notes, so override just that key.
        try {
            Class<?> header = cl.loadClass(AUTH_HEADER);
            entry.hookAllMethods(header, "generateHeaderMap", chain -> {
                Object result = chain.proceed();
                if (result instanceof java.util.Map) {
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, String> map = (java.util.Map<String, String>) result;
                    map.put("package-name", "com.samsung.android.app.notes");
                }
                return result;
            });
            Log.i(TAG, "Hooked My Files AuthHeader#generateHeaderMap for package-name");
        } catch (Throwable t) {
            Log.w(TAG, "My Files AuthHeader hook failed: " + t.getMessage());
        }

        // 4. Bypass every Language Core / SLC capability gate. The device has no on-device
        //    KeywordExtraction model for sm8550, so stock disables the feature entirely; with a
        //    cloud identity captured from Notes we do not need the 3.1 GB download.
        try {
            Class<?> home = cl.loadClass(
                    "com.sec.android.app.myfiles.ui.settings.fragment.SettingHome");
            entry.hookAllMethods(home, "shortSummaryOffCondition", chain -> Boolean.TRUE);
            Log.i(TAG, "Hooked My Files SettingHome#shortSummaryOffCondition");
        } catch (Throwable t) {
            Log.w(TAG, "My Files summary gate hook failed: " + t.getMessage());
        }
        try {
            Class<?> checker = cl.loadClass("ck.c");
            for (Method m : checker.getDeclaredMethods()) {
                if ("a".equals(m.getName()) && !m.isBridge() && !m.isSynthetic()
                        && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                    entry.hook(m).intercept(chain -> Boolean.TRUE);
                }
            }
            Log.i(TAG, "Hooked My Files AiFeatureChecker#a (KeywordExtraction)");
        } catch (Throwable t) {
            Log.w(TAG, "My Files AiFeatureChecker hook failed: " + t.getMessage());
        }
        try {
            Class<?> prefs = cl.loadClass("hv.c");
            for (Method m : prefs.getDeclaredMethods()) {
                if ("G".equals(m.getName()) && !m.isBridge() && !m.isSynthetic()
                        && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                    entry.hook(m).intercept(chain -> Boolean.TRUE);
                }
            }
            Log.i(TAG, "Hooked My Files hv.c#G (short_summary_pref_key)");
        } catch (Throwable t) {
            Log.w(TAG, "My Files summary pref hook failed: " + t.getMessage());
        }
        // wg.a.d(fileType) decides whether opening this file starts brief extraction. Force it
        // so plain .txt files take the same path as the supported document types.
        try {
            Class<?> types = cl.loadClass("wg.a");
            entry.hookAllMethods(types, "d", chain -> {
                Object r = chain.proceed();
                if (Boolean.FALSE.equals(r)) {
                    Log.i(TAG, "wg.a#d forced TRUE (brief extraction allowed)");
                    return Boolean.TRUE;
                }
                return r;
            });
        } catch (Throwable t) {
            Log.w(TAG, "wg.a hook failed: " + t.getMessage());
        }
        return true;
    }

    /** A captured identity is good for 30 minutes; a missing one must be fetched again. */
    static boolean identityStale(boolean hasIdentity, long capturedAt, long now) {
        return !hasIdentity || now - capturedAt > 30L * 60 * 1000;
    }

    public static void maybeRefreshTokenAsync(Context ctx) {
        if (ctx == null) return;
        long now = System.currentTimeMillis();
        if (now - sLastRefreshReqMs.get() < REFRESH_COOLDOWN_MS) return;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BixbySummaryBridge.runAsync(() -> maybeRefreshToken(app));
    }

    public static void maybeRefreshToken(Context ctx) {
        if (ctx == null) return;
        long now = System.currentTimeMillis();
        long prev = sLastRefreshReqMs.get();
        if (now - prev < REFRESH_COOLDOWN_MS) return;
        try {
            JSONObject identity = loadIdentity(ctx);
            long at = identityTimestamp(ctx);
            boolean stale = identityStale(identity != null, at, now);
            if (!stale) return;
            if (!sLastRefreshReqMs.compareAndSet(prev, now)) return;
            // Send an explicit broadcast directly to the dynamic receiver in Notes:
            // Android does not start a stopped/dead process for a dynamic receiver, and
            // ActivityManager#getRunningAppProcesses() hides other apps in non-system UIDs.
            Intent intent = new Intent(ACTION_REFRESH);
            intent.setPackage("com.samsung.android.app.notes");
            ctx.sendBroadcast(intent);
            Log.i(TAG, "Requested Notes token refresh via broadcast (no UI)");
        } catch (Throwable t) {
            Log.w(TAG, "Notes token refresh request failed: " + t.getMessage());
        }
    }

    private static void forceBriefFlag(HookEntry entry, ClassLoader cl) {
        try {
            final Class<?> flag = cl.loadClass("z5.u");
            final Field field = flag.getDeclaredField("m");
            field.setAccessible(true);
            field.setBoolean(null, true);
            try {
                Class<?> text = cl.loadClass(LIVE_TRANSLATION_TEXT);
                entry.hookAllMethods(text, "run", chain -> {
                    Object result = chain.proceed();
                    try {
                        field.setBoolean(null, true);
                    } catch (Throwable ignored) {
                    }
                    return result;
                });
            } catch (Throwable ignored) {
            }
            Log.i(TAG, "Forced z5.u.m = true for My Files brief extraction");
        } catch (Throwable t) {
            Log.w(TAG, "My Files z5.u.m override failed: " + t.getMessage());
        }
    }

    /** My Files parses a JSON object with "overview" and "keywords". */
    static String wrapAsBrief(String summary) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("overview", summary);
            org.json.JSONArray keywords = new org.json.JSONArray();
            String[] words = summary.replaceAll("[^\\p{L}\\p{N} ]", " ").trim().split("\\s+");
            int n = Math.min(3, words.length);
            for (int i = 0; i < n; i++) {
                if (words[i].length() > 1) keywords.put(words[i]);
            }
            obj.put("keywords", keywords);
            return obj.toString();
        } catch (Throwable ignored) {
            return summary;
        }
    }

    private static JSONObject readIdentity() {
        Context ctx = currentApp();
        if (ctx == null) return null;
        try {
            JSONObject obj = loadIdentity(ctx);
            if (obj == null || obj.optString("accessToken", "").isEmpty()) return null;
            return obj;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object call(Object target, String name, Class<?> paramType, Object value)
            throws Exception {
        Method m = target.getClass().getMethod(name, paramType);
        return m.invoke(target, value);
    }
}
