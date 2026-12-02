package com.mh.agent;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

import static com.mh.agent.Ui.*;

/**
 * Full-screen interactive AI Voice Call experience for OpenCode & MH Agent.
 * Displays a reactive 60fps Voice Orb, live thinking stream, spoken transcript captions,
 * instant neural voice switcher, barge-in interruption, mute, and minimize-to-chat.
 */
public final class LiveCallActivity extends Screen implements OpenCodeLive.CallListener {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView timerText, statusBadge, voiceChipText, thinkingBox, transcriptLabel, transcriptText, muteLabel, actionLabel;
    private LinearLayout thinkingWrap;
    private ScrollView thinkingScroll;
    private ImageButton muteBtn, actionBtn;
    private CallOrbView orbView;

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || !OpenCodeLive.on()) return;
            long sec = Math.max(0L, (SystemClock.elapsedRealtime() - OpenCodeLive.started()) / 1000L);
            timerText.setText(String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L));
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (!OpenCodeLive.on()) {
            finish();
            return;
        }
        Sessions.Session ses = OpenCodeLive.session();

        LinearLayout root = column(this);
        root.setBackgroundColor(BG);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPaddingRelative(dp(this, 20), dp(this, 16), dp(this, 20), dp(this, 24));

        // 1. Top Header: Minimize + Agent Title + Timer + Voice Picker
        LinearLayout top = row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageButton minBtn = iconButton(this, R.drawable.ms_expand_more, getString(R.string.oc_live_minimize), TEXT);
        minBtn.setBackground(outlined(this, CARD, 20, LINE, 1));
        minBtn.setOnClickListener(v -> finish()); // Minimizes back to ChatActivity / Bubble while call stays active!
        top.addView(minBtn, new LinearLayout.LayoutParams(dp(this, 42), dp(this, 42)));

        LinearLayout centerHead = column(this);
        centerHead.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView agentTitle = title(this, (ses != null ? ses.brainName() : "OpenCode") + " · AI Call", 16);
        centerHead.addView(agentTitle, wrap());
        timerText = monoText(this, "00:00", 12, MUTED);
        centerHead.addView(timerText, wrap());
        top.addView(centerHead, weight1());

        LinearLayout voiceBtn = row(this);
        voiceBtn.setGravity(Gravity.CENTER_VERTICAL);
        voiceBtn.setBackground(outlined(this, CARD, 18, ACCENT, 1));
        voiceBtn.setPaddingRelative(dp(this, 12), dp(this, 7), dp(this, 12), dp(this, 7));
        voiceChipText = text(this, "🎙️ " + OpenCodeSpeech.voiceLabel(this), 12, ACCENT_TEXT);
        voiceChipText.setTypeface(sans(this, 600));
        voiceBtn.addView(voiceChipText, wrap());
        voiceBtn.setOnClickListener(v -> showVoiceSheet());
        top.addView(voiceBtn, wrap());

        root.addView(top, full());

        // 2. Center Reactive AI Orb + Status Pill
        LinearLayout mid = column(this);
        mid.setGravity(Gravity.CENTER);

        orbView = new CallOrbView(this);
        orbView.setOnClickListener(v -> OpenCodeLive.interruptAndListen());
        LinearLayout.LayoutParams orbLp = new LinearLayout.LayoutParams(dp(this, 220), dp(this, 220));
        orbLp.gravity = Gravity.CENTER_HORIZONTAL;
        mid.addView(orbView, orbLp);

        statusBadge = text(this, OpenCodeLive.statusText() != null ? OpenCodeLive.statusText() : getString(R.string.live_status_listening), 16, TEXT);
        statusBadge.setTypeface(sans(this, 600));
        statusBadge.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = wrap();
        stLp.topMargin = dp(this, 8);
        mid.addView(statusBadge, stLp);

        TextView tapHint = text(this, getString(R.string.oc_live_tap_orb_hint), 12, MUTED);
        tapHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams thLp = wrap();
        thLp.topMargin = dp(this, 4);
        mid.addView(tapHint, thLp);

        // 3. Live Thinking Stream Box (auto-appears whenever OpenCode is thinking!)
        thinkingWrap = column(this);
        thinkingWrap.setBackground(outlined(this, CARD, 16, ACCENT, 1));
        thinkingWrap.setPaddingRelative(dp(this, 14), dp(this, 10), dp(this, 14), dp(this, 10));
        thinkingWrap.setVisibility(View.GONE);
        TextView thinkHead = text(this, "🧠 " + getString(R.string.mh_thinking_live), 12, ACCENT_TEXT);
        thinkHead.setTypeface(sans(this, 600));
        thinkingWrap.addView(thinkHead, full());
        thinkingScroll = new ScrollView(this);
        thinkingBox = text(this, "", 13, MUTED);
        thinkingBox.setLineSpacing(0, 1.25f);
        thinkingScroll.addView(thinkingBox, full());
        thinkingWrap.addView(thinkingScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 78)));
        LinearLayout.LayoutParams twLp = full();
        twLp.topMargin = dp(this, 12);
        mid.addView(thinkingWrap, twLp);

        // 4. Live Transcript / Spoken Subtitle Card
        LinearLayout capCard = column(this);
        capCard.setBackground(outlined(this, CARD2, 18, LINE, 1));
        capCard.setPaddingRelative(dp(this, 16), dp(this, 12), dp(this, 16), dp(this, 12));
        transcriptLabel = text(this, getString(R.string.oc_live_caption_title), 11, MUTED);
        transcriptLabel.setTypeface(sans(this, 600));
        capCard.addView(transcriptLabel, full());
        transcriptText = text(this, getString(R.string.oc_live_say_anything), 14, TEXT);
        transcriptText.setMaxLines(4);
        transcriptText.setEllipsize(TextUtils.TruncateAt.END);
        transcriptText.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams txLp = full();
        txLp.topMargin = dp(this, 4);
        capCard.addView(transcriptText, txLp);
        LinearLayout.LayoutParams ccLp = full();
        ccLp.topMargin = dp(this, 14);
        mid.addView(capCard, ccLp);

        root.addView(mid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 5. Bottom Phone Call Dock: Mute | Interrupt / Speak | End Call
        LinearLayout dock = row(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPaddingRelative(0, dp(this, 10), 0, dp(this, 4));

        // Mute column
        LinearLayout muteCol = column(this);
        muteCol.setGravity(Gravity.CENTER_HORIZONTAL);
        muteBtn = new ImageButton(this);
        muteBtn.setImageResource(R.drawable.ms_mic);
        muteBtn.setBackground(outlined(this, CARD, 28, OUTLINE, 1));
        muteBtn.setImageTintList(ColorStateList.valueOf(TEXT));
        muteBtn.setOnClickListener(v -> {
            OpenCodeLive.toggleMute();
            syncButtons();
        });
        muteCol.addView(muteBtn, new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56)));
        muteLabel = text(this, getString(R.string.oc_live_mute), 12, MUTED);
        LinearLayout.LayoutParams mlLp = wrap();
        mlLp.topMargin = dp(this, 6);
        muteCol.addView(muteLabel, mlLp);

        // End Call column (center prominent red hangup)
        LinearLayout endCol = column(this);
        endCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams endColLp = wrap();
        endColLp.leftMargin = endColLp.rightMargin = dp(this, 32);
        ImageButton endBtn = new ImageButton(this);
        endBtn.setImageResource(R.drawable.ms_close);
        endBtn.setBackground(oval(ERR));
        endBtn.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
        endBtn.setOnClickListener(v -> {
            OpenCodeLive.end(null);
            finish();
        });
        endCol.addView(endBtn, new LinearLayout.LayoutParams(dp(this, 68), dp(this, 68)));
        TextView endLbl = text(this, getString(R.string.live_end), 12, ERR);
        endLbl.setTypeface(sans(this, 600));
        LinearLayout.LayoutParams elLp = wrap();
        elLp.topMargin = dp(this, 6);
        endCol.addView(endLbl, elLp);

        // Interrupt / Barge-in column
        LinearLayout actCol = column(this);
        actCol.setGravity(Gravity.CENTER_HORIZONTAL);
        actionBtn = new ImageButton(this);
        actionBtn.setImageResource(R.drawable.ms_graphic_eq);
        actionBtn.setBackground(outlined(this, ACCENT_SOFT, 28, ACCENT, 1));
        actionBtn.setImageTintList(ColorStateList.valueOf(ACCENT_TEXT));
        actionBtn.setOnClickListener(v -> OpenCodeLive.interruptAndListen());
        actCol.addView(actionBtn, new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56)));
        actionLabel = text(this, getString(R.string.oc_live_interrupt), 12, MUTED);
        LinearLayout.LayoutParams alLp = wrap();
        alLp.topMargin = dp(this, 6);
        actCol.addView(actionLabel, alLp);

        dock.addView(muteCol, wrap());
        dock.addView(endCol, endColLp);
        dock.addView(actCol, wrap());
        root.addView(dock, full());

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.setFitsSystemWindows(true);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        syncInitialState();
    }

    private void syncInitialState() {
        syncButtons();
        orbView.setCallState(OpenCodeLive.currentState());
        if (!OpenCodeLive.lastTranscript().isEmpty()) {
            transcriptText.setText(OpenCodeLive.lastTranscript());
        }
        if (!OpenCodeLive.lastThinking().isEmpty()) {
            onThinking(OpenCodeLive.lastThinking());
        }
    }

    private void syncButtons() {
        boolean m = OpenCodeLive.isMuted();
        muteBtn.setBackground(m ? rounded(this, ERR_SOFT, 28) : outlined(this, CARD, 28, OUTLINE, 1));
        muteBtn.setImageTintList(ColorStateList.valueOf(m ? ERR : TEXT));
        muteLabel.setText(getString(m ? R.string.oc_live_unmute : R.string.oc_live_mute));
    }

    private void showVoiceSheet() {
        LinearLayout c = column(this);
        c.addView(title(this, getString(R.string.oc_voice_sheet_title), 18), full());
        TextView sub = text(this, getString(R.string.setup_voice_output_opencode), 13, MUTED);
        sub.setPaddingRelative(0, dp(this, 4), 0, dp(this, 12));
        c.addView(sub, full());
        final Dialog[] d = new Dialog[1];
        String cur = Prefs.openCodeVoice(this);
        for (final String[] v : OpenCodeSpeech.VOICES) {
            boolean on = v[0].equals(cur);
            LinearLayout r = row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPaddingRelative(dp(this, 8), dp(this, 12), dp(this, 8), dp(this, 12));
            r.setBackgroundResource(ripple(this, false));
            r.addView(Ui.radio(this, on));
            TextView lbl = title(this, v[1], 15);
            lbl.setPaddingRelative(dp(this, 14), 0, 0, 0);
            r.addView(lbl, weight1());
            r.setOnClickListener(x -> {
                Prefs.setOpenCodeVoice(this, v[0]);
                voiceChipText.setText("🎙️ " + OpenCodeSpeech.voiceLabel(this));
                if (d[0] != null) d[0].dismiss();
            });
            c.addView(r, full());
        }
        d[0] = bottomSheet(this, c);
        d[0].show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!OpenCodeLive.on()) {
            finish();
            return;
        }
        OpenCodeLive.addCallListener(this);
        syncInitialState();
        handler.removeCallbacks(timerTick);
        handler.post(timerTick);
    }

    @Override
    protected void onPause() {
        OpenCodeLive.removeCallListener(this);
        handler.removeCallbacks(timerTick);
        super.onPause();
    }

    @Override
    public void onState(OpenCodeLive.State state, String status) {
        if (status != null) statusBadge.setText(status);
        orbView.setCallState(state);
        syncButtons();
    }

    @Override
    public void onLevel(float level) {
        orbView.setLevel(level);
    }

    @Override
    public void onTranscript(String text, boolean fromUser) {
        if (text == null || text.isEmpty()) return;
        transcriptLabel.setText(fromUser ? getString(R.string.oc_live_you_said) : getString(R.string.oc_live_ai_saying));
        transcriptText.setText(text);
    }

    @Override
    public void onThinking(String thinkingText) {
        if (thinkingText == null || thinkingText.trim().isEmpty()) {
            thinkingWrap.setVisibility(View.GONE);
            return;
        }
        thinkingWrap.setVisibility(View.VISIBLE);
        thinkingBox.setText(thinkingText.trim());
        thinkingScroll.post(() -> thinkingScroll.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    public void onEnded(String reason) {
        if (!isFinishing()) finish();
    }

    // --------------------------------------------------------- 60fps Reactive AI Call Orb

    private static final class CallOrbView extends View {
        private final Paint pOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pMid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pCore = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private OpenCodeLive.State state = OpenCodeLive.State.LISTENING;
        private float targetLevel = 0f;
        private float smoothLevel = 0f;
        private float phase = 0f;

        CallOrbView(android.content.Context c) {
            super(c);
            pRing.setStyle(Paint.Style.STROKE);
            pRing.setStrokeWidth(dp(c, 2));
        }

        void setCallState(OpenCodeLive.State s) {
            state = s == null ? OpenCodeLive.State.LISTENING : s;
            postInvalidateOnAnimation();
        }

        void setLevel(float lvl) {
            targetLevel = Math.max(0f, Math.min(1f, lvl));
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float baseR = Math.min(cx, cy) * 0.46f;

            smoothLevel += (targetLevel - smoothLevel) * 0.24f;
            phase += (state == OpenCodeLive.State.THINKING || state == OpenCodeLive.State.WORKING) ? 0.085f : 0.045f;

            int primary;
            switch (state) {
                case SPEAKING:
                    primary = ACCENT;
                    break;
                case THINKING:
                case WORKING:
                    primary = 0xFFF59E0B; // Warm neural amber while thinking
                    break;
                case MUTED:
                    primary = MUTED;
                    break;
                default:
                    primary = OK; // Emerald green while listening
                    break;
            }

            float breathe = 0.06f * (float) Math.sin(phase);
            float dyn = smoothLevel * 0.42f + breathe;

            pOuter.setColor((primary & 0x00FFFFFF) | 0x22000000);
            canvas.drawCircle(cx, cy, baseR * (1.58f + dyn * 0.85f), pOuter);

            pMid.setColor((primary & 0x00FFFFFF) | 0x44000000);
            canvas.drawCircle(cx, cy, baseR * (1.26f + dyn * 0.55f), pMid);

            pRing.setColor((primary & 0x00FFFFFF) | 0x88000000);
            canvas.drawCircle(cx, cy, baseR * (1.12f + 0.08f * (float) Math.cos(phase * 1.7f)), pRing);

            pCore.setColor(primary);
            canvas.drawCircle(cx, cy, baseR * (0.94f + smoothLevel * 0.18f), pCore);

            if (isAttachedToWindow()) {
                postInvalidateOnAnimation();
            }
        }
    }
}
