package com.mh.agent;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import static com.mh.agent.Ui.*;

/**
 * Walks the user past Android 13–16's OS-level Restricted Settings / Enhanced Confirmation Mode
 * ("تم منع التطبيق من الوصول" / "App was denied access") for sideloaded APKs:
 *
 * 1) Direct instant enable when WRITE_SECURE_SETTINGS is already granted (e.g. via Wireless Debugging / adb).
 * 2) Accurate sideload detection (any installer other than Google Play on Android 13+, including Telegram,
 *    browsers, and file managers).
 * 3) Automatic step progression: after Step 1 opens Accessibility (where tapping MH Agent shows "تم منع التطبيق من الوصول"
 *    and sets Android's AppOp to IGNORED so the ⋮ menu unlocks), returning to MH Agent automatically surfaces Step 2
 *    opening App Info in a fresh task (NEW_TASK | CLEAR_TASK) so ⋮ -> "السماح بالإعدادات المحظورة" is always visible.
 */
public final class RestrictedAccess {
    private static final String SECURE = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String PREF_STAGE = "a11y_unlock_stage"; // 0 = initial, 1 = opened a11y list, 2 = opened app info
    private static Dialog activeDialog;

    private RestrictedAccess() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("buddy", Context.MODE_PRIVATE);
    }

    /** If MH Agent already holds WRITE_SECURE_SETTINGS, enables MhService directly without opening Settings. */
    static boolean tryDirectEnable(Context c) {
        if (SetupState.accessibilityEnabled(c)) return true;
        if (c.checkSelfPermission(SECURE) != PackageManager.PERMISSION_GRANTED) return false;
        try {
            String me = new ComponentName(c, MhService.class).flattenToString();
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next;
            if (cur == null || cur.trim().isEmpty()) {
                next = me;
            } else {
                boolean present = false;
                for (String part : cur.split(":")) {
                    if (me.equalsIgnoreCase(part.trim())) {
                        present = true;
                        break;
                    }
                }
                next = present ? cur : (cur + ":" + me);
            }
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** True on Android 13+ whenever the APK was not installed from Google Play Store (e.g. Telegram, browser, Files). */
    static boolean likelyRestricted(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false;
        if (SetupState.accessibilityEnabled(c)) return false;
        try {
            InstallSourceInfo info = c.getPackageManager().getInstallSourceInfo(c.getPackageName());
            String installer = info.getInstallingPackageName();
            if ("com.android.vending".equals(installer)) return false;
        } catch (Exception ignored) {
        }
        return true;
    }

    /** Called in onResume() of OnboardingActivity / SetupActivity to auto-advance the user to Step 2 or Step 3. */
    static void onResumeCheck(Activity a) {
        if (SetupState.accessibilityEnabled(a)) {
            sp(a).edit().remove(PREF_STAGE).apply();
            dismissActive();
            return;
        }
        int stage = sp(a).getInt(PREF_STAGE, 0);
        if (stage == 1 || stage == 2) {
            showUnlockSheet(a);
        }
    }

    private static void dismissActive() {
        if (activeDialog != null) {
            try {
                if (activeDialog.isShowing()) activeDialog.dismiss();
            } catch (Exception ignored) {
            }
            activeDialog = null;
        }
    }

    /** Opens Android's Accessibility Settings in a clean task so tapping MH Agent triggers Android's IGNORED state. */
    static void openAccessibilityFresh(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            try {
                a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    /** Opens MH Agent's App Info in a clean task so Android's top corner ⋮ -> Allow restricted settings menu appears. */
    static void openAppInfoFresh(Activity a) {
        Uri uri = Uri.parse("package:" + a.getPackageName());
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            try {
                a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri));
            } catch (Exception ignored) {
            }
        }
    }

    /** Interactive 3-step guide walking the user past Android 13–16's "تم منع التطبيق من الوصول" popup. */
    static void showUnlockSheet(Activity a) {
        if (tryDirectEnable(a)) {
            Toast.makeText(a, isArabic(a) ? "تم تفعيل إمكانية الوصول تلقائياً!" : "Accessibility enabled!",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        dismissActive();
        boolean ar = isArabic(a);
        int stage = sp(a).getInt(PREF_STAGE, 0);

        LinearLayout c = column(a);
        c.addView(title(a, ar ? "خطوات فك حظر إمكانية الوصول" : "How to Unlock Accessibility", 18));

        TextView why = text(a, ar
                ? "في Android 13–16 يظهر تحذير «تم منع التطبيق من الوصول» لأي تطبيق مثبّت من خارج متجر Play. لفك الحظر نهائياً في 10 ثوانٍ نفّذ هذه الخطوات بالترتيب:"
                : "On Android 13–16, Android shows \"App was denied access\" for any APK installed outside Google Play. Unlock it permanently in 10 seconds:",
                13, MUTED);
        why.setPaddingRelative(0, dp(a, 6), 0, dp(a, 10));
        c.addView(why);

        // Step 1
        c.addView(stepBox(a,
                ar ? "الخطوة 1: اضغط على MH Agent مرة واحدة" + (stage >= 1 ? " ✓" : "")
                        : "Step 1: Tap MH Agent once in Accessibility" + (stage >= 1 ? " ✓" : ""),
                ar ? "افتح إمكانية الوصول ← اضغط على «مساعد MH Agent» حتى تظهر رسالة «تم منع التطبيق من الوصول» ثم اضغط «إغلاق» وارجع لهنا (بدون ظهور هذه الرسالة مرة واحدة يُخفي أندرويد زر فك الحظر!)."
                        : "Open Accessibility -> tap \"MH Agent assistant\" so Android shows \"App was denied access\", tap Close, and come back here (Android hides the unlock menu until you do this once!).",
                ar ? "1. فتح إمكانية الوصول" : "1. Open Accessibility",
                stage == 0, () -> {
                    sp(a).edit().putInt(PREF_STAGE, 1).apply();
                    dismissActive();
                    openAccessibilityFresh(a);
                }), full());

        // Step 2
        LinearLayout.LayoutParams g2 = full();
        g2.topMargin = dp(a, 8);
        c.addView(stepBox(a,
                ar ? "الخطوة 2: السماح بالإعدادات المحظورة (⋮)" + (stage >= 2 ? " ✓" : "")
                        : "Step 2: Allow restricted settings (⋮)" + (stage >= 2 ? " ✓" : ""),
                ar ? "اضغط الزر بالأسفل لفتح «معلومات التطبيق» ← اضغط الثلاث نقاط (⋮) في أعلى يسار الشاشة (أو أسفل الصفحة في شاومي) ← اختر «السماح بالإعدادات المحظورة» وأكّد ببصمتك أو قفل الشاشة."
                        : "Tap below to open App info -> tap the 3 dots (⋮) in the top corner (or bottom of screen on Xiaomi) -> tap \"Allow restricted settings\" and confirm with your PIN/fingerprint.",
                ar ? "2. فتح معلومات التطبيق (فك الحظر)" : "2. Open App info (Allow)",
                stage == 1, () -> {
                    sp(a).edit().putInt(PREF_STAGE, 2).apply();
                    dismissActive();
                    openAppInfoFresh(a);
                }), g2);

        // Step 3
        LinearLayout.LayoutParams g3 = full();
        g3.topMargin = dp(a, 8);
        c.addView(stepBox(a,
                ar ? "الخطوة 3: تشغيل مساعد MH Agent" : "Step 3: Turn MH Agent ON",
                ar ? "الآن افتح إمكانية الوصول وشغّل «مساعد MH Agent» — سيعمل فوراً بدون أي حظر!"
                        : "Now open Accessibility and switch \"MH Agent assistant\" ON — it will turn on right away!",
                ar ? "3. تفعيل إمكانية الوصول الآن" : "3. Open Accessibility & Enable",
                stage >= 2, () -> {
                    sp(a).edit().putInt(PREF_STAGE, 0).apply();
                    dismissActive();
                    openAccessibilityFresh(a);
                }), g3);

        Dialog d = bottomSheet(a, c);
        activeDialog = d;
        d.show();
    }

    private static LinearLayout stepBox(Activity a, String heading, String desc, String btnLabel, boolean primary, Runnable action) {
        LinearLayout box = column(a);
        box.setBackground(outlined(a, primary ? ACCENT_SOFT : CARD2, 16, primary ? ACCENT : 0, primary ? 2 : 0));
        box.setPaddingRelative(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        box.addView(title(a, heading, 14));
        TextView t = text(a, desc, 12, MUTED);
        t.setPaddingRelative(0, dp(a, 4), 0, dp(a, 8));
        box.addView(t);
        Button b = button(a, btnLabel, primary);
        b.setOnClickListener(v -> action.run());
        box.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 42)));
        return box;
    }

    private static boolean isArabic(Context c) {
        Locale l = c.getResources().getConfiguration().getLocales().get(0);
        return l != null && "ar".equalsIgnoreCase(l.getLanguage());
    }

    /** Kept so AndroidManifest.xml receiver entry remains valid. */
    public static final class SessionReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
        }
    }
}
