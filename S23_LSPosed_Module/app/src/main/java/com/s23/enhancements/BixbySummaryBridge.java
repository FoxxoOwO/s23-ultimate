package com.s23.enhancements;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.UUID;

/**
 * EXPERIMENTAL Bixby backend for summaries.
 *
 * Bixby agent side (hooked process com.samsung.android.bixby.agent):
 *  - observes Settings.Global["s23enh_bixby_request"],
 *  - calls Samsung's on-device SCS Summarizer from inside the agent (an arbitrary utterance sent
 *    through the Bixby SDK only produced UnsupportedVivResponse - see NOTES section 36),
 *  - writes the Result.getContent() answer to Settings.Global["s23enh_bixby_result"].
 *
 * Consumer side (any hooked process): requestAndWait() writes a request and polls the result.
 */
public final class BixbySummaryBridge {

    private static final String TAG = "S23Enhancer";

    public static final String KEY_REQUEST = "s23enh_bixby_request";
    public static final String KEY_RESULT = "s23enh_bixby_result";

    private static volatile Object sSdk;
    private static volatile String sLastMessages;
    private static volatile String sActiveId;

    private BixbySummaryBridge() {
    }

    // ------------------------------------------------------------ consumer side

    public static boolean isEnabled(Context ctx) {
        return SummaryBackend.is(ctx, SummaryBackend.BIXBY);
    }

    /** Blocking request/response through Settings.Global. Call off the main thread. */
    public static String requestAndWait(Context ctx, String text) {
        if (ctx == null || text == null || text.isEmpty()) return null;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // This polls for up to 20 s; never risk an ANR on the main thread.
            Log.w(TAG, "Bixby request refused on main thread");
            return null;
        }
        String id = UUID.randomUUID().toString();
        try {
            JSONObject req = new JSONObject();
            req.put("id", id);
            req.put("text", text);
            Settings.Global.putString(ctx.getContentResolver(), KEY_REQUEST, req.toString());
        } catch (Throwable t) {
            Log.w(TAG, "Bixby request write failed: " + t);
            return null;
        }

        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            try {
                String raw = Settings.Global.getString(ctx.getContentResolver(), KEY_RESULT);
                if (raw != null && !raw.isEmpty()) {
                    JSONObject res = new JSONObject(raw);
                    if (id.equals(res.optString("id"))) {
                        String answer = res.optString("text", "");
                        if (answer.isEmpty() || answer.startsWith("SCS error:")) return null;
                        return answer;
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        Log.w(TAG, "Bixby summary timed out");
        return null;
    }

    // ------------------------------------------------------------ Bixby side

    /** Installed by HookEntry when the Bixby agent package is ready. */
    public static void install(HookEntry entry, ClassLoader cl) {
        try {
            Class<?> helper = cl.loadClass("rs.l");
            entry.hookAllMethods(helper, "c", chain -> {
                Object result = chain.proceed();
                if (result != null) sSdk = result;
                return result;
            });
            Log.i(TAG, "Hooked Bixby SDK provider rs.l#c");
        } catch (Throwable t) {
            Log.w(TAG, "Bixby SDK hook failed: " + t);
        }

        try {
            Class<?> resultCls = cl.loadClass(
                    "com.samsung.android.bixby.agent.core.sdk.thread.ConversationThreadResultData$ConversationMessagesPageResultData");
            entry.hookConstructors(resultCls, chain -> {
                Object r = chain.proceed();
                try {
                    java.util.List<Object> args = chain.getArgs();
                    if (!args.isEmpty() && args.get(0) instanceof String) {
                        sLastMessages = (String) args.get(0);
                        publish(ctx(entry), sActiveId, sLastMessages);
                    }
                } catch (Throwable ignored) {
                }
                return r;
            });
            Log.i(TAG, "Hooked Bixby ConversationMessagesPageResultData");
        } catch (Throwable t) {
            Log.w(TAG, "Bixby result hook failed: " + t);
        }

        try {
            Class<?> app = cl.loadClass("com.samsung.android.bixby.agent.app.BixbyApplication");
            entry.hookAllMethods(app, "onCreate", chain -> {
                Object result = chain.proceed();
                Object ctx = chain.getThisObject();
                if (ctx instanceof Context) {
                    registerObserver(entry, (Context) ctx);
                }
                return result;
            });
            Log.i(TAG, "Hooked Bixby Application#onCreate");
        } catch (Throwable t) {
            Log.w(TAG, "Bixby Application hook failed: " + t);
        }
    }

    private static Context ctx(HookEntry entry) {
        return entry.appContext();
    }

    private static void registerObserver(HookEntry entry, Context ctx) {
        try {
            ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    super.onChange(selfChange);
                    onRequest(entry, ctx);
                }
            };
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(KEY_REQUEST), false, observer);
            Log.i(TAG, "Bixby request observer registered");
        } catch (Throwable t) {
            Log.w(TAG, "Bixby observer failed: " + t);
        }
    }

    private static void onRequest(HookEntry entry, Context ctx) {
        String requestId = null;
        try {
            String raw = Settings.Global.getString(ctx.getContentResolver(), KEY_REQUEST);
            if (raw == null || raw.isEmpty()) return;
            JSONObject req = new JSONObject(raw);
            String id = req.optString("id");
            String text = req.optString("text");
            if (id.isEmpty() || text.isEmpty() || id.equals(sActiveId)) return;
            sActiveId = id;
            requestId = id;
            final String requestIdForReply = id;
            sLastMessages = null;
            // Do NOT submit this as an utterance: TextRequest is an InternalSubmissionRequest,
            // so Bixby's NLU tries to find a capsule for arbitrary text and answers with
            // UnsupportedVivResponse. Use Samsung's on-device SCS Summarizer that is bundled in
            // this very process instead (see NOTES section 36).
            summarizeOnDevice(ctx, requestIdForReply, text);
        } catch (Throwable t) {
            Log.w(TAG, "Bixby request handling failed: " + t);
            publish(ctx, requestId, null);
        }
    }

    /** Bixby agent ships the SCS on-device summarizer. Calling it here avoids its NLU entirely. */
    private static void summarizeOnDevice(Context ctx, String id, String text) {
        try {
            ClassLoader cl = ctx.getClassLoader();
            Class<?> summarizerCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Summarizer");
            Object summarizer = summarizerCls.getConstructor(Context.class).newInstance(ctx);

            Class<?> appInfoCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.AppInfo");
            Class<?> builderCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.AppInfo$Builder");
            Class<?> reqCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.AppInfo$RequestType");
            Object builder = builderCls.getConstructor().newInstance();
            builderCls.getMethod("setRequestType", reqCls).invoke(builder,
                    Enum.valueOf((Class<Enum>) reqCls, "ONDEVICE"));
            // Samsung's on-device executor still logs "B2B account is not set" without these;
            // fill them from the Notes identity held by our provider when available.
            JSONObject identity = NotesMyFilesBridge.loadIdentity(ctx);
            if (identity != null) {
                setIfPresent(builderCls, builder, "setAppId", identity, "appId");
                setIfPresent(builderCls, builder, "setAccessToken", identity, "accessToken");
                setIfPresent(builderCls, builder, "setApiKey", identity, "apiKey");
                setIfPresent(builderCls, builder, "setSigningKey", identity, "signingKey");
                setIfPresent(builderCls, builder, "setServerUrl", identity, "serverUrl");
                setIfPresent(builderCls, builder, "setAccountType", identity, "accountType");
                Log.i(TAG, "Bixby SCS using Notes B2B identity");
            }
            Object appInfo = builderCls.getMethod("build").invoke(builder);

            Class<?> typeCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.SummaryOnDeviceType");
            Object type = Enum.valueOf((Class<Enum>) typeCls, "NOTE");
            Method summarize = summarizerCls.getMethod("summarizeOnDevice",
                    appInfoCls, String.class, typeCls);
            Object task = summarize.invoke(summarizer, appInfo, text, type);

            Class<?> taskCls = cl.loadClass("com.samsung.android.sdk.scs.base.tasks.Task");
            Class<?> listenerCls = cl.loadClass("com.samsung.android.sdk.scs.base.tasks.OnCompleteListener");
            Class<?> resultCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Result");
            Object listener = Proxy.newProxyInstance(cl, new Class[]{listenerCls}, (proxy, method, args) -> {
                if ("onComplete".equals(method.getName()) && args != null && args.length > 0) {
                    Object t = args[0];
                    boolean ok = Boolean.TRUE.equals(taskCls.getMethod("isSuccessful").invoke(t));
                    String content;
                    if (ok) {
                        Object result = taskCls.getMethod("getResult").invoke(t);
                        content = result == null ? "" : String.valueOf(
                                resultCls.getMethod("getContent").invoke(result));
                    } else {
                        Object exc = taskCls.getMethod("getException").invoke(t);
                        Log.w(TAG, "Bixby SCS on-device failed: " + exc);
                        content = "SCS error: " + exc;
                    }
                    publish(ctx, id, content.isEmpty() ? null : content);
                }
                return null;
            });
            taskCls.getMethod("addOnCompleteListener", listenerCls).invoke(task, listener);
            Log.i(TAG, "Bixby SCS on-device submitted: " + id);
        } catch (Throwable t) {
            Log.w(TAG, "Bixby SCS on-device failed: " + t);
            publish(ctx, id, null);
        }
    }

    private static void setIfPresent(Class<?> builderCls, Object builder, String method,
                                     JSONObject json, String key) {
        String value = json.optString(key, "");
        if (value.isEmpty()) return;
        try {
            builderCls.getMethod(method, String.class).invoke(builder, value);
        } catch (Throwable ignored) {
        }
    }

    /** Always carry the request id from the producer: a newer request can overwrite sActiveId
     * while this one is still waiting, which used to deliver the answer to the wrong caller. */
    private static void publish(Context ctx, String id, String messages) {
        if (ctx == null || id == null) return;
        try {
            JSONObject res = new JSONObject();
            res.put("id", id);
            res.put("text", messages == null ? "" : extractAnswer(messages));
            Settings.Global.putString(ctx.getContentResolver(), KEY_RESULT, res.toString());
            Log.i(TAG, "Bixby result published (" + (messages == null ? "error" : "ok") + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Bixby result publish failed: " + t);
        }
    }

    /** Conversation messages are a JSON-ish string; prefer the last assistant answer. */
    private static String extractAnswer(String messages) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(messages);
            String last = "";
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String role = o.optString("role", "");
                String content = o.optString("content", "");
                if (!content.isEmpty() && !"user".equalsIgnoreCase(role)) last = content;
            }
            return last.isEmpty() ? messages : last;
        } catch (Throwable ignored) {
            return messages;
        }
    }

    /** Build a completed SCS Task carrying a Result with the given content. */
    public static Object completedTask(ClassLoader cl, String content) {
        try {
            Class<?> tcsCls = cl.loadClass("com.samsung.android.sdk.scs.base.tasks.TaskCompletionSource");
            Object tcs = tcsCls.getConstructor().newInstance();
            Class<?> resultCls = cl.loadClass("com.samsung.android.sdk.scs.ai.language.Result");
            Bundle b = new Bundle();
            b.putString("content", content == null ? "" : content);
            Object result = resultCls.getConstructor(Bundle.class).newInstance(b);
            tcsCls.getMethod("setResult", Object.class).invoke(tcs, result);
            return tcsCls.getMethod("getTask").invoke(tcs);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build completed SCS task: " + t);
            return null;
        }
    }
}
