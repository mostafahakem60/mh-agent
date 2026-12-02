package com.mh.agent;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Real Two-Way Hands-Free Voice Call Mode for OpenCode (and all MH Agent backends) powered by
 * OpenCode Neural TTS ({@link OpenCodeSpeech}) + continuous SpeechRecognizer turn-taking.
 * Works out of the box with zero paid subscriptions or API keys.
 */
final class OpenCodeLive {
    private OpenCodeLive() {
    }

    enum State {
        LISTENING, THINKING, WORKING, SPEAKING, MUTED
    }

    interface CallListener {
        void onState(State state, String statusLabel);
        void onLevel(float level);
        void onTranscript(String text, boolean fromUser);
        void onThinking(String thinkingText);
        void onEnded(String reason);
    }

    private static final int NOTIFICATION_ID = 8;
    private static final long IDLE_LIMIT_MS = 6 * 60_000L;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final List<CallListener> callListeners = new ArrayList<>();

    private static Context app;
    private static Sessions.Session ses;
    private static SpeechRecognizer recognizer;
    private static BroadcastReceiver screenOff;
    private static State state = State.LISTENING;
    private static String statusLabel = "";
    private static String lastTranscript = "";
    private static String lastThinking = "";
    private static boolean muted = false;
    private static boolean awaitingAgent = false;
    private static boolean recognizerActive = false;
    private static long startedElapsed;
    private static long lastActivityElapsed;
    private static int listenToken = 0;
    private static String latestPartial = "";
    private static long lastLoudRmsAt = 0L;
    private static boolean liveStreamFedThisTurn = false;

    private static final OpenCodeSpeech.Listener speechListener = new OpenCodeSpeech.Listener() {
        @Override
        public void onStateChanged(boolean speaking) {
            if (ses == null) return;
            if (speaking) {
                stopRecognizer();
                setState(State.SPEAKING);
            } else {
                notifyLevel(0f);
                if (ses != null && !ses.running && !awaitingAgent && !muted) {
                    scheduleListen(140);
                } else {
                    refreshStatus();
                }
            }
        }

        @Override
        public void onPulse(float level) {
            if (ses != null && state == State.SPEAKING) {
                notifyLevel(level);
            }
        }
    };

    private static final ChatHub.Listener hubListener = new ChatHub.Listener() {
        @Override
        public void onChatsChanged() {
            if (ses == null) return;
            lastActivityElapsed = SystemClock.elapsedRealtime();
            String th = ses.liveThinking == null ? "" : ses.liveThinking.trim();
            if (!th.equals(lastThinking)) {
                lastThinking = th;
                for (CallListener l : new ArrayList<>(callListeners)) l.onThinking(lastThinking);
            }
            String st = ses.liveStream == null ? "" : ses.liveStream.trim();
            if (!st.isEmpty()) {
                if (!st.equals(lastTranscript)) {
                    lastTranscript = st;
                    for (CallListener l : new ArrayList<>(callListeners)) l.onTranscript(st, false);
                }
                // Stream completed clauses into OpenCodeSpeech immediately while OpenCode is still generating!
                if (ses.running) {
                    String cleanLive = cleanForSpeech(st);
                    if (!cleanLive.isEmpty()) {
                        stopRecognizer();
                        liveStreamFedThisTurn = true;
                        OpenCodeSpeech.feedLiveStream(app, cleanLive, false, liveFallback, liveDone);
                    }
                }
            }
            refreshStatus();
        }

        @Override
        public void onMessage(Sessions.Session s, Sessions.Msg msg) {
            if (ses != null && s == ses) {
                lastActivityElapsed = SystemClock.elapsedRealtime();
                refreshStatus();
            }
        }
    };

    private static final Runnable idleWatchdog = new Runnable() {
        @Override
        public void run() {
            if (ses == null) return;
            long now = SystemClock.elapsedRealtime();
            if (ses.running || OpenCodeSpeech.active()) lastActivityElapsed = now;
            if (now - lastActivityElapsed > IDLE_LIMIT_MS) {
                end(app.getString(R.string.live_ended_idle));
                return;
            }
            main.postDelayed(this, 2000);
        }
    };

    static void addCallListener(CallListener l) {
        if (!callListeners.contains(l)) callListeners.add(l);
    }

    static void removeCallListener(CallListener l) {
        callListeners.remove(l);
    }

    static boolean on() {
        return ses != null;
    }

    static boolean on(Sessions.Session s) {
        return s != null && s == ses;
    }

    static Sessions.Session session() {
        return ses;
    }

    static long started() {
        return startedElapsed;
    }

    static State currentState() {
        return state;
    }

    static String statusText() {
        return ses == null ? null : statusLabel;
    }

    static String lastTranscript() {
        return lastTranscript;
    }

    static String lastThinking() {
        return lastThinking;
    }

    static boolean isMuted() {
        return muted;
    }

    static String start(Context c, Sessions.Session s, boolean openScreen) {
        if (s == null) return "No chat selected";
        if (!Voice.micAllowed(c)) return c.getString(R.string.voice_mic_needed);
        if (!SpeechRecognizer.isRecognitionAvailable(c)) return c.getString(R.string.voice_no_recognizer);
        if (ses != null) end(null);

        Voice.stopListening();
        Voice.stopSpeaking();
        app = c.getApplicationContext();
        ses = s;
        muted = false;
        awaitingAgent = false;
        lastTranscript = "";
        lastThinking = "";
        startedElapsed = lastActivityElapsed = SystemClock.elapsedRealtime();

        // Ensure OpenCode Neural TTS is active if speech engine was still phone
        if ("phone".equals(Prefs.speechEngine(app))) {
            Prefs.setSpeechEngine(app, "opencode");
        }
        setVoiceCallFlag(app, true);
        OpenCodeSpeech.resetLiveStream();
        OpenCodeSpeech.prewarm();
        OpenCodeDaemon.ensureWarm(app, s);

        SpeechPause.listen(app);
        OpenCodeSpeech.addListener(speechListener);
        ChatHub.get(app).addListener(hubListener);

        screenOff = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                end(app.getString(R.string.live_ended_screen_off));
            }
        };
        app.registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));

        postNotification();
        ChatHub.get(app).note(s, Bubble.Kind.STEP, app.getString(R.string.live_started, s.brainName()));
        setState(State.LISTENING);
        main.postDelayed(idleWatchdog, 2000);
        scheduleListen(80);
        ChatHub.get(app).changed();

        if (openScreen) {
            openCallScreen(c);
        }
        return null;
    }

    static void openCallScreen(Context c) {
        if (ses == null) return;
        Intent i = new Intent(c, LiveCallActivity.class);
        if (!(c instanceof android.app.Activity)) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        c.startActivity(i);
    }

    static void toggleMute() {
        if (ses == null) return;
        muted = !muted;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        if (muted) {
            stopRecognizer();
            notifyLevel(0f);
            setState(State.MUTED);
        } else {
            if (!OpenCodeSpeech.active() && !ses.running) {
                scheduleListen(100);
            } else {
                refreshStatus();
            }
        }
    }

    /** Barge-in: immediately stop AI speech (or finish current utterance) so the user can speak right now. */
    static void interruptAndListen() {
        if (ses == null) return;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        if (OpenCodeSpeech.active()) {
            OpenCodeSpeech.stop();
        }
        if (muted) muted = false;
        awaitingAgent = false;
        scheduleListen(120);
    }

    static void end(String why) {
        final Sessions.Session endedSes = ses;
        if (endedSes == null) return;
        ses = null;
        awaitingAgent = false;
        muted = false;
        listenToken++;
        main.removeCallbacks(idleWatchdog);
        stopRecognizer();
        OpenCodeSpeech.removeListener(speechListener);
        OpenCodeSpeech.stop();
        if (app != null) {
            setVoiceCallFlag(app, false);
            OpenCodeDaemon.ensureWarm(app, endedSes);
        }

        if (app != null) {
            try {
                ChatHub.get(app).removeListener(hubListener);
            } catch (Exception ignored) {
            }
            if (screenOff != null) {
                try {
                    app.unregisterReceiver(screenOff);
                } catch (Exception ignored) {
                }
                screenOff = null;
            }
            try {
                app.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
            } catch (Exception ignored) {
            }
            try {
                ChatHub hub = ChatHub.get(app);
                if (hub.sessions.find(endedSes.id) != null) {
                    hub.note(endedSes, Bubble.Kind.STEP,
                            why == null ? app.getString(R.string.live_ended) : app.getString(R.string.live_ended_why, why));
                }
                hub.changed();
            } catch (Exception ignored) {
            }
        }

        CodexLive.notifyExternalUi("", null, 0f);
        for (CallListener l : new ArrayList<>(callListeners)) {
            try {
                l.onEnded(why);
            } catch (Exception ignored) {
            }
        }
    }

    static void refreshStatus() {
        if (ses == null) return;
        if (OpenCodeSpeech.active()) {
            setState(State.SPEAKING);
        } else if (muted) {
            setState(State.MUTED);
        } else if (ses.running) {
            setState(!lastThinking.isEmpty() ? State.THINKING : State.WORKING);
        } else if (awaitingAgent) {
            setState(State.THINKING);
        } else {
            setState(State.LISTENING);
            if (!recognizerActive) scheduleListen(250);
        }
    }

    private static void setState(State next) {
        if (ses == null || app == null) return;
        state = next;
        int res;
        switch (next) {
            case SPEAKING:
                res = R.string.live_status_speaking;
                break;
            case THINKING:
                res = R.string.live_status_thinking;
                break;
            case WORKING:
                res = R.string.live_status_working;
                break;
            case MUTED:
                res = R.string.oc_live_muted;
                break;
            default:
                res = R.string.live_status_listening;
                break;
        }
        statusLabel = app.getString(res);
        CodexLive.notifyExternalStatus(statusLabel);
        for (CallListener l : new ArrayList<>(callListeners)) {
            try {
                l.onState(next, statusLabel);
            } catch (Exception ignored) {
            }
        }
    }

    private static void notifyLevel(float level) {
        CodexLive.notifyExternalLevel(level);
        for (CallListener l : new ArrayList<>(callListeners)) {
            try {
                l.onLevel(level);
            } catch (Exception ignored) {
            }
        }
    }

    private static void notifyLine(String text, boolean fromUser) {
        lastTranscript = text == null ? "" : text;
        CodexLive.notifyExternalLine(lastTranscript);
        for (CallListener l : new ArrayList<>(callListeners)) {
            try {
                l.onTranscript(lastTranscript, fromUser);
            } catch (Exception ignored) {
            }
        }
    }

    // --------------------------------------------------------- Speech Recognition Loop

    private static void scheduleListen(long delayMs) {
        final int tok = ++listenToken;
        main.postDelayed(() -> {
            if (ses == null || tok != listenToken || muted || OpenCodeSpeech.active() || ses.running) return;
            startListeningNow(tok);
        }, delayMs);
    }

    private static final Runnable partialEndpointCheck = new Runnable() {
        @Override
        public void run() {
            if (ses == null || !recognizerActive || recognizer == null || latestPartial.isEmpty()) return;
            long silentMs = SystemClock.elapsedRealtime() - lastLoudRmsAt;
            if (silentMs >= 360L) {
                try {
                    recognizer.stopListening();
                } catch (Exception ignored) {
                }
            } else {
                main.postDelayed(this, Math.max(90L, 380L - silentMs));
            }
        }
    };

    private static void startListeningNow(final int tok) {
        if (ses == null || app == null || muted || OpenCodeSpeech.active()) return;
        stopRecognizer();
        latestPartial = "";
        lastLoudRmsAt = SystemClock.elapsedRealtime();
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(app);
            recognizerActive = true;
            setState(State.LISTENING);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                    if (ses != null && tok == listenToken) setState(State.LISTENING);
                }

                @Override
                public void onBeginningOfSpeech() {
                    lastActivityElapsed = SystemClock.elapsedRealtime();
                    lastLoudRmsAt = SystemActivityClock();
                    // Pre-open Neural TTS TLS WebSocket & warm OpenCode server while the user is speaking!
                    OpenCodeSpeech.prewarm();
                    if (app != null && ses != null) OpenCodeDaemon.ensureWarm(app, ses);
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                    if (ses != null && tok == listenToken && state == State.LISTENING) {
                        if (rmsdB > 2.2f) lastLoudRmsAt = SystemClock.elapsedRealtime();
                        float lvl = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
                        notifyLevel(lvl);
                    }
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                    main.removeCallbacks(partialEndpointCheck);
                    notifyLevel(0f);
                }

                @Override
                public void onError(int error) {
                    main.removeCallbacks(partialEndpointCheck);
                    recognizerActive = false;
                    notifyLevel(0f);
                    if (ses == null || tok != listenToken || muted || OpenCodeSpeech.active()) return;
                    String fallbackWords = latestPartial == null ? "" : latestPartial.trim();
                    latestPartial = "";
                    if (!fallbackWords.isEmpty()
                            && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                        handleUserUtterance(fallbackWords);
                        return;
                    }
                    // Normal silence or no-match during continuous call: seamlessly re-arm microphone!
                    long retryDelay = (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) ? 700 : 220;
                    scheduleListen(retryDelay);
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                    if (ses == null || tok != listenToken) return;
                    String t = bestResult(partialResults);
                    if (t != null && !t.trim().isEmpty()) {
                        String trimmed = t.trim();
                        lastActivityElapsed = SystemClock.elapsedRealtime();
                        if (!trimmed.equals(latestPartial)) {
                            latestPartial = trimmed;
                            lastLoudRmsAt = SystemClock.elapsedRealtime();
                            notifyLine(trimmed, true);
                        }
                        main.removeCallbacks(partialEndpointCheck);
                        main.postDelayed(partialEndpointCheck, 520L);
                    }
                }

                @Override
                public void onResults(Bundle results) {
                    main.removeCallbacks(partialEndpointCheck);
                    recognizerActive = false;
                    notifyLevel(0f);
                    if (ses == null || tok != listenToken) return;
                    String t = bestResult(results);
                    if ((t == null || t.trim().isEmpty()) && !latestPartial.isEmpty()) {
                        t = latestPartial;
                    }
                    latestPartial = "";
                    if (t != null && !t.trim().isEmpty()) {
                        handleUserUtterance(t.trim());
                    } else if (!muted && !OpenCodeSpeech.active() && !ses.running) {
                        scheduleListen(140);
                    }
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });

            Intent in = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            in.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            in.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            in.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            in.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 540L);
            in.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 400L);
            in.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 200L);
            String lang = Prefs.voiceLang(app);
            if (lang != null && !lang.isEmpty()) {
                in.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                in.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
            }
            recognizer.startListening(in);
        } catch (Exception e) {
            recognizerActive = false;
            scheduleListen(800);
        }
    }

    private static long SystemActivityClock() {
        return SystemClock.elapsedRealtime();
    }

    private static void stopRecognizer() {
        main.removeCallbacks(partialEndpointCheck);
        recognizerActive = false;
        SpeechRecognizer r = recognizer;
        recognizer = null;
        if (r != null) {
            try {
                r.cancel();
            } catch (Exception ignored) {
            }
            try {
                r.destroy();
            } catch (Exception ignored) {
            }
        }
    }

    private static String bestResult(Bundle b) {
        if (b == null) return null;
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (list == null || list.isEmpty()) ? null : list.get(0);
    }

    // --------------------------------------------------------- Turn-Taking with OpenCode

    private static final Pattern YES_PAT = Pattern.compile(
            "(?:^| )(?:yes|yeah|yep|sure|ok|okay|approve|confirm|go ahead|نعم|ايوه|أيوه|ايوة|أيوة|اه|آه|تمام|موافق|نفذ|ابعت)(?: |$)");
    private static final Pattern NO_PAT = Pattern.compile(
            "(?:^| )(?:no|nope|cancel|deny|stop|لا|لأ|لاأ|الغي|إلغاء|بلاش|ارفض|توقف)(?: |$)");

    private static void handleUserUtterance(String words) {
        if (ses == null || app == null || words.isEmpty()) return;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        lastThinking = "";
        for (CallListener l : new ArrayList<>(callListeners)) l.onThinking("");
        notifyLine(words, true);

        if (tryAnswerPendingCard(ses, words)) {
            return;
        }

        awaitingAgent = true;
        liveStreamFedThisTurn = false;
        OpenCodeSpeech.resetLiveStream();
        OpenCodeSpeech.prewarm();
        setState(State.THINKING);
        String err = ChatHub.get(app).send(ses, words);
        if (err != null) {
            awaitingAgent = false;
            ChatHub.get(app).note(ses, Bubble.Kind.ERROR, err);
            speakInCall(err);
        }
    }

    private static boolean tryAnswerPendingCard(Sessions.Session s, String words) {
        MhService svc = MhService.get();
        Bubble b = svc == null ? null : svc.bubble();
        if (b == null || b.pendingChat() != s) return false;
        String w = " " + words.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}؟،]+", " ")
                .replaceAll("\\s+", " ").trim() + " ";
        int count = w.trim().isEmpty() ? 0 : w.trim().split(" ").length;
        List<String> options = b.pendingOptions();
        if (options != null) {
            for (String opt : options) {
                String cleanOpt = opt.toLowerCase(Locale.ROOT).trim();
                if (!cleanOpt.isEmpty() && w.contains(" " + cleanOpt + " ")) {
                    b.pickFromApp(opt);
                    return true;
                }
            }
            if (count >= 2) {
                b.changeFromApp(words);
                return true;
            }
            return false;
        }
        boolean yes = YES_PAT.matcher(w).find();
        boolean no = NO_PAT.matcher(w).find();
        if (yes != no && count <= 4) {
            b.answerFromApp(yes);
            return true;
        }
        if (count >= 4) {
            b.changeFromApp(words);
            return true;
        }
        return false;
    }

    // --------------------------------------------------------- Agent -> Voice Call

    private static final OpenCodeSpeech.Fallback liveFallback = fallbackText -> {
        if (app == null) return;
        Prefs.setSpeechEngine(app, "phone");
        Voice.speak(app, fallbackText, () -> {
            Prefs.setSpeechEngine(app, "opencode");
            if (ses != null && !ses.running && !muted) scheduleListen(180);
        });
    };

    private static final Runnable liveDone = () -> {
        if (ses != null && !ses.running && !muted) {
            scheduleListen(140);
        } else {
            refreshStatus();
        }
    };

    private static String cleanForSpeech(String text) {
        if (text == null || app == null) return "";
        String noThink = text.replaceAll("(?s)<think>[\\s\\S]*?</think>", "")
                .replaceAll("(?s)<think>[\\s\\S]*$", "").trim();
        if (noThink.isEmpty()) return "";
        String code = " " + java.util.regex.Matcher.quoteReplacement(app.getString(R.string.voice_code_omitted)) + " ";
        String link = java.util.regex.Matcher.quoteReplacement(app.getString(R.string.voice_link));
        String clean = noThink.replaceAll("```[\\s\\S]*?```", code)
                .replaceAll("```[\\s\\S]*$", code)
                .replaceAll("[*_`#>|]", "")
                .replaceAll("\\[(.*?)\\]\\(.*?\\)", "$1")
                .replaceAll("https?://\\S+", link)
                .trim();
        return clean.length() > 1600 ? clean.substring(0, 1600) : clean;
    }

    private static void setVoiceCallFlag(Context c, boolean active) {
        try {
            java.io.File f = new java.io.File(Linux.root(c), "root/.mhagent/voice-call-on");
            if (active) {
                f.getParentFile().mkdirs();
                if (!f.exists()) new java.io.FileOutputStream(f).close();
            } else if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Exception ignored) {
        }
    }

    static void agentSaid(Sessions.Session s, String text) {
        if (!on(s) || text == null || text.trim().isEmpty()) return;
        awaitingAgent = false;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        String cleanShown = text.replaceAll("(?s)<think>[\\s\\S]*?</think>", "")
                .replaceAll("(?s)<think>[\\s\\S]*$", "").trim();
        if (cleanShown.isEmpty()) return;
        notifyLine(cleanShown, false);
        String cleanSpeech = cleanForSpeech(cleanShown);
        if (cleanSpeech.isEmpty()) return;
        stopRecognizer();
        if (liveStreamFedThisTurn) {
            liveStreamFedThisTurn = false;
            OpenCodeSpeech.feedLiveStream(app, cleanSpeech, true, liveFallback, liveDone);
        } else {
            speakInCall(cleanShown);
        }
    }

    static void agentWaiting(Sessions.Session s, String what, JSONObject input) {
        if (!on(s)) return;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        JSONArray opts = input == null ? null : input.optJSONArray("options");
        boolean ar = Locale.getDefault().getLanguage().startsWith("ar");
        String msg;
        if (opts != null && opts.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < opts.length(); i++) sb.append(i == 0 ? "" : " ، ").append(opts.optString(i));
            msg = ar ? ("عندي سؤال لك: " + input.optString("question") + ". الاختيارات هي: " + sb)
                    : ("Question: " + input.optString("question") + ". Choices: " + sb);
        } else if (input != null && input.has("summary")) {
            msg = ar ? ("أحتاج موافقتك على: " + input.optString("summary") + ". قل نعم أو لا.")
                    : ("I need your approval for: " + input.optString("summary") + ". Say yes or no.");
        } else {
            msg = what;
        }
        notifyLine(msg, false);
        speakInCall(msg);
    }

    static void agentDone(Sessions.Session s, String outcome, boolean said) {
        if (!on(s)) return;
        awaitingAgent = false;
        lastActivityElapsed = SystemClock.elapsedRealtime();
        if (liveStreamFedThisTurn) {
            liveStreamFedThisTurn = false;
            OpenCodeSpeech.feedLiveStream(app, cleanForSpeech(lastTranscript), true, liveFallback, liveDone);
            return;
        }
        if (!OpenCodeSpeech.active()) {
            if ("failed".equals(outcome)) {
                boolean ar = Locale.getDefault().getLanguage().startsWith("ar");
                speakInCall(ar ? "حدث خطأ أثناء التنفيذ، يمكنك المحاولة مرة أخرى." : "Something went wrong, try asking again.");
            } else if (!muted) {
                scheduleListen(140);
            } else {
                refreshStatus();
            }
        }
    }

    private static void speakInCall(String text) {
        if (ses == null || app == null) return;
        stopRecognizer();
        setState(State.SPEAKING);
        String code = " " + java.util.regex.Matcher.quoteReplacement(app.getString(R.string.voice_code_omitted)) + " ";
        String link = java.util.regex.Matcher.quoteReplacement(app.getString(R.string.voice_link));
        String clean = text.replaceAll("```[\\s\\S]*?```", code)
                .replaceAll("[*_`#>|]", "")
                .replaceAll("\\[(.*?)\\]\\(.*?\\)", "$1")
                .replaceAll("https?://\\S+", link)
                .trim();
        if (clean.length() > 1600) clean = clean.substring(0, 1600);
        OpenCodeSpeech.speak(app, clean, fallbackText -> {
            Prefs.setSpeechEngine(app, "phone");
            Voice.speak(app, fallbackText, () -> {
                Prefs.setSpeechEngine(app, "opencode");
                if (ses != null && !ses.running && !muted) scheduleListen(300);
            });
        }, () -> {
            if (ses != null && !ses.running && !muted) {
                scheduleListen(260);
            } else {
                refreshStatus();
            }
        });
    }

    private static void postNotification() {
        if (app == null || ses == null) return;
        ControlIndicator.channel(app);
        PendingIntent open = PendingIntent.getActivity(app, NOTIFICATION_ID,
                new Intent(app, LiveCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getBroadcast(app, NOTIFICATION_ID,
                new Intent(app, HiddenNotice.class).setAction(CodexLive.ACTION_END),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(app, ControlIndicator.CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(app.getString(R.string.live_notification_title, ses.brainName()))
                .setContentText(ses.label())
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, app.getString(R.string.live_end), stop).build())
                .setOngoing(true)
                .setUsesChronometer(true)
                .setWhen(System.currentTimeMillis())
                .build();
        try {
            app.getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, n);
        } catch (SecurityException ignored) {
        }
    }
}
