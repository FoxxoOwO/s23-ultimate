package com.s23.enhancements;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * AI API summary backend, inspired by Furkan-Tsc/Samsung-NotiHighlights-AI (incl. PR #1):
 * Gemini and OpenAI-compatible endpoints (Groq, OpenAI, OpenRouter, Ollama, LM Studio).
 */
public final class AiApiClient {

    private static final String TAG = "S23Enhancer";

    public static final String PREFS = "s23_preferences";
    public static final String KEY_DIALECT = PrefKeys.AI_DIALECT;
    public static final String KEY_URL = PrefKeys.AI_URL;
    public static final String KEY_MODEL = PrefKeys.AI_MODEL;
    public static final String KEY_API_KEY = PrefKeys.AI_API_KEY;
    public static final String KEY_PROMPT = PrefKeys.AI_PROMPT;

    public static final String DIALECT_GEMINI = "gemini";
    public static final String DEFAULT_GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent";
    public static final String DEFAULT_OPENAI_URL =
            "https://api.groq.com/openai/v1/chat/completions";
    public static final String DEFAULT_MODEL = "gemini-2.5-flash";
    public static final String DEFAULT_PROMPT =
            "Summarize the following text in 1-2 sentences. Return only the summary.";
    private static final int MAX_RESPONSE_CHARS = 512 * 1024;

    private AiApiClient() {
    }

    public static final class Config {
        public final String dialect;
        public final String url;
        public final String model;
        public final String apiKey;
        public final String prompt;

        Config(String dialect, String url, String model, String apiKey, String prompt) {
            this.dialect = dialect;
            this.url = url;
            this.model = model;
            this.apiKey = apiKey;
            this.prompt = prompt;
        }
    }

    public static Config config(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String dialect = p.getString(KEY_DIALECT, DIALECT_GEMINI);
        String url = p.getString(KEY_URL,
                DIALECT_GEMINI.equals(dialect) ? DEFAULT_GEMINI_URL : DEFAULT_OPENAI_URL);
        String model = p.getString(KEY_MODEL, DEFAULT_MODEL);
        String key = p.getString(KEY_API_KEY, "");
        String prompt = p.getString(KEY_PROMPT, DEFAULT_PROMPT);
        return new Config(dialect, url, model, key, prompt);
    }

    public static boolean isErrorOutput(String summary) {
        return summary == null
                || summary.isEmpty()
                || summary.startsWith("AI API error:")
                || summary.startsWith("AI API key not configured")
                || summary.startsWith("AI API URL not configured");
    }

    static boolean isAllowedEndpointUrl(String urlStr) {
        if (urlStr == null || urlStr.trim().isEmpty()) return false;
        try {
            URL u = new URL(urlStr.trim());
            String scheme = u.getProtocol();
            String host = u.getHost();
            if (host == null || host.isEmpty()) return false;
            if ("https".equalsIgnoreCase(scheme)) return true;
            if (!"http".equalsIgnoreCase(scheme)) return false;
            String h = host.toLowerCase(Locale.ROOT);
            if ("localhost".equals(h) || "127.0.0.1".equals(h)
                    || "::1".equals(h) || "[::1]".equals(h)) {
                return true;
            }
            return InetAddress.getByName(h).isLoopbackAddress();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String summarize(Context ctx, String text) {
        return complete(ctx, null, text);
    }

    /** Like summarize(), but with a caller-supplied system prompt (null keeps the configured one). */
    public static String complete(Context ctx, String systemPrompt, String userText) {
        Config base = config(ctx);
        Config c = (systemPrompt == null || systemPrompt.isEmpty()) ? base
                : new Config(base.dialect, base.url, base.model, base.apiKey, systemPrompt);
        if (c.apiKey == null || c.apiKey.isEmpty()) return "AI API key not configured";
        if (c.url == null || c.url.isEmpty()) return "AI API URL not configured";
        if (!isAllowedEndpointUrl(c.url)) {
            return "AI API error: HTTPS required for non-local endpoint";
        }
        try {
            String raw = DIALECT_GEMINI.equals(c.dialect)
                    ? callGemini(c, userText) : callOpenAi(c, userText);
            return sanitize(raw);
        } catch (Throwable t) {
            Log.w(TAG, "AI API completion failed: " + t);
            return "AI API error: " + t.getMessage();
        }
    }

    private static String callGemini(Config c, String text) throws Exception {
        String model = c.model.startsWith("models/") ? c.model.substring(7) : c.model;
        String url = c.url.replace("{model}", model);
        String lower = model.toLowerCase(Locale.ROOT);
        boolean newer = lower.startsWith("gemini-3") || lower.startsWith("gemini-4");
        boolean pro = lower.contains("-pro");

        JSONArray bodies = new JSONArray();
        bodies.put(geminiBody(c.prompt, text, new JSONObject()
                .put("temperature", 0.2)
                .put("maxOutputTokens", (newer || pro) ? 512 : 180)
                .put("thinkingConfig", newer
                        ? new JSONObject().put("thinkingLevel", pro ? "low" : "minimal")
                        : (lower.contains("2.5") && !pro
                            ? new JSONObject().put("thinkingBudget", 0) : new JSONObject()))));
        bodies.put(geminiBody(c.prompt, text, new JSONObject().put("temperature", 0.2)));
        bodies.put(geminiBody(c.prompt, text, new JSONObject()));

        HttpStatusException last = null;
        long deadlineMs = System.currentTimeMillis() + 40_000L;
        for (int i = 0; i < bodies.length(); i++) {
            long remainingMs = deadlineMs - System.currentTimeMillis();
            if (remainingMs <= 1000L) break;
            try {
                String resp = post(url, "x-goog-api-key", c.apiKey, bodies.getString(i),
                        (int) Math.min(30_000L, remainingMs));
                JSONArray cand = new JSONObject(resp).optJSONArray("candidates");
                if (cand == null || cand.length() == 0) throw new Exception("No candidate");
                JSONObject content = cand.getJSONObject(0).optJSONObject("content");
                if (content == null) throw new Exception("No content");
                JSONArray parts = content.optJSONArray("parts");
                if (parts == null || parts.length() == 0) throw new Exception("No parts");
                return parts.getJSONObject(0).optString("text", "");
            } catch (HttpStatusException e) {
                if (e.code != 400 || apiKeyRejected(e.body)) throw e;
                last = e;
            }
        }
        if (last != null) throw last;
        throw new IllegalStateException("AI API request timed out");
    }

    private static String geminiBody(String prompt, String text, JSONObject genCfg) throws Exception {
        // systemInstruction is a Content object; role is optional and must not be "user".
        JSONObject sys = new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)));
        JSONObject usr = new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", text)));
        return new JSONObject()
                .put("systemInstruction", sys)
                .put("contents", new JSONArray().put(usr))
                .put("generationConfig", genCfg)
                .toString();
    }

    private static String callOpenAi(Config c, String text) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", c.model)
                .put("temperature", 0.2)
                .put("messages", new JSONArray()
                        .put(new JSONObject().put("role", "system").put("content", c.prompt))
                        .put(new JSONObject().put("role", "user").put("content", text)));
        String resp = post(c.url, "Authorization", "Bearer " + c.apiKey, body.toString(), 30_000);
        JSONArray choices = new JSONObject(resp).optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new Exception("No choices");
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        return msg == null ? "" : msg.optString("content", "");
    }

    private static String post(String urlStr, String headerName, String headerValue,
                               String body, int readTimeoutMs)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty(headerName, headerValue);
            conn.setConnectTimeout(Math.min(15_000, Math.max(1000, readTimeoutMs)));
            conn.setReadTimeout(Math.max(1000, readTimeoutMs));
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            String response;
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (stream == null) {
                response = "";
            } else {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    char[] buf = new char[4096];
                    int n;
                    while ((n = r.read(buf)) != -1) {
                        if (sb.length() + n > MAX_RESPONSE_CHARS) {
                            throw new IllegalStateException("AI API response too large");
                        }
                        sb.append(buf, 0, n);
                    }
                    response = sb.toString();
                }
            }
            if (code >= 400) throw new HttpStatusException(code, response);
            return response;
        } finally {
            conn.disconnect();
        }
    }

    private static boolean apiKeyRejected(String body) {
        if (body == null) return false;
        String l = body.toLowerCase(Locale.ROOT);
        return l.contains("api_key_invalid") || l.contains("api key not valid");
    }

    private static String sanitize(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(nl + 1).trim();
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3).trim();
        }
        return s;
    }

    private static final class HttpStatusException extends Exception {
        final int code;
        final String body;

        HttpStatusException(int code, String body) {
            super("HTTP " + code + ": " + (body == null ? "" : body.substring(0,
                    Math.min(160, body.length()))));
            this.code = code;
            this.body = body;
        }
    }
}
