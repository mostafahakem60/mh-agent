package com.mh.agent;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-proot direct HTTP + SSE client for OpenCode v2's background {@code opencode serve} daemon.
 * Talks straight to {@code http://127.0.0.1:4196/api/...} from Android Java, eliminating the 263 MB
 * Bun CLI + proot ptrace startup on every chat message and live voice call turn (~50 ms dispatch!).
 */
final class OpenCodeHttp {
    private static final String BASE = "http://127.0.0.1:" + OpenCodeDaemon.PORT;
    private static final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "mh-opencode-http");
        t.setDaemon(true);
        return t;
    });
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Map<String, ActiveTurn> active = new ConcurrentHashMap<>();
    private static final Map<String, Long> modelCooldownUntil = new ConcurrentHashMap<>();

    static final String[] FAST_FREE_MODELS = {
            "opencode/deepseek-v4.1-flash-free",
            "opencode/nemotron-3.5-lightning-free",
            "opencode/mimo-v2.6-flash-free",
            "opencode/hy4-flash-free",
            "opencode/iceman-free",
            "opencode/beam-free",
            "opencode/big-pickle",
            "opencode/seaglass-alpha-free",
            "opencode/tidepool-alpha-free",
            "opencode/nemotron-3.5-super-vl-free",
            "opencode/flint-40b-free"
    };

    private static final class ActiveTurn {
        volatile String ocSid;
        volatile HttpURLConnection sseConn;
        volatile boolean interrupted;
    }

    private OpenCodeHttp() {
    }

    static boolean isModelOnCooldown(String model) {
        if (model == null || model.isEmpty()) return false;
        Long until = modelCooldownUntil.get(model);
        if (until == null) return false;
        if (SystemClock.elapsedRealtime() >= until) {
            modelCooldownUntil.remove(model, until);
            return false;
        }
        return true;
    }

    static void markModelCooldown(String model, long durationMs) {
        if (model == null || model.isEmpty()) return;
        modelCooldownUntil.put(model, SystemClock.elapsedRealtime() + durationMs);
    }

    static String findConnectedProviderModel() {
        try {
            for (Providers.P p : Providers.forAgent("opencode")) {
                String def = p.defaultModel();
                if (def != null && !def.isEmpty()) {
                    return "@" + p.id + "/" + def;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    static String pickBestAvailableFreeModel(Context app) {
        boolean anyKnown = false;
        for (String m : FAST_FREE_MODELS) {
            if (Models.has("opencode", m)) {
                anyKnown = true;
                if (!isModelOnCooldown(m)) return m;
            }
        }
        if (!anyKnown && (Account.OPENCODE.opencode2 || OpenCodeDaemon.isV2Installed(app))) {
            for (String m : FAST_FREE_MODELS) {
                if (!isModelOnCooldown(m)) return m;
            }
        }
        String ext = findConnectedProviderModel();
        if (!ext.isEmpty()) return ext;
        return FAST_FREE_MODELS[0];
    }

    static boolean isOpenCodeFreeModel(String model) {
        if (model == null) return false;
        String m = model.trim();
        return m.startsWith("opencode/") && (m.endsWith("-free") || "opencode/big-pickle".equals(m));
    }

    static boolean canHandle(Context c, Sessions.Session ses, boolean hasFiles, boolean rule) {
        if (c == null || ses == null || !"opencode".equals(ses.backend)) return false;
        if (rule || hasFiles) return false;
        return OpenCodeDaemon.isInstalled(c) && OpenCodeDaemon.isV2Installed(c);
    }

    static boolean isRunningDirect(String chatId) {
        return chatId != null && active.containsKey(chatId);
    }

    /** Stops an in-flight direct HTTP turn in ~10 ms without killing the warm background server. */
    static boolean interrupt(String chatId) {
        if (chatId == null) return false;
        final ActiveTurn t = active.get(chatId);
        if (t == null) return false;
        t.interrupted = true;
        pool.execute(() -> {
            String auth = OpenCodeDaemon.basicAuthHeader();
            String sid = t.ocSid;
            if (auth != null && sid != null && !sid.isEmpty()) {
                try {
                    httpJson("POST", "/api/session/" + sid + "/interrupt", auth, new JSONObject(), 2500);
                } catch (Exception ignored) {
                }
            }
            HttpURLConnection sse = t.sseConn;
            if (sse != null) {
                try {
                    sse.disconnect();
                } catch (Exception ignored) {
                }
            }
        });
        return true;
    }

    /**
     * Dispatches an OpenCode turn directly over localhost HTTP/SSE if the warm v2 daemon is ready (or finishes
     * booting), falling back transparently to {@code fallbackHelper} if another chat already holds the daemon
     * or if v2 HTTP isn't available.
     */
    static void dispatch(Context c, final Sessions.Session ses, final String message, final String model,
                         final boolean fresh, final boolean wantLite, final Runnable fallbackHelper) {
        final Context app = c.getApplicationContext();
        final String chatId = ses.id;
        if (!McpServer.claimDaemonChat(chatId)) {
            fallbackHelper.run();
            return;
        }
        final ActiveTurn turn = new ActiveTurn();
        active.put(chatId, turn);

        pool.execute(() -> {
            boolean fallbackUsed = false;
            try {
                // Wait for warm server (0 ms if already up; rides single boot if app just launched)
                if (!OpenCodeDaemon.awaitV2Ready(app, ses, 22_000L)) {
                    active.remove(chatId, turn);
                    McpServer.releaseDaemonChat(chatId);
                    fallbackUsed = true;
                    fallbackHelper.run();
                    return;
                }
                if (turn.interrupted) {
                    emitStoppedAndDone(app, chatId);
                    return;
                }
                OpenCodeDaemon.touch();
                executeWithRetry(app, ses, turn, message, model, fresh, wantLite);
            } catch (Exception e) {
                if (turn.interrupted) {
                    emitStoppedAndDone(app, chatId);
                } else {
                    emitErrorAndDone(app, chatId, "OpenCode: " + e.getMessage());
                }
            } finally {
                active.remove(chatId, turn);
                if (!fallbackUsed) {
                    McpServer.releaseDaemonChat(chatId);
                }
            }
        });
    }

    private static void executeWithRetry(Context app, Sessions.Session ses, ActiveTurn turn,
                                         String rawMessage, String initialModel, boolean fresh, boolean wantLite) throws Exception {
        final String chatId = ses.id;
        File sDir = new File(Linux.root(app), "root/.mhagent/sessions/" + chatId);
        //noinspection ResultOfMethodCallIgnored
        sDir.mkdirs();
        File ocSesFile = new File(sDir, "opencode-session");
        File liteFile = new File(sDir, "lite-state");
        writeText(liteFile, wantLite ? "1" : "0");
        if (fresh && ocSesFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            ocSesFile.delete();
        }

        String cwd = resolveLinuxCwd(app, ses.folder);
        String promptText = buildPromptText(ses, rawMessage);
        String currentModel = initialModel == null ? "" : initialModel.trim();
        boolean userPickedCustom = ses.model != null && !ses.model.trim().isEmpty() && !isOpenCodeFreeModel(ses.model);
        java.util.Set<String> triedModels = new java.util.HashSet<>();
        int consecutiveFreeLimitHits = 0;

        for (int attempt = 0; attempt < 6; attempt++) {
            if (turn.interrupted) {
                emitStoppedAndDone(app, chatId);
                return;
            }
            String auth = OpenCodeDaemon.basicAuthHeader();
            if (auth == null) throw new IllegalStateException("OpenCode server auth unavailable");

            String ocSid = readText(ocSesFile);
            JSONObject modelObj = parseModelObj(currentModel);

            // Open SSE stream BEFORE sending prompt so not a single fast delta is missed!
            HttpURLConnection sse = (HttpURLConnection) new URL(BASE + "/api/event").openConnection();
            sse.setConnectTimeout(3000);
            sse.setReadTimeout(900_000);
            sse.setRequestProperty("Authorization", auth);
            sse.setRequestProperty("Accept", "text/event-stream");
            turn.sseConn = sse;

            InputStream sseIn;
            try {
                if (sse.getResponseCode() != 200) {
                    throw new IllegalStateException("SSE /api/event HTTP " + sse.getResponseCode());
                }
                sseIn = sse.getInputStream();
            } catch (Exception e) {
                sse.disconnect();
                throw e;
            }

            try {
                // Create or reuse OpenCode session
                if (ocSid.isEmpty()) {
                    JSONObject createBody = new JSONObject();
                    if (modelObj != null) createBody.put("model", modelObj);
                    createBody.put("location", new JSONObject().put("directory", cwd));
                    HttpResp cr = httpJson("POST", "/api/session", auth, createBody, 8000);
                    if (cr.code >= 400) {
                        throw new IllegalStateException("Create session HTTP " + cr.code + ": " + cr.body);
                    }
                    JSONObject data = new JSONObject(cr.body).optJSONObject("data");
                    ocSid = data == null ? "" : data.optString("id", "");
                    if (ocSid.isEmpty()) throw new IllegalStateException("Empty session ID from OpenCode");
                    writeText(ocSesFile, ocSid);
                } else if (modelObj != null) {
                    HttpResp mr = httpJson("POST", "/api/session/" + ocSid + "/model", auth,
                            new JSONObject().put("model", modelObj), 5000);
                    if (mr.code == 404 && attempt == 0) {
                        // Stale session ID — clear and retry immediately!
                        //noinspection ResultOfMethodCallIgnored
                        ocSesFile.delete();
                        continue;
                    }
                }
                turn.ocSid = ocSid;

                if (!currentModel.isEmpty()) {
                    emit(app, new JSONObject()
                            .put("type", "system")
                            .put("subtype", "model")
                            .put("model", currentModel)
                            .put("buddy_session", chatId));
                }

                // Send prompt!
                JSONObject promptBody = new JSONObject()
                        .put("text", promptText)
                        .put("files", new JSONArray())
                        .put("delivery", "steer");
                HttpResp pr = httpJson("POST", "/api/session/" + ocSid + "/prompt", auth, promptBody, 10_000);
                if (pr.code == 404 && attempt == 0) {
                    //noinspection ResultOfMethodCallIgnored
                    ocSesFile.delete();
                    continue;
                }
                if (pr.code >= 400) {
                    throw new IllegalStateException("Prompt HTTP " + pr.code + ": " + pr.body);
                }

                // Stream live SSE events for this session until turn finishes!
                StreamOutcome out = consumeSse(app, ses, turn, ocSid, sseIn);
                if (out.retryFreshSession && attempt == 0) {
                    //noinspection ResultOfMethodCallIgnored
                    ocSesFile.delete();
                    continue;
                }
                if (out.retryFallbackModel && !userPickedCustom && attempt < 5) {
                    triedModels.add(currentModel);
                    String errLow = out.errorMessage == null ? "" : out.errorMessage.toLowerCase();
                    boolean isLimit = errLow.contains("free usage limit") || errLow.contains("switch models") || errLow.contains("rate");
                    markModelCooldown(currentModel, isLimit ? 15 * 60_000L : 5 * 60_000L);
                    if (isLimit && isOpenCodeFreeModel(currentModel)) {
                        consecutiveFreeLimitHits++;
                    }
                    // If 3 OpenCode free models hit FreeUsageLimitError in a row, opencode.ai's IP bucket is full:
                    // jump straight to any connected external provider (OpenRouter/Groq/Gemini) if configured!
                    if (consecutiveFreeLimitHits >= 3) {
                        for (String m : FAST_FREE_MODELS) markModelCooldown(m, 5 * 60_000L);
                        String ext = findConnectedProviderModel();
                        if (!ext.isEmpty() && !triedModels.contains(ext)) {
                            currentModel = ext;
                            continue;
                        }
                    } else {
                        String next = nextFastModel(currentModel, triedModels);
                        if (!next.isEmpty() && !next.equals(currentModel)) {
                            currentModel = next;
                            continue;
                        }
                    }
                }
                if (out.errorMessage != null) {
                    String lowErr = out.errorMessage.toLowerCase();
                    String friendly;
                    if (lowErr.contains("free usage limit") || lowErr.contains("switch models") || lowErr.contains("free")) {
                        boolean ar = java.util.Locale.getDefault().getLanguage().startsWith("ar");
                        friendly = ar
                                ? "وصلت النماذج المجانية المشتركة في خادم OpenCode إلى الحد المؤقت لشبكتك حالياً (FreeUsageLimitError).\n\n💡 الحل الرسمي الفوري والمجاني بدون حدود:\nاضغط على زر «🔑 مزود مجاني» في الشاشة الرئيسية وسجّل الدخول بضغطة واحدة عبر OpenRouter (مجاني) أو أضف مفتاح Groq / Google Gemini المجاني لتعمل الدردشة والمكالمات الصوتية فوراً بكامل السرعة!"
                                : "OpenCode's shared free tier reached its temporary quota for your network (FreeUsageLimitError).\n\n💡 Instant official free solution:\nTap \"🔑 Free API\" on the Home screen to sign in with 1 tap via OpenRouter (Free) or connect a free Groq / Google Gemini key for uninterrupted chat & live voice calls!";
                    } else {
                        friendly = "OpenCode: " + out.errorMessage;
                    }
                    emitErrorAndDone(app, chatId, friendly);
                }
                return;
            } finally {
                try {
                    sseIn.close();
                } catch (Exception ignored) {
                }
                sse.disconnect();
            }
        }
    }

    private static final class StreamOutcome {
        boolean retryFreshSession;
        boolean retryFallbackModel;
        String errorMessage;
    }

    private static StreamOutcome consumeSse(Context app, Sessions.Session ses, ActiveTurn turn,
                                            String ocSid, InputStream sseIn) throws Exception {
        final String chatId = ses.id;
        final boolean inVoiceCall = OpenCodeLive.on(ses);
        StreamOutcome outcome = new StreamOutcome();

        Map<String, String> toolNames = new HashMap<>();
        StringBuilder stepRaw = new StringBuilder();
        StringBuilder reasoningAcc = new StringBuilder();
        boolean emittedFinalAnswer = false;
        long lastUiStreamAt = 0L;

        BufferedReader br = new BufferedReader(new InputStreamReader(sseIn, StandardCharsets.UTF_8), 8192);
        String line;
        while ((line = br.readLine()) != null) {
            if (turn.interrupted) {
                emitStoppedAndDone(app, chatId);
                return outcome;
            }
            if (!line.startsWith("data: ")) continue;
            JSONObject ev;
            try {
                ev = new JSONObject(line.substring(6));
            } catch (Exception ignored) {
                continue;
            }
            String type = ev.optString("type", "");
            JSONObject data = ev.optJSONObject("data");
            if (data == null) continue;
            if (!ocSid.equals(data.optString("sessionID", ""))) continue;

            OpenCodeDaemon.touch();

            switch (type) {
                case "session.step.started":
                    stepRaw.setLength(0);
                    break;

                case "session.reasoning.delta": {
                    if (inVoiceCall) break; // skip UI overhead during voice call
                    String delta = data.optString("delta", "");
                    if (!delta.isEmpty()) {
                        reasoningAcc.append(delta);
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastUiStreamAt >= 35L || endsWithBreak(delta)) {
                            lastUiStreamAt = now;
                            emit(app, new JSONObject()
                                    .put("type", "buddy_thinking")
                                    .put("mode", "replace")
                                    .put("text", reasoningAcc.toString().trim())
                                    .put("buddy_session", chatId));
                        }
                    }
                    break;
                }

                case "session.text.delta": {
                    String delta = data.optString("delta", "");
                    if (!delta.isEmpty()) {
                        stepRaw.append(delta);
                        String full = stepRaw.toString();
                        long now = SystemClock.elapsedRealtime();
                        // Flush immediately on clause/sentence punctuation so OpenCodeLive TTS speaks with 0 ms lag!
                        boolean urgent = stepRaw.length() <= 16 || endsWithSpeechBreak(delta);
                        if (urgent || now - lastUiStreamAt >= 24L) {
                            lastUiStreamAt = now;
                            emit(app, new JSONObject()
                                    .put("type", "buddy_stream")
                                    .put("mode", "replace")
                                    .put("text", full)
                                    .put("buddy_session", chatId));
                        }
                    }
                    break;
                }

                case "session.text.ended": {
                    String txt = data.optString("text", "");
                    if (!txt.isEmpty()) {
                        stepRaw.setLength(0);
                        stepRaw.append(txt);
                        emit(app, new JSONObject()
                                .put("type", "buddy_stream")
                                .put("mode", "replace")
                                .put("text", txt)
                                .put("buddy_session", chatId));
                    }
                    break;
                }

                case "session.tool.input.started": {
                    String callId = data.optString("id", "");
                    String name = data.optString("name", "");
                    if (!callId.isEmpty() && !name.isEmpty()) {
                        toolNames.put(callId, name);
                    }
                    break;
                }

                case "session.tool.called": {
                    // Any text generated before a tool call was intermediate narration
                    if (stepRaw.length() > 0) {
                        if (!inVoiceCall) {
                            emit(app, new JSONObject()
                                    .put("type", "buddy_thinking")
                                    .put("mode", "append")
                                    .put("text", stepRaw.toString().trim())
                                    .put("buddy_session", chatId));
                        }
                        emit(app, new JSONObject()
                                .put("type", "buddy_stream")
                                .put("mode", "replace")
                                .put("text", "")
                                .put("buddy_session", chatId));
                        stepRaw.setLength(0);
                    }
                    String callId = data.optString("id", "");
                    String rawName = data.optString("name", toolNames.getOrDefault(callId, ""));
                    if (!rawName.isEmpty() && !"invalid".equals(rawName) && !"execute".equals(rawName)) {
                        String mapped = mapToolName(rawName);
                        JSONObject inp = data.optJSONObject("input");
                        if (inp == null) inp = new JSONObject();
                        JSONObject toolBlock = new JSONObject()
                                .put("type", "tool_use")
                                .put("name", mapped)
                                .put("input", inp);
                        emit(app, new JSONObject()
                                .put("type", "assistant")
                                .put("message", new JSONObject().put("content", new JSONArray().put(toolBlock)))
                                .put("buddy_session", chatId));
                    }
                    break;
                }

                case "session.step.ended": {
                    String finish = data.optString("finish", "stop");
                    String pending = stepRaw.toString().trim();
                    if ("stop".equals(finish)) {
                        if (!pending.isEmpty()) {
                            emitAssistantText(app, chatId, pending);
                            emittedFinalAnswer = true;
                        }
                        stepRaw.setLength(0);
                    } else if (!pending.isEmpty()) {
                        if (!inVoiceCall) {
                            emit(app, new JSONObject()
                                    .put("type", "buddy_thinking")
                                    .put("mode", "append")
                                    .put("text", pending)
                                    .put("buddy_session", chatId));
                        }
                        emit(app, new JSONObject()
                                .put("type", "buddy_stream")
                                .put("mode", "replace")
                                .put("text", "")
                                .put("buddy_session", chatId));
                        stepRaw.setLength(0);
                    }
                    break;
                }

                case "session.usage.updated": {
                    JSONObject tok = data.optJSONObject("tokens");
                    if (tok != null) {
                        JSONObject cache = tok.optJSONObject("cache");
                        long used = tok.optLong("input") + tok.optLong("output")
                                + (cache == null ? 0L : cache.optLong("read"));
                        if (used > 0) {
                            emit(app, new JSONObject()
                                    .put("type", "buddy_context")
                                    .put("used", used)
                                    .put("buddy_session", chatId));
                        }
                    }
                    break;
                }

                case "session.execution.succeeded": {
                    String rem = stepRaw.toString().trim();
                    if (!emittedFinalAnswer && !rem.isEmpty()) {
                        emitAssistantText(app, chatId, rem);
                    }
                    emit(app, new JSONObject()
                            .put("type", "result")
                            .put("subtype", "success")
                            .put("result", "")
                            .put("buddy_session", chatId));
                    emit(app, new JSONObject()
                            .put("type", "buddy_done")
                            .put("buddy_session", chatId));
                    return outcome;
                }

                case "session.execution.interrupted": {
                    emitStoppedAndDone(app, chatId);
                    return outcome;
                }

                case "session.execution.failed": {
                    JSONObject err = data.optJSONObject("error");
                    String msg = err == null ? "Execution failed" : err.optString("message", err.optString("type", "Execution failed"));
                    String low = msg.toLowerCase();
                    if (low.contains("session") && (low.contains("not found") || low.contains("no such"))) {
                        outcome.retryFreshSession = true;
                        return outcome;
                    }
                    if (low.contains("no-route") || low.contains("unavailable") || low.contains("model")
                            || low.contains("free") || low.contains("busy") || low.contains("rate") || low.contains("overloaded")) {
                        outcome.retryFallbackModel = true;
                    }
                    outcome.errorMessage = msg;
                    return outcome;
                }
            }
        }

        // Stream closed unexpectedly
        if (turn.interrupted) {
            emitStoppedAndDone(app, chatId);
        } else {
            String rem = stepRaw.toString().trim();
            if (!emittedFinalAnswer && !rem.isEmpty()) {
                emitAssistantText(app, chatId, rem);
            }
            emit(app, new JSONObject().put("type", "buddy_done").put("buddy_session", chatId));
        }
        return outcome;
    }

    private static String buildPromptText(Sessions.Session ses, String rawMessage) {
        if (OpenCodeLive.on(ses)) {
            return "[Live Voice Call: reply naturally, warmly, and concisely in 1 to 2 short spoken sentences in the user's language. Plain spoken words only — no markdown tables, bullet lists, or code blocks unless explicitly asked.]\n\n"
                    + rawMessage;
        }
        return rawMessage;
    }

    private static String mapToolName(String tl) {
        if (tl.startsWith("phone_")) return "mcp__phone__" + tl.substring(6);
        switch (tl) {
            case "bash":
            case "shell":
                return "Bash";
            case "edit":
            case "write":
            case "patch":
                return "Edit";
            case "read":
                return "Read";
            case "glob":
            case "list":
                return "Glob";
            case "grep":
                return "Grep";
            case "webfetch":
                return "WebFetch";
            default:
                return tl;
        }
    }

    private static JSONObject parseModelObj(String model) throws Exception {
        if (model == null || model.trim().isEmpty()) return null;
        String clean = model.trim();
        int hash = clean.indexOf('#');
        String variant = null;
        if (hash > 0) {
            variant = clean.substring(hash + 1).trim();
            clean = clean.substring(0, hash).trim();
        }
        if (clean.startsWith("@")) {
            String rest = clean.substring(1);
            int slash = rest.indexOf('/');
            if (slash <= 0 || slash >= rest.length() - 1) return null;
            JSONObject o = new JSONObject()
                    .put("providerID", "buddy-" + rest.substring(0, slash))
                    .put("id", rest.substring(slash + 1));
            if (variant != null && !variant.isEmpty()) o.put("variant", variant);
            return o;
        }
        int slash = clean.indexOf('/');
        if (slash <= 0 || slash >= clean.length() - 1) return null;
        JSONObject o = new JSONObject()
                .put("providerID", clean.substring(0, slash))
                .put("id", clean.substring(slash + 1));
        if (variant != null && !variant.isEmpty()) o.put("variant", variant);
        return o;
    }

    private static String nextFastModel(String current, java.util.Set<String> tried) {
        for (String m : FAST_FREE_MODELS) {
            if (!m.equals(current) && !tried.contains(m) && !isModelOnCooldown(m)) {
                return m;
            }
        }
        String ext = findConnectedProviderModel();
        if (!ext.isEmpty() && !ext.equals(current) && !tried.contains(ext)) {
            return ext;
        }
        for (String m : FAST_FREE_MODELS) {
            if (!m.equals(current) && !tried.contains(m)) {
                return m;
            }
        }
        return "";
    }

    private static String resolveLinuxCwd(Context app, String folder) {
        String base = "/root/.mhagent/work";
        if (folder == null || folder.trim().isEmpty()) return base;
        String f = folder.trim().replace('\\', '/');
        while (f.startsWith("/")) f = f.substring(1);
        if (f.isEmpty() || f.contains("..")) return base;
        try {
            File workHost = new File(Linux.root(app), "root/.mhagent/work").getCanonicalFile();
            File targetHost = new File(workHost, f).getCanonicalFile();
            if (targetHost.getPath().startsWith(workHost.getPath() + File.separator) || targetHost.equals(workHost)) {
                //noinspection ResultOfMethodCallIgnored
                targetHost.mkdirs();
                return base + "/" + f;
            }
        } catch (Exception ignored) {
        }
        return base;
    }

    private static boolean endsWithBreak(String s) {
        if (s == null || s.isEmpty()) return false;
        char c = s.charAt(s.length() - 1);
        return c == '\n' || c == '.' || c == '!' || c == '?' || c == '؟' || c == '،';
    }

    private static boolean endsWithSpeechBreak(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = Math.max(0, s.length() - 3); i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == '؟' || c == '،' || c == ',' || c == '؛' || c == ';' || c == ':' || c == '\n') {
                return true;
            }
        }
        return false;
    }

    private static void emitAssistantText(Context app, String chatId, String text) throws Exception {
        JSONObject contentItem = new JSONObject().put("type", "text").put("text", text);
        emit(app, new JSONObject()
                .put("type", "assistant")
                .put("message", new JSONObject().put("content", new JSONArray().put(contentItem)))
                .put("buddy_session", chatId));
    }

    private static void emitStoppedAndDone(Context app, String chatId) {
        try {
            emit(app, new JSONObject().put("type", "buddy_stopped").put("buddy_session", chatId));
            emit(app, new JSONObject().put("type", "buddy_done").put("buddy_session", chatId));
        } catch (Exception ignored) {
        }
    }

    private static void emitErrorAndDone(Context app, String chatId, String msg) {
        try {
            emit(app, new JSONObject()
                    .put("type", "result")
                    .put("subtype", "error")
                    .put("is_error", true)
                    .put("result", msg)
                    .put("buddy_session", chatId));
            emit(app, new JSONObject().put("type", "buddy_done").put("buddy_session", chatId));
        } catch (Exception ignored) {
        }
    }

    private static void emit(final Context app, final JSONObject ev) {
        main.post(() -> ChatHub.get(app).onEvent(ev));
    }

    private static final class HttpResp {
        final int code;
        final String body;

        HttpResp(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static HttpResp httpJson(String method, String path, String auth, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("Authorization", auth);
            conn.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String resp = "";
            if (in != null) {
                byte[] buf = new byte[4096];
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                resp = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                in.close();
            }
            return new HttpResp(code, resp);
        } finally {
            conn.disconnect();
        }
    }

    private static String readText(File f) {
        if (!f.exists()) return "";
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeText(File f, String s) {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }
}
