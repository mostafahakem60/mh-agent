package com.mh.agent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Renders MH Agent's Live Thinking stream ("يفكّر الآن…"), saved collapsible Thinking cards,
 * live token-stream preview, response speed badges, and Markdown chat export.
 */
final class ThinkingCard {
    private ThinkingCard() {
    }

    static String formatSeconds(Context c, long ms) {
        double sec = Math.max(0.1, ms / 1000.0);
        return String.format(Ui.locale(c), "%.1fs", sec);
    }

    /** Compact speed pill shown beside reply action buttons (e.g. "⚡ 1.2s"). */
    static TextView speedBadge(Context c, long durationMs) {
        TextView badge = Ui.monoText(c, "⚡ " + formatSeconds(c, durationMs), 11, Ui.ACCENT_TEXT);
        badge.setPaddingRelative(Ui.dp(c, 7), Ui.dp(c, 2), Ui.dp(c, 7), Ui.dp(c, 2));
        badge.setBackground(Ui.rounded(c, Ui.ACCENT_SOFT, 8));
        badge.setGravity(Gravity.CENTER_VERTICAL);
        return badge;
    }

    /** Collapsible saved reasoning card shown above an assistant reply or tool step. */
    static View saved(final Context c, final String text, final long durationMs, final boolean selectable) {
        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.outlined(c, Ui.CARD, 14, Ui.OUTLINE, 1));
        card.setPaddingRelative(Ui.dp(c, 12), Ui.dp(c, 9), Ui.dp(c, 10), Ui.dp(c, 9));

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView spark = Ui.icon(c, R.drawable.ms_auto_awesome, Ui.ACCENT_TEXT, 16);
        header.addView(spark);

        String label = durationMs > 0
                ? c.getString(R.string.thinking_done_for, formatSeconds(c, durationMs))
                : c.getString(R.string.thinking_done_title);
        TextView title = Ui.text(c, label, 13, Ui.TEXT2);
        title.setTypeface(Ui.sans(c, 600));
        title.setPaddingRelative(Ui.dp(c, 7), 0, Ui.dp(c, 6), 0);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, tp);

        // 1-tap copy button for reasoning text
        ImageButton copy = new ImageButton(c);
        copy.setImageResource(R.drawable.ms_content_copy);
        copy.setImageTintList(ColorStateList.valueOf(Ui.MUTED));
        copy.setScaleType(ImageView.ScaleType.FIT_CENTER);
        copy.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
        applySafeRipple(c, copy, true);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = c.getSystemService(ClipboardManager.class);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("MH Agent Thinking", text));
            Toast.makeText(c, R.string.chat_copied, Toast.LENGTH_SHORT).show();
        });
        header.addView(copy, new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));

        final ImageView chevron = Ui.icon(c, R.drawable.ms_expand_more, Ui.MUTED, 18);
        header.addView(chevron);
        card.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final String cleanThink = text == null ? "" : text.trim();
        final TextView preview = Ui.text(c, cleanThink.replace('\n', ' '), 12, Ui.MUTED);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setPaddingRelative(Ui.dp(c, 2), Ui.dp(c, 5), Ui.dp(c, 2), 0);
        if (cleanThink.isEmpty()) preview.setVisibility(View.GONE);
        card.addView(preview, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final TextView body = Ui.text(c, cleanThink, 13, Ui.TEXT2);
        body.setLineSpacing(0, 1.28f);
        body.setPaddingRelative(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 2));
        if (selectable) body.setTextIsSelectable(true);
        body.setVisibility(View.GONE);
        card.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        header.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            preview.setVisibility(open || cleanThink.isEmpty() ? View.GONE : View.VISIBLE);
            chevron.setImageResource(open ? R.drawable.ms_expand_less : R.drawable.ms_expand_more);
        });
        preview.setOnClickListener(v -> header.performClick());
        return card;
    }

    /**
     * O(1)-updating live container placed at the bottom of the chat scroll view:
     * shows real-time AI thinking ("يفكّر الآن…") while reasoning arrives, and live answer text while tokens stream.
     */
    static final class LiveBox {
        final LinearLayout view;
        private final Context ctx;
        private final LinearLayout thinkCard;
        private final TextView thinkTitle;
        private final TextView thinkTimer;
        private final TextView thinkBody;
        private final LinearLayout streamCard;
        private final TextView streamBadge;
        private final TextView streamBody;
        private String lastThink = "";
        private String lastStream = "";
        private boolean expanded = true;

        LiveBox(Context c, int horizontalPadDp) {
            this.ctx = c;
            view = new LinearLayout(c);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setPaddingRelative(Ui.dp(c, horizontalPadDp), 0, Ui.dp(c, horizontalPadDp), Ui.dp(c, 10));
            view.setVisibility(View.GONE);

            // 1. Live Thinking Box
            thinkCard = new LinearLayout(c);
            thinkCard.setOrientation(LinearLayout.VERTICAL);
            thinkCard.setBackground(Ui.outlined(c, Ui.CARD, 14, Ui.ACCENT, 1));
            thinkCard.setPaddingRelative(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10));
            thinkCard.setVisibility(View.GONE);

            LinearLayout thHead = new LinearLayout(c);
            thHead.setOrientation(LinearLayout.HORIZONTAL);
            thHead.setGravity(Gravity.CENTER_VERTICAL);
            thHead.addView(Ui.icon(c, R.drawable.ms_auto_awesome, Ui.ACCENT_TEXT, 16));

            thinkTitle = Ui.text(c, c.getString(R.string.thinking_live_title), 13, Ui.ACCENT_TEXT);
            thinkTitle.setTypeface(Ui.sans(c, 600));
            thinkTitle.setPaddingRelative(Ui.dp(c, 7), 0, Ui.dp(c, 6), 0);
            thHead.addView(thinkTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            thinkTimer = Ui.monoText(c, "", 11, Ui.MUTED);
            thHead.addView(thinkTimer);
            thinkCard.addView(thHead, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            thinkBody = Ui.text(c, "", 13, Ui.TEXT2);
            thinkBody.setLineSpacing(0, 1.25f);
            thinkBody.setPaddingRelative(0, Ui.dp(c, 6), 0, 0);
            thinkBody.setMaxLines(12);
            thinkBody.setEllipsize(TextUtils.TruncateAt.START);
            thinkCard.addView(thinkBody, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            thHead.setOnClickListener(v -> {
                expanded = !expanded;
                thinkBody.setVisibility(expanded ? View.VISIBLE : View.GONE);
            });

            LinearLayout.LayoutParams tcp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tcp.topMargin = Ui.dp(c, 8);
            view.addView(thinkCard, tcp);

            // 2. Live Streaming Reply Preview
            streamCard = new LinearLayout(c);
            streamCard.setOrientation(LinearLayout.VERTICAL);
            streamCard.setVisibility(View.GONE);

            streamBadge = Ui.monoText(c, c.getString(R.string.stream_live_badge), 11, Ui.ACCENT_TEXT);
            streamBadge.setPaddingRelative(0, 0, 0, Ui.dp(c, 4));
            streamCard.addView(streamBadge);

            streamBody = Ui.text(c, "", 15, Ui.TEXT);
            streamBody.setLineSpacing(0, 1.28f);
            streamCard.addView(streamBody, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            scp.topMargin = Ui.dp(c, 10);
            view.addView(streamCard, scp);
        }

        /** Updates live thinking & live streaming views in O(1); returns true if visible content grew/changed. */
        boolean update(Sessions.Session ses) {
            if (ses == null || !ses.running) {
                if (view.getVisibility() != View.GONE) {
                    view.setVisibility(View.GONE);
                    thinkCard.setVisibility(View.GONE);
                    streamCard.setVisibility(View.GONE);
                    lastThink = "";
                    lastStream = "";
                }
                return false;
            }
            boolean changed = false;
            String th = Prefs.showThinking(ctx) && ses.liveThinking != null ? ses.liveThinking.trim() : "";
            String st = Prefs.liveStream(ctx) && ses.liveStream != null ? ses.liveStream.trim() : "";

            // Even before the first reasoning token arrives, if showThinking is ON and no stream/step yet, show live thinking indicator!
            boolean waitingFirstThought = Prefs.showThinking(ctx) && th.isEmpty() && st.isEmpty()
                    && ses.phoneToolAt == 0 && ses.otherToolAt == 0 && !ses.gotText;

            if (!th.isEmpty() || waitingFirstThought) {
                if (thinkCard.getVisibility() != View.VISIBLE) {
                    thinkCard.setVisibility(View.VISIBLE);
                    changed = true;
                }
                long base = ses.thinkingStartedAt > 0 ? ses.thinkingStartedAt : ses.runStartedAt;
                if (base > 0) {
                    thinkTimer.setText(formatSeconds(ctx, SystemClock.elapsedRealtime() - base));
                } else {
                    thinkTimer.setText("");
                }
                String display = th.isEmpty() ? ctx.getString(R.string.thinking_live_waiting) : th;
                if (!display.equals(lastThink)) {
                    lastThink = display;
                    thinkBody.setText(display);
                    changed = true;
                }
            } else if (thinkCard.getVisibility() != View.GONE) {
                thinkCard.setVisibility(View.GONE);
                lastThink = "";
                changed = true;
            }

            if (!st.isEmpty()) {
                if (streamCard.getVisibility() != View.VISIBLE) {
                    streamCard.setVisibility(View.VISIBLE);
                    changed = true;
                }
                if (!st.equals(lastStream)) {
                    lastStream = st;
                    streamBody.setText(Ui.markdown(st, null));
                    changed = true;
                }
            } else if (streamCard.getVisibility() != View.GONE) {
                streamCard.setVisibility(View.GONE);
                lastStream = "";
                changed = true;
            }

            int wantVis = (thinkCard.getVisibility() == View.VISIBLE || streamCard.getVisibility() == View.VISIBLE)
                    ? View.VISIBLE : View.GONE;
            if (view.getVisibility() != wantVis) {
                view.setVisibility(wantVis);
                changed = true;
            }
            return changed;
        }
    }

    /** Builds a clean, shareable Markdown transcript of the chat session. */
    static String exportMarkdown(Context c, Sessions.Session ses) {
        StringBuilder sb = new StringBuilder();
        String title = ses.title == null || ses.title.trim().isEmpty() ? c.getString(R.string.app_name) : ses.title.trim();
        sb.append("# ").append(title).append("\n\n");
        sb.append("- **App:** MH Agent (by Mahmoud Adel · @editortrue)\n");
        sb.append("- **Agent:** ").append(Account.nameOf(ses.backend));
        if (ses.model != null && !ses.model.isEmpty()) sb.append(" (`").append(ses.model).append("`)");
        sb.append("\n");
        sb.append("- **Exported:** ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())).append("\n\n---\n\n");
        for (Sessions.Msg m : ses.messages) {
            if (m.kind == Bubble.Kind.USER) {
                sb.append("### 👤 ").append(c.getString(R.string.export_you)).append("\n\n").append(m.text).append("\n\n");
            } else if (m.kind == Bubble.Kind.THINKING) {
                sb.append("<details><summary>💭 ").append(c.getString(R.string.thinking_done_title));
                if (m.durationMs > 0) sb.append(" (").append(formatSeconds(c, m.durationMs)).append(")");
                sb.append("</summary>\n\n").append(m.text).append("\n\n</details>\n\n");
            } else if (m.kind == Bubble.Kind.BUDDY) {
                sb.append("### 🤖 MH Agent");
                if (m.durationMs > 0) sb.append(" · ⚡ ").append(formatSeconds(c, m.durationMs));
                sb.append("\n\n").append(m.text).append("\n\n");
            } else if (m.kind == Bubble.Kind.ERROR) {
                sb.append("> ⚠️ ").append(m.text).append("\n\n");
            }
        }
        return sb.toString();
    }

    static void shareChat(Context c, Sessions.Session ses) {
        String md = exportMarkdown(c, ses);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, ses.title == null || ses.title.isEmpty() ? "MH Agent Chat" : ses.title);
        send.putExtra(Intent.EXTRA_TEXT, md);
        Intent chooser = Intent.createChooser(send, c.getString(R.string.chat_export_share));
        if (!(c instanceof android.app.Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(chooser);
    }

    private static void applySafeRipple(Context c, View v, boolean borderless) {
        try {
            int r = Ui.ripple(c, borderless);
            if (r != 0) v.setBackgroundResource(r);
        } catch (Exception ignored) {
        }
    }
}
