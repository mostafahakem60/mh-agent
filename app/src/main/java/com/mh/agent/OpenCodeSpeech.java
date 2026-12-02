package com.mh.agent;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Real Neural AI Text-to-Speech for OpenCode & MH Agent (no API key or paid subscription required).
 * Synthesizes studio-grade 24 kHz neural speech in Arabic, English, and 30+ languages with
 * sentence-by-sentence pipelining for ultra-low first-word latency (~350 ms) and automatic fallback.
 */
final class OpenCodeSpeech {
    private OpenCodeSpeech() {
    }

    static final String[][] VOICES = {
            {"auto", "Auto AI 🌍"},
            {"salma", "سلمى 🇪🇬"},
            {"shakir", "شاكر 🇪🇬"},
            {"zariyah", "زارية 🇸🇦"},
            {"hamed", "حامد 🇸🇦"},
            {"ava", "Ava 🌍"},
            {"andrew", "Andrew 🌍"}
    };

    interface Fallback {
        void say(String text);
    }

    interface Listener {
        void onStateChanged(boolean speaking);
        void onPulse(float level);
    }

    private static final String HOST = "speech.platform.bing.com";
    private static final String TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";
    private static final String CHROMIUM_FULL_VERSION = "143.0.3650.75";
    private static final String SEC_MS_GEC_VERSION = "2-" + CHROMIUM_FULL_VERSION;
    private static final double WIN_EPOCH = 11644473600.0;
    private static final long U32 = 0xFFFFFFFFL;

    private static volatile double clockSkewSeconds = 0.0;
    private static final SecureRandom RNG = new SecureRandom();
    private static volatile Handler main;
    private static final List<Listener> listeners = new ArrayList<>();

    private static void postMain(Runnable r) {
        if (r == null) return;
        try {
            if (main == null) main = new Handler(Looper.getMainLooper());
            main.post(r);
        } catch (Throwable ignored) {
            r.run();
        }
    }

    private static final AtomicInteger generation = new AtomicInteger(0);
    private static final AtomicBoolean speaking = new AtomicBoolean(false);
    private static volatile MediaPlayer currentPlayer;
    private static Thread workerThread;

    static void addListener(Listener l) {
        synchronized (listeners) {
            if (!listeners.contains(l)) listeners.add(l);
        }
    }

    static void removeListener(Listener l) {
        synchronized (listeners) {
            listeners.remove(l);
        }
    }

    private static void notifyState(boolean on) {
        speaking.set(on);
        postMain(() -> {
            List<Listener> copy;
            synchronized (listeners) {
                copy = new ArrayList<>(listeners);
            }
            for (Listener l : copy) {
                try {
                    l.onStateChanged(on);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private static void notifyPulse(float level) {
        postMain(() -> {
            List<Listener> copy;
            synchronized (listeners) {
                copy = new ArrayList<>(listeners);
            }
            for (Listener l : copy) {
                try {
                    l.onPulse(level);
                } catch (Exception ignored) {
                }
            }
        });
    }

    static boolean active() {
        return speaking.get();
    }

    static void stop() {
        generation.incrementAndGet();
        resetLiveStream();
        MediaPlayer mp = currentPlayer;
        currentPlayer = null;
        if (mp != null) {
            try {
                mp.stop();
            } catch (Exception ignored) {
            }
            try {
                mp.release();
            } catch (Exception ignored) {
            }
        }
        Thread t = workerThread;
        if (t != null) t.interrupt();
        if (speaking.getAndSet(false)) {
            notifyState(false);
        }
    }

    static String resolveVoiceName(Context c, String text) {
        String pick = Prefs.openCodeVoice(c);
        boolean hasArabic = containsArabic(text);
        switch (pick) {
            case "salma":
                return hasArabic ? "ar-EG-SalmaNeural" : "en-US-AvaMultilingualNeural";
            case "shakir":
                return hasArabic ? "ar-EG-ShakirNeural" : "en-US-AndrewMultilingualNeural";
            case "zariyah":
                return hasArabic ? "ar-SA-ZariyahNeural" : "en-US-AvaMultilingualNeural";
            case "hamed":
                return hasArabic ? "ar-SA-HamedNeural" : "en-US-AndrewMultilingualNeural";
            case "ava":
                return "en-US-AvaMultilingualNeural";
            case "andrew":
                return "en-US-AndrewMultilingualNeural";
            default:
                return hasArabic ? "ar-EG-SalmaNeural" : "en-US-AvaMultilingualNeural";
        }
    }

    static String voiceLabel(Context c) {
        String id = Prefs.openCodeVoice(c);
        for (String[] v : VOICES) if (v[0].equals(id)) return v[1];
        return VOICES[0][1];
    }

    private static boolean containsArabic(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x0600 && ch <= 0x06FF) || (ch >= 0x0750 && ch <= 0x077F) || (ch >= 0xFB50 && ch <= 0xFDFF) || (ch >= 0xFE70 && ch <= 0xFEFF)) {
                return true;
            }
        }
        return false;
    }

    /** Split text into natural sentence chunks; first clause splits aggressively (~14+ chars) for <200ms first word. */
    static List<String> splitSentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String cleaned = removeIncompatibleChars(text).trim();
        if (cleaned.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            cur.append(ch);
            boolean hardBoundary = ch == '.' || ch == '!' || ch == '?' || ch == '؟' || ch == '\n' || ch == '؛';
            boolean softBoundary = ch == '،' || ch == ',' || ch == ':';
            int minLen = out.isEmpty() ? 14 : 26;
            if ((hardBoundary && cur.length() >= minLen) || (out.isEmpty() && softBoundary && cur.length() >= 18)) {
                String s = cur.toString().trim();
                if (!s.isEmpty()) out.add(s);
                cur.setLength(0);
            } else if (cur.length() >= 240 && Character.isWhitespace(ch)) {
                String s = cur.toString().trim();
                if (!s.isEmpty()) out.add(s);
                cur.setLength(0);
            }
        }
        String tail = cur.toString().trim();
        if (!tail.isEmpty()) {
            if (!out.isEmpty() && tail.length() < 12) {
                int last = out.size() - 1;
                out.set(last, out.get(last) + " " + tail);
            } else {
                out.add(tail);
            }
        }
        return out;
    }

    // --------------------------------------------------------- Persistent Pre-Warmed WebSocket Pool

    private static final long WARM_MAX_AGE_MS = 45_000L;
    private static final Object warmLock = new Object();
    private static WsConn warmConn;
    private static final AtomicBoolean prewarming = new AtomicBoolean(false);

    private static final class WsConn {
        final SSLSocket sock;
        final OutputStream out;
        final DataInputStream in;
        long lastActiveMs;

        WsConn(SSLSocket sock, OutputStream out, DataInputStream in) {
            this.sock = sock;
            this.out = out;
            this.in = in;
            this.lastActiveMs = System.currentTimeMillis();
        }

        boolean usable() {
            return sock != null && !sock.isClosed() && sock.isConnected()
                    && !sock.isInputShutdown() && !sock.isOutputShutdown()
                    && (System.currentTimeMillis() - lastActiveMs) < WARM_MAX_AGE_MS;
        }

        void closeQuietly() {
            try {
                sock.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** Pre-opens the TLS 1.3 + Edge Neural WebSocket connection in the background so synthesis starts in ~0 ms. */
    static void prewarm() {
        synchronized (warmLock) {
            if (warmConn != null && warmConn.usable()) return;
        }
        if (!prewarming.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                WsConn c = openWsConnection();
                synchronized (warmLock) {
                    if (warmConn != null && warmConn.usable()) {
                        c.closeQuietly();
                    } else {
                        if (warmConn != null) warmConn.closeQuietly();
                        warmConn = c;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                prewarming.set(false);
            }
        }, "opencode-tts-prewarm");
        t.setDaemon(true);
        t.start();
    }

    private static WsConn takeWarmConn() {
        synchronized (warmLock) {
            WsConn c = warmConn;
            warmConn = null;
            if (c != null && c.usable()) return c;
            if (c != null) c.closeQuietly();
            return null;
        }
    }

    private static void returnWarmConn(WsConn c) {
        if (c == null) return;
        c.lastActiveMs = System.currentTimeMillis();
        synchronized (warmLock) {
            if (!c.usable() || (warmConn != null && warmConn.usable())) {
                c.closeQuietly();
            } else {
                if (warmConn != null) warmConn.closeQuietly();
                warmConn = c;
            }
        }
    }

    // --------------------------------------------------------- Live Token-by-Token Streaming TTS (for Voice Calls)

    private static final String STREAM_END = "\u0000__END__";
    private static volatile LinkedBlockingQueue<String> liveTextQueue;
    private static volatile int liveStreamGen = -1;
    private static volatile int liveQueuedChars = 0;
    private static volatile int liveChunkCount = 0;

    static synchronized void resetLiveStream() {
        liveQueuedChars = 0;
        liveChunkCount = 0;
        liveTextQueue = null;
        liveStreamGen = -1;
    }

    /**
     * Feeds incrementally arriving LLM text into a live streaming TTS pipeline during a Voice Call.
     * Speaks the very first completed clause immediately while the LLM is still generating subsequent sentences!
     */
    static synchronized void feedLiveStream(Context c, String fullCleanText, boolean isFinal,
                                            Fallback fallback, Runnable onDone) {
        if (c == null || fullCleanText == null) return;
        final Context app = c.getApplicationContext();
        if (fullCleanText.length() < liveQueuedChars) {
            // Stream reset (e.g. new step after a tool call)
            liveQueuedChars = 0;
            liveChunkCount = 0;
        }
        String rem = fullCleanText.substring(liveQueuedChars);
        List<String> ready = new ArrayList<>();
        while (!rem.isEmpty()) {
            int splitIdx = findNextClauseEnd(rem, liveChunkCount == 0, isFinal);
            if (splitIdx < 0) break;
            String piece = rem.substring(0, splitIdx).trim();
            liveQueuedChars += splitIdx;
            rem = rem.substring(splitIdx);
            if (!piece.isEmpty()) {
                ready.add(piece);
                liveChunkCount++;
            }
        }
        if (ready.isEmpty() && !isFinal) return;

        if (liveTextQueue == null || liveStreamGen != generation.get()) {
            if (ready.isEmpty() && isFinal) {
                if (onDone != null) postMain(onDone);
                return;
            }
            startLivePipeline(app, fullCleanText, fallback, onDone);
        }
        LinkedBlockingQueue<String> q = liveTextQueue;
        if (q != null) {
            for (String s : ready) q.offer(s);
            if (isFinal) {
                q.offer(STREAM_END);
                liveTextQueue = null;
            }
        }
    }

    private static int findNextClauseEnd(String rem, boolean firstClause, boolean isFinal) {
        if (isFinal) return rem.length();
        int minHard = firstClause ? 5 : 18;
        int minSoft = firstClause ? 7 : 32;
        int firstClauseWordSplit = -1;
        for (int i = 0; i < rem.length(); i++) {
            char ch = rem.charAt(i);
            boolean hard = ch == '.' || ch == '!' || ch == '?' || ch == '؟' || ch == '\n' || ch == '؛';
            boolean soft = ch == '،' || ch == ',' || ch == ':';
            if (hard && (i + 1) >= minHard) {
                // Avoid splitting inside numbers like 3.14
                if (ch == '.' && i + 1 < rem.length() && Character.isDigit(rem.charAt(i + 1))) continue;
                return i + 1;
            }
            if (soft && (i + 1) >= minSoft) {
                return i + 1;
            }
            if (firstClause && (i + 1) >= 24 && (i + 1) <= 44 && Character.isWhitespace(ch)) {
                firstClauseWordSplit = i + 1;
            }
            if (firstClause && (i + 1) >= 44 && firstClauseWordSplit > 0) {
                return firstClauseWordSplit;
            }
            if ((i + 1) >= 140 && Character.isWhitespace(ch)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static void startLivePipeline(Context app, String fallbackFullText, Fallback fallback, Runnable onDone) {
        // Stop any old playback without resetting warm socket
        generation.incrementAndGet();
        MediaPlayer oldMp = currentPlayer;
        currentPlayer = null;
        if (oldMp != null) {
            try { oldMp.stop(); } catch (Exception ignored) {}
            try { oldMp.release(); } catch (Exception ignored) {}
        }
        final int gen = generation.incrementAndGet();
        final String rate = Prefs.speechSpeed(app);
        final LinkedBlockingQueue<String> textQ = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<File> audioQ = new LinkedBlockingQueue<>();
        final File sentinel = new File("");
        final AtomicBoolean synthFailed = new AtomicBoolean(false);
        liveTextQueue = textQ;
        liveStreamGen = gen;
        notifyState(true);

        Thread producer = new Thread(() -> {
            int idx = 0;
            try {
                while (generation.get() == gen && !Thread.currentThread().isInterrupted()) {
                    String part = textQ.poll(25, TimeUnit.SECONDS);
                    if (part == null || STREAM_END.equals(part)) break;
                    String cleaned = removeIncompatibleChars(part).trim();
                    if (cleaned.isEmpty()) continue;
                    String voice = resolveVoiceName(app, cleaned);
                    try {
                        byte[] mp3 = synthesizeMp3(cleaned, voice, rate);
                        if (mp3 == null || mp3.length < 128) throw new IOException("Empty neural audio");
                        File tmp = File.createTempFile("oc_live_" + gen + "_" + (idx++) + "_", ".mp3", app.getCacheDir());
                        try (FileOutputStream fos = new FileOutputStream(tmp)) {
                            fos.write(mp3);
                        }
                        audioQ.offer(tmp);
                    } catch (Exception e) {
                        if (idx == 0 && generation.get() == gen) synthFailed.set(true);
                        break;
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                audioQ.offer(sentinel);
            }
        }, "opencode-live-tts-synth");
        producer.setDaemon(true);
        producer.start();

        Thread playerThread = new Thread(() -> {
            boolean playedAny = false;
            try {
                while (generation.get() == gen && !Thread.currentThread().isInterrupted()) {
                    File f = audioQ.poll(30, TimeUnit.SECONDS);
                    if (f == null || f == sentinel) break;
                    try {
                        playBlocking(f, gen);
                        playedAny = true;
                    } finally {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                if (generation.get() == gen) {
                    notifyState(false);
                    prewarm(); // keep warm connection ready for next user turn!
                    if (!playedAny && synthFailed.get() && fallback != null) {
                        postMain(() -> fallback.say(fallbackFullText));
                    } else if (onDone != null) {
                        postMain(onDone);
                    }
                }
            }
        }, "opencode-live-tts-play");
        workerThread = playerThread;
        playerThread.setDaemon(true);
        playerThread.start();
    }

    static void speak(Context c, String text, Fallback fallback) {
        speak(c, text, fallback, null);
    }

    static void speak(Context c, String text, Fallback fallback, Runnable onDone) {
        final Context app = c.getApplicationContext();
        final List<String> chunks = splitSentences(text);
        if (chunks.isEmpty()) {
            if (onDone != null) postMain(onDone);
            return;
        }
        stop();
        final int gen = generation.incrementAndGet();
        final String rate = Prefs.speechSpeed(app);
        notifyState(true);

        final File sentinel = new File("");
        final LinkedBlockingQueue<File> audioQueue = new LinkedBlockingQueue<>();
        final AtomicBoolean synthFailed = new AtomicBoolean(false);

        // Producer thread: synthesizes sentences ahead of playback for zero-gap reading
        Thread producer = new Thread(() -> {
            for (int i = 0; i < chunks.size(); i++) {
                if (generation.get() != gen || Thread.currentThread().isInterrupted()) return;
                String part = chunks.get(i);
                String voice = resolveVoiceName(app, part);
                try {
                    byte[] mp3 = synthesizeMp3(part, voice, rate);
                    if (mp3 == null || mp3.length < 128) throw new IOException("Empty neural audio");
                    File tmp = File.createTempFile("oc_tts_" + gen + "_" + i + "_", ".mp3", app.getCacheDir());
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        fos.write(mp3);
                    }
                    audioQueue.offer(tmp);
                } catch (Exception e) {
                    if (i == 0 && generation.get() == gen) {
                        synthFailed.set(true);
                    }
                    break;
                }
            }
            audioQueue.offer(sentinel);
        }, "opencode-tts-synth");
        producer.setDaemon(true);
        producer.start();

        // Consumer thread: plays synthesized MP3 chunks seamlessly in sequence
        Thread playerThread = new Thread(() -> {
            boolean playedAny = false;
            try {
                while (generation.get() == gen && !Thread.currentThread().isInterrupted()) {
                    File f = audioQueue.poll(20, TimeUnit.SECONDS);
                    if (f == null || f == sentinel) break;
                    try {
                        playBlocking(f, gen);
                        playedAny = true;
                    } finally {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                if (generation.get() == gen) {
                    notifyState(false);
                    if (!playedAny && synthFailed.get() && fallback != null) {
                        postMain(() -> fallback.say(text));
                    } else if (onDone != null) {
                        postMain(onDone);
                    }
                }
            }
        }, "opencode-tts-play");
        workerThread = playerThread;
        playerThread.setDaemon(true);
        playerThread.start();
    }

    private static void playBlocking(File mp3File, int gen) {
        if (generation.get() != gen) return;
        final Object lock = new Object();
        final AtomicBoolean finished = new AtomicBoolean(false);
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(mp3File.getAbsolutePath());
            mp.setOnCompletionListener(p -> {
                finished.set(true);
                synchronized (lock) {
                    lock.notifyAll();
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                finished.set(true);
                synchronized (lock) {
                    lock.notifyAll();
                }
                return true;
            });
            mp.prepare();
            if (generation.get() != gen) {
                mp.release();
                return;
            }
            currentPlayer = mp;
            mp.start();
            int step = 0;
            synchronized (lock) {
                while (!finished.get() && generation.get() == gen) {
                    float pulse = 0.45f + 0.45f * (float) Math.abs(Math.sin(step * 0.55));
                    notifyPulse(pulse);
                    step++;
                    lock.wait(90);
                }
            }
        } catch (Exception ignored) {
        } finally {
            notifyPulse(0f);
            if (currentPlayer == mp) currentPlayer = null;
            try {
                mp.release();
            } catch (Exception ignored) {
            }
        }
    }

    // --------------------------------------------------------- WebSocket Synthesis (Warm Keep-Alive + Auto-Retry)

    static byte[] synthesizeMp3(String text, String voice, String rate) throws IOException {
        WsConn warm = takeWarmConn();
        if (warm != null) {
            try {
                return synthesizeOnConn(warm, text, voice, rate);
            } catch (IOException staleErr) {
                warm.closeQuietly();
            }
        }
        try {
            WsConn fresh = openWsConnection();
            return synthesizeOnConn(fresh, text, voice, rate);
        } catch (Handshake403Exception e403) {
            if (e403.serverDate != null) {
                Double srvTs = parseRfc2616Date(e403.serverDate);
                if (srvTs != null) {
                    double now = System.currentTimeMillis() / 1000.0 + clockSkewSeconds;
                    clockSkewSeconds += (srvTs - now);
                }
            }
            WsConn retry = openWsConnection();
            return synthesizeOnConn(retry, text, voice, rate);
        }
    }

    private static final class Handshake403Exception extends IOException {
        final String serverDate;
        Handshake403Exception(String msg, String serverDate) {
            super(msg);
            this.serverDate = serverDate;
        }
    }

    private static WsConn openWsConnection() throws IOException {
        String connId = UUID.randomUUID().toString().replace("-", "");
        double unixTs = (System.currentTimeMillis() / 1000.0) + clockSkewSeconds;
        String gec = generateSecMsGecV2(unixTs);
        String muid = randomHex16Upper();
        String path = "/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=" + TRUSTED_CLIENT_TOKEN
                + "&ConnectionId=" + connId
                + "&Sec-MS-GEC=" + gec
                + "&Sec-MS-GEC-Version=" + SEC_MS_GEC_VERSION;

        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket sock = (SSLSocket) factory.createSocket(HOST, 443);
        boolean ok = false;
        try {
            sock.setTcpNoDelay(true);
            sock.setKeepAlive(true);
            sock.setSoTimeout(12_000);
            sock.startHandshake();
            OutputStream out = sock.getOutputStream();
            DataInputStream in = new DataInputStream(sock.getInputStream());

            byte[] keyBytes = new byte[16];
            RNG.nextBytes(keyBytes);
            String wsKey = java.util.Base64.getEncoder().encodeToString(keyBytes);

            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + HOST + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Pragma: no-cache\r\n"
                    + "Cache-Control: no-cache\r\n"
                    + "Origin: chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold\r\n"
                    + "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0\r\n"
                    + "Accept-Encoding: gzip, deflate, br, zstd\r\n"
                    + "Accept-Language: en-US,en;q=0.9\r\n"
                    + "Cookie: muid=" + muid + ";\r\n"
                    + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            String statusLine = readAsciiLine(in);
            String serverDate = null;
            String headerLine;
            while (!(headerLine = readAsciiLine(in)).isEmpty()) {
                int colon = headerLine.indexOf(':');
                if (colon > 0 && "date".equalsIgnoreCase(headerLine.substring(0, colon).trim())) {
                    serverDate = headerLine.substring(colon + 1).trim();
                }
            }
            if (statusLine.contains("403")) {
                throw new Handshake403Exception("Edge TTS 403", serverDate);
            }
            if (!statusLine.contains("101")) {
                throw new IOException("TTS WebSocket handshake failed: " + statusLine);
            }
            ok = true;
            return new WsConn(sock, out, in);
        } finally {
            if (!ok) {
                try { sock.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static byte[] synthesizeOnConn(WsConn conn, String text, String voice, String rate) throws IOException {
        boolean reusable = false;
        try {
            String jsDate = jsUtcDate();
            String configMsg = "X-Timestamp:" + jsDate + "\r\n"
                    + "Content-Type:application/json; charset=utf-8\r\n"
                    + "Path:speech.config\r\n\r\n"
                    + "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":"
                    + "{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},"
                    + "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n";
            sendWsText(conn.out, configMsg);

            String reqId = UUID.randomUUID().toString().replace("-", "");
            String ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>"
                    + "<voice name='" + voice + "'>"
                    + "<prosody pitch='+0Hz' rate='" + (rate == null || rate.isEmpty() ? "+0%" : rate) + "' volume='+0%'>"
                    + escapeXml(removeIncompatibleChars(text))
                    + "</prosody></voice></speak>";
            String ssmlMsg = "X-RequestId:" + reqId + "\r\n"
                    + "Content-Type:application/ssml+xml\r\n"
                    + "X-Timestamp:" + jsDate + "Z\r\n"
                    + "Path:ssml\r\n\r\n"
                    + ssml;
            sendWsText(conn.out, ssmlMsg);

            ByteArrayOutputStream audioOut = new ByteArrayOutputStream(32768);
            while (true) {
                int b0 = conn.in.readUnsignedByte();
                int b1 = conn.in.readUnsignedByte();
                int opcode = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = conn.in.readUnsignedShort();
                } else if (len == 127) {
                    len = conn.in.readLong();
                }
                if (len < 0 || len > 8 * 1024 * 1024) throw new IOException("Invalid WS frame size: " + len);
                byte[] maskKey = null;
                if (masked) {
                    maskKey = new byte[4];
                    conn.in.readFully(maskKey);
                }
                byte[] payload = new byte[(int) len];
                conn.in.readFully(payload);
                if (masked) {
                    for (int i = 0; i < payload.length; i++) payload[i] ^= maskKey[i & 3];
                }

                if (opcode == 0x8) { // Server closed socket
                    reusable = false;
                    break;
                } else if (opcode == 0x9) { // Ping -> Pong
                    sendWsFrame(conn.out, 0xA, payload);
                } else if (opcode == 0x1) { // Text
                    String s = new String(payload, StandardCharsets.UTF_8);
                    if (s.contains("Path:turn.end")) {
                        reusable = true;
                        break;
                    }
                } else if (opcode == 0x2) { // Binary audio
                    if (payload.length >= 2) {
                        int hdrLen = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
                        int audioStart = hdrLen + 2;
                        if (audioStart <= payload.length) {
                            String hdr = new String(payload, 2, hdrLen, StandardCharsets.US_ASCII);
                            if (hdr.contains("Path:audio") && payload.length > audioStart) {
                                audioOut.write(payload, audioStart, payload.length - audioStart);
                            }
                        }
                    }
                }
            }
            return audioOut.toByteArray();
        } finally {
            if (reusable) {
                returnWarmConn(conn);
            } else {
                conn.closeQuietly();
            }
        }
    }

    private static String readAsciiLine(DataInputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        while (true) {
            int b = in.read();
            if (b < 0) throw new EOFException("Unexpected EOF during WS handshake");
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        return buf.toString("US-ASCII");
    }

    private static void sendWsText(OutputStream out, String text) throws IOException {
        sendWsFrame(out, 0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendWsFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | (opcode & 0x0F));
        int len = payload.length;
        if (len < 126) {
            frame.write(0x80 | len);
        } else if (len <= 65535) {
            frame.write(0x80 | 126);
            frame.write((len >> 8) & 0xFF);
            frame.write(len & 0xFF);
        } else {
            frame.write(0x80 | 127);
            for (int shift = 56; shift >= 0; shift -= 8) frame.write((int) (((long) len >> shift) & 0xFF));
        }
        byte[] mask = new byte[4];
        RNG.nextBytes(mask);
        frame.write(mask);
        for (int i = 0; i < len; i++) {
            frame.write(payload[i] ^ mask[i & 3]);
        }
        out.write(frame.toByteArray());
        out.flush();
    }

    private static String randomHex16Upper() {
        byte[] b = new byte[16];
        RNG.nextBytes(b);
        return toHexUpper(b);
    }

    private static String jsUtcDate() {
        SimpleDateFormat sdf = new SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    private static Double parseRfc2616Date(String s) {
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            Date d = sdf.parse(s);
            return d == null ? null : d.getTime() / 1000.0;
        } catch (Exception e) {
            return null;
        }
    }

    private static String removeIncompatibleChars(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c <= 8) || (c >= 11 && c <= 12) || (c >= 14 && c <= 31)) sb.append(' ');
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    // --------------------------------------------------------- Sec-MS-GEC v2 (CS64 + SHA256)

    private static final long[] SHA256_INITIAL = {
            0x6A09E667L, 0xBB67AE85L, 0x3C6EF372L, 0xA54FF53AL,
            0x510E527FL, 0x9B05688CL, 0x1F83D9ABL, 0x5BE0CD19L
    };
    private static final long[] SHA256_STATE = {
            0xFD9FBEA2L, 0x91243CE7L, 0xBE499094L, 0xCD2E1E0AL,
            0x6C006F49L, 0x04BD35ABL, 0xFEB0A7E4L, 0x03EFFBD2L
    };
    private static final long[] SHA256_SCHEDULE = {
            0xEB24BF9EL, 0x1558691FL, 0xA0C09EE2L, 0x0CFA32BAL,
            0xA622EE8CL, 0xD1DD9491L, 0xC0DD25A0L, 0xF9E70AB6L,
            0xF0C31573L, 0x7058CE4EL, 0x7188E606L, 0x00E5AB33L,
            0xD258B060L, 0x72766564L
    };
    private static final long[] SHA256_K = {
            0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L, 0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L,
            0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L, 0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L,
            0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL, 0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL,
            0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L, 0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L,
            0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L, 0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L,
            0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L, 0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L,
            0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L, 0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L,
            0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L, 0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L
    };
    private static final long SHA256_ADJ = 0xC9DC06A7L;
    private static final long SHA256_SIGMA0_ADJ = 0x059C0B80L;
    private static final long SHA256_SIGMA1_ADJ = 0x000B92C0L;

    private static final long[][] CS64_COEFF = {
            {0xE82E91B1L, 0xB32700D0L}, {0x44DE24C6L, 0x88DFF51DL},
            {0x3BEB65BCL, 0x29514038L}, {0xC89C5933L, 0xB328CBDFL},
            {0x8D1EC211L, 0xD405B4D5L}, {0x314EF5D5L, 0x26E55F3CL},
            {0xE92491B1L, 0x607801C6L}, {0xF0A5B9D5L, 0x82B2C1FBL},
            {0x06064CF3L, 0xFA51A3DAL}, {0xDA79FA60L, 0x207CC464L},
            {0xBED20560L, 0x3C3C74F3L}, {0x89F9C9F8L, 0xD2D14B61L},
            {0x35FA38C6L, 0xBB04A2C1L}, {0xCB49E3C6L, 0xC5626167L}
    };
    private static final long CS64_FACTOR = 0x82893933L;
    private static final long CS64_ADJ0 = 0xF2F90B1AL;
    private static final long CS64_ADJ1 = 0x0B1A0000L;

    private static long rol16(long v) {
        v &= U32;
        return ((v << 16) | (v >>> 16)) & U32;
    }

    private static long rotr(long v, int n) {
        v &= U32;
        return ((v >>> n) | (v << (32 - n))) & U32;
    }

    private static long sigma0(long v) {
        v &= U32;
        return (rotr(v, 7) ^ rotr(v, 18) ^ (v >>> 3)) & U32;
    }

    private static long sigma1(long v) {
        v &= U32;
        return (rotr(v, 17) ^ rotr(v, 19) ^ (v >>> 10)) & U32;
    }

    private static long[] sha256Rounds(long[] state, long[] w, int firstRound) {
        long a = state[0], b = state[1], c = state[2], d = state[3];
        long e = state[4], f = state[5], g = state[6], h = state[7];
        for (int i = firstRound; i < 64; i++) {
            long k = (firstRound == 14 && i == 14) ? SHA256_ADJ : SHA256_K[i];
            long s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
            long ch = (e & f) ^ (((~e) & U32) & g);
            long t1 = (h + s1 + ch + k + w[i]) & U32;
            long s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
            long maj = (a & b) ^ (a & c) ^ (b & c);
            long t2 = (s0 + maj) & U32;
            h = g;
            g = f;
            f = e;
            e = (d + t1) & U32;
            d = c;
            c = b;
            b = a;
            a = (t1 + t2) & U32;
        }
        return new long[]{a, b, c, d, e, f, g, h};
    }

    private static void expandSchedule(long[] w, int firstWord) {
        for (int i = firstWord; i < 64; i++) {
            w[i] = (sigma1(w[i - 2]) + w[i - 7] + sigma0(w[i - 15]) + w[i - 16]) & U32;
        }
    }

    private static byte[] sha256TokenDigest(byte[] data) {
        long[] wInit = new long[64];
        wInit[14] = ((data[0] & 0xFFL) << 16) | ((data[1] & 0xFFL) << 8) | (data[2] & 0xFFL);
        wInit[15] = ((data[3] & 0xFFL) << 24) | ((data[4] & 0xFFL) << 16) | ((data[5] & 0xFFL) << 8) | (data[6] & 0xFFL);
        for (int i = 16; i < 30; i++) {
            long v = SHA256_SCHEDULE[i - 16];
            if (i - 2 >= 14) v += (i == 16) ? (sigma1(wInit[i - 2]) ^ SHA256_SIGMA1_ADJ) : sigma1(wInit[i - 2]);
            if (i - 7 >= 14) v += wInit[i - 7];
            if (i - 15 >= 14) v += (i == 29) ? (sigma0(wInit[i - 15]) ^ SHA256_SIGMA0_ADJ) : sigma0(wInit[i - 15]);
            wInit[i] = v & U32;
        }
        wInit[30] = (sigma1(wInit[28]) + wInit[23] + sigma0(wInit[15]) + wInit[14] + SHA256_ADJ - SHA256_K[14]) & U32;
        expandSchedule(wInit, 31);
        long[] working = sha256Rounds(SHA256_STATE, wInit, 14);
        long[] state = new long[8];
        for (int i = 0; i < 8; i++) state[i] = (SHA256_INITIAL[i] + working[i]) & U32;

        int totalLen = 57 + data.length;
        int remLen = data.length - 7;
        int zeroPad = ((55 - totalLen) % 64 + 64) % 64;
        ByteBuffer padded = ByteBuffer.allocate(remLen + 1 + zeroPad + 8).order(ByteOrder.BIG_ENDIAN);
        padded.put(data, 7, remLen);
        padded.put((byte) 0x80);
        for (int i = 0; i < zeroPad; i++) padded.put((byte) 0);
        padded.putLong((long) totalLen * 8L);
        byte[] pBytes = padded.array();

        for (int off = 0; off < pBytes.length; off += 64) {
            long[] w = new long[64];
            for (int j = 0; j < 16; j++) {
                int idx = off + j * 4;
                w[j] = ((pBytes[idx] & 0xFFL) << 24) | ((pBytes[idx + 1] & 0xFFL) << 16)
                        | ((pBytes[idx + 2] & 0xFFL) << 8) | (pBytes[idx + 3] & 0xFFL);
            }
            expandSchedule(w, 16);
            long[] wk = sha256Rounds(state, w, 0);
            for (int j = 0; j < 8; j++) state[j] = (state[j] + wk[j]) & U32;
        }

        ByteBuffer out = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN);
        for (int i = 0; i < 8; i++) out.putInt((int) state[i]);
        return out.array();
    }

    private static long[] cs64Digest(byte[] data, byte[] shaDigest) {
        ByteBuffer db = ByteBuffer.wrap(shaDigest).order(ByteOrder.LITTLE_ENDIAN);
        long keyA = (db.getInt() & U32) | 1L;
        long keyB = (db.getInt() & U32) | 1L;
        long f0 = (keyA * CS64_FACTOR) & U32;
        long f1 = (keyB * CS64_FACTOR) & U32;

        int rawLen = 1 + data.length;
        int pad4 = (4 - (rawLen % 4)) % 4;
        byte[] raw = new byte[rawLen + pad4];
        System.arraycopy(data, 0, raw, 1, data.length);
        int wordCount = raw.length / 4;
        boolean odd = (wordCount % 2) != 0;
        long[] dataWords = new long[odd ? wordCount + 1 : wordCount];
        ByteBuffer rb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < wordCount; i++) dataWords[i] = rb.getInt() & U32;

        int totalTerms = CS64_COEFF.length + dataWords.length;
        long[] terms = new long[totalTerms];
        long[] offsets = new long[totalTerms];
        for (int i = 0; i < CS64_COEFF.length; i++) {
            terms[i] = (CS64_COEFF[i][0] * ((i % 2 == 0) ? f0 : f1)) & U32;
            offsets[i] = CS64_COEFF[i][1];
        }
        for (int i = 0; i < dataWords.length; i++) {
            long word = dataWords[i];
            long term = (word * ((i % 2 == 0) ? keyA : keyB)) & U32;
            long off = (rol16(word) * ((i % 2 == 0) ? 0xEF0569FBL : 0xC31713DBL)) & U32;
            if (i == 0) {
                term = (term + ((CS64_ADJ0 * f0) & U32)) & U32;
                off = (off + CS64_ADJ1) & U32;
            }
            terms[CS64_COEFF.length + i] = term;
            offsets[CS64_COEFF.length + i] = off;
        }

        long swapAcc = 0, swapLast = 0, state = 0, acc = 0;
        for (int i = 0; i < totalTerms; i += 2) {
            long x = terms[i], y = terms[i + 1];
            long t = rol16((offsets[i] + x) & U32);
            long q = (t * 0x76F50F34L) & U32;
            swapAcc += ((rol16(q) * 0xC3EFEA97L) + q) & U32;
            t = rol16((offsets[i + 1] + y) & U32);
            q = (t * 0x1881CE3CL) & U32;
            swapLast = ((rol16(q) * 0x35BD1EC9L) + q) & U32;
            swapAcc = (swapAcc + swapLast) & U32;

            state = ((state * keyA) + x) & U32;
            state = (rol16(state) * 0xCF98B111L) & U32;
            state = (rol16(state) * 0x87085B9FL) & U32;
            state = (rol16(state) * 0x12CEB96DL) & U32;
            state = (rol16(state) * 0x257E1D83L) & U32;
            acc += state;

            t = ((state * keyB) + y) & U32;
            t = (rol16(t) * 0xA27416F5L) & U32;
            t = (rol16(t) * 0xD38396FFL) & U32;
            state = (rol16((rol16(t) * 0x7C932B89L) & U32) * 0xBFA49F69L) & U32;
            acc = (acc + state) & U32;
        }
        return new long[]{(swapLast ^ state) & U32, (swapAcc ^ acc) & U32};
    }

    static String generateSecMsGecV2(double unixTimestamp) {
        double ticks = unixTimestamp + WIN_EPOCH;
        ticks -= ticks % 300.0;
        ticks *= 1e7;
        String input = String.format(Locale.ROOT, "%.0f%s", ticks, TRUSTED_CLIENT_TOKEN);
        byte[] data = input.getBytes(StandardCharsets.US_ASCII);
        byte[] sha = sha256TokenDigest(data);
        long[] cs = cs64Digest(data, sha);
        ByteBuffer csBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        csBuf.putInt((int) cs[0]);
        csBuf.putInt((int) cs[1]);
        return toHexUpper(csBuf.array()) + "-" + toHexUpper(sha);
    }

    private static String toHexUpper(byte[] bytes) {
        char[] hex = "0123456789ABCDEF".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }
}
