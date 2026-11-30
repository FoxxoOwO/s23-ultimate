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
import java.util.UUID;

/**
 * EXPERIMENTAL Bixby backend for summaries.
 *
 * Bixby agent side (hooked process com.samsung.android.bixby.agent):
 *  - observes Settings.Global["s23enh_bixby_request"],
 *  - submits the text through the internal SDK (TextRequest -> sdk.a.A),
 *  - captures the answer from ConversationMessagesPageResultData.messages and writes it to
 *    Settings.Global["s23enh_bixby_result"].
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
                        return answer.isEmpty() ? null : answer;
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
                        publish(ctx(entry), sLastMessages);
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
        try {
            String raw = Settings.Global.getString(ctx.getContentResolver(), KEY_REQUEST);
            if (raw == null || raw.isEmpty()) return;
            JSONObject req = new JSONObject(raw);
            String id = req.optString("id");
            String text = req.optString("text");
            if (id.isEmpty() || text.isEmpty() || id.equals(sActiveId)) return;
            sActiveId = id;
            sLastMessages = null;
            ClassLoader cl = ctx.getClassLoader();
            Class<?> textReq = cl.loadClass("com.samsung.android.bixby.agent.core.sdk.TextRequest");
            Class<?> inputType = cl.loadClass(
                    "com.samsung.android.bixby.agent.core.sdk.input.CoreInputMethodType$ActionButton");
            Object input = inputType.getField("INSTANCE").get(null);
            Constructor<?> ctor = textReq.getConstructor(String.class, Long.class,
                    cl.loadClass("com.samsung.android.bixby.agent.core.sdk.input.CoreInputMethodType"),
                    String.class, int.class);
            Object request = ctor.newInstance(text, null, input, null, 0);
            if (sSdk == null) {
                Log.w(TAG, "Bixby SDK instance not captured yet");
                return;
            }
            Method submit = sSdk.getClass().getMethod("A",
                    cl.loadClass("com.samsung.android.bixby.agent.core.sdk.IConversationRequest"));
            submit.invoke(sSdk, request);
            Log.i(TAG, "Bixby summary submitted: " + id);
            new Thread(() -> {
                long deadline = System.currentTimeMillis() + 20000;
                while (System.currentTimeMillis() < deadline) {
                    if (sLastMessages != null && !sLastMessages.isEmpty()) {
                        publish(ctx, sLastMessages);
                        return;
                    }
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                }
                publish(ctx, null);
            }, "s23-bixby-wait").start();
        } catch (Throwable t) {
            Log.w(TAG, "Bixby request handling failed: " + t);
            publish(ctx, null);
        }
    }

    private static void publish(Context ctx, String messages) {
        if (ctx == null || sActiveId == null) return;
        try {
            JSONObject res = new JSONObject();
            res.put("id", sActiveId);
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
