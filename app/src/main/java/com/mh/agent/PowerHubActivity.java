package com.mh.agent;

import android.app.ActivityManager;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;

import static com.mh.agent.Ui.*;

/**
 * MH Power Hub (مركز الميزات الخارقة ⚡):
 * - Rocket Mode (وضع الصاروخ) & Engine Pre-Warm
 * - Live AI Thinking & Live Token Streaming controls
 * - 5 Specialized AI Personas
 * - Smart Clipboard AI Studio (Summarize, Translate, Polish, Explain Code)
 * - Built-in Power Prompt Library + Unlimited User Custom Prompts
 * - Live Phone/RAM/Battery/Storage/Linux Dashboard + 1-Tap Temp Cache Cleaner
 * - Developer Mahmoud Adel (@editortrue) Official Links
 */
public class PowerHubActivity extends Screen {
    private LinearLayout content;
    private TextView clipPreview;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = column(this);
        root.setBackgroundColor(BG);

        LinearLayout top = row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPaddingRelative(dp(this, 4), dp(this, 6), dp(this, 12), dp(this, 6));
        ImageButton back = iconButton(this, R.drawable.ms_arrow_back, getString(R.string.perms_back));
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 44), dp(this, 44)));
        back.setOnClickListener(v -> finish());
        top.addView(back);

        LinearLayout titles = column(this);
        titles.setPaddingRelative(dp(this, 6), 0, 0, 0);
        titles.addView(title(this, getString(R.string.power_hub_title), 18));
        titles.addView(text(this, getString(R.string.power_hub_subtitle), 12, MUTED));
        top.addView(titles, weight1());

        Button warmBtn = button(this, getString(R.string.power_warm_btn), false);
        warmBtn.setMinHeight(dp(this, 36));
        warmBtn.setMinimumHeight(dp(this, 36));
        warmBtn.setPaddingRelative(dp(this, 12), 0, dp(this, 12), 0);
        warmBtn.setOnClickListener(v -> {
            Helper.warm(this);
            Toast.makeText(this, R.string.power_warm_done, Toast.LENGTH_SHORT).show();
        });
        top.addView(warmBtn, wrap());
        root.addView(top, full());
        root.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));

        ScrollView sv = new ScrollView(this);
        content = column(this);
        content.setPaddingRelative(dp(this, 16), dp(this, 12), dp(this, 16), dp(this, 36));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.setFitsSystemWindows(true);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (content != null) rebuild();
    }

    private View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        return v;
    }

    interface TextPick {
        void onPick(String text);
    }

    private void rebuild() {
        content.removeAllViews();

        // 0. OpenCode Real Neural TTS & Live Voice Call Studio
        content.addView(sectionHeader(R.drawable.ms_graphic_eq, getString(R.string.power_sec_voice_studio)));
        LinearLayout voiceCard = cardBox();
        voiceCard.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 14));
        voiceCard.addView(text(this, getString(R.string.setup_voice_output_opencode), 13, MUTED), full());

        HorizontalScrollView vScroll = new HorizontalScrollView(this);
        vScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout vRow = row(this);
        vRow.setPaddingRelative(0, dp(this, 10), 0, dp(this, 4));
        String curVoice = Prefs.openCodeVoice(this);
        for (final String[] v : OpenCodeSpeech.VOICES) {
            boolean on = v[0].equals(curVoice) && "opencode".equals(Prefs.speechEngine(this));
            TextView ch = text(this, v[1], 13, on ? ON_ACCENT : TEXT);
            ch.setTypeface(sans(this, 600));
            ch.setBackground(on ? rounded(this, ACCENT, 16) : outlined(this, CARD2, 16, OUTLINE, 1));
            ch.setPaddingRelative(dp(this, 12), dp(this, 7), dp(this, 12), dp(this, 7));
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginEnd(dp(this, 6));
            ch.setOnClickListener(x -> {
                Prefs.setSpeechEngine(this, "opencode");
                Prefs.setOpenCodeVoice(this, v[0]);
                rebuild();
                Voice.stopSpeaking();
                Voice.speak(this, getString(R.string.setup_voice_sample));
            });
            vRow.addView(ch, lp);
        }
        vScroll.addView(vRow);
        voiceCard.addView(vScroll, full());

        voiceCard.addView(segmented(this, new String[][]{
                {"+0%", "1.0x"}, {"+15%", "1.15x"}, {"+30%", "1.3x"}},
                Prefs.speechSpeed(this), false, spd -> {
            Prefs.setSpeechSpeed(this, spd);
            rebuild();
        }), topGap(8));

        LinearLayout voiceBtns = row(this);
        voiceBtns.setPaddingRelative(0, dp(this, 10), 0, 0);
        Button testVoice = button(this, "🔊 " + getString(R.string.power_test_opencode_tts), false);
        testVoice.setOnClickListener(v -> {
            Prefs.setSpeechEngine(this, "opencode");
            if (Voice.isSpeaking()) Voice.stopSpeaking();
            else Voice.speak(this, getString(R.string.setup_voice_sample));
        });
        voiceBtns.addView(testVoice, new LinearLayout.LayoutParams(0, dp(this, 44), 1f));

        Button liveCallBtn = button(this, "📞 " + getString(R.string.power_start_opencode_call), true);
        LinearLayout.LayoutParams lcp = new LinearLayout.LayoutParams(0, dp(this, 44), 1f);
        lcp.setMarginStart(dp(this, 8));
        liveCallBtn.setOnClickListener(v -> startLiveCallFromHub());
        voiceBtns.addView(liveCallBtn, lcp);
        voiceCard.addView(voiceBtns, full());
        content.addView(voiceCard, topGap(8));

        // 1. Rocket Speed & Live Thinking Section
        content.addView(sectionHeader(R.drawable.ms_speed, getString(R.string.power_sec_rocket)));
        LinearLayout speedCard = cardBox();
        speedCard.addView(paddedSwitch(getString(R.string.mh_thinking_mode_title),
                getString(R.string.mh_thinking_mode_desc),
                Prefs.thinkingMode(this), on -> Prefs.setThinkingMode(this, on)));
        speedCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        speedCard.addView(paddedSwitch(getString(R.string.power_rocket_title),
                getString(R.string.power_rocket_desc),
                Prefs.rocketMode(this), on -> Prefs.setRocketMode(this, on)));
        speedCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        speedCard.addView(paddedSwitch(getString(R.string.power_thinking_title),
                getString(R.string.power_thinking_desc),
                Prefs.showThinking(this), on -> Prefs.setShowThinking(this, on)));
        speedCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        speedCard.addView(paddedSwitch(getString(R.string.power_stream_title),
                getString(R.string.power_stream_desc),
                Prefs.liveStream(this), on -> Prefs.setLiveStream(this, on)));
        speedCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        speedCard.addView(paddedSwitch(getString(R.string.power_quickbar_title),
                getString(R.string.power_quickbar_desc),
                Prefs.quickPromptsBar(this), on -> Prefs.setQuickPromptsBar(this, on)));
        content.addView(speedCard, topGap(8));

        // 2. AI Personas Section
        content.addView(sectionHeader(R.drawable.ms_person, getString(R.string.power_sec_persona)));
        LinearLayout personaCard = cardBox();
        String activePersona = Prefs.aiPersona(this);
        String[][] personas = personaOptions(this);
        for (int i = 0; i < personas.length; i++) {
            final String key = personas[i][0];
            boolean sel = key.equals(activePersona);
            LinearLayout r = row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
            r.setBackgroundResource(ripple(this, false));
            r.addView(icon(this, sel ? R.drawable.ms_auto_awesome : R.drawable.ms_person, sel ? ACCENT_TEXT : MUTED, 20));
            LinearLayout col = column(this);
            col.setPaddingRelative(dp(this, 12), 0, dp(this, 8), 0);
            TextView pt = title(this, personas[i][1], 15);
            if (sel) pt.setTextColor(ACCENT_TEXT);
            col.addView(pt);
            col.addView(text(this, personas[i][2], 12, MUTED));
            r.addView(col, weight1());
            if (sel) {
                TextView badge = monoText(this, "✓", 14, ACCENT_TEXT);
                r.addView(badge);
            }
            r.setOnClickListener(v -> {
                Prefs.setAiPersona(this, key);
                rebuild();
                Toast.makeText(this, R.string.persona_applied, Toast.LENGTH_SHORT).show();
            });
            personaCard.addView(r, full());
            if (i < personas.length - 1) {
                personaCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
            }
        }
        content.addView(personaCard, topGap(8));

        // 3. Smart Clipboard AI Studio
        content.addView(sectionHeader(R.drawable.ms_content_paste, getString(R.string.power_sec_clipboard)));
        LinearLayout clipCard = cardBox();
        clipCard.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 14));
        String clipText = readClipboard();
        clipPreview = text(this, clipText.isEmpty() ? getString(R.string.power_clip_empty)
                : (clipText.length() > 180 ? clipText.substring(0, 179) + "…" : clipText), 13, clipText.isEmpty() ? MUTED : TEXT2);
        clipPreview.setBackground(rounded(this, CARD2, 10));
        clipPreview.setPaddingRelative(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
        clipCard.addView(clipPreview, full());

        HorizontalScrollView clipScroll = new HorizontalScrollView(this);
        clipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout clipActs = row(this);
        clipActs.setPaddingRelative(0, dp(this, 10), 0, 0);
        addActionChip(clipActs, getString(R.string.clip_act_summarize), () -> runOnClipboard(getString(R.string.clip_prompt_summarize)));
        addActionChip(clipActs, getString(R.string.clip_act_translate), () -> runOnClipboard(getString(R.string.clip_prompt_translate)));
        addActionChip(clipActs, getString(R.string.clip_act_polish), () -> runOnClipboard(getString(R.string.clip_prompt_polish)));
        addActionChip(clipActs, getString(R.string.clip_act_code), () -> runOnClipboard(getString(R.string.clip_prompt_code)));
        clipScroll.addView(clipActs);
        clipCard.addView(clipScroll, full());
        content.addView(clipCard, topGap(8));

        // 4. Ready Power Prompts + Custom Macros
        content.addView(sectionHeader(R.drawable.ms_auto_awesome, getString(R.string.power_sec_prompts)));
        LinearLayout promptsCard = cardBox();
        String[][] builtIn = {
                {getString(R.string.tpl_screen_title), getString(R.string.tpl_screen_prompt)},
                {getString(R.string.tpl_reply_title), getString(R.string.tpl_reply_prompt)},
                {getString(R.string.tpl_script_title), getString(R.string.tpl_script_prompt)},
                {getString(R.string.tpl_study_title), getString(R.string.tpl_study_prompt)},
                {getString(R.string.tpl_ideas_title), getString(R.string.tpl_ideas_prompt)},
                {getString(R.string.tpl_debug_title), getString(R.string.tpl_debug_prompt)}
        };
        for (int i = 0; i < builtIn.length; i++) {
            final String pTitle = builtIn[i][0], pText = builtIn[i][1];
            LinearLayout r = row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 14), dp(this, 11), dp(this, 14), dp(this, 11));
            r.setBackgroundResource(ripple(this, false));
            LinearLayout col = column(this);
            col.addView(title(this, pTitle, 14));
            TextView sub = single(text(this, pText, 12, MUTED));
            col.addView(sub);
            r.addView(col, weight1());
            r.addView(icon(this, R.drawable.ms_chevron_right, MUTED, 20));
            r.setOnClickListener(v -> startChatWithPrompt(pText, false));
            promptsCard.addView(r, full());
            promptsCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        }

        List<String[]> custom = Prefs.customPrompts(this);
        for (int i = 0; i < custom.size(); i++) {
            final int idx = i;
            final String cTitle = custom.get(i)[0], cPrompt = custom.get(i)[1];
            LinearLayout r = row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 14), dp(this, 10), dp(this, 8), dp(this, 10));
            r.setBackgroundResource(ripple(this, false));
            LinearLayout col = column(this);
            TextView ct = title(this, "★ " + cTitle, 14);
            ct.setTextColor(ACCENT_TEXT);
            col.addView(ct);
            col.addView(single(text(this, cPrompt, 12, MUTED)));
            r.addView(col, weight1());
            ImageButton del = iconButton(this, R.drawable.ms_close, getString(R.string.power_delete_prompt), MUTED);
            del.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 38), dp(this, 38)));
            del.setOnClickListener(v -> {
                Prefs.removeCustomPrompt(this, idx);
                rebuild();
            });
            r.addView(del);
            r.setOnClickListener(v -> startChatWithPrompt(cPrompt, true));
            promptsCard.addView(r, full());
            promptsCard.addView(divider(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 1)));
        }

        LinearLayout addRow = row(this);
        addRow.setGravity(Gravity.CENTER);
        addRow.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
        addRow.setBackgroundResource(ripple(this, false));
        TextView addTv = title(this, getString(R.string.power_add_custom_prompt), 14);
        addTv.setTextColor(ACCENT_TEXT);
        addRow.addView(addTv);
        addRow.setOnClickListener(v -> showAddPromptDialog(this, this::rebuild));
        promptsCard.addView(addRow, full());
        content.addView(promptsCard, topGap(8));

        // 4.5. Saved / Pinned Replies Vault
        content.addView(sectionHeader(R.drawable.ms_push_pin, getString(R.string.power_sec_pinned)));
        LinearLayout pinCard = cardBox();
        pinCard.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
        List<String[]> pins = Prefs.pinnedMessages(this);
        pinCard.addView(text(this, pins.isEmpty() ? getString(R.string.mh_pinned_empty)
                : getString(R.string.mh_pinned_count, pins.size()), 13, MUTED), full());
        Button openPins = button(this, "📌 " + getString(R.string.mh_open_pinned_btn), false);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 44));
        plp.topMargin = dp(this, 10);
        openPins.setOnClickListener(v -> showPinnedSheet(this, txt -> startChatWithPrompt(txt, false)));
        pinCard.addView(openPins, plp);
        content.addView(pinCard, topGap(8));

        // 5. Live System, Memory, Battery & MHAgent Linux Monitor + Cleaner
        content.addView(sectionHeader(R.drawable.ms_memory, getString(R.string.power_sec_system)));
        LinearLayout sysCard = cardBox();
        sysCard.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 14));
        sysCard.addView(statLine(getString(R.string.sys_battery), batterySummary()));
        sysCard.addView(statLine(getString(R.string.sys_ram), ramSummary()));
        sysCard.addView(statLine(getString(R.string.sys_storage), storageSummary()));
        sysCard.addView(statLine(getString(R.string.sys_linux), linuxSummary()));
        sysCard.addView(statLine("Workspace", "/root/.mhagent/work"));

        Button cleanBtn = button(this, getString(R.string.power_clean_cache), false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 44));
        clp.topMargin = dp(this, 10);
        cleanBtn.setOnClickListener(v -> {
            long freed = cleanTempCache();
            Toast.makeText(this, getString(R.string.power_clean_done, formatBytes(freed)), Toast.LENGTH_LONG).show();
            rebuild();
        });
        sysCard.addView(cleanBtn, clp);
        content.addView(sysCard, topGap(8));

        // 6. Developer Credits Card (Mahmoud Adel · @editortrue)
        content.addView(sectionHeader(R.drawable.ms_auto_awesome, getString(R.string.power_sec_dev)));
        LinearLayout devCard = cardBox();
        devCard.setPaddingRelative(dp(this, 14), dp(this, 14), dp(this, 14), dp(this, 14));
        devCard.addView(title(this, getString(R.string.credits_developer_name), 16));
        TextView devSub = text(this, getString(R.string.power_dev_bio), 13, MUTED);
        devSub.setPaddingRelative(0, dp(this, 4), 0, dp(this, 12));
        devCard.addView(devSub);

        LinearLayout links = row(this);
        Button tg = button(this, "Telegram · @editortrue", true);
        tg.setOnClickListener(v -> openUrl("https://t.me/editortrue"));
        links.addView(tg, new LinearLayout.LayoutParams(0, dp(this, 44), 1f));

        Button yt = button(this, "YouTube · @editortrue", false);
        yt.setOnClickListener(v -> openUrl("https://youtube.com/@editortrue"));
        LinearLayout.LayoutParams ytp = new LinearLayout.LayoutParams(0, dp(this, 44), 1f);
        ytp.setMarginStart(dp(this, 8));
        links.addView(yt, ytp);
        devCard.addView(links, full());
        content.addView(devCard, topGap(8));
    }

    private static String[][] personaOptions(Context c) {
        return new String[][]{
                {"default", c.getString(R.string.persona_default_title), c.getString(R.string.persona_default_desc)},
                {"coder", c.getString(R.string.persona_coder_title), c.getString(R.string.persona_coder_desc)},
                {"egyptian", c.getString(R.string.persona_egyptian_title), c.getString(R.string.persona_egyptian_desc)},
                {"tutor", c.getString(R.string.persona_tutor_title), c.getString(R.string.persona_tutor_desc)},
                {"brief", c.getString(R.string.persona_brief_title), c.getString(R.string.persona_brief_desc)},
                {"analyst", c.getString(R.string.persona_analyst_title), c.getString(R.string.persona_analyst_desc)},
                {"arabic", c.getString(R.string.persona_arabic_title), c.getString(R.string.persona_arabic_desc)}
        };
    }

    static void showPersonaSheet(android.app.Activity c, Runnable onPicked) {
        LinearLayout box = column(c);
        box.addView(title(c, c.getString(R.string.power_sec_persona), 18), full());
        final Dialog[] d = new Dialog[1];
        String active = Prefs.aiPersona(c);
        for (final String[] p : personaOptions(c)) {
            boolean sel = p[0].equals(active);
            LinearLayout r = row(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(c, 8), dp(c, 11), dp(c, 8), dp(c, 11));
            r.setBackgroundResource(ripple(c, false));
            r.addView(Ui.radio(c, sel));
            LinearLayout col = column(c);
            col.setPaddingRelative(dp(c, 12), 0, 0, 0);
            col.addView(title(c, p[1], 15));
            col.addView(text(c, p[2], 12, MUTED));
            r.addView(col, weight1());
            r.setOnClickListener(v -> {
                Prefs.setAiPersona(c, p[0]);
                if (d[0] != null) d[0].dismiss();
                Toast.makeText(c, R.string.persona_applied, Toast.LENGTH_SHORT).show();
                if (onPicked != null) onPicked.run();
            });
            box.addView(r, full());
        }
        d[0] = bottomSheet(c, box);
        d[0].show();
    }

    static void showPinnedSheet(android.app.Activity c, TextPick onUse) {
        LinearLayout box = column(c);
        box.addView(title(c, c.getString(R.string.power_sec_pinned), 18), full());
        final Dialog[] d = new Dialog[1];
        List<String[]> pins = Prefs.pinnedMessages(c);
        if (pins.isEmpty()) {
            TextView empty = text(c, c.getString(R.string.mh_pinned_empty), 14, MUTED);
            empty.setPaddingRelative(0, dp(c, 16), 0, dp(c, 16));
            box.addView(empty, full());
        } else {
            for (int i = 0; i < pins.size(); i++) {
                final int idx = i;
                final String pTitle = pins.get(i)[0], pText = pins.get(i)[1], pTime = pins.get(i)[2];
                LinearLayout card = column(c);
                card.setBackground(outlined(c, CARD2, 14, LINE, 1));
                card.setPaddingRelative(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
                LinearLayout head = row(c);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(title(c, "📌 " + pTitle, 13), weight1());
                head.addView(monoText(c, pTime, 11, MUTED), wrap());
                card.addView(head, full());

                TextView body = text(c, pText, 13, TEXT);
                body.setMaxLines(5);
                body.setEllipsize(android.text.TextUtils.TruncateAt.END);
                body.setPaddingRelative(0, dp(c, 6), 0, dp(c, 8));
                card.addView(body, full());

                LinearLayout acts = row(c);
                Button cpBtn = button(c, c.getString(android.R.string.copy), false);
                cpBtn.setMinHeight(dp(c, 34));
                cpBtn.setMinimumHeight(dp(c, 34));
                cpBtn.setOnClickListener(v -> {
                    ClipboardManager cm = c.getSystemService(ClipboardManager.class);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Pinned", pText));
                    Toast.makeText(c, R.string.chat_copied, Toast.LENGTH_SHORT).show();
                });
                acts.addView(cpBtn, wrap());

                ImageButton spk = iconButton(c, R.drawable.ms_volume_up, c.getString(R.string.chat_speak_reply), ACCENT_TEXT);
                spk.setOnClickListener(v -> {
                    if (Voice.isSpeaking()) Voice.stopSpeaking();
                    else Voice.speak(c, pText);
                });
                acts.addView(spk, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));

                if (onUse != null) {
                    ImageButton quote = iconButton(c, R.drawable.ms_format_quote, c.getString(R.string.chat_quote), MUTED);
                    quote.setOnClickListener(v -> {
                        if (d[0] != null) d[0].dismiss();
                        onUse.onPick(pText);
                    });
                    acts.addView(quote, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));
                }

                ImageButton del = iconButton(c, R.drawable.ms_delete, c.getString(R.string.power_delete_prompt), ERR);
                del.setOnClickListener(v -> {
                    Prefs.removePinnedMessage(c, idx);
                    if (d[0] != null) d[0].dismiss();
                    showPinnedSheet(c, onUse);
                });
                acts.addView(del, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));

                card.addView(acts, full());
                LinearLayout.LayoutParams clp = full();
                clp.topMargin = dp(c, 10);
                box.addView(card, clp);
            }
        }
        d[0] = bottomSheet(c, box);
        d[0].show();
    }

    private void startLiveCallFromHub() {
        if (!Voice.micAllowed(this)) {
            Voice.askMic(this, 41);
            return;
        }
        ChatHub hub = ChatHub.get(this);
        Sessions.Session ses = hub.sessions.current;
        if (ses == null) {
            ses = hub.create("opencode", true, Prefs.devMode(this));
            hub.select(ses);
        }
        String err = OpenCodeLive.start(this, ses, true);
        if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show();
    }

    static void showAddPromptDialog(android.app.Activity c, Runnable onSaved) {
        LinearLayout box = column(c);
        box.addView(title(c, c.getString(R.string.power_add_custom_prompt), 18));

        EditText titleIn = new EditText(c);
        titleIn.setHint(R.string.power_prompt_title_hint);
        titleIn.setHintTextColor(MUTED);
        titleIn.setTextColor(TEXT);
        titleIn.setTextSize(15);
        titleIn.setSingleLine(true);
        titleIn.setBackground(outlined(c, CARD2, 12, OUTLINE, 1));
        titleIn.setPaddingRelative(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        LinearLayout.LayoutParams tp = full();
        tp.topMargin = dp(c, 12);
        box.addView(titleIn, tp);

        EditText bodyIn = new EditText(c);
        bodyIn.setHint(R.string.power_prompt_body_hint);
        bodyIn.setHintTextColor(MUTED);
        bodyIn.setTextColor(TEXT);
        bodyIn.setTextSize(14);
        bodyIn.setMinLines(3);
        bodyIn.setGravity(Gravity.TOP | Gravity.START);
        bodyIn.setBackground(outlined(c, CARD2, 12, OUTLINE, 1));
        bodyIn.setPaddingRelative(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        LinearLayout.LayoutParams bp = full();
        bp.topMargin = dp(c, 10);
        box.addView(bodyIn, bp);

        Button save = button(c, c.getString(R.string.chat_rename_save), true);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 48));
        sp.topMargin = dp(c, 14);
        box.addView(save, sp);

        Dialog d = bottomSheet(c, box);
        save.setOnClickListener(v -> {
            String t = titleIn.getText().toString().trim();
            String p = bodyIn.getText().toString().trim();
            if (t.isEmpty() || p.isEmpty()) return;
            Prefs.addCustomPrompt(c, t, p);
            d.dismiss();
            if (onSaved != null) onSaved.run();
        });
        d.show();
    }

    private View sectionHeader(int iconRes, String label) {
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(dp(this, 2), dp(this, 16), dp(this, 2), dp(this, 2));
        r.addView(icon(this, iconRes, ACCENT_TEXT, 18));
        TextView t = sectionLabel(this, label);
        t.setPaddingRelative(dp(this, 8), 0, 0, 0);
        r.addView(t);
        return r;
    }

    private LinearLayout cardBox() {
        LinearLayout box = column(this);
        box.setBackground(outlined(this, CARD, 16, LINE, 1));
        return box;
    }

    private LinearLayout.LayoutParams topGap(int dpVal) {
        LinearLayout.LayoutParams p = full();
        p.topMargin = dp(this, dpVal);
        return p;
    }

    private LinearLayout paddedSwitch(String t, String sub, boolean checked, Toggle l) {
        LinearLayout sw = protect(switchRow(this, t, sub, checked, l));
        sw.setPaddingRelative(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
        return sw;
    }

    private void addActionChip(LinearLayout parent, String label, Runnable onClick) {
        TextView chip = text(this, label, 13, ACCENT_TEXT);
        chip.setTypeface(sans(this, 600));
        chip.setBackground(outlined(this, ACCENT_SOFT, 16, OUTLINE, 1));
        chip.setPaddingRelative(dp(this, 12), dp(this, 7), dp(this, 12), dp(this, 7));
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams p = wrap();
        p.setMarginEnd(dp(this, 8));
        parent.addView(chip, p);
    }

    private View statLine(String k, String v) {
        LinearLayout r = row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(0, dp(this, 5), 0, dp(this, 5));
        r.addView(text(this, k, 13, MUTED), weight1());
        TextView val = monoText(this, v, 13, TEXT);
        r.addView(val, wrap());
        return r;
    }

    private String readClipboard() {
        try {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData cd = cm.getPrimaryClip();
                if (cd != null && cd.getItemCount() > 0 && cd.getItemAt(0).getText() != null) {
                    return cd.getItemAt(0).getText().toString().trim();
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void runOnClipboard(String instruction) {
        String clip = readClipboard();
        if (clip.isEmpty()) {
            Toast.makeText(this, R.string.power_clip_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        startChatWithPrompt(instruction + "\n\n" + clip, true);
    }

    private void startChatWithPrompt(String prompt, boolean sendImmediately) {
        ChatHub hub = ChatHub.get(this);
        String backend = Prefs.backend(this);
        if (!SetupState.signedIn(this, backend)) {
            for (Account a : Account.ALL) {
                if (SetupState.signedIn(this, a.agent)) {
                    backend = a.agent;
                    break;
                }
            }
        }
        Sessions.Session ses = hub.create(backend, true, Prefs.devMode(this));
        hub.select(ses);
        Intent i = new Intent(this, ChatActivity.class).putExtra("id", ses.id);
        if (sendImmediately && SetupState.signedIn(this, backend)) {
            hub.send(ses, prompt, null);
        } else {
            i.putExtra("draft", prompt);
        }
        startActivity(i);
    }

    private String batterySummary() {
        try {
            Intent st = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (st != null) {
                int lvl = st.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = st.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = st.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
                int pct = scale > 0 ? Math.round(lvl * 100f / scale) : lvl;
                return pct + "%" + (charging ? " ⚡" : "");
            }
        } catch (Exception ignored) {
        }
        return "—";
    }

    private String ramSummary() {
        try {
            ActivityManager am = getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            double used = (mi.totalMem - mi.availMem) / (1024.0 * 1024 * 1024);
            double total = mi.totalMem / (1024.0 * 1024 * 1024);
            return String.format(Locale.US, "%.1f / %.1f GB", used, total);
        } catch (Exception ignored) {
            return "—";
        }
    }

    private String storageSummary() {
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            double free = sf.getAvailableBytes() / (1024.0 * 1024 * 1024);
            double total = sf.getTotalBytes() / (1024.0 * 1024 * 1024);
            return String.format(Locale.US, "%.1f GB free / %.0f GB", free, total);
        } catch (Exception ignored) {
            return "—";
        }
    }

    private String linuxSummary() {
        boolean ok = Linux.installed(this);
        int chats = ChatHub.get(this).sessions.all.size();
        return (ok ? "MHAgent Ready ✓" : "Not set up") + " · " + chats + " chats";
    }

    private long cleanTempCache() {
        long freed = deleteContents(getCacheDir());
        File rootTmp = new File(Linux.root(this), "tmp");
        if (rootTmp.isDirectory()) freed += deleteContents(rootTmp);
        return freed;
    }

    private static long deleteContents(File dir) {
        if (dir == null || !dir.isDirectory()) return 0;
        long bytes = 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        for (File f : children) {
            if (f.isDirectory()) bytes += deleteContents(f);
            long len = f.length();
            if (f.delete()) bytes += len;
        }
        return bytes;
    }

    private static String formatBytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0));
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
        }
    }
}
