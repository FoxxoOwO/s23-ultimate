package com.s23.enhancements;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * EXPERIMENTAL hooks in system_server for Samsung's own notification summary / priority path.
 *
 * NotiSummaryManager calls Summarizer.summarize() with the system's AppInfo. We replace that
 * AppInfo with the Notes SCS cloud identity captured by NotesMyFilesBridge, force CLOUD and make
 * the package-name header say Notes. Token refresh is delegated to the same invisible Notes
 * broadcast used by My Files. For non-Samsung backends (local model / AI API) the summarize call
 * is short-circuited with a completed Task, so no SCS request is sent.
 */
public final class NotificationSummaryBridge {

    private static final String TAG = "S23Enhancer";

    private static final String PREFIX = "s23enh_";
    private static final String PREF_SUMMARY = PREFIX + "pref_noti_highlights_summary";
    private static final String PREF_PRIORITY = PREFIX + "pref_noti_priority";

    private static final String APP_INFO_BUILDER =
            "com.samsung.android.sdk.scs.ai.language.AppInfo$Builder";
    private static final String AUTH_HEADER =
            "com.samsung.android.sdk.scs.ai.language.service.AuthHeader";
    private static final String SUMMARIZER =
            "com.samsung.android.sdk.scs.ai.language.Summarizer";
    private static final String PRIORITY_MANAGER =
            "com.android.server.notification.sec.ainotification.prioritynotification.PriorityNotiScenarioManager";

    private NotificationSummaryBridge() {
    }

    private static HookEntry sEntry;
    private static Context sCtx;

    private static Context ctx() {
        if (sCtx != null) return sCtx;
        if (sEntry != null) sCtx = sEntry.appContext();
        return sCtx;
    }

    private static boolean enabled(Context ctx, String key) {
        if (ctx == null) return false;
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), key, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Called from HookEntry#onPackageReady for the "android" package (system_server process). */
    public static void install(HookEntry entry, ClassLoader cl) {
        sEntry = entry;
        sCtx = entry.appContext();
        Log.i(TAG, "Installing notification bridge (lazy preference checks)");
        installSummaries(entry, cl);
        installPriority(entry, cl);
    }

    private static boolean sHeaderHooked;
    private static boolean sLocalHooked;
    private static boolean sAiHooked;

    private static void installSummaries(HookEntry entry, ClassLoader cl) {
        // The SCS SDK classes are not visible in the system_server classloader at boot. Hook the
        // NotiSummarizer constructor instead: its mScsAiAppInfo field carries the real AppInfo, and
        // its classloader is the one that can build a replacement.
        try {
            Class<?> summarizerCls = cl.loadClass(
                    "com.android.server.notification.sec.summarize.NotiSummarizer");
            entry.hookConstructors(summarizerCls, chain -> {
                Object result = chain.proceed();
                try {
                    if (!enabled(ctx(), PREF_SUMMARY)) return result;
                    java.lang.reflect.Field field =
                            summarizerCls.getDeclaredField("mScsAiAppInfo");
                    field.setAccessible(true);
                    Object current = field.get(chain.getThisObject());
                    if (current == null) return result;
                    ClassLoader sdkCl = current.getClass().getClassLoader();
                    JSONObject json = readIdentity(ctx());
                    if (json != null) {
                        field.set(chain.getThisObject(), buildAppInfo(sdkCl, json));
                        Log.i(TAG, "NotiSummarizer AppInfo switched to Notes CLOUD identity");
                    }
                    if (!sHeaderHooked) {
                        sHeaderHooked = true;
                        Class<?> header = sdkCl.loadClass(AUTH_HEADER);
                        entry.hookAllMethods(header, "generateHeaderMap", hc -> {
                            if (!enabled(ctx(), PREF_SUMMARY)) return hc.proceed();
                            Object r = hc.proceed();
                            if (r instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, String> map = (Map<String, String>) r;
                                map.put("package-name", "com.samsung.android.app.notes");
                            }
                            return r;
                        });
                        Log.i(TAG, "Hooked AuthHeader for notification summaries");
                    }
                    // Install both backends unconditionally. The user can switch the radio choice at
                    // runtime, so the active backend must be decided on every call, not at boot time.
                    if (!sLocalHooked) {
                        sLocalHooked = true;
                        entry.hookAllMethods(sdkCl.loadClass(SUMMARIZER), "summarize", sc -> {
                            if (!LocalSummaryProvider.isEnabled(ctx())
                                    || !LocalSummaryProvider.modelAvailable(ctx())) return sc.proceed();
                            java.util.List<Object> a = sc.getArgs();
                            if (a.size() < 2 || !(a.get(1) instanceof String)) return sc.proceed();
                            String summary = LocalSummaryProvider.summarize(ctx(), (String) a.get(1));
                            if (summary == null) return sc.proceed();
                            Object task = BixbySummaryBridge.completedTask(sdkCl,
                                    NotesMyFilesBridge.wrapAsBrief(summary));
                            if (task != null) Log.i(TAG, "Noti summary served by local backend");
                            return task == null ? sc.proceed() : task;
                        });
                        Log.i(TAG, "Hooked Summarizer for local model backend");
                    }
                    if (!sAiHooked) {
                        sAiHooked = true;
                        entry.hookAllMethods(sdkCl.loadClass(SUMMARIZER), "summarize", sc -> {
                            if (!SummaryBackend.is(ctx(), SummaryBackend.AI_API)) return sc.proceed();
                            java.util.List<Object> a = sc.getArgs();
                            if (a.size() < 2 || !(a.get(1) instanceof String)) return sc.proceed();
                            String summary = LocalSummaryProvider.summarizeAi(ctx(), (String) a.get(1));
                            if (summary == null) return sc.proceed();
                            Object task = BixbySummaryBridge.completedTask(sdkCl,
                                    NotesMyFilesBridge.wrapAsBrief(summary));
                            if (task != null) Log.i(TAG, "Noti summary served by AI API backend");
                            return task == null ? sc.proceed() : task;
                        });
                        Log.i(TAG, "Hooked Summarizer for AI API backend");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Noti AppInfo override failed: " + t);
                }
                return result;
            });
            Log.i(TAG, "Hooked NotiSummarizer constructors for notification summaries");
        } catch (Throwable t) {
            Log.w(TAG, "NotiSummarizer hook failed: " + t);
        }

        try {
            Class<?> summarizerCls = cl.loadClass(
                    "com.android.server.notification.sec.summarize.NotiSummarizer");
            entry.hookAllMethods(summarizerCls, "detect", chain -> {
                if (enabled(ctx(), PREF_SUMMARY)) NotesMyFilesBridge.maybeRefreshToken(ctx());
                return chain.proceed();
            });
        } catch (Throwable t) {
            Log.w(TAG, "Noti detect hook failed: " + t);
        }
    }

    private static Object buildAppInfo(ClassLoader cl, JSONObject json) throws Exception {
        Class<?> builderCls = cl.loadClass(APP_INFO_BUILDER);
        Class<?> reqType = cl.loadClass(
                "com.samsung.android.sdk.scs.ai.language.AppInfo$RequestType");
        Object builder = builderCls.getConstructor().newInstance();
        call(builder, "setApiKey", String.class, json.optString("apiKey"));
        call(builder, "setSigningKey", String.class, json.optString("signingKey"));
        call(builder, "setAppId", String.class, json.optString("appId"));
        call(builder, "setAccessToken", String.class, json.optString("accessToken"));
        call(builder, "setUserId", String.class, json.optString("userId"));
        call(builder, "setServerUrl", String.class, json.optString("serverUrl"));
        call(builder, "setAccountType", String.class, json.optString("accountType", "B2C"));
        call(builder, "setStreamingMode", boolean.class, json.optBoolean("streaming"));
        call(builder, "setRequestType", reqType,
                Enum.valueOf((Class<Enum>) reqType, "CLOUD"));
        return builderCls.getMethod("build").invoke(builder);
    }

    private static void installPriority(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> manager = cl.loadClass(PRIORITY_MANAGER);
            entry.hookAllMethods(manager, "shouldSkip", chain ->
                    enabled(ctx(), PREF_PRIORITY) ? Boolean.FALSE : chain.proceed());
            entry.hookAllMethods(manager, "checkAddScenario", chain ->
                    enabled(ctx(), PREF_PRIORITY) ? Boolean.TRUE : chain.proceed());
            Log.i(TAG, "Forced PriorityNotiScenarioManager to process notifications");
        } catch (Throwable t) {
            Log.w(TAG, "Priority notification hook failed: " + t);
        }
    }

    private static JSONObject readIdentity(Context ctx) {
        try {
            String json = Settings.Global.getString(ctx.getContentResolver(),
                    NotesMyFilesBridge.KEY_NOTES_APP_INFO);
            if (json == null || json.isEmpty()) return null;
            JSONObject obj = new JSONObject(json);
            return obj.optString("accessToken", "").isEmpty() ? null : obj;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void call(Object target, String name, Class<?> paramType, Object value)
            throws Exception {
        Method m = target.getClass().getMethod(name, paramType);
        m.invoke(target, value);
    }
}
