package com.mh.agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

final class Prefs {
    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("buddy", Context.MODE_PRIVATE);
    }

    /** Shared secret for the local MCP server; generated once per install. */
    static synchronized String token(Context c) {
        String t = sp(c).getString("token", null);
        if (t == null) {
            byte[] b = new byte[24];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            t = sb.toString();
            sp(c).edit().putString("token", t).apply();
        }
        return t;
    }

    /** Background mode: MH Agent's adb is paired with this phone's Wireless debugging (see Background). */
    static boolean backgroundPaired(Context c) {
        return sp(c).getBoolean("bg_paired", false);
    }

    static void setBackgroundPaired(Context c, boolean paired) {
        sp(c).edit().putBoolean("bg_paired", paired).apply();
    }

    /** The secret the background helper is started with and asks for; generated once per install. */
    static synchronized String backgroundToken(Context c) {
        String t = sp(c).getString("bg_token", null);
        if (t == null) {
            byte[] b = new byte[24];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            t = sb.toString();
            sp(c).edit().putString("bg_token", t).apply();
        }
        return t;
    }

    /** New chats start in background mode (each chat has its own switch in Chat options). */
    static boolean backgroundDefault(Context c) {
        return sp(c).getBoolean("bg_default", false);
    }

    static void setBackgroundDefault(Context c, boolean on) {
        sp(c).edit().putBoolean("bg_default", on).apply();
    }

    /** The bubble's live picture is tiny, inside the pill (the user dragged it off a side, issue #36), until they tap it. */
    static boolean thumbMini(Context c) {
        return sp(c).getBoolean("thumb_mini", false);
    }

    static void setThumbMini(Context c, boolean mini) {
        sp(c).edit().putBoolean("thumb_mini", mini).apply();
    }

    /** How wide the bubble's live picture is, as a share of the screen's width (the user resizes it, issue #36). */
    static float thumbScale(Context c) {
        return sp(c).getFloat("thumb_scale", 0.4f);
    }

    static void setThumbScale(Context c, float scale) {
        sp(c).edit().putFloat("thumb_scale", scale).apply();
    }

    /** Where the user put the bubble's live picture: its left and top as shares of the screen (x < 0: under the bubble's pill). */
    static float[] thumbPlace(Context c) {
        return new float[]{sp(c).getFloat("thumb_x", -1f), sp(c).getFloat("thumb_y", -1f)};
    }

    static void setThumbPlace(Context c, float x, float y) {
        sp(c).edit().putFloat("thumb_x", x).putFloat("thumb_y", y).apply();
    }

    /** Phone commands (issue #22): agents in chats with Linux tools may run commands on the phone itself. Off unless the user turns it on. */
    static boolean phoneShell(Context c) {
        return sp(c).getBoolean("bg_shell", false);
    }

    static void setPhoneShell(Context c, boolean on) {
        sp(c).edit().putBoolean("bg_shell", on).apply();
    }

    /** An approval card shows each phone command first. On unless the user turns it off. */
    static boolean phoneShellAsk(Context c) {
        return sp(c).getBoolean("bg_shell_ask", true);
    }

    static void setPhoneShellAsk(Context c, boolean on) {
        sp(c).edit().putBoolean("bg_shell_ask", on).apply();
    }

    /** The port Wireless debugging had when MH Agent last reached it (tried first next time). */
    static int backgroundAdbPort(Context c) {
        return sp(c).getInt("bg_adb_port", 0);
    }

    static void setBackgroundAdbPort(Context c, int port) {
        sp(c).edit().putInt("bg_adb_port", port).apply();
    }

    /** Background mode: Wireless debugging goes back on when the phone switches it off (see DebugLock). */
    static boolean debugLock(Context c) {
        return sp(c).getBoolean("debug_lock", true);
    }

    static void setDebugLock(Context c, boolean on) {
        sp(c).edit().putBoolean("debug_lock", on).apply();
    }

    /** Apps in front on a hidden screen are silenced while they're there (see HiddenMute). On unless switched off. */
    static boolean muteHidden(Context c) {
        return sp(c).getBoolean("bg_mute", true);
    }

    static void setMuteHidden(Context c, boolean on) {
        sp(c).edit().putBoolean("bg_mute", on).apply();
    }

    /** Background mode's helper is started again by MH Agent itself after a restart of the phone (see Background.afterRestart). */
    static boolean backgroundRestart(Context c) {
        return sp(c).getBoolean("bg_restart", false);
    }

    static void setBackgroundRestart(Context c, boolean on) {
        sp(c).edit().putBoolean("bg_restart", on).apply();
    }

    /** The boot (Android's count of them) MH Agent last tried that in, and how often: at most a few tries per boot. */
    static int backgroundRestartBoot(Context c) {
        return sp(c).getInt("bg_restart_boot", -1);
    }

    static int backgroundRestartTries(Context c) {
        return sp(c).getInt("bg_restart_tries", 0);
    }

    static void setBackgroundRestartTries(Context c, int boot, int tries) {
        sp(c).edit().putInt("bg_restart_boot", boot).putInt("bg_restart_tries", tries).apply();
    }

    /**
     * The user has MH Agent's accessibility service on: set when it connects, cleared when Android unbinds it in an
     * orderly way, which is what turning it off in Settings does. A force stop, an update or a crash ends MH Agent's
     * process without that, so this stays set and MH Agent may switch the service back on (see MhService.restoreAccess).
     */
    static boolean accessWanted(Context c) {
        return sp(c).getBoolean("a11y_wanted", false);
    }

    static void setAccessWanted(Context c, boolean on) {
        if (accessWanted(c) != on) sp(c).edit().putBoolean("a11y_wanted", on).commit(); // (at once: the process may end right after)
    }

    /** When MH Agent last switched its accessibility service back on by itself (not again for a while: never in a loop). */
    static long accessRestoredAt(Context c) {
        return sp(c).getLong("a11y_restored_at", 0);
    }

    static void setAccessRestoredAt(Context c, long at) {
        sp(c).edit().putLong("a11y_restored_at", at).apply();
    }

    static int[] bubblePos(Context c) {
        return new int[]{sp(c).getInt("bx", -1), sp(c).getInt("by", 400)};
    }

    /** Agents installed in MH Agent's Linux from the last helper ping ("claude,codex", "none"), or null if never answered. */
    static String helperStatus(Context c) {
        return sp(c).getString("helper", null);
    }

    static long helperCheckedAt(Context c) {
        return sp(c).getLong("helper_at", 0);
    }

    static void setHelperStatus(Context c, String status) {
        sp(c).edit().putString("helper", status).putLong("helper_at", System.currentTimeMillis()).apply();
    }

    /** Which agent answers the bubble: "opencode" (default), "codex", "agy", "grok", "copilot" or "pi". */
    static String backend(Context c) {
        String b = sp(c).getString("backend", "opencode");
        return "claude".equals(b) ? "opencode" : b;
    }

    static void setBackend(Context c, String backend) {
        sp(c).edit().putString("backend", backend).apply();
    }

    /**
     * Agents (any MCP client, e.g. Claude Code testing MH Agent) may tap and type in MH Agent's own screens, except the
     * bubble, approval cards, App permissions and the developer switches. Off by default.
     */
    static boolean agentsTapMhAgent(Context c) {
        return sp(c).getBoolean("agents_tap_buddy", false);
    }

    static void setAgentsTapMhAgent(Context c, boolean on) {
        sp(c).edit().putBoolean("agents_tap_buddy", on).apply();
    }

    /** Settings → Routines: routines started there run on a hidden screen of their own (background mode set up). */
    /** Other devices: paired devices may look at the phone's screen and the hidden screens (Settings → Other devices). */
    static boolean webScreens(Context c) {
        return sp(c).getBoolean("web_screens", true);
    }

    static void setWebScreens(Context c, boolean on) {
        sp(c).edit().putBoolean("web_screens", on).apply();
    }

    static boolean routinesHidden(Context c) {
        return sp(c).getBoolean("routines_hidden", true);
    }

    static void setRoutinesHidden(Context c, boolean on) {
        sp(c).edit().putBoolean("routines_hidden", on).apply();
    }

    /** Files: dot-files are listed too. */
    static boolean filesHidden(Context c) {
        return sp(c).getBoolean("files_hidden", false);
    }

    static void setFilesHidden(Context c, boolean on) {
        sp(c).edit().putBoolean("files_hidden", on).apply();
    }

    /** The part of a file LinuxFiles is copying into MH Agent's Linux now ("": none), to remove if MH Agent is closed meanwhile. */
    static String linuxPart(Context c) {
        return sp(c).getString("linux_part", "");
    }

    static void setLinuxPart(Context c, String path) {
        sp(c).edit().putString("linux_part", path).commit(); // (written before the copy starts: it may be cut short)
    }

    /** Sessions outside MH Agent (Claude Code in Termux, a PC over Tailscale) work on a hidden screen (see Background). */
    static boolean outsideBackground(Context c) {
        return sp(c).getBoolean("outside_background", false);
    }

    static void setOutsideBackground(Context c, boolean on) {
        sp(c).edit().putBoolean("outside_background", on).apply();
    }

    /** "Phone tools on Tailscale" (see Tailnet): off by default. */
    static boolean tailnetTools(Context c) {
        return sp(c).getBoolean("tailnet_tools", false);
    }

    static void setTailnetTools(Context c, boolean on) {
        sp(c).edit().putBoolean("tailnet_tools", on).apply();
    }

    /** The computers paired for it, as JSON (see Tailnet.devices). */
    static String tailnetDevices(Context c) {
        return sp(c).getString("tailnet_devices", "[]");
    }

    static void setTailnetDevices(Context c, String json) {
        sp(c).edit().putString("tailnet_devices", json).apply();
    }

    /**
     * The first time an agent acts in an app the user has set no mode for, MH Agent asks which it gets: Trust or Hard
     * (see Tools.firstUse). On for a new install, off for one set up before 2.3.11, until the user turns it on.
     */
    static boolean askNewApps(Context c) {
        return sp(c).getBoolean("ask_new_apps", false);
    }

    static void setAskNewApps(Context c, boolean on) {
        sp(c).edit().putBoolean("ask_new_apps", on).apply();
    }


    /** First-setup choice: apps the user hasn't set (and that aren't on Hard by default) start on Trust, else Hard. */
    static boolean autonomousDefault(Context c) {
        return sp(c).getBoolean("autonomous_default", false);
    }

    static void setAutonomousDefault(Context c, boolean on) {
        sp(c).edit().putBoolean("autonomous_default", on).apply();
    }

    /** Every app the user set a mode for: package → "trust", "hard" or "smart". */
    static java.util.Map<String, String> appSafetyAll(Context c) {
        java.util.Map<String, String> out = new java.util.TreeMap<>();
        for (java.util.Map.Entry<String, ?> e : sp(c).getAll().entrySet()) {
            if (e.getKey().startsWith("app_safety_") && e.getValue() instanceof String) {
                out.put(e.getKey().substring("app_safety_".length()), (String) e.getValue());
            }
        }
        return out;
    }

    /**
     * Linux tools in new chats (was developer mode, for every chat): what a new chat starts with (each chat then has
     * its own, Sessions.Session.dev), and whether the user's own sessions outside MH Agent's chats may install apps.
     */
    static boolean devMode(Context c) {
        return sp(c).getBoolean("dev", false);
    }

    static void setDevMode(Context c, boolean on) {
        sp(c).edit().putBoolean("dev", on).apply();
    }

    /** The user agreed to the accessibility disclosure (shown before Android's accessibility settings). */
    static boolean a11yConsent(Context c) {
        return sp(c).getBoolean("a11y_consent_v3", false);
    }

    static void setA11yConsent(Context c) {
        sp(c).edit().putBoolean("a11y_consent_v3", true).apply();
    }

    /** The version of MH Agent whose start last cleaned up the Linux folders of chats MH Agent no longer has (ChatHub). */
    static int prunedFor(Context c) {
        return sp(c).getInt("pruned_for", 0);
    }

    static void setPrunedFor(Context c, int v) {
        sp(c).edit().putInt("pruned_for", v).apply();
    }

    static int helperVersion(Context c) {
        return sp(c).getInt("helper_version", 1);
    }

    static void setHelperVersion(Context c, int v) {
        sp(c).edit().putInt("helper_version", v).apply();
    }

    /** Whether the floating bubble is shown. When off, it still appears for approval cards. */
    static boolean bubbleEnabled(Context c) {
        return sp(c).getBoolean("bubble", true);
    }

    static void setBubbleEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean("bubble", on).apply();
    }

    /** The bubble keeps out of the way while one of MH Agent's own screens is open (issue #73); cards still bring it up. */
    static boolean bubbleHideInApp(Context c) {
        return sp(c).getBoolean("bubble_hide_in_app", true);
    }

    static void setBubbleHideInApp(Context c, boolean on) {
        sp(c).edit().putBoolean("bubble_hide_in_app", on).apply();
    }

    /**
     * What a tap on the bubble does: "panel" (open the chat panel), "talk" (start the microphone when no task runs)
     * or "app" (open the chat in the app). Before this was a choice, a switch turned "talk" on.
     */
    static String tapAction(Context c) {
        String a = sp(c).getString("tap_action", null);
        return a != null ? a : sp(c).getBoolean("tap_to_talk", false) ? "talk" : "panel";
    }

    static void setTapAction(Context c, String action) {
        sp(c).edit().putString("tap_action", action).apply();
    }

    /** The chat panel: "full" (the screen, clear of the edge gestures) or "compact" (smaller, more room at the edges). */
    static String panelSize(Context c) {
        return sp(c).getString("panel_size", "full");
    }

    static void setPanelSize(Context c, String size) {
        sp(c).edit().putString("panel_size", size).apply();
    }

    /** The agent of the chat live voice starts from the hold menu or the power button; "" for the default agent. */
    static String liveAgent(Context c) {
        String a = sp(c).getString("live_agent", "");
        return Account.known(a) ? a : "";
    }

    static void setLiveAgent(Context c, String agent) {
        sp(c).edit().putString("live_agent", agent).apply();
    }

    /** That live voice continues the latest chat with its agent instead of starting a new one. */
    static boolean liveContinue(Context c) {
        return sp(c).getBoolean("live_continue", false);
    }

    static void setLiveContinue(Context c, boolean on) {
        sp(c).edit().putBoolean("live_continue", on).apply();
    }

    /** MH Agent as the phone's assistant (long-press power): "talk" (one request, as Tap to talk) or "live" (live voice). */
    static String assistMode(Context c) {
        return sp(c).getString("assist_mode", "talk");
    }

    static void setAssistMode(Context c, String mode) {
        sp(c).edit().putString("assist_mode", mode).apply();
    }

    /** The assistant gesture does nothing while the phone is locked (issue #80: power held in a pocket or on standby). */
    static boolean assistUnlockedOnly(Context c) {
        return sp(c).getBoolean("assist_unlocked_only", false);
    }

    static void setAssistUnlockedOnly(Context c, boolean on) {
        sp(c).edit().putBoolean("assist_unlocked_only", on).apply();
    }

    /** MH Agent's face on the bubble and in the chats: "buddy" (the drawn one) or "picture" (one the user picked). */
    static String face(Context c) {
        return sp(c).getString("face", "buddy");
    }

    static void setFace(Context c, String face) {
        sp(c).edit().putString("face", face).apply();
    }

    /** An animated picture on the bubble (issue #68): "loop" (the default), "once" each time the phone is unlocked, or "off". */
    static String faceAnim(Context c) {
        return sp(c).getString("face_anim", "loop");
    }

    static void setFaceAnim(Context c, String play) {
        sp(c).edit().putString("face_anim", play).apply();
    }

    /** Read replies aloud with text-to-speech. */
    static boolean speakReplies(Context c) {
        return sp(c).getBoolean("speak", false);
    }

    static void setSpeakReplies(Context c, boolean on) {
        sp(c).edit().putBoolean("speak", on).apply();
    }

    /** After a card is read aloud, listen for the answer ("approve", "deny", an option). Off unless switched on. */
    static boolean voiceCards(Context c) {
        return sp(c).getBoolean("voice_cards", false);
    }

    static void setVoiceCards(Context c, boolean on) {
        sp(c).edit().putBoolean("voice_cards", on).apply();
    }

    /** The tab of Add a connection that was open last ("": never opened, so the first one). */
    static String connectionTab(Context c) {
        return sp(c).getString("connection_tab", "");
    }

    static void setConnectionTab(Context c, String tab) {
        sp(c).edit().putString("connection_tab", tab).apply();
    }

    /**
     * The first-run guide's "Local model" choice: OpenCode with a model server of the user's own. The guide then asks
     * for the server too, and the server becomes what OpenCode's chats use by default.
     */
    static boolean localSetup(Context c) {
        return sp(c).getBoolean("local_setup", false);
    }

    static void setLocalSetup(Context c, boolean on) {
        sp(c).edit().putBoolean("local_setup", on).apply();
    }

    /** Pause what's playing while a reply is read aloud, and start it again afterwards. Off unless switched on. */
    static boolean pauseMediaForSpeech(Context c) {
        return sp(c).getBoolean("speak_pause_media", false);
    }

    static void setPauseMediaForSpeech(Context c, boolean on) {
        sp(c).edit().putBoolean("speak_pause_media", on).apply();
    }

    /** Voice input ends after this pause in the words (ms); 0: the engine decides (#60). */
    static long voicePauseMs(Context c) {
        return sp(c).getLong("voice_pause_ms", 0);
    }

    static void setVoicePauseMs(Context c, long ms) {
        sp(c).edit().putLong("voice_pause_ms", ms).apply();
    }

    /** Voice input ends after this long at most (ms); 0: no limit (#60). */
    static long voiceMaxMs(Context c) {
        return sp(c).getLong("voice_max_ms", 0);
    }

    static void setVoiceMaxMs(Context c, long ms) {
        sp(c).edit().putLong("voice_max_ms", ms).apply();
    }

    /** Pause what's playing while MH Agent listens for the user's voice, and start it again afterwards (#56). Off unless switched on. */
    static boolean pauseMediaForListening(Context c) {
        return sp(c).getBoolean("listen_pause_media", false);
    }

    static void setPauseMediaForListening(Context c, boolean on) {
        sp(c).edit().putBoolean("listen_pause_media", on).apply();
    }

    static boolean hadReply(Context c) {
        return sp(c).getBoolean("had_reply", false);
    }

    /** The "New: talk live with Codex" hint was shown (once, in a Codex chat; see CodexLive). */
    static boolean liveHintShown(Context c) {
        return sp(c).getBoolean("live_hint_shown", false);
    }

    static void setLiveHintShown(Context c) {
        sp(c).edit().putBoolean("live_hint_shown", true).apply();
    }

        static void setHadReply(Context c) {
        if (!hadReply(c)) sp(c).edit().putBoolean("had_reply", true).apply();
    }

    /** Appearance: "system", "light" or "dark". */
    static String themeMode(Context c) {
        return sp(c).getString("theme_mode", "system");
    }

    static void setThemeMode(Context c, String m) {
        sp(c).edit().putString("theme_mode", m).apply();
    }

    /** Accent colour (opaque ARGB). */
    static int accent(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && accentFromWallpaper(c)) { // (the check here too: for lint)
            return c.getColor(android.R.color.system_accent1_500) | 0xFF000000;
        }
        return sp(c).getInt("accent", 0xFF6366F1);
    }

    static void setAccent(Context c, int color) {
        sp(c).edit().putInt("accent", color | 0xFF000000).putBoolean("accent_wallpaper", false).apply();
    }

    /** The download server for MH Agent's Linux (see Mirrors): "" is Alpine's and npm's own. */
    static String mirror(Context c) {
        return sp(c).getString("mirror", "");
    }

    static void setMirror(Context c, String id) {
        sp(c).edit().putString("mirror", id).apply();
    }

    /** The user's own download server (Mirrors.CUSTOM): its Alpine address, or (npm) its npm registry; "" if none. */
    static String mirrorCustom(Context c, boolean npm) {
        return sp(c).getString(npm ? "mirror_custom_npm" : "mirror_custom", "");
    }

    static void setMirrorCustom(Context c, String alpine, String npm) {
        sp(c).edit().putString("mirror_custom", alpine).putString("mirror_custom_npm", npm).apply();
    }

    /** The registry line Mirrors last wrote into MH Agent's Linux (~/.npmrc), to take just that one out again. */
    static String mirrorNpm(Context c) {
        return sp(c).getString("mirror_npm", "");
    }

    static void setMirrorNpm(Context c, String line) {
        sp(c).edit().putString("mirror_npm", line).apply();
    }

    /** The DNS list Mirrors last wrote into MH Agent's Linux, to know it as its own later. */
    static String mirrorDns(Context c) {
        return sp(c).getString("mirror_dns", "");
    }

    static void setMirrorDns(Context c, String list) {
        sp(c).edit().putString("mirror_dns", list).apply();
    }

    /** The accent is the phone's own, taken from the wallpaper (Android 12+), and changes with it. */
    static boolean accentFromWallpaper(Context c) {
        return android.os.Build.VERSION.SDK_INT >= 31 && sp(c).getBoolean("accent_wallpaper", false);
    }

    static void setAccentFromWallpaper(Context c) {
        sp(c).edit().putBoolean("accent_wallpaper", true).apply();
    }

    /** Surface style: "warm", "neutral" or "black" (black applies in dark mode only). */
    static String surface(Context c) {
        return sp(c).getString("surface", "black");
    }

    static void setSurface(Context c, String s) {
        sp(c).edit().putString("surface", s).apply();
    }

    /** Agents that are signed in, as reported by the helper ("claude,codex", "none"), or null. */
    static String signedAgents(Context c) {
        return sp(c).getString("signed", null);
    }

    static void setSignedAgents(Context c, String s) {
        sp(c).edit().putString("signed", s).apply();
    }

    /** Codex's model list from its cache in MH Agent's Linux, as JSON [[slug, name, efforts], …]. */
    static String codexModels(Context c) {
        return sp(c).getString("codex_models", "[]");
    }

    static void setCodexModels(Context c, String json) {
        sp(c).edit().putString("codex_models", json).apply();
    }

    /** OpenCode's model list (`opencode models`), as JSON [[id, name], …]. */
    static String opencodeModels(Context c) {
        return sp(c).getString("opencode_models", "[]");
    }

    static void setOpencodeModels(Context c, String json) {
        sp(c).edit().putString("opencode_models", json).apply();
    }

    /** Antigravity's model list (`agy models`), as JSON [[id, name], …]. */
    static String agyModels(Context c) {
        return sp(c).getString("agy_models", "[]");
    }

    static void setAgyModels(Context c, String json) {
        sp(c).edit().putString("agy_models", json).apply();
    }

    /** Grok's model list (`grok models`), as JSON [[id, name], …]. */
    static String grokModels(Context c) {
        return sp(c).getString("grok_models", "[]");
    }

    static void setGrokModels(Context c, String json) {
        sp(c).edit().putString("grok_models", json).apply();
    }

    /** Copilot's model list (the ids `copilot help config` lists), as JSON [[id, name], …]. */
    static String copilotModels(Context c) {
        return sp(c).getString("copilot_models", "[]");
    }

    static void setCopilotModels(Context c, String json) {
        sp(c).edit().putString("copilot_models", json).apply();
    }

    /** Pi's model list (`pi --list-models`: the connected providers' models), as JSON [["provider/model", name], …]. */
    static String piModels(Context c) {
        return sp(c).getString("pi_models", "[]");
    }

    static void setPiModels(Context c, String json) {
        sp(c).edit().putString("pi_models", json).apply();
    }

    /** First-run guide finished (or skipped). */
    static boolean onboarded(Context c) {
        return sp(c).getBoolean("onboarded", false);
    }

    static void setOnboarded(Context c, boolean on) {
        // a new install asks about each new app (see askNewApps); one set up before that existed keeps working as it did
        if (on && !onboarded(c) && !sp(c).contains("ask_new_apps")) setAskNewApps(c, true);
        sp(c).edit().putBoolean("onboarded", on).apply();
    }

    /** Numbering of onboard_step: 1 = Termux-era steps (1.x), 2 = since 2.0. */
    static int onboardVersion(Context c) {
        return sp(c).getInt("onboard_v", sp(c).contains("onboard_step") ? 1 : 2);
    }

    static void setOnboardVersion(Context c, int v) {
        sp(c).edit().putInt("onboard_v", v).apply();
    }

    static int onboardStep(Context c) {
        return sp(c).getInt("onboard_step", 0);
    }

    static void setOnboardStep(Context c, int step) {
        sp(c).edit().putInt("onboard_step", step).apply();
    }

    /** Which agents the user wants: "opencode" (default), "codex", "agy", "grok", "copilot" or "pi". */
    static String agents(Context c) {
        String a = sp(c).getString("agents", "opencode");
        return "claude".equals(a) || "both".equals(a) ? "opencode" : a;
    }

    static void setAgents(Context c, String a) {
        sp(c).edit().putString("agents", a).apply();
    }

    /** Unused since MH Agent has its own Linux (was: Termux setup watch). */
    static long setupWatchUntil(Context c) {
        return sp(c).getLong("watch_until", 0);
    }

    static void setSetupWatchUntil(Context c, long t) {
        sp(c).edit().putLong("watch_until", t).apply();
    }

    /** Last known state of an agent in MH Agent's Linux: NEED_INSTALL, SIGNED_OUT or SIGNED_IN (null = never checked). */
    static String agentState(Context c, String agent) {
        return sp(c).getString("agent_" + agent, null);
    }

    static void setAgentState(Context c, String agent, String state) {
        sp(c).edit().putString("agent_" + agent, state).apply();
    }

    /** Chats whose agent is working right now: one still here when MH Agent starts again was cut off (see ChatHub). */
    static java.util.Set<String> busyChats(Context c) {
        return new java.util.HashSet<>(sp(c).getStringSet("busy_chats", new java.util.HashSet<>()));
    }

    static void setBusy(Context c, String chat, boolean busy) {
        java.util.Set<String> s = busyChats(c);
        if (busy ? s.add(chat) : s.remove(chat)) sp(c).edit().putStringSet("busy_chats", s).commit();
    }

    /** The services saved in MH Agent (see Providers), as JSON, without their keys. */
    static String providers(Context c) {
        return sp(c).getString("providers", "[]");
    }

    static void setProviders(Context c, String json) {
        sp(c).edit().putString("providers", json).apply();
    }

    /** The user's own MCP servers (see McpServers), without their keys. */
    static String mcpServers(Context c) {
        return sp(c).getString("mcp_servers", "[]");
    }

    static void setMcpServers(Context c, String json) {
        sp(c).edit().putString("mcp_servers", json).apply();
    }

    /** What a chat on Default uses with this agent: "" (the agent's own default, on its plan) or "@service/model". */
    static String agentDefault(Context c, String agent) {
        return sp(c).getString("agent_default_" + agent, "");
    }

    static void setAgentDefault(Context c, String agent, String ref) {
        sp(c).edit().putString("agent_default_" + agent, ref).apply();
    }

    /** Earlier builds' model list for an agent's API key: only cleared now (see Providers.migrate). */
    static void setKeyModels(Context c, String agent, String json) {
        sp(c).edit().putString("key_models_" + agent, json).apply();
    }

    /** The base URL of another service an agent's API key is for ("": Anthropic's or OpenAI's API). */
    static String apiBase(Context c, String agent) {
        return sp(c).getString("api_base_" + agent, "");
    }

    static void setApiBase(Context c, String agent, String base) {
        sp(c).edit().putString("api_base_" + agent, base).apply();
    }

    /** The agent is signed in with its plan (not only an API key): plan-only features (voice…) need it. */
    static boolean agentPlan(Context c, String agent) {
        return sp(c).getBoolean("agent_plan_" + agent, true);
    }

    /** Claude Code is signed in with a setup token: its own models run chats, the plan-only features don't. */
    static boolean agentToken(Context c, String agent) {
        return sp(c).getBoolean("agent_token_" + agent, false);
    }

    static void setAgentToken(Context c, String agent, boolean token) {
        sp(c).edit().putBoolean("agent_token_" + agent, token).apply();
    }

    static void setAgentPlan(Context c, String agent, boolean plan) {
        sp(c).edit().putBoolean("agent_plan_" + agent, plan).apply();
    }

    /** Keep a Claude Code session with Remote Control running inside MH Agent's Linux. */
    static boolean remoteSession(Context c) {
        return sp(c).getBoolean("remote_session", false);
    }

    static void setRemoteSession(Context c, boolean on) {
        sp(c).edit().putBoolean("remote_session", on).apply();
    }

    /** Its name in the Claude app. */
    static String remoteName(Context c) {
        return sp(c).getString("remote_name", "MH Agent");
    }

    /** Keep a Codex session with remote control running inside MH Agent's Linux, for the ChatGPT app (CodexRemote). */
    static boolean codexRemote(Context c) {
        return sp(c).getBoolean("codex_remote", false);
    }

    static void setCodexRemote(Context c, boolean on) {
        sp(c).edit().putBoolean("codex_remote", on).apply();
    }

    /** Keep an SSH server running in MH Agent's Linux, for Termux (SshServer). */
    static boolean sshServer(Context c) {
        return sp(c).getBoolean("ssh_server", false);
    }

    static void setSshServer(Context c, boolean on) {
        sp(c).edit().putBoolean("ssh_server", on).apply();
    }

    /**
     * The background browser (Browser): off until the user turns it on. Turning it on downloads and runs a whole browser
     * (Chromium from Alpine).
     */
    static boolean browser(Context c) {
        return sp(c).getBoolean("browser", false);
    }

    static void setBrowser(Context c, boolean on) {
        sp(c).edit().putBoolean("browser", on).apply();
    }

    /** sms_list shows codes (one-time codes, PINs) in messages instead of hiding them (issue #39). */
    static boolean smsCodes(Context c) {
        return sp(c).getBoolean("sms_codes", false);
    }

    static void setSmsCodes(Context c, boolean on) {
        sp(c).edit().putBoolean("sms_codes", on).apply();
    }

    /** A tool's switch carried over to the tools that took its place (from, when it was set; once). */
    static void carryTool(Context c, String from, String... to) {
        SharedPreferences p = sp(c);
        if (!p.contains("tool_on:" + from)) return;
        boolean on = p.getBoolean("tool_on:" + from, true);
        SharedPreferences.Editor e = p.edit().remove("tool_on:" + from);
        for (String t : to) if (!p.contains("tool_on:" + t)) e.putBoolean("tool_on:" + t, on);
        e.apply();
    }

    /** Settings → Tools and connections → Tools: one phone tool on or off (see ToolSwitch). */
    static boolean toolOn(Context c, String tool, boolean byDefault) {
        return sp(c).getBoolean("tool_on:" + tool, byDefault);
    }

    static void setToolOn(Context c, String tool, boolean on) {
        sp(c).edit().putBoolean("tool_on:" + tool, on).apply();
    }

    /** Terminal text size in sp (pinch to zoom). */
    static float termFont(Context c) {
        return sp(c).getFloat("term_font", 13f);
    }

    static void setTermFont(Context c, float sp) {
        sp(c).edit().putFloat("term_font", sp).apply();
    }

    /** Keep the screen on while the Terminal is open. */
    static boolean termAwake(Context c) {
        return sp(c).getBoolean("term_awake", false);
    }

    static void setTermAwake(Context c, boolean on) {
        sp(c).edit().putBoolean("term_awake", on).apply();
    }

    /** Voice input engine: "phone" (Android's recognizer) or "chatgpt". */
    static String voiceEngine(Context c) {
        String e = sp(c).getString("voice_engine", "phone");
        return "claude".equals(e) ? "phone" : e;
    }

    static void setVoiceEngine(Context c, String e) {
        sp(c).edit().putString("voice_engine", e).apply();
    }

    /** The user's choice for an app: "trust" or "hard" (hard limit), or null for the default (see Guard.mode). */
    static String appSafety(Context c, String pkg) {
        return sp(c).getString("app_safety_" + pkg, null);
    }

    static void setAppSafety(Context c, String pkg, String mode) {
        sp(c).edit().putString("app_safety_" + pkg, mode).apply();
    }

    /** Guard lists as JSON: "allow", "ask", "seen". */
    static String guardList(Context c, String list) {
        return sp(c).getString("guard_" + list, "[]");
    }

    static void setGuardList(Context c, String list, String json) {
        sp(c).edit().putString("guard_" + list, json).apply();
    }

    /** The built-in risky words (Send, Pay, Delete… in several languages) count as "always ask". */
    static boolean guardBuiltin(Context c) {
        return sp(c).getBoolean("guard_builtin", true);
    }

    static void setGuardBuiltin(Context c, boolean on) {
        sp(c).edit().putBoolean("guard_builtin", on).apply();
    }

    /** The smart reviewer's harness: "same" (as the chat's agent) or "codex". */
    static String reviewer(Context c) {
        String r = sp(c).getString("reviewer", "same");
        return "claude".equals(r) ? "same" : r;
    }

    static void setReviewer(Context c, String r) {
        sp(c).edit().putString("reviewer", r).apply();
    }

    /** The model the reviewer uses on a harness (claude or codex); "" for the quick default (Haiku, or a small Codex model). */
    static String reviewerModel(Context c, String harness) {
        return sp(c).getString("reviewer_model_" + harness, "");
    }

    static void setReviewerModel(Context c, String harness, String model) {
        sp(c).edit().putString("reviewer_model_" + harness, model == null ? "" : model.trim()).apply();
    }

    /** The user has opened the bubble's hold menu once (no more hint in the status pill). */
    static boolean menuHinted(Context c) {
        return sp(c).getBoolean("menu_hinted", false);
    }

    static void setMenuHinted(Context c) {
        sp(c).edit().putBoolean("menu_hinted", true).apply();
    }

    /** How many times the hold menu peeked out / the "hold the bubble" tip was shown (each stops after 3). */
    static int peekCount(Context c) {
        return sp(c).getInt("menu_peeks", 0);
    }

    static void addPeek(Context c) {
        sp(c).edit().putInt("menu_peeks", peekCount(c) + 1).apply();
    }

    static int tipCount(Context c) {
        return sp(c).getInt("menu_tips", 0);
    }

    static void addTip(Context c) {
        sp(c).edit().putInt("menu_tips", tipCount(c) + 1).apply();
    }

    /** The ElevenLabs voice that reads replies: its id ("" = the account's first) and name. */
    static String elevenVoiceId(Context c) {
        return sp(c).getString("eleven_voice", "");
    }

    static String elevenVoiceName(Context c) {
        return sp(c).getString("eleven_voice_name", "");
    }

    static void setElevenVoice(Context c, String id, String name) {
        sp(c).edit().putString("eleven_voice", id).putString("eleven_voice_name", name).apply();
    }

    /**
     * Who reads replies aloud: "opencode" (Real OpenCode Neural AI TTS), "phone" (Android's voices),
     * "chatgpt" (ChatGPT's voice through Codex) or "elevenlabs" (an ElevenLabs voice).
     */
    static String speechEngine(Context c) {
        if (!sp(c).getBoolean("speech_engine_v2", false)) {
            String prev = sp(c).getString("speech_engine", "");
            if (prev.isEmpty() || "phone".equals(prev)) {
                sp(c).edit().putString("speech_engine", "opencode").putBoolean("speech_engine_v2", true).apply();
                return "opencode";
            }
            sp(c).edit().putBoolean("speech_engine_v2", true).apply();
        }
        return sp(c).getString("speech_engine", "opencode");
    }

    static void setSpeechEngine(Context c, String e) {
        sp(c).edit().putString("speech_engine", e).putBoolean("speech_engine_v2", true).apply();
    }

    /** Which OpenCode Neural voice reads replies ("auto", "salma", "shakir", "zariyah", "hamed", "ava", "andrew"). */
    static String openCodeVoice(Context c) {
        return sp(c).getString("opencode_voice", "auto");
    }

    static void setOpenCodeVoice(Context c, String v) {
        sp(c).edit().putString("opencode_voice", v == null || v.isEmpty() ? "auto" : v).apply();
    }

    /** Neural TTS playback rate ("+0%", "+15%", "+30%"). */
    static String speechSpeed(Context c) {
        return sp(c).getString("speech_speed", "+0%");
    }

    static void setSpeechSpeed(Context c, String rate) {
        sp(c).edit().putString("speech_speed", rate == null || rate.isEmpty() ? "+0%" : rate).apply();
    }

    /** Which ChatGPT voice reads replies. */
    static String speechVoice(Context c) {
        return sp(c).getString("speech_voice", "juniper");
    }

    static void setSpeechVoice(Context c, String v) {
        sp(c).edit().putString("speech_voice", v).apply();
    }

    /** The user's voice languages, comma-separated BCP-47 tags (first = default). */
    static String voiceLangs(Context c) {
        String d = java.util.Locale.getDefault().toLanguageTag();
        return sp(c).getString("voice_langs", d);
    }

    static void setVoiceLangs(Context c, String csv) {
        sp(c).edit().putString("voice_langs", csv).apply();
    }

    /** The language to listen for next (one of voiceLangs). */
    static String voiceLang(Context c) {
        String all = voiceLangs(c);
        String cur = sp(c).getString("voice_lang", null);
        if (cur != null && ("," + all + ",").contains("," + cur + ",")) return cur;
        return all.split(",")[0];
    }

    static void setVoiceLang(Context c, String tag) {
        sp(c).edit().putString("voice_lang", tag).apply();
    }

    static void saveBubblePos(Context c, int x, int y) {
        sp(c).edit().putInt("bx", x).putInt("by", y).apply();
    }

    /** Notification rules as JSON (see Rules). */
    static String rules(Context c) {
        return sp(c).getString("rules", "[]");
    }

    static void setRules(Context c, String json) {
        sp(c).edit().putString("rules", json).apply();
    }

    /** The rules screen's main switch: off pauses every rule. */
    static boolean rulesOn(Context c) {
        return sp(c).getBoolean("rules_on", true);
    }

    static void setRulesOn(Context c, boolean on) {
        sp(c).edit().putBoolean("rules_on", on).apply();
    }

    /** The user agreed to what notification access is for (Google Play's prominent disclosure). */
    static boolean noticeConsent(Context c) {
        return sp(c).getBoolean("notice_consent", false);
    }

    static void setNoticeConsent(Context c) {
        sp(c).edit().putBoolean("notice_consent", true).apply();
    }

    /** What the rules did lately, as JSON (see Triggers.log). */
    static String rulesLog(Context c) {
        return sp(c).getString("rules_log", "[]");
    }

    static void setRulesLog(Context c, String json) {
        sp(c).edit().putString("rules_log", json).apply();
    }

    /** The chat each rule conversation continues in, as JSON {key: chat id}. */
    static String ruleChats(Context c) {
        return sp(c).getString("rule_chats", "{}");
    }

    static void setRuleChats(Context c, String json) {
        sp(c).edit().putString("rule_chats", json).apply();
    }

    /** The rules' replies waiting for the user's OK, as JSON (see Waiting). */
    static String waiting(Context c) {
        return sp(c).getString("waiting", "[]");
    }

    static void setWaiting(Context c, String json) {
        sp(c).edit().putString("waiting", json).apply();
    }

    /** Rocket Mode (وضع الصاروخ): ultra-fast lean prompt, pre-warmed Linux & snappier screen settle waits. */
    static boolean rocketMode(Context c) {
        return sp(c).getBoolean("rocket_mode", true);
    }

    static void setRocketMode(Context c, boolean on) {
        sp(c).edit().putBoolean("rocket_mode", on).apply();
        Helper.warm(c);
        OpenCodeDaemon.ensureWarm(c, null);
    }

    /** Deep Thinking Mode (وضع التفكير العميق): on-demand toggle (🧠); defaults to off so normal chat & calls stay instant. */
    static boolean thinkingMode(Context c) {
        return sp(c).getBoolean("thinking_mode_v2", false);
    }

    static void setThinkingMode(Context c, boolean on) {
        sp(c).edit().putBoolean("thinking_mode_v2", on).apply();
        if (on) sp(c).edit().putBoolean("show_thinking", true).apply();
        Helper.warm(c);
    }

    /** Live Thinking display (إظهار التفكير المباشر): streams the model's reasoning live while it thinks. */
    static boolean showThinking(Context c) {
        return sp(c).getBoolean("show_thinking", true);
    }

    static void setShowThinking(Context c, boolean on) {
        sp(c).edit().putBoolean("show_thinking", on).apply();
    }

    /** Live word/chunk streaming for replies so answers appear instantly as tokens arrive. */
    static boolean liveStream(Context c) {
        return sp(c).getBoolean("live_stream", true);
    }

    static void setLiveStream(Context c, boolean on) {
        sp(c).edit().putBoolean("live_stream", on).apply();
    }

    /** Smart Quick-Action chips bar above the chat message box. */
    static boolean quickPromptsBar(Context c) {
        return sp(c).getBoolean("quick_prompts_bar", true);
    }

    static void setQuickPromptsBar(Context c, boolean on) {
        sp(c).edit().putBoolean("quick_prompts_bar", on).apply();
    }

    /** Active AI Persona ("default", "coder", "brief", "analyst", "arabic"). */
    static String aiPersona(Context c) {
        return sp(c).getString("ai_persona", "default");
    }

    static void setAiPersona(Context c, String persona) {
        sp(c).edit().putString("ai_persona", persona == null ? "default" : persona).apply();
        Helper.warm(c);
        OpenCodeDaemon.ensureWarm(c, null);
    }

    static String personaInstruction(Context c) {
        switch (aiPersona(c)) {
            case "coder":
                return "Act as a senior software engineer & Android/Linux architect. Write clean, production-grade code, explain technical edge cases concisely, and verify commands carefully.";
            case "brief":
                return "Be ultra-concise and direct. Answer in 1-3 short bullet points or one crisp sentence with zero filler.";
            case "analyst":
                return "Think deeply and systematically step-by-step. Break complex problems into clear structured points, weigh trade-offs, and give thorough, accurate answers.";
            case "arabic":
                return "تحدث دائماً باللغة العربية الواضحة والودودة بأسلوب سلس ومفهوم وعملي، واشرح الخطوات ببساطة وسرعة.";
            case "egyptian":
                return "اتكلم باللهجة المصرية الودودة والذكية والواضحة، واشرح أي حاجة ببساطة وبطريقة عملية ومختصرة من غير تعقيد.";
            case "tutor":
                return "Act as a patient, engaging master teacher. Explain concepts clearly with vivid examples, step-by-step reasoning, and quick takeaways in the user's language.";
            default:
                return "";
        }
    }

    /** Saved / pinned messages ({title, text, ts}) for quick reference across chats. */
    static java.util.List<String[]> pinnedMessages(Context c) {
        java.util.List<String[]> list = new java.util.ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("pinned_messages", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null && !o.optString("text").isEmpty()) {
                    list.add(new String[]{o.optString("title", "MH Agent"), o.optString("text"), o.optString("time", "")});
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    static void addPinnedMessage(Context c, String chatTitle, String text) {
        if (text == null || text.trim().isEmpty()) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("pinned_messages", "[]"));
            String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date());
            org.json.JSONArray next = new org.json.JSONArray();
            next.put(new org.json.JSONObject()
                    .put("title", chatTitle == null || chatTitle.trim().isEmpty() ? "MH Agent" : chatTitle.trim())
                    .put("text", text.trim())
                    .put("time", stamp));
            for (int i = 0; i < arr.length() && i < 99; i++) next.put(arr.get(i));
            sp(c).edit().putString("pinned_messages", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void removePinnedMessage(Context c, int idx) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("pinned_messages", "[]"));
            org.json.JSONArray next = new org.json.JSONArray();
            for (int i = 0; i < arr.length(); i++) if (i != idx) next.put(arr.get(i));
            sp(c).edit().putString("pinned_messages", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** User-saved custom 1-tap quick prompts as {title, prompt} pairs. */
    static java.util.List<String[]> customPrompts(Context c) {
        java.util.List<String[]> list = new java.util.ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("custom_prompts", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null && !o.optString("title").isEmpty() && !o.optString("prompt").isEmpty()) {
                    list.add(new String[]{o.optString("title"), o.optString("prompt")});
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    static void addCustomPrompt(Context c, String title, String prompt) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("custom_prompts", "[]"));
            arr.put(new org.json.JSONObject().put("title", title.trim()).put("prompt", prompt.trim()));
            sp(c).edit().putString("custom_prompts", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void removeCustomPrompt(Context c, int idx) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp(c).getString("custom_prompts", "[]"));
            org.json.JSONArray next = new org.json.JSONArray();
            for (int i = 0; i < arr.length(); i++) if (i != idx) next.put(arr.get(i));
            sp(c).edit().putString("custom_prompts", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }
}
