package com.mh.agent;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

import static com.mh.agent.Ui.*;

/**
 * Settings: a menu (the setup card, then one row per page) and, with the extra "page", one of its pages: agents and
 * models, bubble and chat, voice, safety and approvals, background and automation, tools and connections,
 * appearance, backup and about. One long screen of everything had become hard to find anything on.
 */
public class SetupActivity extends Screen implements Account.Listener, SshServer.Listener,
        CodexRemote.Listener, Browser.Listener, Connections.Listener {
    private ScrollView scroll;
    private LinearLayout list;
    /** Setup card open state; null = automatic (open until all steps are done). */
    private Boolean setupOpen;
    /** The page shown (see pages()); null: the menu. */
    private String page;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = getIntent().getStringExtra("page");
        build();
    }

    private void build() {
        LinearLayout root = column(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        if (page != null) { // a page: Back and its name on top, no tabs below
            LinearLayout top = row(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.setPaddingRelative(dp(this, 4), dp(this, 4), dp(this, 16), dp(this, 4));
            android.widget.ImageButton back = iconButton(this, R.drawable.ms_arrow_back, getString(R.string.perms_back));
            back.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 44), dp(this, 44)));
            back.setOnClickListener(v -> finish());
            top.addView(back);
            TextView t = title(this, pageTitle(), 18);
            t.setPaddingRelative(dp(this, 6), 0, 0, 0);
            top.addView(t, weight1());
            root.addView(top, full());
        }
        scroll = new ScrollView(this);
        list = column(this);
        list.setPaddingRelative(0, dp(this, 12), 0, dp(this, 24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        if (page == null) root.addView(bottomNav(this, NAV_SETTINGS, ChatHub.get(this).runningCount()), full());
        setContentView(root);
    }

    /** ElevenLabs' sign-in ended while the user was away (on its approval page): shown once they're back, if still so. */
    private static String elevenPending;

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) elevenBack();
    }

    /**
     * Back from ElevenLabs' approval page, which put the new key on the clipboard (readable now, with MH Agent in front):
     * taken; else what the sign-in said, if it ended meanwhile.
     */
    private void elevenBack() {
        if (ElevenLabs.takeFromClipboard(this)) {
            elevenPending = null;
            android.widget.Toast.makeText(this, R.string.voice_elevenlabs_signed_in, android.widget.Toast.LENGTH_SHORT).show();
            render();
            return;
        }
        String err = elevenPending;
        elevenPending = null;
        if (err != null) ElevenLabs.stopExpecting(); // (seen: a key copied from here on is the user's own business)
        if (err != null && !isFinishing() && !ElevenLabs.signedIn(this)) messageSheet(this, getString(R.string.voice_elevenlabs_not_signed_in),
                err, getString(R.string.voice_elevenlabs_paste_key), false, this::elevenKeySheet);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        Account.addListener(this);
        if (GitHub.login == null && Linux.installed(this)) GitHub.refresh(this); // for the GitHub row, next time it's drawn
        SshServer.addListener(this);
        CodexRemote.addListener(this);
        Browser.addListener(this);
        Connections.addListener(this);
        Account.OPENCODE.refreshIfStale(this);
        Account.CODEX.refreshIfStale(this);
        Account.AGY.refreshIfStale(this);
        Account.GROK.refreshIfStale(this);
        Account.COPILOT.refreshIfStale(this);
        Account.PI.refreshIfStale(this);
        render();
        RestrictedAccess.onResumeCheck(this);
    }

    @Override
    protected void onPause() {
        Account.removeListener(this);
        SshServer.removeListener(this);
        CodexRemote.removeListener(this);
        Browser.removeListener(this);
        Connections.removeListener(this);
        super.onPause();
    }

    @Override
    public void onCodexRemoteChanged() {
        if ("tools".equals(page) && !isFinishing() && !isDestroyed()) render();
    }

    /** The browser's state as last shown: its tabs change often, and only the state matters here. */
    private String browserShown;

    @Override
    public void onBrowserChanged() {
        String now = Browser.state + Browser.detail;
        // (only the page that shows the browser: on the others nothing of it is drawn, and browserShown stays unset)
        if (!"background".equals(page) || now.equals(browserShown) || isFinishing() || isDestroyed()) return;
        render();
    }

    /** A connection's check ended or OpenRouter said its balance: the Agents and models page shows both. */
    @Override
    public void onConnectionsChanged() {
        if ("agents".equals(page) && !isFinishing() && !isDestroyed()) render();
    }

    @Override
    public void onSshChanged() {
        if ("tools".equals(page) && !isFinishing() && !isDestroyed()) render();
    }

    @Override
    public void onAccountChanged() {
        if (!isFinishing() && !isDestroyed()) render();
    }

    /** Appearance changed on this screen: restyle everything in place, keeping the scroll position. */
    private static final int REQ_FACE = 1;

    private void pickFace() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE), REQ_FACE);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, R.string.chat_no_app_for_action, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_FACE || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            boolean ok, big = false;
            try {
                big = Face.save(this, uri);
                ok = true;
            } catch (Exception e) {
                ok = false;
            }
            final boolean saved = ok, tooBig = big;
            runOnUiThread(() -> {
                if (!saved) {
                    Toast.makeText(this, R.string.setup_face_unreadable, Toast.LENGTH_LONG).show();
                    return;
                }
                if (tooBig) Toast.makeText(this, R.string.setup_face_too_big, Toast.LENGTH_LONG).show();
                Prefs.setFace(this, "picture");
                faceChanged();
            });
        }).start();
    }

    /** The bubble, and these settings, show the face just picked. */
    private void faceChanged() {
        MhService svc = MhService.get();
        if (svc != null) svc.applyFace();
        if (!isFinishing() && !isDestroyed()) render();
    }

    private void themeChanged() {
        Theme.changed(this);
        rethemed();
        int y = scroll.getScrollY();
        build();
        render();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private static final class Step {
        String title, body, action, action2;
        Boolean done;
        View.OnClickListener l, l2;
    }

    private void render() {
        if (isFinishing() || isDestroyed()) return;
        list.removeAllViews();
        if (page == null) {
            menu();
            return;
        }
        switch (page) {
            case "agents":
                agentSection();
                break;
            case "bubble":
                bubbleSection();
                break;
            case "voice":
                voiceSection();
                readAloudSection();
                break;
            case "safety":
                safetySection();
                break;
            case "background":
                automationSection();
                browserSection();
                break;
            case "tools":
                connectionsSection();
                phoneToolsSection();
                remoteSection();
                break;
            case "appearance":
                appearanceSection();
                break;
            default: // "about"
                aboutSection();
                footer();
                break;
        }
    }

    /** {page, icon, title, what is on it}: the Settings menu, in its order. */
    private Object[][] pages() {
        return new Object[][]{
                {"appearance", R.drawable.ms_image, R.string.setup_appearance, R.string.settings_appearance_sub},
                {"agents", R.drawable.ms_auto_awesome, R.string.settings_agents, R.string.settings_agents_sub},
                {"voice", R.drawable.ms_mic, R.string.setup_voice, R.string.settings_voice_sub},
                {"safety", R.drawable.ms_shield_person, R.string.settings_safety, R.string.settings_safety_sub},
                {"tools", R.drawable.ms_terminal, R.string.settings_tools, R.string.settings_tools_sub},
                {"background", R.drawable.ms_layers, R.string.settings_background, R.string.settings_background_sub},
                {"about", R.drawable.ms_backup, R.string.settings_about, R.string.settings_about_sub},
        };
    }

    private String pageTitle() {
        for (Object[] p : pages()) if (p[0].equals(page)) return getString((Integer) p[2]);
        return getString(R.string.setup_settings_title);
    }

    /** The first screen: the setup card, then one row per page. */
    private void menu() {
        LinearLayout head = column(this);
        head.setPaddingRelative(dp(this, 20), dp(this, 8), dp(this, 20), dp(this, 4));
        TextView big = largeTitle(this, getString(R.string.setup_settings_title));
        big.setPaddingRelative(0, dp(this, 12), 0, 0);
        head.addView(big);
        TextView sub = text(this, getString(R.string.setup_settings_subtitle), 14, TEXT2);
        sub.setPaddingRelative(0, dp(this, 4), 0, 0);
        head.addView(sub);
        list.addView(head, full());
        setupSection();
        LinearLayout m = card();
        boolean first = true;
        for (Object[] p : pages()) {
            if (!first) m.addView(divider(), lineParams());
            first = false;
            final String id = (String) p[0];
            // (not navRow: what is on the page takes two lines, in the text's own font)
            LinearLayout r = row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 12), dp(this, 14));
            r.setBackgroundResource(ripple(this, false));
            FrameLayout ic = new FrameLayout(this);
            ic.setBackground(rounded(this, CARD2, 12));
            ic.addView(icon(this, (Integer) p[1], MUTED, 22), new FrameLayout.LayoutParams(dp(this, 22), dp(this, 22), Gravity.CENTER));
            r.addView(ic, new LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)));
            LinearLayout t = column(this);
            t.setPaddingRelative(dp(this, 14), 0, dp(this, 8), 0);
            t.addView(title(this, getString((Integer) p[2]), 16));
            TextView what = text(this, getString((Integer) p[3]), 13, MUTED);
            what.setMaxLines(2);
            what.setEllipsize(android.text.TextUtils.TruncateAt.END);
            what.setPaddingRelative(0, dp(this, 2), 0, 0);
            t.addView(what);
            r.addView(t, weight1());
            r.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 22));
            r.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class).putExtra("page", id)));
            m.addView(r, full());
        }
        addCard(m);
        creditsSection();
        footer();
    }

    /** The setup card: what is still to do before MH Agent works, or that all of it is done. */
    private void setupSection() {
        boolean a11y = SetupState.accessibilityEnabled(this);
        String backend = Prefs.backend(this);
        Account acc = Account.of(backend);
        Step[] steps = new Step[5];

        String a11yText = getString(R.string.setup_step_a11y_body);
        if (!a11y && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            a11yText += "\n\n" + getString(R.string.setup_step_a11y_restricted);
        }
        steps[0] = step(getString(R.string.setup_step_a11y_title), a11yText, a11y,
                a11y ? null : getString(R.string.setup_open_settings), v -> openAccessibilitySettings(this),
                a11y || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ? null : getString(R.string.a11y_unlock_btn),
                v -> RestrictedAccess.showUnlockSheet(this));

        boolean installed = SetupState.installed(this, backend);
        boolean signed = SetupState.signedIn(this, backend);
        String signText = acc.opencode()
                ? getString(signed ? R.string.setup_step_signin_opencode_done : R.string.setup_step_signin_opencode)
                : signed ? (acc.email.isEmpty() ? getString(R.string.setup_step_signin_done)
                : getString(R.string.setup_step_signin_done_email, acc.email))
                : getString(acc.grok() ? R.string.setup_step_signin_grok
                : acc.copilot() ? R.string.setup_step_signin_copilot : acc.pi() ? R.string.setup_step_signin_pi
                : R.string.setup_step_signin_codex);
        // Codex and Pi also run on a service saved in MH Agent
        // a saved one this agent can't use: say so, and offer the agent that can
        Providers.P misfit = !signed && "codex".equals(backend) ? Providers.mismatch(backend) : null;
        java.util.List<String> keyAgents = new java.util.ArrayList<>();
        if (misfit != null) {
            java.util.List<String> keys = new java.util.ArrayList<>(), fit = new java.util.ArrayList<>();
            for (Providers.P k : Providers.all()) if (!OnPhone.ID.equals(k.id)) keys.add(k.name);
            for (Account a : Account.ALL) {
                if (!Providers.forAgent(a.agent).isEmpty()) {
                    keyAgents.add(a.agent);
                    fit.add(a.name());
                }
            }
            signText += "\n\n" + getString(R.string.setup_step_signin_key_mismatch, acc.name(),
                    android.text.TextUtils.join(", ", keys), android.text.TextUtils.join(", ", fit));
        } else if (!signed && ("codex".equals(backend) || acc.pi())) {
            signText += "\n\n" + getString(R.string.setup_step_signin_api_key);
        }
        // the default agent isn't signed in, but others are: making one of them the default is enough
        java.util.List<String> ready = new java.util.ArrayList<>();
        for (Account a : Account.ALL) if (!a.agent.equals(backend) && SetupState.signedIn(this, a.agent)) ready.add(a.agent);
        if (!signed && !ready.isEmpty() && misfit == null) {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (String r : ready) names.add(Account.nameOf(r));
            signText += "\n\n" + getString(R.string.setup_step_signin_others, acc.name(), android.text.TextUtils.join(", ", names));
        }
        // no key and no other agent ready: OpenCode's free models need no account at all
        boolean offerFree = !signed && misfit == null && ready.isEmpty() && !acc.opencode();
        if (offerFree) signText += "\n\n" + getString(R.string.setup_step_signin_free);
        // what can answer instead: the agents already ready, and those that can use the saved key
        java.util.List<String> choices = new java.util.ArrayList<>(signed ? new java.util.ArrayList<String>() : ready);
        for (String a : keyAgents) if (!choices.contains(a)) choices.add(a);
        if (offerFree) choices.add("opencode");
        steps[2] = step(getString(R.string.setup_step_signin_title), signText,
                installed ? signed : null, installed && !signed ? getString(R.string.setup_sign_in) : null,
                v -> openAgent(backend),
                choices.isEmpty() ? null : choices.size() == 1 ? getString(R.string.setup_use_agent, Account.nameOf(choices.get(0)))
                        : getString(R.string.setup_switch_default),
                v -> {
                    if (choices.size() == 1) useInstead(choices.get(0), misfit);
                    else switchDefaultSheet(choices, misfit);
                });

        // a saved key or server the default agent can't use: say so already here, with the agent that can, so nobody
        // installs an agent they then can't use with it
        String installText = installed ? getString(R.string.setup_step_install_done, acc.name())
                : acc.step == Account.Step.INSTALLING ? acc.detail
                : Ui.downloadNote(this, getString(acc.opencode()
                ? R.string.setup_step_install_opencode : acc.grok() ? R.string.setup_step_install_grok
                : acc.copilot() ? R.string.setup_step_install_copilot : acc.pi() ? R.string.setup_step_install_pi
                : R.string.setup_step_install_codex, acc.name()));
        boolean offerOther = !installed && misfit != null && !keyAgents.isEmpty() && acc.step != Account.Step.INSTALLING;
        if (offerOther) {
            java.util.List<String> keys = new java.util.ArrayList<>(), fit = new java.util.ArrayList<>();
            for (Providers.P k : Providers.all()) if (!OnPhone.ID.equals(k.id)) keys.add(k.name);
            for (String a : keyAgents) fit.add(Account.nameOf(a));
            installText += "\n\n" + getString(R.string.setup_step_signin_key_mismatch, acc.name(),
                    android.text.TextUtils.join(", ", keys), android.text.TextUtils.join(", ", fit));
        }
        steps[1] = step(getString(R.string.setup_step_install_title, acc.name()), installText,
                installed, installed || acc.step == Account.Step.INSTALLING ? null : getString(R.string.setup_install),
                v -> openAgent(backend),
                !offerOther ? null : keyAgents.size() == 1 ? getString(R.string.setup_use_agent, Account.nameOf(keyAgents.get(0)))
                        : getString(R.string.setup_switch_default),
                v -> {
                    if (keyAgents.size() == 1) useInstead(keyAgents.get(0), misfit);
                    else switchDefaultSheet(keyAgents, misfit);
                });

        boolean buddyBg = SetupState.batteryOk(this);
        steps[3] = step(getString(R.string.setup_step_background_title), getString(buddyBg
                        ? R.string.setup_step_background_done : R.string.setup_step_background_body),
                buddyBg, buddyBg ? null : getString(R.string.setup_allow), v -> startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))),
                null, null);

        boolean replied = Prefs.hadReply(this);
        steps[4] = step(getString(R.string.setup_step_try_title), getString(replied ? R.string.setup_step_try_done
                        : a11y && signed ? R.string.setup_step_try_body : R.string.setup_step_try_wait),
                replied ? Boolean.TRUE : null, null, null, null, null);
        setupCard(steps);

    }

    /** Appearance: light or dark, the accent, the surface, MH Agent's look. */
    private void appearanceSection() {
        LinearLayout ap = card();
        ap.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 16));
        ap.addView(fieldLabel(getString(R.string.setup_theme_mode), null));
        ap.addView(segmented(this, Theme.modes(this), Prefs.themeMode(this), false, v -> {
            Prefs.setThemeMode(this, v);
            themeChanged();
        }), topGap(8));
        ap.addView(fieldLabel(getString(R.string.setup_accent), Theme.hex(Prefs.accent(this))), topGap(18));
        ap.addView(swatches(), topGap(10));
        ap.addView(fieldLabel(getString(R.string.setup_surface), null), topGap(18));
        ap.addView(segmented(this, Theme.surfaces(this), Prefs.surface(this), false, v -> {
            Prefs.setSurface(this, v);
            themeChanged();
        }), topGap(8));
        TextView sn = text(this, getString(R.string.setup_surface_note), 13, MUTED);
        ap.addView(sn, topGap(8));
        // MH Agent's floating bubble icon: 5 built-in designs + custom picture/GIF
        String curFace = Prefs.face(this);
        boolean customPic = "picture".equals(curFace) && Face.picture(this) != null;
        ap.addView(fieldLabel(getString(R.string.setup_face), null), topGap(18));
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout gallery = row(this);
        Object[][] styles = new Object[][]{
                {"buddy", R.drawable.bubble_face, getString(R.string.face_style_orb)},
                {"neon", R.drawable.bubble_preset_neon, getString(R.string.face_style_neon)},
                {"cyber", R.drawable.bubble_preset_cyber, getString(R.string.face_style_cyber)},
                {"quantum", R.drawable.bubble_preset_quantum, getString(R.string.face_style_quantum)},
                {"gold", R.drawable.bubble_preset_gold, getString(R.string.face_style_gold)},
                {"picture", 0, getString(R.string.setup_face_picture)},
        };
        for (int i = 0; i < styles.length; i++) {
            final String key = (String) styles[i][0];
            final int res = (Integer) styles[i][1];
            final String lbl = (String) styles[i][2];
            boolean sel = "picture".equals(key) ? customPic
                    : key.equals(curFace) || ("buddy".equals(key) && Face.presetRes(curFace) == 0 && !customPic);
            LinearLayout item = column(this);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPaddingRelative(dp(this, 6), dp(this, 8), dp(this, 6), dp(this, 8));
            item.setBackground(outlined(this, sel ? ACCENT_SOFT : CARD2, 16, sel ? ACCENT : 0, sel ? 2 : 0));
            FrameLayout ring = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if ("picture".equals(key)) {
                android.graphics.Bitmap savedBmp = Face.saved(this)
                        ? android.graphics.BitmapFactory.decodeFile(new java.io.File(getFilesDir(), "face.png").getPath())
                        : null;
                if (savedBmp != null) {
                    iv.setImageBitmap(savedBmp);
                    ring.addView(iv, new FrameLayout.LayoutParams(dp(this, 44), dp(this, 44), Gravity.CENTER));
                } else {
                    ring.setBackground(oval(CARD));
                    ring.addView(icon(this, R.drawable.ms_add, ACCENT_TEXT, 22),
                            new FrameLayout.LayoutParams(dp(this, 22), dp(this, 22), Gravity.CENTER));
                }
            } else {
                iv.setImageResource(res);
                ring.addView(iv, new FrameLayout.LayoutParams(dp(this, 44), dp(this, 44), Gravity.CENTER));
            }
            item.addView(ring, new LinearLayout.LayoutParams(dp(this, 46), dp(this, 46)));
            TextView tv = single(text(this, lbl, 11, sel ? ACCENT_TEXT : MUTED));
            tv.setGravity(Gravity.CENTER);
            tv.setPaddingRelative(0, dp(this, 6), 0, 0);
            item.addView(tv, new LinearLayout.LayoutParams(dp(this, 64), LinearLayout.LayoutParams.WRAP_CONTENT));
            item.setOnClickListener(v -> {
                if ("picture".equals(key) && !Face.saved(this)) {
                    pickFace();
                } else {
                    Prefs.setFace(this, key);
                    faceChanged();
                }
            });
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(this, 76), LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) ip.setMarginStart(dp(this, 8));
            gallery.addView(item, ip);
        }
        hsv.addView(gallery);
        ap.addView(hsv, topGap(10));
        ap.addView(text(this, getString(R.string.setup_face_note) + " " + getString(R.string.setup_face_gif), 13, MUTED),
                topGap(8));
        if (customPic) {
            TextView change = text(this, getString(R.string.setup_face_change), 14, ACCENT_TEXT);
            change.setPaddingRelative(0, dp(this, 4), 0, dp(this, 4));
            change.setOnClickListener(v -> pickFace());
            ap.addView(change, topGap(6));
        }
        if (customPic && Face.animated(this)) { // how an animated picture plays on the bubble (issue #68)
            ap.addView(fieldLabel(getString(R.string.setup_face_anim), null), topGap(14));
            ap.addView(segmented(this, new String[][]{{"loop", getString(R.string.setup_face_anim_loop)},
                    {"once", getString(R.string.setup_face_anim_once)}, {"off", getString(R.string.setup_face_anim_off)}},
                    Prefs.faceAnim(this), false, v -> {
                        Prefs.setFaceAnim(this, v);
                        faceChanged();
                    }), topGap(8));
            ap.addView(text(this, getString(R.string.setup_face_anim_note), 13, MUTED), topGap(8));
        }
        addCard(ap);

    }

    /**
     * Agents and models: what new chats use (the default agent and its model) and what safety checks run on, then
     * everything that's connected (plans, services, models on this phone) with its state and what it costs,
     * Add a connection, the agents installed, GitHub and the download server. Each row opens the screen that already
     * sets that thing up.
     */
    private void agentSection() {
        TextView lead = text(this, getString(R.string.agents_lead), 15, TEXT2);
        lead.setPaddingRelative(dp(this, 20), 0, dp(this, 20), 0);
        list.addView(lead, full());

        // ---- new chats use
        String backend = Prefs.backend(this);
        list.addView(sectionLabel(this, getString(R.string.agents_new_chats)));
        LinearLayout nc = card();
        nc.setPaddingRelative(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 14));
        LinearLayout top = row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(agentTile(this, backend));
        LinearLayout tt = column(this);
        tt.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        tt.addView(title(this, Account.nameOf(backend), 17));
        String d = Models.agentDefault(backend);
        tt.addView(single(text(this, d.isEmpty() ? getString(R.string.agents_model_default) : Models.label(backend, d), 14, TEXT2)));
        boolean ready = SetupState.signedIn(this, backend);
        String on = ready ? runsOn(backend, d) : getString(R.string.agents_not_set_up);
        if (!on.isEmpty()) tt.addView(single(text(this, on, 13, ready ? MUTED : ERR)));
        top.addView(tt, weight1());
        top.addView(pill(getString(R.string.agents_change), v -> pickAgentSheet()));
        nc.addView(top, full());
        View line = divider();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1));
        lp.topMargin = dp(this, 14);
        nc.addView(line, lp);
        nc.addView(protect(smallJobsRow()), full()); // what checks the agents' taps: the user's own choice
        addCard(nc);

        // ---- connected
        list.addView(sectionLabel(this, getString(R.string.agents_connected)));
        LinearLayout g = card();
        for (Object[] c : connected()) {
            if (g.getChildCount() > 0) g.addView(divider(), lineParams());
            g.addView(connectionRow((View) c[0], (String) c[1], (String) c[2], (String) c[3], (Integer) c[4], (String) c[5],
                    (View.OnClickListener) c[6]), full());
        }
        if (g.getChildCount() == 0) {
            TextView none = text(this, getString(R.string.agents_none_connected), 15, MUTED);
            none.setPaddingRelative(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 16));
            g.addView(none, full());
        }
        addCard(g);
        for (Providers.P p : Providers.all()) { // the check's warning: it answered, but can't use the phone
            if (p.off || OnPhone.ID.equals(p.id) || !Connections.noTools(this, p.id)) continue;
            LinearLayout w = card();
            w.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 4));
            LinearLayout wr = row(this);
            wr.setGravity(Gravity.TOP);
            wr.addView(icon(this, R.drawable.ms_warning, ERR, 20));
            LinearLayout wt = column(this);
            wt.setPaddingRelative(dp(this, 12), 0, 0, 0);
            wt.addView(text(this, getString(R.string.conn_no_tools_warning, p.name), 14, TEXT2));
            TextView see = text(this, getString(R.string.agents_see_what), 14, ACCENT_TEXT);
            see.setTypeface(sans(this, 600));
            see.setMinHeight(dp(this, 44));
            see.setGravity(Gravity.CENTER_VERTICAL);
            see.setOnClickListener(v -> startActivity(new Intent(this, ConnectionActivity.class).putExtra("id", p.id)));
            wt.addView(see, wrap());
            wr.addView(wt, weight1());
            w.addView(wr, full());
            LinearLayout.LayoutParams wp = full();
            wp.setMargins(dp(this, 16), dp(this, 10), dp(this, 16), 0);
            list.addView(w, wp);
        }
        Button add = button(this, getString(R.string.agents_add), true);
        add.setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(R.drawable.ms_add, ON_ACCENT), null, null, null);
        add.setOnClickListener(v -> startActivity(new Intent(this, AddConnectionActivity.class)));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 54));
        ap.setMargins(dp(this, 16), dp(this, 16), dp(this, 16), 0);
        list.addView(add, ap);

        // ---- agents installed
        list.addView(sectionLabel(this, getString(R.string.agents_installed)));
        LinearLayout ai = card();
        ai.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        Ui.Flow chips = new Ui.Flow(this, 8);
        for (Account a : Account.ALL) chips.addView(agentChip(a));
        ai.addView(chips, full());
        TextView why = text(this, getString(R.string.agents_installed_info), 13, MUTED);
        ai.addView(why, topGap(12));
        addCard(ai);

        // ---- more
        list.addView(sectionLabel(this, getString(R.string.agents_more)));
        LinearLayout more = card();
        boolean gh = GitHub.login != null && !GitHub.login.isEmpty();
        more.addView(valueRow("GitHub", gh ? "@" + GitHub.login : getString(R.string.agents_github_none),
                v -> startActivity(new Intent(this, GitHubActivity.class))), full());
        more.addView(divider(), lineParams());
        // what a chat on Default uses, per agent (issue #20)
        int set = 0;
        for (Account one : Account.ALL) if (!Models.agentDefault(one.agent).isEmpty()) set++;
        more.addView(valueRow(getString(R.string.api_keys_defaults), set == 0 ? getString(R.string.api_keys_own_default)
                : getResources().getQuantityString(R.plurals.agents_defaults_set, set, set), v -> defaultsSheet(this)), full());
        more.addView(divider(), lineParams());
        // where MH Agent's Linux downloads from: Alpine's and npm's own servers, a mirror in the country, or the user's own
        more.addView(valueRow(getString(R.string.setup_mirror), mirrorLabel(Mirrors.current(this)), v -> mirrorSheet()), full());
        addCard(more);
    }

    /** What the default agent's chats run on, "" when its model line says it already. */
    private String runsOn(String agent, String model) {
        if (Providers.of(model) != null) return ""; // "… via OpenRouter"
        Account a = Account.of(agent);
        switch (agent) {
            case "codex": return SetupState.planSignedIn(this, agent) ? getString(R.string.agents_on_chatgpt) : "";
            case "agy": return getString(R.string.agents_on_google);
            case "grok": return getString(R.string.agents_on_grok);
            case "copilot": return getString(R.string.agents_on_copilot);
            default: return a.plan.isEmpty() ? "" : getString(R.string.agents_on, a.planLabel()); // OpenCode, Pi
        }
    }

    /** The model the smart reviewer runs on, for chats of the default agent (Reviewer.harness). */
    private View smallJobsRow() {
        String h = Reviewer.harness(this, Prefs.backend(this));
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(0, dp(this, 12), 0, 0);
        LinearLayout t = column(this);
        t.setPaddingRelative(0, 0, dp(this, 8), 0);
        r.addView(t, weight1());
        if (h == null) {
            t.addView(title(this, getString(R.string.agents_small_none), 15));
            t.addView(text(this, getString(R.string.agents_small_none_info), 13, MUTED));
            return r;
        }
        String m = Prefs.reviewerModel(this, h);
        String shown = !m.isEmpty() ? Models.label(h, m) : getString(R.string.agents_small_codex);
        t.addView(title(this, getString(R.string.agents_small, shown), 15));
        t.addView(text(this, getString(m.isEmpty() ? R.string.agents_small_info_cheap : R.string.agents_small_info,
                Account.nameOf(h)), 13, MUTED));
        r.addView(pill(getString(R.string.agents_change), v -> modelSheet(this, h, m,
                getString(R.string.reviewer_default_codex), false, picked -> {
                    Prefs.setReviewerModel(this, h, picked);
                    render();
                })));
        return r;
    }

    /** The default agent: the ones ready to answer, then the others, which lead to their setup. Then its model. */
    private void pickAgentSheet() {
        LinearLayout c = column(this);
        TextView h = title(this, getString(R.string.agents_pick_title), 18);
        h.setPaddingRelative(0, 0, 0, dp(this, 8));
        c.addView(h);
        final Dialog[] d = new Dialog[1];
        java.util.Set<String> off = notReady();
        for (int pass = 0; pass < 2; pass++) {
            for (Account a : Account.ALL) {
                boolean ready = !off.contains(a.agent);
                if (ready != (pass == 0)) continue;
                LinearLayout r = row(this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPaddingRelative(dp(this, 4), dp(this, 10), dp(this, 4), dp(this, 10));
                r.setBackgroundResource(ripple(this, false));
                r.addView(agentTile(this, a.agent));
                LinearLayout t = column(this);
                t.setPaddingRelative(dp(this, 14), 0, 0, 0);
                LinearLayout nm = row(this);
                nm.setGravity(Gravity.CENTER_VERTICAL);
                nm.addView(title(this, a.name(), 15));
                if (a.freeTier()) {
                    LinearLayout.LayoutParams fp = wrap();
                    fp.setMarginStart(dp(this, 8));
                    nm.addView(freeTag(this), fp);
                }
                t.addView(nm);
                t.addView(text(this, ready ? a.tagline() : getString(R.string.agents_pick_set_up), 13, MUTED));
                r.addView(t, weight1());
                if (a.agent.equals(Prefs.backend(this))) r.addView(icon(this, R.drawable.ms_check, ACCENT, 22));
                if (!ready) r.setAlpha(0.6f);
                r.setOnClickListener(v -> {
                    d[0].dismiss();
                    if (!ready) {
                        openAgent(a.agent);
                        return;
                    }
                    Prefs.setBackend(this, a.agent);
                    render();
                    pickDefault(this, a.agent, this::render); // then its model (closed: it keeps the one it has)
                });
                c.addView(r, full());
            }
        }
        d[0] = bottomSheet(this, c);
        d[0].show();
    }

    /**
     * Everything that's set up and usable, as rows {tile, name, runs in, status, status color, cost, on tap}: the
     * agents' own sign-ins, the services, the models on this phone. A cost MH Agent can't know (a provider
     * connected inside OpenCode or Pi) is left blank rather than guessed.
     */
    private List<Object[]> connected() {
        List<Object[]> out = new ArrayList<>();
        String signedIn = getString(R.string.conn_status_signed_in), freeOrPlan = getString(R.string.agents_cost_free_or_plan);
        if (SetupState.signedIn(this, "opencode")) {
            out.add(plan("opencode", getString(R.string.conn_opencode_free), getString(R.string.conn_status_ready),
                    getString(R.string.agents_cost_free)));
            String p = Account.OPENCODE.plan; // providers connected in OpenCode itself: a plan or a key, MH Agent can't tell
            if (!p.isEmpty() && !"free models".equals(p)) out.add(plan("opencode", p, signedIn, ""));
        }
        if (SetupState.planSignedIn(this, "codex")) out.add(plan("codex", getString(R.string.agents_chatgpt_plan), signedIn,
                getString(R.string.agents_cost_subscription)));
        // (these three have free use within limits and paid plans; which one the account has, they don't say)
        if (SetupState.signedIn(this, "agy")) out.add(plan("agy", getString(R.string.agents_google), signedIn, freeOrPlan));
        if (SetupState.signedIn(this, "grok")) out.add(plan("grok", getString(R.string.agents_grok), signedIn, freeOrPlan));
        if (SetupState.signedIn(this, "copilot")) out.add(plan("copilot", getString(R.string.agents_copilot), signedIn, freeOrPlan));
        if (SetupState.ownModels(this, "pi")) { // (not when Pi is there for MH Agent's services alone: their rows say so)
            // one row per provider Pi is signed in to: a plan when it's an account's sign-in, else a key
            String types = Account.PI.piTypes;
            if (types.isEmpty()) out.add(plan("pi", Account.PI.planLabel(), signedIn, ""));
            else for (String t : types.split(",")) {
                String id = t.trim().replaceFirst(":.*", "");
                if (id.isEmpty()) continue;
                boolean account = Account.PI.piPlan(id);
                String name = !account ? Account.piName(id) : "anthropic".equals(id) ? getString(R.string.agents_claude_plan)
                        : "openai-codex".equals(id) ? getString(R.string.agents_chatgpt_plan)
                        : "github-copilot".equals(id) ? getString(R.string.agents_copilot) : Account.piName(id);
                out.add(plan("pi", name, account ? signedIn : getString(R.string.conn_status_key), !account
                        ? getString(R.string.agents_cost_pay) : "github-copilot".equals(id) ? freeOrPlan
                        : getString(R.string.agents_cost_subscription)));
            }
        }
        for (Providers.P p : Providers.all()) {
            if (OnPhone.ID.equals(p.id)) continue; // (below, by model)
            // every service the same way, a key online or a server of your own: who runs it, its state (or what's
            // left, where it says), what it costs
            Connections.refreshBalance(this, p, false);
            String runs = Connections.runs(this, p);
            String[] st = ConnectionActivity.status(this, p);
            String bal = Connections.balance(p.id);
            if ("ok".equals(st[1]) && bal != null && !bal.isEmpty()) st = new String[]{bal, "text"};
            int color = "ok".equals(st[1]) ? OK : "err".equals(st[1]) ? ERR : "text".equals(st[1]) ? TEXT : MUTED;
            out.add(new Object[]{letterTile(p.name), p.name, runs, st[0], color, Connections.cost(this, p),
                    (View.OnClickListener) v -> startActivity(new Intent(this, ConnectionActivity.class).putExtra("id", p.id))});
        }
        // the models on this phone, in one row (they share a screen and an engine): by name when there's one,
        // else their names on the second line
        boolean engine = OnPhone.engineReady(this);
        List<String> onPhone = new ArrayList<>();
        for (OnPhone.Model m : OnPhone.downloaded(this)) onPhone.add(m.name);
        if (!onPhone.isEmpty()) {
            String lite = getString(R.string.agents_runs_in_lite, Account.nameOf("opencode"));
            out.add(new Object[]{iconTile(this, R.drawable.ms_memory), onPhone.size() == 1 ? getString(R.string.agents_on_phone, onPhone.get(0))
                    : getString(R.string.onphone_title),
                    onPhone.size() == 1 ? lite : android.text.TextUtils.join(", ", onPhone) + "\n" + lite,
                    getString(engine ? R.string.conn_status_ready : R.string.agents_engine_missing), engine ? OK : MUTED,
                    getString(R.string.agents_cost_offline),
                    (View.OnClickListener) v -> startActivity(new Intent(this, OnPhoneActivity.class))});
        }
        return out;
    }

    private Object[] plan(String agent, String name, String status, String cost) {
        return new Object[]{agentTile(this, agent), name, getString(R.string.agents_runs_in, Account.nameOf(agent)), status, OK,
                cost, (View.OnClickListener) v -> openAgent(agent)};
    }

    private View connectionRow(View tile, String name, String runs, String status, int color, String cost, View.OnClickListener l) {
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        r.setBackgroundResource(ripple(this, false));
        r.addView(tile);
        LinearLayout t = column(this);
        t.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        t.addView(single(title(this, name, 16)));
        t.addView(runs.contains("\n") ? text(this, runs, 13, MUTED) : single(text(this, runs, 13, MUTED))); // (names, then the agent)
        r.addView(t, weight1());
        LinearLayout s = column(this);
        s.setGravity(Gravity.END);
        TextView st = text(this, status, 13, color);
        st.setTypeface(sans(this, 600));
        s.addView(st, wrap());
        if (!cost.isEmpty()) s.addView(text(this, cost, 12, MUTED), wrap());
        r.addView(s, wrap());
        r.setOnClickListener(l);
        return r;
    }

    /** A service's tile: its first letter. */
    private View letterTile(String name) {
        TextView t = text(this, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(locale(this)), 16, TEXT);
        t.setTypeface(sans(this, 700));
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(this, CARD2, 11));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)));
        return t;
    }

    /** An agent with its version, or "not installed" (dashed); tap to install, sign in or update. */
    private View agentChip(Account a) {
        boolean has = SetupState.installed(this, a.agent);
        String label = has ? a.name() : getString(R.string.agents_not_installed, a.name());
        TextView t = text(this, label, 13, has ? TEXT : MUTED);
        t.setTypeface(sans(this, 500));
        if (has && !a.version.isEmpty()) {
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(label + " ");
            int from = b.length();
            b.append(a.version);
            b.setSpan(new android.text.style.ForegroundColorSpan(MUTED), from, b.length(), 0);
            b.setSpan(new android.text.style.TypefaceSpan(mono(this, 400)), from, b.length(), 0);
            t.setText(b);
        }
        t.setPaddingRelative(dp(this, 11), dp(this, 7), dp(this, 11), dp(this, 7));
        android.graphics.drawable.GradientDrawable bg = rounded(this, has ? CARD2 : 0x00000000, 12);
        if (!has) bg.setStroke(dp(this, 1), MUTED, dp(this, 4), dp(this, 3));
        t.setBackground(bg);
        t.setOnClickListener(v -> openAgent(a.agent));
        return t;
    }

    /** "Change": a small rounded button. */
    private View pill(String label, View.OnClickListener l) {
        Button b = button(this, label, false);
        b.setBackground(rounded(this, CARD2, 22));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout valueRow(String title, String value, View.OnClickListener l) {
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(dp(this, 16), dp(this, 8), dp(this, 16), dp(this, 8));
        r.setMinimumHeight(dp(this, 56));
        r.setBackgroundResource(ripple(this, false));
        r.addView(text(this, title, 16, TEXT), weight1());
        TextView v = single(text(this, value, 14, MUTED));
        v.setMaxWidth(dp(this, 200));
        r.addView(v, wrap());
        r.setOnClickListener(l);
        return r;
    }

    private android.graphics.drawable.Drawable tinted(int res, int color) {
        android.graphics.drawable.Drawable dr = getDrawable(res).mutate();
        dr.setTint(color);
        dr.setBounds(0, 0, dp(this, 18), dp(this, 18));
        return dr;
    }

    /** The command that gives an agent in another terminal MH Agent's phone tools. */
    private void phoneToolsSection() {
        list.addView(sectionLabel(this, getString(R.string.setup_phone_tools)));
        LinearLayout mcp = card();
        mcp.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 16));
        mcp.addView(text(this, getString(R.string.setup_phone_tools_info), 14, MUTED));
        mcp.addView(segmented(this, new String[][]{{"opencode", "opencode"}, {"codex", "codex"},
                        {"agy", "agy"}, {"grok", "grok"}, {"copilot", "copilot"}, {"pi", "pi"}},
                mcpAgent, true, v -> {
                    mcpAgent = v;
                    render();
                }), topGap(12));
        String token = Prefs.token(this);
        String url = "http://127.0.0.1:" + McpServer.PORT + "/mcp";
        // each agent gets a 10-minute tool timeout: an approval card may wait for the user (the default is a minute)
        final String cmd = "codex".equals(mcpAgent)
                // Codex reads the bearer token from an environment variable, so save it in ~/.bashrc too; `codex mcp
                // add` has no timeout option, so that line goes under the table it just wrote
                ? "codex mcp add phone --url " + url + " --bearer-token-env-var MH_AGENT_TOKEN"
                + " && sed -i '/^\\[mcp_servers\\.phone\\]$/a tool_timeout_sec = 600' ~/.codex/config.toml"
                + " && echo 'export MH_AGENT_TOKEN=" + token + "' >> ~/.bashrc && export MH_AGENT_TOKEN=" + token
                : "agy".equals(mcpAgent)
                // Antigravity keeps it in ~/.gemini/config/mcp_config.json
                ? "agy mcp add --header 'Authorization: Bearer " + token + "' phone " + url
                : "grok".equals(mcpAgent)
                // Grok keeps it in ~/.grok/config.toml; as for Codex, the timeout line goes under the table it just wrote
                // (running it again rewrites the table, so the line is never doubled)
                ? "grok mcp add --transport http phone " + url + " --header 'Authorization: Bearer " + token + "'"
                + " && sed -i '/^\\[mcp_servers\\.phone\\]$/a tool_timeout_sec = 600' ~/.grok/config.toml"
                : "copilot".equals(mcpAgent)
                // Copilot keeps it in ~/.copilot/mcp-config.json. `copilot mcp add` can't write that file in MH Agent's Linux
                // (proot turns its lock's hard link into a symlink, which it refuses), so Node, which Copilot runs on,
                // adds the phone itself and keeps the other servers (run again to update)
                ? "node -e 'const fs=require(\"fs\"),f=require(\"os\").homedir()+\"/.copilot/mcp-config.json\";let c={};"
                + "try{c=JSON.parse(fs.readFileSync(f,\"utf8\").replace(/^\\s*\\/\\/.*$/gm,\"\"))}catch(e){}"
                + "c.mcpServers=c.mcpServers||{};c.mcpServers.phone={type:\"http\",url:\"" + url + "\",headers:{Authorization:\"Bearer "
                + token + "\"},tools:[\"*\"],timeout:600000};fs.mkdirSync(require(\"path\").dirname(f),{recursive:true});"
                + "fs.writeFileSync(f,JSON.stringify(c,null,2)+\"\\n\")'"
                : "pi".equals(mcpAgent)
                // Pi keeps it in ~/.pi/agent/mcp.json, its timeout in seconds; "direct" declares the tools to the model
                // (otherwise they are reached through its code tool)
                ? "pi mcp add phone --url " + url + " --header 'Authorization=Bearer " + token + "' --exposure direct"
                + " && f=~/.pi/agent/mcp.json && jq '.mcpServers.phone.timeout = 600' $f > $f.new && mv $f.new $f"
                // OpenCode reads extra config from OPENCODE_CONFIG_CONTENT; keep it for every shell
                : "echo 'export OPENCODE_CONFIG_CONTENT='\\''{\"mcp\":{\"phone\":{\"type\":\"remote\",\"url\":\"" + url
                + "\",\"oauth\":false,\"timeout\":600000,\"headers\":{\"Authorization\":\"Bearer " + token
                + "\"}}}}'\\''' >> ~/.bashrc && . ~/.bashrc";
        // the token is masked on screen so screenshots never leak it
        mcp.addView(codeBlock(this, cmd.replace(token, token.substring(0, 4) + "••••••••")), topGap(12));
        Button copy = button(this, getString(R.string.setup_copy_command), false);
        copy.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ms_content_copy, 0, 0, 0);
        copy.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(TEXT));
        copy.setCompoundDrawablePadding(dp(this, 8));
        copy.setOnClickListener(v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("MH Agent MCP", cmd));
            Toast.makeText(this, R.string.setup_command_copied, Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams cpp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
        cpp.topMargin = dp(this, 12);
        mcp.addView(copy, cpp);
        // those sessions on a hidden screen of their own, as a chat in background mode (issue #48)
        mcp.addView(protect(switchRow(this, getString(R.string.setup_outside_background),
                getString(R.string.setup_outside_background_info), Prefs.outsideBackground(this),
                on -> Prefs.setOutsideBackground(this, on))), topGap(12));
        addCard(mcp);
        tailnetCard();

    }

    /**
     * Phone tools on Tailscale (see Tailnet): a switch, the phone's Tailscale address, and the computers paired for
     * it, each with the command that gives Claude Code there the phone tools, and Remove.
     */
    private void tailnetCard() {
        LinearLayout tn = card();
        tn.setPaddingRelative(dp(this, 16), dp(this, 6), dp(this, 16), dp(this, 16));
        boolean on = Prefs.tailnetTools(this);
        tn.addView(protect(switchRow(this, getString(R.string.setup_tailnet), getString(R.string.setup_tailnet_info), on,
                v -> {
                    Prefs.setTailnetTools(this, v);
                    render();
                })));
        if (on) {
            java.net.InetAddress at = Tailnet.address(this);
            tn.addView(text(this, at == null ? getString(R.string.setup_tailnet_no_address)
                    : getString(R.string.setup_tailnet_address, at.getHostAddress()), 13, at == null ? ERR : MUTED), topGap(8));
            // pairing starts on the computer: this command asks the phone, the user approves it on a card here, and the
            // key goes straight into Claude Code's settings there (it never shows, nor goes through the clipboard)
            if (at != null) {
                tn.addView(text(this, getString(R.string.setup_tailnet_pair_info), 14, MUTED), topGap(10));
                String other = "npx -y buddy-phone-bridge\nBUDDY_URL=http://" + at.getHostAddress() + ":" + McpServer.PORT;
                for (String[] k : new String[][]{{"MCP apps (OpenCode, Codex, Cursor · Node.js 18+)", other}}) {
                    final String cmd = k[1];
                    tn.addView(sectionLabel(this, k[0]), topGap(12));
                    tn.addView(codeBlock(this, cmd), topGap(6));
                    Button copy = button(this, getString(R.string.setup_copy_command), false);
                    copy.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ms_content_copy, 0, 0, 0);
                    copy.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(TEXT));
                    copy.setCompoundDrawablePadding(dp(this, 8));
                    copy.setOnClickListener(v -> {
                        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("MH Agent pairing", cmd));
                        Toast.makeText(this, R.string.setup_command_copied, Toast.LENGTH_SHORT).show();
                    });
                    LinearLayout.LayoutParams cpp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
                    cpp.topMargin = dp(this, 8);
                    tn.addView(copy, cpp);
                }
            }
            for (Tailnet.Device d : Tailnet.devices(this)) {
                LinearLayout r = row(this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.addView(text(this, d.name, 15, TEXT), weight1());
                Button rm = button(this, getString(R.string.schedule_remove), false);
                rm.setTextColor(ERR);
                rm.setOnClickListener(v -> {
                    Tailnet.remove(this, d.id);
                    render();
                });
                r.addView(rm, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 40)));
                tn.addView(r, topGap(10));
            }
        }
        addCard(tn);
    }

    /** Voice: how MH Agent listens and speaks, its languages, the assistant gesture, live voice. */
    private void voiceSection() {
        LinearLayout vc = card();
        vc.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 16));
        vc.addView(fieldLabel(getString(R.string.setup_voice_input), null));
        String engine = Prefs.voiceEngine(this);
        java.util.Set<String> noVoice = new java.util.HashSet<>();
        if (!SetupState.planSignedIn(this, "codex")) noVoice.add("chatgpt");
        vc.addView(segmented(this, new String[][]{{"phone", getString(R.string.setup_voice_phone)},
                        {"chatgpt", "ChatGPT"}},
                engine, false, v -> {
                    Prefs.setVoiceEngine(this, v);
                    render();
                }, noVoice, this::needSignIn), topGap(8));
        String engineNote = getString("chatgpt".equals(engine) ? R.string.setup_voice_input_chatgpt
                : R.string.setup_voice_input_phone);
        vc.addView(text(this, engineNote, 13, MUTED), topGap(8));
        // when listening ends: the engine waits for quiet, which noise around never gives (#60)
        vc.addView(fieldLabel(getString(R.string.setup_voice_pause), null), topGap(16));
        vc.addView(segmented(this, new String[][]{{"0", getString(R.string.setup_voice_auto)},
                        {"1000", getString(R.string.rules_seconds, 1)}, {"2000", getString(R.string.rules_seconds, 2)},
                        {"3000", getString(R.string.rules_seconds, 3)}},
                String.valueOf(Prefs.voicePauseMs(this)), false, v -> {
                    Prefs.setVoicePauseMs(this, Long.parseLong(v));
                    render();
                }), topGap(8));
        vc.addView(text(this, getString(R.string.setup_voice_pause_info), 13, MUTED), topGap(8));
        vc.addView(fieldLabel(getString(R.string.setup_voice_max), null), topGap(16));
        vc.addView(segmented(this, new String[][]{{"0", getString(R.string.setup_voice_no_limit)},
                        {"60000", getString(R.string.rules_minutes, 1)}, {"120000", getString(R.string.rules_minutes, 2)},
                        {"300000", getString(R.string.rules_minutes, 5)}},
                String.valueOf(Prefs.voiceMaxMs(this)), false, v -> {
                    Prefs.setVoiceMaxMs(this, Long.parseLong(v));
                    render();
                }), topGap(8));
        vc.addView(fieldLabel(getString(R.string.setup_voice_output), null), topGap(16));
        String speech = Prefs.speechEngine(this);
        vc.addView(segmented(this, new String[][]{
                        {"opencode", "OpenCode AI"},
                        {"phone", getString(R.string.setup_voice_phone)},
                        {"chatgpt", "ChatGPT"},
                        {"elevenlabs", "ElevenLabs"}},
                speech, false, v -> {
            Prefs.setSpeechEngine(this, v);
            render();
        }, noVoice, this::needSignIn), topGap(8));
        vc.addView(text(this, getString("opencode".equals(speech) ? R.string.setup_voice_output_opencode
                : "chatgpt".equals(speech) ? R.string.setup_voice_output_chatgpt
                : "elevenlabs".equals(speech) ? R.string.setup_voice_output_elevenlabs
                : R.string.setup_voice_output_phone), 13, MUTED), topGap(8));
        if ("opencode".equals(speech)) {
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout vRow = row(this);
            String curVoice = Prefs.openCodeVoice(this);
            for (final String[] v : OpenCodeSpeech.VOICES) {
                boolean on = v[0].equals(curVoice);
                TextView ch = text(this, v[1], 13, on ? ON_ACCENT : TEXT);
                ch.setTypeface(sans(this, 600));
                ch.setBackground(on ? rounded(this, ACCENT, 16) : outlined(this, CARD2, 16, OUTLINE, 1));
                ch.setPaddingRelative(dp(this, 12), dp(this, 7), dp(this, 12), dp(this, 7));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(dp(this, 6));
                ch.setOnClickListener(x -> {
                    Prefs.setOpenCodeVoice(this, v[0]);
                    render();
                    Voice.stopSpeaking();
                    Voice.speak(this, getString(R.string.setup_voice_sample));
                });
                vRow.addView(ch, lp);
            }
            hsv.addView(vRow);
            vc.addView(hsv, topGap(8));
            vc.addView(segmented(this, new String[][]{
                    {"+0%", "1.0x"}, {"+15%", "1.15x"}, {"+30%", "1.3x"}},
                    Prefs.speechSpeed(this), false, spd -> {
                Prefs.setSpeechSpeed(this, spd);
                render();
                Voice.stopSpeaking();
                Voice.speak(this, getString(R.string.setup_voice_sample));
            }), topGap(8));
        }
        if ("elevenlabs".equals(speech)) elevenLabsRows(vc);
        if ("chatgpt".equals(speech)) {
            LinearLayout voices = segmented(this, CodexSpeech.VOICES, Prefs.speechVoice(this), false, v -> {
                Prefs.setSpeechVoice(this, v);
                render();
                Voice.stopSpeaking();
                Voice.speak(this, getString(R.string.setup_voice_sample));
            });
            vc.addView(voices, topGap(8));
        }
        vc.addView(fieldLabel(getString(R.string.setup_languages), Voice.languageName(Prefs.voiceLang(this))), topGap(16));
        TextView lh = text(this, getString(R.string.setup_languages_hint), 13, MUTED);
        vc.addView(lh, topGap(4));
        java.util.List<String> chosen = new java.util.ArrayList<>(java.util.Arrays.asList(Prefs.voiceLangs(this).split(",")));
        LinearLayout chipRow = null;
        int inRow = 0;
        for (String[] lang : Voice.LANGUAGES) {
            if (chipRow == null || inRow == 3) {
                chipRow = row(this);
                vc.addView(chipRow, topGap(8));
                inRow = 0;
            }
            boolean on = chosen.contains(lang[0]);
            boolean def = lang[0].equals(Prefs.voiceLang(this));
            TextView chip = text(this, (def ? "★ " : "") + lang[1], 13, on ? ACCENT_TEXT : TEXT);
            chip.setTypeface(sans(this, on ? 600 : 400));
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setPaddingRelative(dp(this, 8), dp(this, 8), dp(this, 8), dp(this, 8));
            chip.setBackground(on ? outlined(this, ACCENT_SOFT, 10, Theme.withAlpha(ACCENT, 0x66), 1)
                    : outlined(this, 0x00000000, 10, OUTLINE, 1));
            chip.setOnClickListener(v -> {
                java.util.List<String> cur = new java.util.ArrayList<>(java.util.Arrays.asList(Prefs.voiceLangs(this).split(",")));
                if (cur.contains(lang[0])) {
                    if (cur.size() == 1) return; // keep at least one
                    cur.remove(lang[0]);
                } else {
                    cur.add(lang[0]);
                }
                Prefs.setVoiceLangs(this, android.text.TextUtils.join(",", cur));
                render();
            });
            chip.setOnLongClickListener(v -> {
                java.util.List<String> cur = new java.util.ArrayList<>(java.util.Arrays.asList(Prefs.voiceLangs(this).split(",")));
                if (!cur.contains(lang[0])) cur.add(0, lang[0]);
                Prefs.setVoiceLangs(this, android.text.TextUtils.join(",", cur));
                Prefs.setVoiceLang(this, lang[0]);
                render();
                return true;
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            if (inRow > 0) cp.setMarginStart(dp(this, 6));
            chipRow.addView(chip, cp);
            inRow++;
        }
        while (chipRow != null && inRow++ < 3) chipRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        // what long-pressing power does once MH Agent is the phone's assistant app (AssistActivity)
        vc.addView(fieldLabel(getString(R.string.setup_assist), null), topGap(16));
        vc.addView(segmented(this, new String[][]{{"talk", getString(R.string.bubble_talk)},
                {"live", getString(R.string.live_option)}}, Prefs.assistMode(this), false, v -> {
            Prefs.setAssistMode(this, v);
            render();
        }), topGap(10));
        vc.addView(text(this, getString(R.string.setup_assist_info), 13, MUTED), topGap(8));
        vc.addView(switchRow(this, getString(R.string.setup_assist_unlocked), getString(R.string.setup_assist_unlocked_info),
                Prefs.assistUnlockedOnly(this), on -> Prefs.setAssistUnlockedOnly(this, on)), topGap(8));
        // the agent of the new chat that live voice starts from the hold menu or the power button
        vc.addView(fieldLabel(getString(R.string.setup_live_agent), null), topGap(16));
        vc.addView(segmented(this, new String[][]{{"", getString(R.string.setup_live_agent_default)},
                        {"opencode", "OpenCode"}, {"codex", "Codex"}, {"agy", "Antigravity"},
                        {"grok", "Grok"}, {"copilot", "Copilot"}, {"pi", "Pi"}}, Prefs.liveAgent(this), false, v -> {
                    Prefs.setLiveAgent(this, v);
                    render();
                }, notReady(), v -> {
                    Toast.makeText(this, getString(R.string.setup_set_up_first, Account.nameOf(v)), Toast.LENGTH_SHORT).show();
                    openAgent(v);
                }), topGap(10));
        vc.addView(text(this, getString(R.string.setup_live_agent_info, Account.nameOf(Prefs.backend(this))), 13, MUTED),
                topGap(8));
        vc.addView(switchRow(this, getString(R.string.setup_live_continue), getString(R.string.setup_live_continue_info),
                Prefs.liveContinue(this), on -> Prefs.setLiveContinue(this, on)), topGap(8));
        addCard(vc);

    }

    /** The Codex session for the ChatGPT app, SSH; chats left from the Termux days. */
    private void remoteSection() {
        list.addView(sectionLabel(this, getString(R.string.setup_remote_control)));
        LinearLayout rcc = card();
        // a Codex session for the ChatGPT app (CodexRemote)
        boolean codexIn = SetupState.planSignedIn(this, "codex");
        rcc.addView(switchRow(this, getString(R.string.setup_codex_session), getString(R.string.setup_codex_session_info),
                Prefs.codexRemote(this), on -> {
            if (on && !codexIn) {
                Toast.makeText(this, getString(R.string.setup_set_up_first, "Codex"), Toast.LENGTH_LONG).show();
                render();
                return;
            }
            Prefs.setCodexRemote(this, on);
            if (on) CodexRemote.ensure(this);
            else CodexRemote.stop();
            render();
        }), full());
        if (Prefs.codexRemote(this)) {
            LinearLayout cs = row(this);
            cs.setPaddingRelative(dp(this, 16), 0, dp(this, 16), dp(this, 14));
            CodexRemote.State cr = CodexRemote.state;
            cs.addView(dot(this, cr == CodexRemote.State.ACTIVE ? OK : cr == CodexRemote.State.ERROR ? ERR : ACCENT, 8));
            TextView cst = monoText(this, cr == CodexRemote.State.ACTIVE ? getString(R.string.setup_codex_active)
                    : cr == CodexRemote.State.ERROR ? CodexRemote.detail
                    : getString(cr == CodexRemote.State.STARTING ? R.string.setup_remote_starting : R.string.setup_remote_stopped),
                    12, cr == CodexRemote.State.ERROR ? ERR : MUTED);
            cst.setPaddingRelative(dp(this, 8), 0, 0, 0);
            cs.addView(cst, weight1());
            rcc.addView(cs, full());
            if (cr == CodexRemote.State.ACTIVE) {
                Button pairBtn = button(this, getString(R.string.setup_codex_pair), false);
                pairBtn.setOnClickListener(v -> codexPairSheet());
                LinearLayout.LayoutParams pbp = wrap();
                pbp.setMargins(dp(this, 16), 0, dp(this, 16), dp(this, 14));
                rcc.addView(pairBtn, pbp);
            }
        }
        // SSH into MH Agent's Linux from Termux (SshServer)
        rcc.addView(divider(), lineParams());
        rcc.addView(switchRow(this, getString(R.string.setup_ssh), getString(R.string.setup_ssh_info),
                Prefs.sshServer(this), on -> {
            Prefs.setSshServer(this, on);
            if (on) SshServer.ensure(this);
            else SshServer.stop();
            render();
        }), full());
        if (Prefs.sshServer(this)) {
            LinearLayout st = row(this);
            st.setPaddingRelative(dp(this, 16), 0, dp(this, 16), dp(this, 14));
            SshServer.State ss = SshServer.state;
            st.addView(dot(this, ss == SshServer.State.ACTIVE ? OK : ss == SshServer.State.ERROR ? ERR : ACCENT, 8));
            TextView stt = monoText(this, ss == SshServer.State.ACTIVE ? getString(R.string.setup_ssh_active, SshServer.PORT)
                    : ss == SshServer.State.ERROR ? SshServer.detail
                    : getString(ss == SshServer.State.STARTING ? R.string.setup_remote_starting : R.string.setup_remote_stopped),
                    12, ss == SshServer.State.ERROR ? ERR : MUTED);
            stt.setPaddingRelative(dp(this, 8), 0, 0, 0);
            st.addView(stt, weight1());
            rcc.addView(st, full());
            if (ss == SshServer.State.ACTIVE) {
                LinearLayout how = column(this);
                how.setPaddingRelative(dp(this, 16), 0, dp(this, 16), dp(this, 16));
                how.addView(text(this, getString(R.string.setup_ssh_how), 13, MUTED));
                // the one-time code is made when the command is copied, and masked here
                how.addView(codeBlock(this, sshCommand("••••••••")), topGap(10));
                Button sshCopy = button(this, getString(R.string.setup_copy_command), false);
                sshCopy.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ms_content_copy, 0, 0, 0);
                sshCopy.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(TEXT));
                sshCopy.setCompoundDrawablePadding(dp(this, 8));
                sshCopy.setOnClickListener(v -> {
                    ClipboardManager cm = getSystemService(ClipboardManager.class);
                    cm.setPrimaryClip(ClipData.newPlainText("MH Agent SSH", sshCommand(SshServer.newCode())));
                    Toast.makeText(this, R.string.setup_command_copied, Toast.LENGTH_SHORT).show();
                });
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
                sp.topMargin = dp(this, 12);
                how.addView(sshCopy, sp);
                rcc.addView(how, full());
            }
        }
        addCard(rcc);

        // chats from the Termux days: their conversations stayed in Termux, so agents can't continue them
        final java.util.List<Sessions.Session> old = termuxChats();
        if (!old.isEmpty()) {
            LinearLayout oc = card();
            LinearLayout r = listRow(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 12), dp(this, 14));
            LinearLayout t = column(this);
            t.addView(title(this, getString(R.string.setup_old_chats_title), 15));
            t.addView(text(this, getResources().getQuantityString(R.plurals.setup_old_chats_body, old.size(), old.size()),
                    13, MUTED));
            r.addView(t, weight1());
            r.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 22));
            r.setOnClickListener(v -> confirmSheet(this,
                    getResources().getQuantityString(R.plurals.setup_old_chats_remove, old.size(), old.size()),
                    getString(R.string.setup_old_chats_remove_body), getString(R.string.setup_remove), true, () -> {
                        ChatHub hub = ChatHub.get(this);
                        for (Sessions.Session s : old) hub.delete(s);
                        Toast.makeText(this, R.string.setup_removed, Toast.LENGTH_SHORT).show();
                        render();
                    }));
            oc.addView(r, full());
            addCard(oc);
        }

    }

    /** Bubble and chat: the bubble itself, what a tap on it does, the panel's size. */
    private void bubbleSection() {
        LinearLayout ex = card();
        ex.addView(switchRow(this, getString(R.string.setup_chat_bubble), getString(R.string.setup_chat_bubble_info),
                Prefs.bubbleEnabled(this), on -> {
            Prefs.setBubbleEnabled(this, on);
            if (on) HiddenNotice.cancel(this);
            MhService svc = MhService.get();
            if (svc != null) svc.applyBubbleSetting();
        }), full());
        ex.addView(divider(), lineParams());
        // not over MH Agent's own screens (issue #73); this screen is one of them, so the change shows at once
        ex.addView(switchRow(this, getString(R.string.setup_bubble_hide_in_app), getString(R.string.setup_bubble_hide_in_app_info),
                Prefs.bubbleHideInApp(this), on -> {
            Prefs.setBubbleHideInApp(this, on);
            MhService svc = MhService.get();
            if (svc != null) svc.applyBubbleSetting();
        }), full());
        ex.addView(divider(), lineParams());
        // what a tap on the bubble does, and how big the chat panel is (issue #3)
        LinearLayout tap = column(this);
        tap.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        tap.addView(title(this, getString(R.string.setup_tap_action), 15));
        String action = Prefs.tapAction(this);
        tap.addView(segmented(this, new String[][]{{"panel", getString(R.string.setup_tap_panel)},
                {"talk", getString(R.string.setup_tap_talk)}, {"app", getString(R.string.setup_tap_app)}}, action, false, v -> {
            Prefs.setTapAction(this, v);
            render();
        }), topGap(10));
        tap.addView(text(this, getString("talk".equals(action) ? R.string.setup_tap_to_talk_info : "app".equals(action)
                ? R.string.setup_tap_app_info : R.string.setup_tap_panel_info), 13, MUTED), topGap(8));
        tap.addView(title(this, getString(R.string.setup_panel_size), 15), topGap(18));
        tap.addView(segmented(this, new String[][]{{"full", getString(R.string.setup_panel_full)},
                {"compact", getString(R.string.setup_panel_compact)}}, Prefs.panelSize(this), false, v -> {
            Prefs.setPanelSize(this, v);
            render();
        }), topGap(10));
        tap.addView(text(this, getString(R.string.setup_panel_size_info), 13, MUTED), topGap(8));
        ex.addView(tap, full());
        addCard(ex);
    }

    /** Reading replies aloud, and what goes with it. */
    private void readAloudSection() {
        LinearLayout ex = card();
        // these two only do something while replies are read aloud: without it they show as off, greyed out and
        // not tappable; what the user chose is kept and comes back with it
        final boolean speak = Prefs.speakReplies(this);
        LinearLayout pauseMedia = switchRow(this, getString(R.string.setup_pause_media),
                getString(R.string.setup_pause_media_info), speak && Prefs.pauseMediaForSpeech(this),
                on -> {
                    Prefs.setPauseMediaForSpeech(this, on);
                    if (on && !NotificationWatcher.enabled(this)) { // that is how MH Agent sees what plays
                        Toast.makeText(this, R.string.rules_access_off_title, Toast.LENGTH_LONG).show();
                        startActivity(new Intent(this, CheckActivity.class));
                    }
                });
        LinearLayout voiceCards = switchRow(this, getString(R.string.setup_voice_cards),
                getString(R.string.setup_voice_cards_info), speak && Prefs.voiceCards(this),
                on -> Prefs.setVoiceCards(this, on));
        for (LinearLayout r : new LinearLayout[]{pauseMedia, voiceCards}) {
            r.setAlpha(speak ? 1f : 0.4f);
            r.setEnabled(speak);
            r.setClickable(speak);
        }
        // while MH Agent listens: on its own, whether replies are read aloud or not (#56)
        ex.addView(switchRow(this, getString(R.string.setup_pause_listening), getString(R.string.setup_pause_listening_info),
                Prefs.pauseMediaForListening(this), on -> {
                    Prefs.setPauseMediaForListening(this, on);
                    if (on && !NotificationWatcher.enabled(this)) { // that is how MH Agent sees what plays
                        Toast.makeText(this, R.string.rules_access_off_title, Toast.LENGTH_LONG).show();
                        startActivity(new Intent(this, CheckActivity.class));
                    }
                }), full());
        ex.addView(divider(), lineParams());
        ex.addView(switchRow(this, getString(R.string.setup_read_aloud), getString(R.string.setup_read_aloud_info),
                speak, on -> {
                    Prefs.setSpeakReplies(this, on);
                    if (!on) Voice.stopSpeaking();
                    render();
                }), full());
        ex.addView(divider(), lineParams());
        ex.addView(pauseMedia, full());
        ex.addView(divider(), lineParams());
        ex.addView(voiceCards, full());
        addCard(ex);
    }

    /** Safety and approvals: what agents may do in which app, notification rules, Linux tools, MH Agent's own screens. */
    private void safetySection() {
        LinearLayout ex = card();
        LinearLayout rules = listRow(this);
        rules.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout rt = column(this);
        rt.addView(title(this, getString(R.string.setup_rules), 15));
        rt.addView(text(this, getString(R.string.setup_rules_info), 13, MUTED), topGap(2));
        rules.addView(rt, weight1());
        int ruleCount = Rules.all(this).size();
        if (ruleCount > 0) {
            TextView rc = monoText(this, String.valueOf(ruleCount), 13, Prefs.rulesOn(this) ? ACCENT_TEXT : MUTED);
            rc.setPaddingRelative(dp(this, 12), 0, dp(this, 4), 0);
            rules.addView(rc);
        }
        rules.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        rules.setOnClickListener(v -> startActivity(new android.content.Intent(this, RulesActivity.class)));
        ex.addView(rules, full());
        ex.addView(divider(), lineParams());
        LinearLayout perms = listRow(this);
        perms.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout pt = column(this);
        pt.addView(title(this, getString(R.string.setup_app_permissions), 15));
        pt.addView(text(this, getString(R.string.setup_app_permissions_info), 13, MUTED), topGap(2));
        perms.addView(pt, weight1());
        perms.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        perms.setOnClickListener(v -> startActivity(new android.content.Intent(this, AppPermissionsActivity.class)));
        ex.addView(perms, full());
        ex.addView(divider(), lineParams());
        ex.addView(protect(switchRow(this, getString(R.string.setup_ask_new_apps),
                getString(R.string.setup_ask_new_apps_info, getString(R.string.perms_title)),
                Prefs.askNewApps(this), on -> Prefs.setAskNewApps(this, on))), full());
        ex.addView(divider(), lineParams());
        final boolean dev = Prefs.devMode(this);
        ex.addView(protect(switchRow(this, getString(R.string.setup_dev_mode), getString(R.string.setup_dev_mode_info),
                dev, on -> {
            Prefs.setDevMode(this, on);
            render();
        })), full());
        if (Linux.installed(this)) { // what is in MH Agent's Linux, and the way to get files in and out of it
            ex.addView(divider(), lineParams());
            LinearLayout files = listRow(this);
            files.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout ft = column(this);
            ft.addView(title(this, getString(R.string.files_title), 15));
            ft.addView(text(this, getString(R.string.files_row_info), 13, MUTED), topGap(2));
            files.addView(ft, weight1());
            files.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
            files.setOnClickListener(v -> startActivity(new android.content.Intent(this, FilesActivity.class)));
            ex.addView(files, full());
        }
        ex.addView(divider(), lineParams());
        ex.addView(protect(switchRow(this, getString(R.string.setup_agents_tap), getString(R.string.setup_agents_tap_info),
                Prefs.agentsTapMhAgent(this), on -> {
            Prefs.setAgentsTapMhAgent(this, on);
            render();
        })), full());
        if (dev) {
            LinearLayout.LayoutParams wp = full();
            wp.setMargins(dp(this, 12), 0, dp(this, 12), dp(this, 12));
            ex.addView(warning(this, getString(R.string.setup_dev_mode_warning)), wp);
        }
        addCard(ex);
    }

    /** Background and automation: background mode and scheduled tasks (the background browser follows). */
    private void automationSection() {
        LinearLayout ex = card();
        View bgm = navRow(R.drawable.ms_layers, getString(R.string.background_title), getString(R.string.background_row), false,
                BackgroundActivity.class);
        bgm.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(bgm, full());
        ex.addView(divider(), lineParams());
        View sch = navRow(R.drawable.ms_schedule, getString(R.string.schedules_title), getString(R.string.schedules_row), false,
                SchedulesActivity.class);
        sch.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(sch, full());
        ex.addView(divider(), lineParams());
        int saved = Routines.all(this).size();
        View rt = navRow(R.drawable.ms_replay, getString(R.string.routines_title), saved == 0 ? getString(R.string.routines_row)
                : getResources().getQuantityString(R.plurals.routines_row_saved, saved, saved), saved > 0, RoutinesActivity.class);
        rt.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(rt, full());
        addCard(ex);
    }

    /** MCP servers and skills: what agents get on top of the phone tools. */
    private void connectionsSection() {
        LinearLayout ex = card();
        View tl = toolsRow();
        tl.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(tl, full());
        ex.addView(divider(), lineParams());
        View ms = mcpRow();
        ms.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(ms, full());
        ex.addView(divider(), lineParams());
        View sk = skillsRow();
        sk.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(sk, full());
        ex.addView(divider(), lineParams());
        int paired = WebDevices.devices(this).size();
        View od = navRow(R.drawable.ms_devices, getString(R.string.web_title), !WebDevices.on(this) ? getString(R.string.web_row)
                : getResources().getQuantityString(R.plurals.web_row_paired, paired, paired), WebDevices.on(this), OtherDevicesActivity.class);
        od.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(od, full());
        addCard(ex);
    }

    /** Backup and about: backup, help, the setup check, and the developer credits. */
    private void aboutSection() {
        LinearLayout ex = card();
        View bk = navRow(R.drawable.ms_backup, getString(R.string.backup_title), getString(R.string.backup_row), false,
                BackupActivity.class);
        bk.setPaddingRelative(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        ex.addView(bk, full());
        ex.addView(divider(), lineParams());
        LinearLayout help = listRow(this);
        help.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hp = column(this);
        hp.addView(title(this, getString(R.string.setup_help), 15));
        hp.addView(text(this, getString(R.string.setup_help_info), 13, MUTED), topGap(2));
        help.addView(hp, weight1());
        help.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        help.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://t.me/editortrue")));
            } catch (Exception ignored) {
            }
        });
        ex.addView(help, full());
        ex.addView(divider(), lineParams());
        LinearLayout check = listRow(this);
        check.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ck = column(this);
        ck.addView(title(this, getString(R.string.check_title), 15));
        ck.addView(text(this, getString(R.string.check_info), 13, MUTED), topGap(2));
        check.addView(ck, weight1());
        check.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        check.setOnClickListener(v -> startActivity(new Intent(this, CheckActivity.class)));
        ex.addView(check, full());
        ex.addView(divider(), lineParams());
        LinearLayout priv = listRow(this);
        priv.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout pp = column(this);
        pp.addView(title(this, getString(R.string.privacy_title), 15));
        pp.addView(text(this, getString(R.string.privacy_info), 13, MUTED), topGap(2));
        priv.addView(pp, weight1());
        priv.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        priv.setOnClickListener(v -> startActivity(new Intent(this, PrivacyActivity.class)));
        ex.addView(priv, full());
        ex.addView(divider(), lineParams());

        LinearLayout pwr = listRow(this);
        pwr.setGravity(Gravity.CENTER_VERTICAL);
        pwr.addView(icon(this, R.drawable.ms_auto_awesome, ACCENT_TEXT, 22));
        LinearLayout pwText = column(this);
        pwText.setPaddingRelative(dp(this, 14), 0, dp(this, 8), 0);
        pwText.addView(title(this, getString(R.string.power_hub_title), 15));
        pwText.addView(text(this, getString(R.string.power_hub_subtitle), 13, MUTED), topGap(2));
        pwr.addView(pwText, weight1());
        pwr.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
        pwr.setOnClickListener(v -> startActivity(new Intent(this, PowerHubActivity.class)));
        ex.addView(pwr, full());
        addCard(ex);
        creditsSection();
    }

    /** Developer rights and official channels (Mahmoud Adel · @editortrue). */
    private void creditsSection() {
        list.addView(sectionLabel(this, getString(R.string.credits_title)));
        LinearLayout cred = card();

        LinearLayout dev = listRow(this);
        dev.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout devIc = new FrameLayout(this);
        devIc.setBackground(rounded(this, ACCENT_SOFT, 12));
        devIc.addView(icon(this, R.drawable.ms_person, ACCENT_TEXT, 20),
                new FrameLayout.LayoutParams(dp(this, 20), dp(this, 20), Gravity.CENTER));
        dev.addView(devIc, new LinearLayout.LayoutParams(dp(this, 38), dp(this, 38)));
        LinearLayout dt = column(this);
        dt.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        dt.addView(title(this, getString(R.string.credits_developer), 15));
        dt.addView(text(this, getString(R.string.credits_developer_name), 13, MUTED), topGap(2));
        dev.addView(dt, weight1());
        cred.addView(dev, full());
        cred.addView(divider(), lineParams());

        LinearLayout tg = listRow(this);
        tg.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout tgIc = new FrameLayout(this);
        tgIc.setBackground(rounded(this, CARD2, 12));
        tgIc.addView(icon(this, R.drawable.ms_forum, ACCENT_TEXT, 20),
                new FrameLayout.LayoutParams(dp(this, 20), dp(this, 20), Gravity.CENTER));
        tg.addView(tgIc, new LinearLayout.LayoutParams(dp(this, 38), dp(this, 38)));
        LinearLayout tt = column(this);
        tt.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        tt.addView(title(this, getString(R.string.credits_telegram), 15));
        tt.addView(text(this, getString(R.string.credits_telegram_handle), 13, MUTED), topGap(2));
        tg.addView(tt, weight1());
        tg.addView(icon(this, R.drawable.ms_open_in_new, MUTED, 18));
        tg.setOnClickListener(v -> openUrl("https://t.me/editortrue"));
        cred.addView(tg, full());
        cred.addView(divider(), lineParams());

        LinearLayout yt = listRow(this);
        yt.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout ytIc = new FrameLayout(this);
        ytIc.setBackground(rounded(this, CARD2, 12));
        ytIc.addView(icon(this, R.drawable.ic_play, ACCENT_TEXT, 20),
                new FrameLayout.LayoutParams(dp(this, 20), dp(this, 20), Gravity.CENTER));
        yt.addView(ytIc, new LinearLayout.LayoutParams(dp(this, 38), dp(this, 38)));
        LinearLayout yt2 = column(this);
        yt2.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        yt2.addView(title(this, getString(R.string.credits_youtube), 15));
        yt2.addView(text(this, getString(R.string.credits_youtube_handle), 13, MUTED), topGap(2));
        yt.addView(yt2, weight1());
        yt.addView(icon(this, R.drawable.ms_open_in_new, MUTED, 18));
        yt.setOnClickListener(v -> openUrl("https://youtube.com/@editortrue"));
        cred.addView(yt, full());

        addCard(cred);
    }

    /** App version and developer copyright notice. */
    private void footer() {
        TextView ver = monoText(this, "MH Agent " + BuildInfo.VERSION + " · " + getPackageName(), 12, MUTED);
        ver.setGravity(Gravity.CENTER);
        ver.setPaddingRelative(0, dp(this, 20), 0, dp(this, 4));
        list.addView(ver, full());
        TextView rights = text(this, getString(R.string.credits_footer), 12, MUTED);
        rights.setGravity(Gravity.CENTER);
        rights.setPaddingRelative(0, dp(this, 2), 0, dp(this, 8));
        list.addView(rights, full());
    }

    // ------------------------------------------------------------- setup card

    private Step step(String title, String body, Boolean done, String action, View.OnClickListener l,
                      String action2, View.OnClickListener l2) {
        Step s = new Step();
        s.title = title;
        s.body = body;
        s.done = done;
        s.action = action;
        s.l = l;
        s.action2 = action2;
        s.l2 = l2;
        return s;
    }

    private void setupCard(Step[] steps) {
        int done = 0, next = -1;
        for (int i = 0; i < steps.length; i++) {
            if (Boolean.TRUE.equals(steps[i].done)) done++;
            else if (next < 0) next = i;
        }
        boolean complete = next < 0;
        boolean open = setupOpen != null ? setupOpen : !complete;

        LinearLayout c = card();
        c.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        LinearLayout head = row(this);
        head.addView(title(this, getString(R.string.setup_card_title), 17));
        TextView n = monoText(this, done + "/5", 12, complete ? OK : ACCENT_TEXT);
        n.setTypeface(mono(this, 600));
        n.setPaddingRelative(dp(this, 8), dp(this, 2), 0, 0);
        head.addView(n, weight1());
        head.addView(icon(this, open ? R.drawable.ms_expand_less : R.drawable.ms_expand_more, MUTED, 22));
        head.setOnClickListener(v -> {
            setupOpen = !open;
            render();
        });
        c.addView(head, full());

        FrameLayout bar = new FrameLayout(this);
        bar.setBackground(rounded(this, CARD2, 3));
        View fill = new View(this);
        fill.setBackground(rounded(this, complete ? OK : ACCENT, 3));
        bar.addView(fill, new FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT));
        final int doneF = done;
        bar.post(() -> {
            FrameLayout.LayoutParams fp = (FrameLayout.LayoutParams) fill.getLayoutParams();
            fp.width = bar.getWidth() * doneF / 5;
            fill.setLayoutParams(fp);
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 6));
        bp.topMargin = dp(this, 10);
        c.addView(bar, bp);

        if (!complete || open) { // with setup done, the opened card still offers the guide: to pick another agent
            // or a local model the guided way. It then starts at the choice of agent, not at its last step.
            TextView guide = text(this, getString(R.string.setup_open_guide), 14, ACCENT_TEXT);
            guide.setTypeface(sans(this, 600));
            guide.setPaddingRelative(0, dp(this, 12), 0, 0);
            guide.setOnClickListener(v -> startActivity(new Intent(this, OnboardingActivity.class).putExtra("again", complete)));
            c.addView(guide);
        }
        int missing = SetupState.missing(this).size();
        if (missing > 0) { // each permission MH Agent still needs, one screen after another (Check MH Agent walks them)
            TextView walk = text(this, getString(R.string.walk_button, missing), 14, ACCENT_TEXT);
            walk.setTypeface(sans(this, 600));
            walk.setPaddingRelative(0, dp(this, 12), 0, 0);
            walk.setOnClickListener(v -> startActivity(new Intent(this, CheckActivity.class).putExtra("walk", true)));
            c.addView(walk);
        }
        if (!open) {
            TextView s = text(this, complete ? getString(R.string.setup_all_set)
                    : getString(R.string.setup_next_step, steps[next].title), 13, MUTED);
            s.setPaddingRelative(0, dp(this, 10), 0, 0);
            c.addView(single(s));
        } else {
            for (int i = 0; i < steps.length; i++) {
                Step st = steps[i];
                boolean isDone = Boolean.TRUE.equals(st.done), isNext = i == next;
                LinearLayout r = row(this);
                r.setGravity(Gravity.TOP);
                r.setPaddingRelative(0, dp(this, 14), 0, 0);
                FrameLayout circle = new FrameLayout(this);
                if (isDone) {
                    circle.setBackground(oval(OK));
                    ImageView ck = icon(this, R.drawable.ms_check, 0xFFFFFFFF, 16);
                    circle.addView(ck, new FrameLayout.LayoutParams(dp(this, 16), dp(this, 16), Gravity.CENTER));
                } else {
                    circle.setBackground(outlined(this, 0x00000000, 12, isNext ? ACCENT : CARD2, 2));
                    TextView num = monoText(this, String.valueOf(i + 1), 12, isNext ? ACCENT_TEXT : MUTED);
                    num.setTypeface(mono(this, 600));
                    num.setGravity(Gravity.CENTER);
                    circle.addView(num, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
                }
                r.addView(circle, new LinearLayout.LayoutParams(dp(this, 24), dp(this, 24)));
                LinearLayout col = column(this);
                col.setPaddingRelative(dp(this, 12), dp(this, 2), 0, 0);
                TextView t = title(this, st.title, 15);
                if (!isDone && !isNext) t.setTextColor(MUTED);
                col.addView(t);
                if (isNext) {
                    TextView b = text(this, st.body, 14, MUTED);
                    b.setPaddingRelative(0, dp(this, 4), 0, 0);
                    col.addView(b);
                    if (st.action != null || st.action2 != null) {
                        LinearLayout btns = row(this);
                        if (st.action != null) {
                            Button a = button(this, st.action, true);
                            a.setOnClickListener(st.l);
                            btns.addView(a, wrap());
                        }
                        if (st.action2 != null) {
                            Button a2 = button(this, st.action2, false);
                            a2.setOnClickListener(st.l2);
                            LinearLayout.LayoutParams a2p = wrap();
                            if (st.action != null) {
                                btns.setOrientation(LinearLayout.VERTICAL); // two buttons side by side don't fit
                                btns.setGravity(Gravity.START);
                                a2p.topMargin = dp(this, 8);
                            }
                            btns.addView(a2, a2p);
                        }
                        LinearLayout.LayoutParams bt = full();
                        bt.topMargin = dp(this, 10);
                        col.addView(btns, bt);
                    }
                }
                r.addView(col, weight1());
                c.addView(r, full());
            }
        }
        LinearLayout.LayoutParams p = full();
        p.setMargins(dp(this, 16), dp(this, 14), dp(this, 16), 0);
        list.addView(c, p);
    }

    // ----------------------------------------------------------- appearance

    private View fieldLabel(String s, String right) {
        LinearLayout r = row(this);
        r.addView(title(this, s, 15), weight1());
        if (right != null) r.addView(monoText(this, right, 12, MUTED));
        return r;
    }

    private View swatches() {
        LinearLayout r = row(this);
        int current = Prefs.accent(this);
        boolean wallpaper = Prefs.accentFromWallpaper(this);
        boolean preset = wallpaper;
        for (String[] a : Theme.accents(this)) {
            int col = Theme.parse(a[0], 0xFFD97757);
            boolean on = col == current && !wallpaper;
            preset |= on;
            r.addView(swatch(col, on, 0, a[1], v -> {
                Prefs.setAccent(this, col);
                themeChanged();
            }), new LinearLayout.LayoutParams(0, dp(this, 40), 1));
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) { // the phone's own accent, from the wallpaper: it follows it
            r.addView(swatch(getColor(android.R.color.system_accent1_500) | 0xFF000000, wallpaper, R.drawable.ms_image,
                    getString(R.string.setup_wallpaper_colour), v -> {
                        Prefs.setAccentFromWallpaper(this);
                        themeChanged();
                    }), new LinearLayout.LayoutParams(0, dp(this, 40), 1));
        }
        r.addView(swatch(preset ? CARD2 : current, !preset, preset ? R.drawable.ms_add : 0,
                getString(R.string.setup_custom_colour), v -> customAccent()), new LinearLayout.LayoutParams(0, dp(this, 40), 1));
        return r;
    }

    private View swatch(int color, boolean on, int iconRes, String desc, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        f.setContentDescription(desc);
        FrameLayout ring = new FrameLayout(this);
        if (on) ring.setBackground(outlined(this, 0x00000000, 20, TEXT, 2));
        View dotV = new View(this);
        dotV.setBackground(oval(color));
        ring.addView(dotV, new FrameLayout.LayoutParams(dp(this, 30), dp(this, 30), Gravity.CENTER));
        if (iconRes != 0) {
            ImageView ic = icon(this, iconRes, color == CARD2 ? MUTED : 0xFFFFFFFF, 18);
            ring.addView(ic, new FrameLayout.LayoutParams(dp(this, 18), dp(this, 18), Gravity.CENTER));
        }
        f.addView(ring, new FrameLayout.LayoutParams(dp(this, 40), dp(this, 40), Gravity.CENTER));
        f.setOnClickListener(l);
        return f;
    }

    private void customAccent() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.setup_custom_accent_title), 18));
        TextView s = text(this, getString(R.string.setup_custom_accent_hint), 13, MUTED);
        s.setPaddingRelative(0, dp(this, 2), 0, dp(this, 12));
        c.addView(s);
        LinearLayout r = row(this);
        final View preview = new View(this);
        preview.setBackground(oval(Prefs.accent(this)));
        r.addView(preview, new LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)));
        final EditText et = new EditText(this);
        et.setText(Theme.hex(Prefs.accent(this)));
        et.setTextColor(TEXT);
        et.setTypeface(mono(this, 400));
        et.setTextSize(15);
        et.setSingleLine(true);
        et.setPaddingRelative(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
        et.setBackground(outlined(this, BG, 12, OUTLINE, 1));
        LinearLayout.LayoutParams ep = weight1();
        ep.setMarginStart(dp(this, 12));
        r.addView(et, ep);
        Button apply = button(this, getString(R.string.setup_apply), true);
        LinearLayout.LayoutParams app = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
        app.setMarginStart(dp(this, 8));
        r.addView(apply, app);
        c.addView(r, full());
        et.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence x, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence x, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                String h = e.toString().trim();
                boolean ok = h.replace("#", "").length() == 6;
                int col = ok ? Theme.parse(h, 0) : 0;
                ok &= col != 0;
                preview.setBackground(oval(ok ? col : CARD2));
                apply.setEnabled(ok);
                apply.setAlpha(ok ? 1f : 0.4f);
            }
        });
        final Dialog d = bottomSheet(this, c);
        apply.setOnClickListener(v -> {
            int col = Theme.parse(et.getText().toString().trim(), 0);
            if (col == 0) return;
            d.dismiss();
            Prefs.setAccent(this, col);
            themeChanged();
        });
        d.show();
    }

    // ------------------------------------------------------- download server

    /** "Default", "USTC · Mainland China", or the user's own address. */
    private String mirrorLabel(Mirrors.M m) {
        if (m.id.isEmpty()) return getString(R.string.setup_mirror_default);
        if (Mirrors.CUSTOM.equals(m.id)) return m.alpine;
        return m.name + " · " + getString(m.region);
    }

    private void chooseMirror(String id) {
        Prefs.setMirror(this, id);
        new Thread(() -> Mirrors.apply(getApplicationContext())).start();
        render();
    }

    /** The servers to pick from: the default, the mirrors by country, the user's own. */
    private void mirrorSheet() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.setup_mirror), 18));
        TextView info = text(this, getString(R.string.setup_mirror_info), 13, MUTED);
        info.setPaddingRelative(0, dp(this, 4), 0, dp(this, 8));
        c.addView(info);
        final Dialog[] d = new Dialog[1];
        final String now = Mirrors.current(this).id;
        for (Mirrors.M m : Mirrors.ALL) {
            String sub = m.id.isEmpty() ? getString(R.string.setup_mirror_default_sub)
                    : getString(m.region) + (m.npm.isEmpty() ? "" : " · npm: " + Uri.parse(m.npm).getHost());
            c.addView(mirrorChoice(m.id.isEmpty() ? getString(R.string.setup_mirror_default) : m.name, sub, m.id.equals(now), v -> {
                d[0].dismiss();
                chooseMirror(m.id);
            }), full());
        }
        String own = Prefs.mirrorCustom(this, false);
        c.addView(mirrorChoice(getString(R.string.setup_mirror_custom), own.isEmpty()
                ? getString(R.string.setup_mirror_custom_sub) : own, Mirrors.CUSTOM.equals(now), v -> {
            d[0].dismiss();
            customMirror();
        }), full());
        d[0] = bottomSheet(this, c);
        d[0].show();
    }

    private View mirrorChoice(String name, String sub, boolean on, View.OnClickListener l) {
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(dp(this, 4), dp(this, 10), dp(this, 4), dp(this, 10));
        r.setBackgroundResource(ripple(this, false));
        LinearLayout t = column(this);
        t.addView(title(this, name, 15));
        TextView s = text(this, sub, 13, MUTED);
        s.setMaxLines(2);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(s);
        r.addView(t, weight1());
        if (on) r.addView(icon(this, R.drawable.ms_check, ACCENT, 22));
        r.setOnClickListener(l);
        return r;
    }

    /** The user's own server: an Alpine mirror's address and, if they have one, an npm registry. */
    private void customMirror() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.setup_mirror_custom), 18));
        c.addView(fieldLabel(getString(R.string.setup_mirror_custom_alpine), null), topGap(12));
        final EditText alpine = mirrorField(Prefs.mirrorCustom(this, false), "https://mirror.example.org/alpine");
        c.addView(alpine, topGap(6));
        c.addView(text(this, getString(R.string.setup_mirror_custom_alpine_hint), 13, MUTED), topGap(6));
        c.addView(fieldLabel(getString(R.string.setup_mirror_custom_npm), null), topGap(16));
        final EditText npm = mirrorField(Prefs.mirrorCustom(this, true), "https://registry.npmjs.org/");
        c.addView(npm, topGap(6));
        Button apply = button(this, getString(R.string.setup_apply), true);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
        ap.topMargin = dp(this, 16);
        c.addView(apply, ap);
        final Dialog d = bottomSheet(this, c);
        apply.setOnClickListener(v -> {
            String a = Mirrors.address(alpine.getText().toString());
            String typedNpm = npm.getText().toString().trim();
            String n = typedNpm.isEmpty() ? "" : Mirrors.address(typedNpm);
            if (a == null || n == null) {
                Toast.makeText(this, R.string.setup_mirror_custom_bad, Toast.LENGTH_LONG).show();
                return;
            }
            d.dismiss();
            Prefs.setMirrorCustom(this, a, n.isEmpty() ? "" : n + "/");
            chooseMirror(Mirrors.CUSTOM);
        });
        d.show();
    }

    /** The account's ElevenLabs voices, once loaded (for the voice picker). */
    private static java.util.List<String[]> elevenVoices;

    /**
     * ElevenLabs as the voice (issue #98): Sign in (ElevenLabs' own sign-in makes a key), or paste a key; once signed
     * in, the voice and Sign out.
     */
    private void elevenLabsRows(LinearLayout vc) {
        if (!ElevenLabs.signedIn(this)) {
            boolean busy = ElevenLabs.signingIn();
            Button in = button(this, getString(busy ? R.string.voice_elevenlabs_cancel : R.string.voice_elevenlabs_sign_in), true);
            in.setOnClickListener(v -> {
                if (ElevenLabs.signingIn()) {
                    ElevenLabs.stopExpecting();
                    ElevenLabs.cancelSignIn();
                    return;
                }
                // a key an earlier try's approval page left on the clipboard: taken, no second key made
                ElevenLabs.expectKey();
                if (ElevenLabs.takeFromClipboard(this)) {
                    android.widget.Toast.makeText(this, R.string.voice_elevenlabs_signed_in, android.widget.Toast.LENGTH_SHORT).show();
                    render();
                    return;
                }
                if (!ElevenLabs.begin()) return; // (a second tap while the first starts)
                render(); // (Cancel at once)
                final android.content.Context app = getApplicationContext();
                new Thread(() -> {
                    String err = ElevenLabs.signIn(app);
                    runOnUiThread(() -> {
                        // (the key may be on the clipboard, put there by the approval page: taken first, and only
                        // readable with MH Agent in front; away, it all waits until the user is back)
                        if (err != null) {
                            elevenPending = err;
                            if (hasWindowFocus()) elevenBack();
                        }
                        render();
                    });
                }, "elevenlabs-sign-in").start();
                in.postDelayed(this::render, 300);
            });
            vc.addView(in, topGap(12));
            if (busy) vc.addView(text(this, getString(R.string.voice_elevenlabs_signing_in), 13, MUTED), topGap(8));
            Button paste = button(this, getString(R.string.voice_elevenlabs_paste_key), false);
            paste.setOnClickListener(v -> elevenKeySheet());
            vc.addView(paste, topGap(8));
            return;
        }
        String name = Prefs.elevenVoiceName(this);
        vc.addView(fieldLabel(getString(R.string.voice_elevenlabs_voice), name.isEmpty() ? null : name), topGap(16));
        Button pick = button(this, getString(R.string.voice_elevenlabs_pick), false);
        pick.setOnClickListener(v -> {
            final android.content.Context app = getApplicationContext();
            new Thread(() -> {
                String err = null;
                try {
                    elevenVoices = ElevenLabs.voices(app);
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String why = err;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (why != null) messageSheet(this, getString(R.string.voice_elevenlabs_voice), why, getString(R.string.bubble_close), false, null);
                    else elevenVoiceSheet();
                });
            }, "elevenlabs-voices").start();
        });
        vc.addView(pick, topGap(8));
        Button out = button(this, getString(R.string.voice_elevenlabs_sign_out), false);
        out.setOnClickListener(v -> confirmSheet(this, getString(R.string.voice_elevenlabs_sign_out), getString(R.string.voice_elevenlabs_sign_out_info),
                getString(R.string.voice_elevenlabs_sign_out), true, () -> {
                    ElevenLabs.signOut(this);
                    render();
                }));
        vc.addView(out, topGap(8));
    }

    private void elevenVoiceSheet() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.voice_elevenlabs_voice), 18));
        final Dialog[] d = new Dialog[1];
        String cur = Prefs.elevenVoiceId(this);
        for (String[] v : elevenVoices == null ? java.util.Collections.<String[]>emptyList() : elevenVoices) {
            TextView t = text(this, (v[0].equals(cur) ? "✓  " : "") + v[1], 15, v[0].equals(cur) ? ACCENT_TEXT : TEXT);
            t.setPaddingRelative(dp(this, 4), dp(this, 14), dp(this, 4), dp(this, 14));
            t.setBackgroundResource(ripple(this, false));
            t.setOnClickListener(x -> {
                Prefs.setElevenVoice(this, v[0], v[1]);
                if (d[0] != null) d[0].dismiss();
                render();
                Voice.stopSpeaking();
                Voice.speak(this, getString(R.string.setup_voice_sample));
            });
            c.addView(t, full());
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(c);
        d[0] = bottomSheet(this, sv);
        d[0].show();
    }

    private void elevenKeySheet() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.voice_elevenlabs_paste_key), 18));
        c.addView(text(this, getString(R.string.voice_elevenlabs_paste_info), 13, MUTED), topGap(8));
        final EditText et = mirrorField("", "sk_…");
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        c.addView(et, topGap(12));
        Button save = button(this, getString(R.string.voice_elevenlabs_save_key), true);
        c.addView(save, topGap(12));
        Dialog d = bottomSheet(this, c);
        save.setOnClickListener(v -> {
            String k = et.getText().toString().trim();
            if (k.isEmpty()) return;
            try {
                ElevenLabs.saveKey(this, k);
            } catch (Exception e) {
                android.widget.Toast.makeText(this, String.valueOf(e.getMessage()), android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            d.dismiss();
            render();
        });
        d.show();
    }

    private EditText mirrorField(String value, String hint) {
        EditText et = new EditText(this);
        et.setText(value);
        et.setHint(hint);
        et.setHintTextColor(MUTED);
        et.setTextColor(TEXT);
        et.setTypeface(mono(this, 400));
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        et.setPaddingRelative(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
        et.setBackground(outlined(this, BG, 12, OUTLINE, 1));
        return et;
    }

    // ---------------------------------------------------------------- helpers

    private LinearLayout card() {
        LinearLayout c = column(this);
        c.setBackground(rounded(this, CARD, 20));
        c.setClipToOutline(true);
        return c;
    }

    private void addCard(View c) {
        LinearLayout.LayoutParams p = full();
        p.setMargins(dp(this, 16), dp(this, 4), dp(this, 16), 0);
        list.addView(c, p);
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        return v;
    }

    private LinearLayout.LayoutParams lineParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1));
        p.leftMargin = p.rightMargin = dp(this, 16);
        return p;
    }

    private LinearLayout.LayoutParams topGap(int dpv) {
        LinearLayout.LayoutParams p = full();
        p.topMargin = dp(this, dpv);
        return p;
    }

    /** Chats with messages but no conversation folder in MH Agent's Linux: they ran in Termux. */
    /** A fresh pairing code for the Codex session, to enter in ChatGPT on a phone or a computer. */
    /** The background browser (Browser): the switch, its state, the user's own tab and the sites it's signed in to. */
    private void browserSection() {
        browserShown = Browser.state + Browser.detail;
        list.addView(sectionLabel(this, getString(R.string.browser_section)));
        LinearLayout bc = card();
        bc.addView(switchRow(this, getString(R.string.browser_switch), Ui.downloadNote(this, getString(R.string.browser_switch_info)),
                Prefs.browser(this), on -> {
            Prefs.setBrowser(this, on);
            if (on) Browser.install(this); // the download, now rather than in the middle of a task
            else new Thread(Browser::stop).start();
            render();
        }), full());
        if (Prefs.browser(this)) {
            LinearLayout st = row(this);
            st.setPaddingRelative(dp(this, 16), 0, dp(this, 16), dp(this, 12));
            Browser.State bs = Browser.state;
            boolean busy = bs == Browser.State.INSTALLING || bs == Browser.State.STARTING;
            st.addView(dot(this, bs == Browser.State.READY ? OK : bs == Browser.State.ERROR ? ERR : busy ? ACCENT : MUTED, 8));
            TextView stt = monoText(this, bs == Browser.State.ERROR ? Browser.detail
                    : getString(bs == Browser.State.INSTALLING ? R.string.browser_state_installing
                    : bs == Browser.State.STARTING ? R.string.browser_state_starting
                    : bs == Browser.State.READY ? R.string.browser_state_running
                    : Browser.installed(this) ? R.string.browser_state_idle : R.string.browser_state_not_installed),
                    12, bs == Browser.State.ERROR ? ERR : MUTED);
            stt.setPaddingRelative(dp(this, 8), 0, 0, 0);
            st.addView(stt, weight1());
            bc.addView(st, full());
            LinearLayout how = column(this);
            how.setPaddingRelative(dp(this, 16), 0, dp(this, 16), dp(this, 16));
            how.addView(text(this, getString(R.string.browser_sign_in_help), 13, MUTED));
            LinearLayout btns = row(this);
            Button open = button(this, getString(R.string.browser_open), false);
            open.setOnClickListener(v -> startActivity(new Intent(this, BrowserActivity.class).putExtra("key", Browser.USER)));
            btns.addView(open, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
            how.addView(btns, topGap(12));
            Button wipe = button(this, getString(R.string.browser_wipe), false);
            wipe.setTextColor(ERR);
            wipe.setOnClickListener(v -> confirmSheet(this, getString(R.string.browser_wipe_title),
                    getString(R.string.browser_wipe_body), getString(R.string.browser_wipe_action), true, () -> new Thread(() -> {
                        Browser.wipe(this);
                        runOnUiThread(() -> Toast.makeText(this, R.string.browser_wiped, Toast.LENGTH_SHORT).show());
                    }).start()));
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this, 44));
            wp.topMargin = dp(this, 8);
            how.addView(wipe, wp);
            bc.addView(how, full());
        }
        addCard(bc);
    }

    private void codexPairSheet() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.setup_codex_pair), 18));
        TextView code = monoText(this, "…", 34, TEXT);
        code.setTypeface(mono(this, 600));
        code.setLetterSpacing(0.08f);
        code.setTextIsSelectable(true);
        code.setGravity(Gravity.CENTER);
        code.setPaddingRelative(dp(this, 12), dp(this, 18), dp(this, 12), dp(this, 18));
        code.setBackground(rounded(this, BG, 16));
        LinearLayout.LayoutParams cp = full();
        cp.topMargin = dp(this, 14);
        c.addView(code, cp);
        TextView how = text(this, getString(R.string.codex_pair_getting), 13, MUTED);
        how.setPaddingRelative(0, dp(this, 12), 0, 0);
        c.addView(how);
        LinearLayout btns = row(this);
        Button close = button(this, getString(R.string.terminal_close), false);
        Button copyCode = button(this, getString(R.string.signin_copy_code), true);
        copyCode.setEnabled(false);
        btns.addView(close, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        ccp.setMarginStart(dp(this, 10));
        btns.addView(copyCode, ccp);
        LinearLayout.LayoutParams bp = full();
        bp.topMargin = dp(this, 16);
        c.addView(btns, bp);
        Dialog d = bottomSheet(this, c);
        close.setOnClickListener(v -> d.dismiss());
        d.show();
        CodexRemote.pair((json, why) -> {
            if (isFinishing() || isDestroyed() || !d.isShowing()) return;
            if (json == null) {
                d.dismiss();
                Toast.makeText(this, getString(R.string.codex_pair_failed, why), Toast.LENGTH_LONG).show();
                return;
            }
            String manual = json.optString("manualPairingCode");
            long until = json.optLong("expiresAt") * 1000;
            if (until <= System.currentTimeMillis()) until = System.currentTimeMillis() + 10 * 60_000;
            code.setText(manual);
            how.setText(getString(R.string.codex_pair_text,
                    android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(until))));
            copyCode.setEnabled(true);
            copyCode.setOnClickListener(v -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Codex pairing code", manual));
                Toast.makeText(this, R.string.signin_code_copied, Toast.LENGTH_SHORT).show();
            });
        });
    }

    /** The Termux command that lets Termux in (SshServer): its key, sent with the one-time code, then `ssh mh-agent`. */
    private static String sshCommand(String code) {
        return "{ command -v ssh && command -v curl; } >/dev/null || pkg install -y openssh curl;"
                + " mkdir -p ~/.ssh && { [ -f ~/.ssh/id_ed25519 ] || ssh-keygen -q -t ed25519 -N '' -f ~/.ssh/id_ed25519; }"
                + " && curl -sS --fail-with-body -H 'Authorization: Bearer " + code + "' --data-binary @$HOME/.ssh/id_ed25519.pub"
                + " http://127.0.0.1:" + McpServer.PORT + "/ssh-key"
                + " && { grep -qx 'Host mh-agent' ~/.ssh/config 2>/dev/null || printf '\\nHost mh-agent mhagent\\n  HostName 127.0.0.1\\n  Port "
                + SshServer.PORT + "\\n  User root\\n' >> ~/.ssh/config; }"
                + " && ssh -o StrictHostKeyChecking=accept-new mh-agent true";
    }

    private java.util.List<Sessions.Session> termuxChats() {
        java.util.List<Sessions.Session> out = new java.util.ArrayList<>();
        if (!Linux.installed(this)) return out;
        java.io.File dir = new java.io.File(Linux.root(this), "root/.mhagent/sessions");
        for (Sessions.Session s : ChatHub.get(this).sessions.all) {
            if (!s.messages.isEmpty() && !s.running && !new java.io.File(dir, s.id).isDirectory()) out.add(s);
        }
        return out;
    }

    private void openAgent(String agent) {
        startActivity(new Intent(this, SignInActivity.class).putExtra("agent", agent));
    }

    /** Which agent the "phone tools in your own sessions" command is for. */
    private String mcpAgent = "opencode";

    /** Agents that can't answer chats yet (not installed or not signed in): greyed out in pickers. */
    private java.util.Set<String> notReady() {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (Account a : Account.ALL) if (!SetupState.signedIn(this, a.agent)) s.add(a.agent);
        return s;
    }

    /** A greyed-out voice option was tapped: say which agent it needs, and offer to set it up. */
    private void needSignIn(String option) {
        String agent = "codex";
        confirmSheet(this, getString(R.string.setup_sign_in_first, Account.nameOf(agent)),
                getString(R.string.setup_needs_chatgpt, Account.nameOf(agent)),
                getString(R.string.setup_set_up_agent, Account.nameOf(agent)), false, () -> openAgent(agent));
    }

    /**
     * Another agent becomes the default brain; its own step asks to install it if needed. If it can use the saved key
     * it also gets that key, unless it's on its plan: nobody asked to bill the key instead.
     */
    private void useInstead(String agent, Providers.P misfit) {
        Prefs.setBackend(this, agent);
        Providers.P key = misfit == null || Providers.forAgent(agent).isEmpty() ? null : Providers.forAgent(agent).get(0);
        if (key != null && key.fits(agent) && ("opencode".equals(agent) || !SetupState.ownModels(this, agent))) {
            Prefs.setAgentDefault(this, agent, Providers.ref(key, key.defaultModel()));
            ChatHub.get(this).changed();
        }
        Toast.makeText(this, getString(R.string.setup_default_brain_set, Account.nameOf(agent)), Toast.LENGTH_LONG).show();
        render();
    }

    /** Pick another agent that's ready as the default brain (the setup card, when the default one isn't signed in). */
    private void switchDefaultSheet(java.util.List<String> ready, Providers.P key) {
        LinearLayout c = column(this);
        TextView h = title(this, getString(R.string.setup_switch_default_title), 18);
        h.setPaddingRelative(0, 0, 0, dp(this, 8));
        c.addView(h);
        final android.app.Dialog[] d = new android.app.Dialog[1];
        for (String agent : ready) {
            Account a = Account.of(agent);
            LinearLayout r = row(this);
            r.setPaddingRelative(dp(this, 4), dp(this, 12), dp(this, 4), dp(this, 12));
            r.setBackgroundResource(ripple(this, false));
            r.addView(agentTile(this, agent));
            LinearLayout t = column(this);
            t.setPaddingRelative(dp(this, 14), 0, 0, 0);
            t.addView(title(this, a.name(), 15));
            t.addView(text(this, a.tagline(), 13, MUTED));
            r.addView(t, weight1());
            r.setOnClickListener(v -> {
                d[0].dismiss();
                useInstead(agent, key);
            });
            c.addView(r, full());
        }
        d[0] = bottomSheet(this, c);
        d[0].show();
    }

    /** Settings → MCP servers: the user's own servers, whose tools the agents get next to the phone's. */
    private View mcpRow() {
        List<String> names = new ArrayList<>();
        for (McpServers.S s : McpServers.all()) if (s.on) names.add(s.id);
        return navRow(R.drawable.ms_layers, getString(R.string.mcp_title), names.isEmpty()
                ? getString(R.string.mcp_row_none) : android.text.TextUtils.join(", ", names), !names.isEmpty(),
                McpServersActivity.class);
    }

    /** Settings → Tools: every phone tool, each with a switch (ToolsActivity). */
    private View toolsRow() {
        int on = 0, all = 0;
        for (String[] g : ToolSwitch.GROUPS) {
            for (int i = 1; i < g.length; i++) {
                all++;
                if (ToolSwitch.on(this, g[i])) on++;
            }
        }
        return navRow(R.drawable.ms_tune, getString(R.string.tools_title), getString(R.string.tools_row, on, all),
                on == all, ToolsActivity.class);
    }

    /** Settings → Skills: instructions the agents share. */
    private View skillsRow() {
        List<String> names = new ArrayList<>();
        if (Linux.installed(this)) for (Skills.Skill s : Skills.all(this)) names.add("/" + s.name);
        return navRow(R.drawable.ms_auto_awesome, getString(R.string.skills_title), names.isEmpty()
                ? getString(R.string.skills_row_none) : android.text.TextUtils.join(" ", names), !names.isEmpty(),
                SkillsActivity.class);
    }

    private View navRow(int iconRes, String title, String sub, boolean on, Class<?> screen) {
        LinearLayout r = row(this);
        r.setPaddingRelative(0, dp(this, 10), 0, dp(this, 10));
        r.setBackgroundResource(ripple(this, false));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(rounded(this, CARD2, 12));
        ic.addView(icon(this, iconRes, MUTED, 22), new FrameLayout.LayoutParams(dp(this, 22), dp(this, 22), Gravity.CENTER));
        r.addView(ic, new LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)));
        LinearLayout t = column(this);
        t.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
        t.addView(title(this, title, 15));
        t.addView(single(monoText(this, sub, 12, on ? OK : MUTED)));
        r.addView(t, weight1());
        r.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 22));
        r.setOnClickListener(v -> startActivity(new Intent(this, screen)));
        return r;
    }

    private void openAppInfo(String pkg) {
        if (getPackageName().equals(pkg)) RestrictedAccess.openAppInfoFresh(this);
        else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
    }

    private void openUrl(String url) {
        Ui.openLink(this, url);
    }
}
