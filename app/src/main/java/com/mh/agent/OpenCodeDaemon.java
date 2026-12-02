package com.mh.agent;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps a persistent warm {@code opencode serve --hostname 127.0.0.1 --port 4196} background server
 * inside Alpine (proot) and exposes its HTTP Basic auth credentials so {@link OpenCodeHttp} can stream
 * prompts directly over localhost HTTP/SSE in ~50 ms with ZERO per-message proot or 263 MB CLI spawns.
 */
final class OpenCodeDaemon {
    static final int PORT = 14196;
    private static final long IDLE_STOP_MS = 45 * 60_000L;

    private static final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mh-opencode-daemon");
        t.setDaemon(true);
        return t;
    });
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Object readyLock = new Object();

    private static volatile Process daemonProc;
    private static volatile String activeSig = "";
    private static volatile String activeModeKey = "";
    private static volatile String serverPassword = "";
    private static volatile boolean v2Ready = false;
    private static volatile boolean booting = false;
    private static volatile long lastUsedAt = 0L;

    private static final Runnable idleReaper = new Runnable() {
        @Override
        public void run() {
            Process p = daemonProc;
            if (p == null || !p.isAlive()) {
                synchronized (readyLock) {
                    daemonProc = null;
                    v2Ready = false;
                    booting = false;
                    readyLock.notifyAll();
                }
                return;
            }
            if (SystemClock.elapsedRealtime() - lastUsedAt > IDLE_STOP_MS) {
                stop();
                return;
            }
            main.postDelayed(this, 60_000L);
        }
    };

    private OpenCodeDaemon() {
    }

    static boolean isInstalled(Context c) {
        if (!Linux.installed(c)) return false;
        if (Account.OPENCODE.step == Account.Step.SIGNED_IN) return true;
        File root = Linux.root(c);
        return new File(root, "usr/local/bin/opencode").exists()
                || new File(root, "root/.local/bin/opencode").exists()
                || new File(root, "usr/bin/opencode").exists();
    }

    static boolean isV2Installed(Context c) {
        if (Account.OPENCODE.opencode2) return true;
        File root = Linux.root(c);
        return new File(root, "usr/local/lib/node_modules/@opencode/cli").exists();
    }

    static String modeKey(boolean dev, boolean lite, Context c) {
        return (dev ? "1" : "0") + "|" + (lite ? "1" : "0") + "|" + (Browser.available(c) ? "1" : "0");
    }

    private static String computeSig(Context c, boolean dev, boolean lite) {
        return modeKey(dev, lite, c)
                + "|" + (Prefs.rocketMode(c) ? "1" : "0")
                + "|" + Prefs.aiPersona(c)
                + "|" + Prefs.mcpServers(c).hashCode()
                + "|" + Prefs.providers(c).hashCode();
    }

    static void touch() {
        lastUsedAt = SystemClock.elapsedRealtime();
    }

    static String basicAuthHeader() {
        String pw = serverPassword;
        if (pw == null || pw.isEmpty()) return null;
        String raw = "opencode:" + pw;
        return "Basic " + Base64.encodeToString(raw.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    /** Returns true if the warm daemon matches the session's current dev/lite/provider configuration. */
    static boolean matches(Context c, Sessions.Session ses) {
        if (ses == null || !"opencode".equals(ses.backend)) return false;
        Process p = daemonProc;
        if (p == null || !p.isAlive()) return false;
        boolean lite = Lite.on(ses);
        return computeSig(c, ses.dev, lite).equals(activeSig);
    }

    static boolean isV2ReadyFor(Context c, Sessions.Session ses) {
        return v2Ready && matches(c, ses) && basicAuthHeader() != null;
    }

    /**
     * Ensures the warm OpenCode v2 HTTP server is running for {@code ses} and waits up to {@code timeoutMs}
     * for {@code GET /api/info} readiness. Returns true when ready for zero-proot HTTP streaming.
     */
    static boolean awaitV2Ready(Context c, Sessions.Session ses, long timeoutMs) {
        if (c == null || ses == null || !"opencode".equals(ses.backend)) return false;
        if (!isInstalled(c) || !isV2Installed(c)) return false;

        if (isV2ReadyFor(c, ses)) {
            touch();
            return true;
        }
        ensureWarm(c, ses);
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        synchronized (readyLock) {
            while (!isV2ReadyFor(c, ses)) {
                long rem = deadline - SystemClock.elapsedRealtime();
                if (rem <= 0) break;
                try {
                    readyLock.wait(Math.min(rem, 250L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (isV2ReadyFor(c, ses)) {
            touch();
            return true;
        }
        return false;
    }

    /** Pre-warms or refreshes the background OpenCode server for the given session (or default chat config). */
    static void ensureWarm(Context c, Sessions.Session ses) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        if (ses != null && !"opencode".equals(ses.backend)) return;
        final boolean dev = ses != null ? ses.dev : Prefs.devMode(app);
        final boolean lite = ses != null ? Lite.on(ses) : (!dev && Prefs.rocketMode(app));
        final String chatId = ses != null ? ses.id : null;
        lastUsedAt = SystemClock.elapsedRealtime();
        exec.execute(() -> {
            try {
                if (!isInstalled(app)) return;
                String sig = computeSig(app, dev, lite);
                Process cur = daemonProc;
                if (cur != null && cur.isAlive() && sig.equals(activeSig) && (v2Ready || booting)) {
                    if (chatId != null) McpServer.setWarmDaemonChat(chatId);
                    return;
                }
                stopNow();
                synchronized (readyLock) {
                    booting = true;
                    v2Ready = false;
                }
                Helper.sync(app);
                Helper.writePermissions(app);
                if (chatId != null) McpServer.setWarmDaemonChat(chatId);

                File pwFile = new File(Linux.root(app), "root/.mhagent/.oc-daemon-pw");
                String fallbackPw = "";
                if (pwFile.exists()) {
                    try {
                        fallbackPw = new String(java.nio.file.Files.readAllBytes(pwFile.toPath()), StandardCharsets.UTF_8).trim();
                    } catch (Exception ignored) {
                    }
                }
                serverPassword = fallbackPw;

                String[] cmd = {
                        "/bin/bash", "/root/bin/mhagent-run",
                        McpServer.daemonToken(), "oc-daemon",
                        dev ? "1" : "0", lite ? "1" : "0"
                };
                final Process p = Linux.builder(app, cmd).start();
                p.getOutputStream().close();
                daemonProc = p;
                activeSig = sig;
                activeModeKey = modeKey(dev, lite, app);
                lastUsedAt = SystemClock.elapsedRealtime();

                Thread reader = new Thread(() -> {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            String trimmed = line.trim();
                            if (trimmed.startsWith("server password ")) {
                                String pw = trimmed.substring("server password ".length()).trim();
                                if (!pw.isEmpty()) {
                                    serverPassword = pw;
                                    try (FileOutputStream fos = new FileOutputStream(pwFile)) {
                                        fos.write(pw.getBytes(StandardCharsets.UTF_8));
                                    } catch (Exception ignored) {
                                    }
                                    probeAndWarmV2(p);
                                }
                            } else if (trimmed.contains("127.0.0.1:" + PORT) && !v2Ready) {
                                probeAndWarmV2(p);
                            }
                        }
                    } catch (Exception ignored) {
                    } finally {
                        synchronized (readyLock) {
                            if (daemonProc == p) {
                                v2Ready = false;
                                booting = false;
                            }
                            readyLock.notifyAll();
                        }
                    }
                }, "mh-oc-daemon-log");
                reader.setDaemon(true);
                reader.start();

                main.post(() -> {
                    main.removeCallbacks(idleReaper);
                    main.postDelayed(idleReaper, 60_000L);
                });
            } catch (Exception e) {
                synchronized (readyLock) {
                    booting = false;
                    v2Ready = false;
                    readyLock.notifyAll();
                }
                android.util.Log.w("MH Agent", "OpenCodeDaemon warm failed", e);
            }
        });
    }

    private static void probeAndWarmV2(Process expected) {
        new Thread(() -> {
            long deadline = SystemClock.elapsedRealtime() + 15_000L;
            while (daemonProc == expected && expected.isAlive() && SystemClock.elapsedRealtime() < deadline) {
                String auth = basicAuthHeader();
                if (auth != null && checkInfo(auth)) {
                    // Trigger one-time workspace/provider/MCP bootstrap right now in the background!
                    warmLocation(auth);
                    synchronized (readyLock) {
                        if (daemonProc == expected) {
                            v2Ready = true;
                            booting = false;
                        }
                        readyLock.notifyAll();
                    }
                    return;
                }
                try {
                    Thread.sleep(120L);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
            synchronized (readyLock) {
                if (daemonProc == expected) booting = false;
                readyLock.notifyAll();
            }
        }, "mh-oc-daemon-probe").start();
    }

    private static boolean checkInfo(String auth) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + PORT + "/api/info").openConnection();
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(2000);
            conn.setRequestProperty("Authorization", auth);
            int code = conn.getResponseCode();
            return code == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void warmLocation(String auth) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(
                    "http://127.0.0.1:" + PORT + "/api/location?location%5Bdirectory%5D=%2Froot%2F.mhagent%2Fwork")
                    .openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("Authorization", auth);
            conn.getResponseCode();
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static void stop() {
        exec.execute(OpenCodeDaemon::stopNow);
    }

    private static void stopNow() {
        Process p;
        synchronized (readyLock) {
            p = daemonProc;
            daemonProc = null;
            activeSig = "";
            activeModeKey = "";
            v2Ready = false;
            booting = false;
            readyLock.notifyAll();
        }
        if (p != null) {
            try {
                p.destroy();
            } catch (Exception ignored) {
            }
            try {
                p.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
    }
}
