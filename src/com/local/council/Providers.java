package com.local.council;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Calls the three providers over plain HTTPS. The app talks to several companies' APIs at once,
 * so it uses each one's REST endpoint directly instead of three SDKs.
 */
final class Providers {
    static final String CLAUDE = "anthropic";
    static final String OPENAI = "openai";
    static final String GEMINI = "google";

    /** The app's context, for error messages in the phone's language. Set by CouncilActivity. */
    static android.content.Context ctx;

    private static String s(int id, Object... args) {
        return ctx.getString(id, args);
    }

    static final String[] IDS = {CLAUDE, OPENAI, GEMINI};
    static final String[] NAMES = {"Claude (Anthropic)", "ChatGPT (OpenAI)", "Gemini (Google)"};
    static final String[] KEY_HELP = {
            "console.anthropic.com › API keys",
            "platform.openai.com › API keys",
            "aistudio.google.com › Get API key",
    };

    static String name(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return NAMES[i];
        return id;
    }

    static String keyHelp(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return KEY_HELP[i];
        return "";
    }

    /** One reply from one agent. */
    static final class Reply {
        final String text;
        final String error;
        final long ms;

        Reply(String text, String error, long ms) {
            this.text = text;
            this.error = error;
            this.ms = ms;
        }
    }

    // ---- sending ---------------------------------------------------------------------------------

    static Reply ask(String provider, String key, String model, String system, String user) {
        long t0 = System.currentTimeMillis();
        try {
            String out;
            switch (provider) {
                case CLAUDE: out = claude(key, model, system, user); break;
                case OPENAI: out = openai(key, model, system, user); break;
                case GEMINI: out = gemini(key, model, system, user); break;
                default: throw new Failure(s(R.string.err_unknown_provider));
            }
            return new Reply(out, null, System.currentTimeMillis() - t0);
        } catch (Failure f) {
            return new Reply(null, f.getMessage(), System.currentTimeMillis() - t0);
        } catch (java.net.SocketTimeoutException e) {
            return new Reply(null, s(R.string.err_timeout), System.currentTimeMillis() - t0);
        } catch (java.io.IOException e) {
            return new Reply(null, s(R.string.err_no_connection, String.valueOf(e.getMessage())), System.currentTimeMillis() - t0);
        } catch (Exception e) {
            return new Reply(null, s(R.string.err_unreadable, e.getClass().getSimpleName()),
                    System.currentTimeMillis() - t0);
        }
    }

    /** Models that support Anthropic's server-side refusal fallback. */
    private static boolean claudeFallback(String model) {
        return model.startsWith("claude-opus-5") || model.startsWith("claude-sonnet-5-5")
                || model.startsWith("claude-fable-5");
    }

    private static String claude(String key, String model, String system, String user) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", 16000)
                .put("system", system)
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)))
                .put("output_config", new JSONObject().put("effort", "high"));
        String[][] headers;
        if (claudeFallback(model)) {
            body.put("fallbacks", "default");
            headers = new String[][]{{"x-api-key", key}, {"anthropic-version", "2026-10-21"},
                    {"anthropic-beta", "server-side-fallback-2026-07-01"}};
        } else {
            headers = new String[][]{{"x-api-key", key}, {"anthropic-version", "2026-10-21"}};
        }
        JSONObject r = post("https://api.anthropic.com/v1/messages", headers, body);
        if ("refusal".equals(r.optString("stop_reason"))) {
            throw new Failure(s(R.string.err_claude_declined));
        }
        StringBuilder sb = new StringBuilder();
        JSONArray content = r.optJSONArray("content");
        if (content != null) for (int i = 0; i < content.length(); i++) {
            JSONObject b = content.getJSONObject(i);
            if ("text".equals(b.optString("type"))) sb.append(b.optString("text"));
        }
        if ("max_tokens".equals(r.optString("stop_reason"))) sb.append("\n\n").append(s(R.string.reply_cut_off));
        return need(sb.toString());
    }

    private static String openai(String key, String model, String system, String user) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("messages", new JSONArray()
                        .put(new JSONObject().put("role", "system").put("content", system))
                        .put(new JSONObject().put("role", "user").put("content", user)));
        JSONObject r = post("https://api.openai.com/v1/chat/completions",
                new String[][]{{"Authorization", "Bearer " + key}}, body);
        JSONArray ch = r.optJSONArray("choices");
        if (ch == null || ch.length() == 0) throw new Failure(s(R.string.err_empty));
        JSONObject msg = ch.getJSONObject(0).optJSONObject("message");
        String refusal = msg == null ? "" : msg.optString("refusal", "");
        if (!refusal.isEmpty() && !"null".equals(refusal)) throw new Failure(s(R.string.err_chatgpt_declined, refusal));
        return need(msg == null ? "" : msg.optString("content"));
    }

    private static String gemini(String key, String model, String system, String user) throws Exception {
        String m = model.startsWith("models/") ? model : "models/" + model;
        JSONObject body = new JSONObject()
                .put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", system))))
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", user)))));
        JSONObject r = post("https://generativelanguage.googleapis.com/v1beta/" + m + ":generateContent",
                new String[][]{{"x-goog-api-key", key}}, body);
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            JSONObject fb = r.optJSONObject("promptFeedback");
            throw new Failure(fb != null ? s(R.string.err_gemini_blocked, fb.optString("blockReason")) : s(R.string.err_empty));
        }
        StringBuilder sb = new StringBuilder();
        JSONObject c = cands.getJSONObject(0);
        JSONObject content = c.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts != null) for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.getJSONObject(i);
            if (!p.optBoolean("thought")) sb.append(p.optString("text"));
        }
        if (sb.length() == 0 && "SAFETY".equals(c.optString("finishReason"))) throw new Failure(s(R.string.err_gemini_declined));
        return need(sb.toString());
    }

    // ---- model lists -----------------------------------------------------------------------------

    /** Asks the provider which models this key can use. Throws Failure with a readable message. */
    static List<String> models(String provider, String key) throws Exception {
        List<String> out = new ArrayList<>();
        switch (provider) {
            case CLAUDE: {
                JSONObject r = get("https://api.anthropic.com/v1/models?limit=100",
                        new String[][]{{"x-api-key", key}, {"anthropic-version", "2026-10-21"}});
                JSONArray d = r.optJSONArray("data");
                if (d != null) for (int i = 0; i < d.length(); i++) out.add(d.getJSONObject(i).optString("id"));
                return out; // already newest first
            }
            case OPENAI: {
                JSONObject r = get("https://api.openai.com/v1/models", new String[][]{{"Authorization", "Bearer " + key}});
                JSONArray d = r.optJSONArray("data");
                List<JSONObject> rows = new ArrayList<>();
                if (d != null) for (int i = 0; i < d.length(); i++) {
                    JSONObject o = d.getJSONObject(i);
                    String id = o.optString("id");
                    if (!(id.startsWith("gpt-") || id.matches("o\\d.*") || id.startsWith("chatgpt"))) continue;
                    if (id.matches(".*(audio|realtime|tts|transcribe|image|search|embedding|instruct).*")) continue;
                    rows.add(o);
                }
                Collections.sort(rows, (a, b) -> Long.compare(b.optLong("created"), a.optLong("created")));
                for (JSONObject o : rows) out.add(o.optString("id"));
                return out;
            }
            case GEMINI: {
                JSONObject r = get("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                        new String[][]{{"x-goog-api-key", key}});
                JSONArray d = r.optJSONArray("models");
                if (d != null) for (int i = 0; i < d.length(); i++) {
                    JSONObject o = d.getJSONObject(i);
                    JSONArray methods = o.optJSONArray("supportedGenerationMethods");
                    if (methods == null || !methods.toString().contains("\"generateContent\"")) continue;
                    String id = o.optString("name").replace("models/", "");
                    if (!id.startsWith("gemini") || id.matches(".*(embedding|image|tts|audio|live).*")) continue;
                    out.add(id);
                }
                Collections.reverse(out); // the list comes oldest first
                return out;
            }
        }
        return out;
    }

    // ---- HTTP ------------------------------------------------------------------------------------

    static final class Failure extends Exception {
        Failure(String m) {
            super(m);
        }
    }

    private static String need(String s) throws Failure {
        if (s == null || s.trim().isEmpty()) throw new Failure(s(R.string.err_empty));
        return s.trim();
    }

    private static JSONObject post(String url, String[][] headers, JSONObject body) throws Exception {
        return call("POST", url, headers, body.toString());
    }

    private static JSONObject get(String url, String[][] headers) throws Exception {
        return call("GET", url, headers, null);
    }

    private static JSONObject call(String method, String url, String[][] headers, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(300000); // long answers can take minutes
        c.setRequestProperty("Accept", "application/json");
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = read(in);
        c.disconnect();
        if (code >= 400) throw new Failure(explain(code, text));
        return new JSONObject(text);
    }

    private static String explain(int code, String body) {
        String detail = "";
        try {
            Object e = new JSONObject(body).opt("error");
            if (e instanceof JSONObject) detail = ((JSONObject) e).optString("message");
            else if (e != null) detail = String.valueOf(e);
        } catch (Exception ignored) {
        }
        if (detail.length() > 240) detail = detail.substring(0, 240) + "…";
        String what;
        switch (code) {
            case 401: case 403: what = s(R.string.err_key_refused, code); break;
            case 404: what = s(R.string.err_model_not_found); break;
            case 429: what = s(R.string.err_rate_limit); break;
            default: what = code >= 500 ? s(R.string.err_provider, code) : s(R.string.err_refused, code);
        }
        return detail.isEmpty() ? what : s(R.string.err_with_detail, what, detail);
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }
}
