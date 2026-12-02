package com.mh.agent;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

import static com.mh.agent.Ui.*;

/** Built-in Privacy Policy screen (linked from Settings → About and the Accessibility / Notification disclosures). */
public class PrivacyActivity extends Screen {

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean ar = isArabic();

        LinearLayout root = column(this);
        root.setBackgroundColor(BG);

        LinearLayout top = row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPaddingRelative(dp(this, 4), dp(this, 4), dp(this, 16), dp(this, 4));
        ImageButton back = iconButton(this, R.drawable.ms_arrow_back, getString(R.string.perms_back));
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 44), dp(this, 44)));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView t = title(this, getString(R.string.privacy_title), 18);
        t.setPaddingRelative(dp(this, 6), 0, 0, 0);
        top.addView(t, weight1());
        root.addView(top, full());

        ScrollView sv = new ScrollView(this);
        LinearLayout body = column(this);
        body.setPaddingRelative(dp(this, 20), dp(this, 8), dp(this, 20), dp(this, 36));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        String[][] sections = ar ? SECTIONS_AR : SECTIONS_EN;
        TextView intro = text(this, ar
                ? "يوضّح هذا المستند كيف يتعامل تطبيق MH Agent (تطوير المطور محمود عادل · @editortrue) مع البيانات والأذونات على هاتفك."
                : "This policy explains what data and permissions MH Agent (developed by Mahmoud Adel · @editortrue) handles on your phone.",
                14, MUTED);
        body.addView(intro, full());

        for (String[] sec : sections) {
            LinearLayout card = column(this);
            card.setBackground(rounded(this, CARD, 18));
            card.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
            card.addView(title(this, sec[0], 15));
            TextView content = text(this, sec[1], 13, MUTED);
            content.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams cp = full();
            cp.topMargin = dp(this, 6);
            card.addView(content, cp);
            LinearLayout.LayoutParams lp = full();
            lp.topMargin = dp(this, 12);
            body.addView(card, lp);
        }

        LinearLayout contact = column(this);
        contact.setBackground(rounded(this, CARD, 18));
        contact.setPaddingRelative(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        contact.addView(title(this, ar ? "المطور والتواصل" : "Developer & Contact", 15));
        TextView dev = text(this, ar
                ? "تم تطوير MH Agent بواسطة المطور محمود عادل (@editortrue)."
                : "MH Agent is developed by Mahmoud Adel (@editortrue).", 13, MUTED);
        LinearLayout.LayoutParams dp1 = full();
        dp1.topMargin = dp(this, 6);
        contact.addView(dev, dp1);

        TextView tg = text(this, "Telegram: t.me/editortrue", 14, ACCENT_TEXT);
        tg.setPaddingRelative(0, dp(this, 8), 0, dp(this, 4));
        tg.setOnClickListener(v -> openLink(this, "https://t.me/editortrue"));
        contact.addView(tg, full());

        TextView yt = text(this, "YouTube: youtube.com/@editortrue", 14, ACCENT_TEXT);
        yt.setPaddingRelative(0, dp(this, 4), 0, dp(this, 2));
        yt.setOnClickListener(v -> openLink(this, "https://youtube.com/@editortrue"));
        contact.addView(yt, full());

        LinearLayout.LayoutParams clp = full();
        clp.topMargin = dp(this, 12);
        body.addView(contact, clp);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.setFitsSystemWindows(true);
        frame.addView(root);
        setContentView(frame);
    }

    private boolean isArabic() {
        Locale l = getResources().getConfiguration().getLocales().get(0);
        return l != null && "ar".equalsIgnoreCase(l.getLanguage());
    }

    private static final String[][] SECTIONS_AR = {
            {"لا توجد خوادم وسيطة",
                    "لا يشغّل MH Agent أي خوادم خاصة ولا أدوات تتبّع أو إعلانات، ولا يجمع أو يخزّن أو يبيع أو يشارك بياناتك مع أي جهة إعلانية."},
            {"خدمة إمكانية الوصول (Accessibility Service)",
                    "يستخدم MH Agent واجهة إمكانية الوصول في Android لعرض الفقاعة العائمة وتمكين الوكيل الذكي من قراءة عناصر الشاشة والنقر والكتابة والتمرير لتنفيذ طلباتك فقط:\n"
                            + "• تُقرأ الشاشة فقط أثناء عمل الوكيل على طلب أرسلته أنت.\n"
                            + "• يُرسَل محتوى الشاشة اللازم لتنفيذ طلبك مباشرةً إلى مزوّد الذكاء الاصطناعي الذي اخترته أنت فقط.\n"
                            + "• قبل أي إجراء يقوم بالإرسال أو النشر أو الشراء أو الدفع أو الحذف، يتوقف MH Agent ويعرض بطاقة موافقة وينتظر إذنك.\n"
                            + "• لا يكتب الوكيل كلمات المرور أو رموز التحقق، ويمكنك إيقاف الخدمة في أي وقت من إعدادات Android."},
            {"الوصول إلى الإشعارات (قواعد الإشعارات)",
                    "قواعد الإشعارات اختيارية تمامًا؛ لا يقرأ MH Agent الإشعارات إلا إذا أنشأت قاعدة ومنحت الإذن:\n"
                            + "• يفحص MH Agent كل إشعار محليًا على هاتفك، وأي إشعار لا يطابق قواعدك يُتجاهل فورًا دون حفظ أو إرسال.\n"
                            + "• عند مطابقة قاعدة، يُرسل اسم التطبيق والمرسل والنص إلى الوكيل المحدد لتلك القاعدة لتنفيذ تعليماتك، مع طلب موافقتك قبل الرد ما لم تحدد عدًّا تنازليًا."},
            {"البيانات المرسلة إلى خدمة الذكاء الاصطناعي التي تختارها",
                    "يتصل الوكيل مباشرةً بمزوّد الخدمة الذي تسجّل الدخول إليه بنفسك (ولا يطّلع MH Agent على كلمات مرورك):\n"
                            + "• OpenCode (الافتراضي) ← مزوّد النموذج المختار أو النماذج المجانية/المحلية على هاتفك\n"
                            + "• Codex ← شركة OpenAI\n"
                            + "• Antigravity ← شركة Google\n"
                            + "• Grok ← شركة xAI\n"
                            + "• GitHub Copilot ← شركة GitHub\n"
                            + "• Pi ← المزوّد الذي تربطه به"},
            {"الصوت والميكروفون",
                    "عند استخدام الميكروفون، يتحول صوتك إلى نص عبر المحرك الذي تختاره في الإعدادات (متعرف الهاتف أو ChatGPT). ولا يعمل الميكروفون إلا عند ضغطك على زر التحدث أو الصوت المباشر."},
            {"البيانات المخزنة على هاتفك والتنزيلات",
                    "تُحفظ محادثاتك وإعداداتك وملفات عمل الوكيل داخل المساحة الخاصة بتطبيق MH Agent على هاتفك فقط، ويؤدي حذف التطبيق إلى إزالتها بالكامل. عند إعداد الوكلاء، ينزّل التطبيق بيئة Alpine Linux المصغّرة وحزم الوكلاء من مصادرها الرسمية دون إرسال أي بيانات شخصية."},
            {"ملخص الأذونات",
                    "• إمكانية الوصول: لقراءة الشاشة والنقر وعرض الفقاعة العائمة عند الطلب.\n"
                            + "• الميكروفون وإعدادات الصوت: للإدخال الصوتي والمحادثة الصوتية المباشرة.\n"
                            + "• الإشعارات والاهتزاز: لعرض حالة المهام وبطاقات الموافقة.\n"
                            + "• منع قيود البطارية والمنبهات الدقيقة: لضمان عمل المهام المجدولة وقواعد الإشعارات في وقتها.\n"
                            + "• تثبيت الحزم: لتثبيت التطبيقات التي يبنيها الوكيل في وضع المطور بموافقتك."}
    };

    private static final String[][] SECTIONS_EN = {
            {"MH Agent has no servers",
                    "MH Agent doesn't run any servers or analytics. It doesn't collect, store, sell or share your data with us or with advertisers, and it shows no ads."},
            {"Accessibility service",
                    "MH Agent uses Android's AccessibilityService API so the agent can carry out what you ask: it reads what's on the screen and taps, types and scrolls in other apps, and it shows the floating bubble. MH Agent explains this and asks for your agreement before you turn the service on.\n"
                            + "• Screen content is read only while the agent works on a request you made.\n"
                            + "• That content is sent directly to the AI service of the agent you chose, solely to carry out your request.\n"
                            + "• Before anything that sends, posts, buys or deletes, MH Agent shows the action and waits for your approval.\n"
                            + "• You can turn the service off at any time in Android's accessibility settings."},
            {"Notification access (notification rules)",
                    "Notification rules are optional. MH Agent reads notifications only if you add a rule and grant notification access:\n"
                            + "• Notifications that match no rule are ignored immediately on-device and never stored or sent anywhere.\n"
                            + "• Matching notifications go only to the agent you chose for that rule, and replies ask for your approval first unless you configured a countdown."},
            {"Data sent to the AI service you choose",
                    "The agent talks directly to the provider you sign in with (OpenCode's chosen model provider or your local server by default, OpenAI for Codex, Google for Antigravity, xAI for Grok, GitHub for Copilot, or your connected provider for Pi). MH Agent never sees your passwords."},
            {"Voice",
                    "When you tap the microphone or start live voice, speech is processed by the engine you pick in Settings (your phone's speech recognizer or ChatGPT's voice)."},
            {"Data stored on your phone & downloads",
                    "Your chats, settings, sign-ins and agent workspace live only in MH Agent's private storage on your phone; uninstalling MH Agent deletes them. Setting up Linux downloads Alpine Linux and official agent packages without sending personal data."},
            {"Permissions",
                    "• Accessibility service: core screen reading, gestures and floating bubble.\n"
                            + "• Microphone & audio settings: voice dictation and live voice.\n"
                            + "• Notifications & vibration: task progress and approval cards.\n"
                            + "• Wake lock, battery optimization & exact alarms: timely scheduled tasks and notification rules.\n"
                            + "• Install packages: installing apps built by the agent with your confirmation."}
    };
}
