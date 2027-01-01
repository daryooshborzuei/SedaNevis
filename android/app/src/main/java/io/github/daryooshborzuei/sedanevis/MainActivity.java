package io.github.daryooshborzuei.sedanevis;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** Turns the keyboard and the floating button on, and holds the settings. */
public final class MainActivity extends Activity {
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MIC = 0;
    private static final int KEYBOARD_ON = 1;
    private static final int KEYBOARD_CHOSEN = 2;
    private static final int FLOATING = 3;

    private Prefs prefs;
    private final TextView[] badge = new TextView[4];
    private final TextView[] act = new TextView[4];
    private TextView intro;
    private TextView restricted;
    private LinearLayout floating;
    private ScrollView scroll;
    private boolean asked;
    private String built;

    @Override
    protected void onCreate(Bundle b) {
        prefs = new Prefs(this);
        setTheme(prefs.dark() ? R.style.App : R.style.AppLight);
        super.onCreate(b);
        build();
        if (b != null) {
            final int y = b.getInt("y");
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.scrollTo(0, y);
                }
            });
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("y", scroll.getScrollY());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!look().equals(built)) { // the phone's language or theme has changed
            recreate();
            return;
        }
        refresh();
    }

    /** The system's keyboard picker is a window over this one: look again when it closes. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) {
            refresh();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] what, int[] how) {
        super.onRequestPermissionsResult(code, what, how);
        refresh();
    }

    private String look() {
        return prefs.persian() + " " + prefs.dark();
    }

    private InputMethodManager keyboards() {
        return (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private boolean[] done() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean on = false;
        for (InputMethodInfo i : keyboards().getEnabledInputMethodList()) {
            on |= i.getPackageName().equals(getPackageName());
        }
        String now = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return new boolean[] {mic, on, on && now != null && now.startsWith(getPackageName() + "/"), FloatingService.instance != null};
    }

    private void refresh() {
        boolean[] d = done();
        boolean keyboard = d[MIC] && d[KEYBOARD_ON];
        boolean button = d[MIC] && d[FLOATING];
        // the button to press next stands out
        boolean[] main = {!d[MIC], d[MIC] && !d[KEYBOARD_ON] && !button, d[MIC] && d[KEYBOARD_ON], d[MIC]};
        for (int i = 0; i < 4; i++) {
            badge[i].setText(d[i] ? "✓" : "");
            badge[i].setTextColor(Ui.onTeal);
            badge[i].setBackground(Ui.box(this, d[i] ? Ui.teal : Ui.button, 13));
            act[i].setVisibility(d[i] ? View.GONE : View.VISIBLE);
            act[i].setBackground(Ui.touchable(this, main[i] ? Ui.teal : Ui.button, 24));
            act[i].setTextColor(main[i] ? Ui.onTeal : Ui.text);
        }
        intro.setText(keyboard || button
                ? prefs.tr("آماده است. در هر برنامه‌ای روی جای نوشتن بزنید و صحبت کنید.", "Ready. Tap where you write in any app, and speak.")
                : d[MIC] ? prefs.tr("حالا یکی از دو روش زیر را فعال کنید، یا هر دو را.", "Now turn on one of the two ways below, or both.")
                : prefs.tr("اول اجازهٔ میکروفون را بدهید.", "First, allow the microphone."));
        floatingOptions(d[FLOATING]);
        restricted.setVisibility(Build.VERSION.SDK_INT >= 33 && !d[FLOATING] ? View.VISIBLE : View.GONE);
    }

    private void step(int i) {
        switch (i) {
            case MIC:
                if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                    appInfo(); // refused for good: only the system settings can change it
                } else {
                    asked = true;
                    requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
                }
                break;
            case KEYBOARD_ON:
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                break;
            case KEYBOARD_CHOSEN:
                keyboards().showInputMethodPicker();
                break;
            default:
                turnFloatingOn();
        }
    }

    private void appInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, prefs.dark() ? R.style.App_Dialog : R.style.AppLight_Dialog);
    }

    /** Says what the permission is for before Android's own warning is seen. */
    private void turnFloatingOn() {
        if (!done()[MIC]) {
            step(MIC);
            return;
        }
        prefs.floatShown(true);
        show(dialog()
                .setTitle(prefs.tr("فعال کردن دکمهٔ شناور", "Turn the floating button on"))
                .setMessage(prefs.tr(
                        "اندروید فقط با «دسترس‌پذیری» اجازه می‌دهد برنامه‌ای در برنامهٔ دیگر بنویسد. صدانویس از آن فقط برای نوشتن گفته‌های شما و نمایش دکمه استفاده می‌کند؛ محتوای صفحه را ذخیره یا ارسال نمی‌کند و اجازهٔ اینترنت هم ندارد.\n\n"
                                + "در صفحهٔ بعد:\n۱. «دکمهٔ شناور صدانویس» را پیدا کنید (شاید زیر «برنامه‌های دانلودشده» یا Installed apps باشد).\n۲. آن را روشن و هشدار اندروید را تأیید کنید.",
                        "Android lets an app write into another app only through “Accessibility”. SedaNevis uses it only to show the button and to write what you dictate; it does not store or send what is on the screen, and it has no internet permission.\n\n"
                                + "On the next screen:\n1. Find “SedaNevis floating button” (it may be under “Downloaded apps” or “Installed apps”).\n2. Turn it on and accept Android's warning."))
                .setPositiveButton(prefs.tr("ادامه", "Continue"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String me = new ComponentName(MainActivity.this, FloatingService.class).flattenToString();
                        Bundle mark = new Bundle();
                        mark.putString(":settings:fragment_args_key", me); // many phones then point at the right line
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", mark));
                    }
                })
                .setNegativeButton(prefs.tr("انصراف", "Cancel"), null));
    }

    /** Android 13 and later hold this permission back from apps that did not come from a store. */
    private void restrictedHelp() {
        show(dialog()
                .setTitle(prefs.tr("رفع پیام «تنظیم محدودشده»", "“Restricted setting”"))
                .setMessage(prefs.tr(
                        "اندروید ۱۳ به بعد این دسترسی را برای برنامه‌هایی که از فروشگاه نصب نشده‌اند اول می‌بندد. برای باز کردنش:\n\n"
                                + "۱. یک بار تلاش کنید دکمه را روشن کنید تا پیام «Restricted setting» بیاید و آن را ببندید.\n"
                                + "۲. دکمهٔ زیر را بزنید تا صفحهٔ اطلاعات برنامه باز شود.\n"
                                + "۳. سه‌نقطهٔ بالای صفحه و سپس «Allow restricted settings» را بزنید.\n"
                                + "۴. برگردید و دوباره «فعال کردن» را بزنید.",
                        "Android 13 and later first hold this permission back from apps that were not installed from a store. To allow it:\n\n"
                                + "1. Try to turn the button on once, so that the “Restricted setting” message comes up, and close it.\n"
                                + "2. Press the button below to open the app's info page.\n"
                                + "3. Press the three dots at the top, then “Allow restricted settings”.\n"
                                + "4. Come back and press “Turn on” again."))
                .setPositiveButton(prefs.tr("اطلاعات برنامه", "App info"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        appInfo();
                    }
                })
                .setNegativeButton(prefs.tr("بستن", "Close"), null));
    }

    private void show(AlertDialog.Builder b) {
        AlertDialog d = b.create();
        d.show();
        boolean fa = prefs.persian();
        d.getWindow().getDecorView().setLayoutDirection(fa ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        TextView t = d.findViewById(android.R.id.message);
        if (t != null) {
            t.setTextDirection(fa ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            t.setLineSpacing(0, 1.2f);
        }
    }

    // the page

    private LinearLayout card(LinearLayout page, String title, String about) {
        LinearLayout c = Ui.column(this);
        c.setBackground(Ui.box(this, Ui.card, 18));
        int p = Ui.dp(this, 18);
        c.setPadding(p, p, p, p);
        if (title != null) {
            c.addView(Ui.text(this, title, 17, Ui.text, true), Ui.wide(0));
        }
        if (about != null) {
            c.addView(Ui.text(this, about, 14, Ui.soft, false), Ui.wide(Ui.dp(this, 4)));
        }
        page.addView(c, Ui.wide(Ui.dp(this, 14)));
        return c;
    }

    private void stepRow(LinearLayout card, final int i, String what, String verb, int top) {
        LinearLayout r = Ui.row(this);
        badge[i] = Ui.text(this, "", 14, Ui.onTeal, true);
        badge[i].setGravity(Gravity.CENTER);
        badge[i].setLineSpacing(0, 1);
        r.addView(badge[i], new LinearLayout.LayoutParams(Ui.dp(this, 26), Ui.dp(this, 26)));
        int s = Ui.dp(this, 12);
        r.addView(Ui.text(this, what, 15, Ui.text, false), Ui.at(0, WRAP, 1, s, 0, s, 0));
        act[i] = Ui.button(this, verb, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(i);
            }
        });
        r.addView(act[i], new LinearLayout.LayoutParams(WRAP, WRAP));
        r.setMinimumHeight(Ui.dp(this, 50));
        card.addView(r, Ui.wide(Ui.dp(this, top)));
    }

    private interface Pick {
        void pick(int i);
    }

    /** A row of choices, one of them on. */
    private View choices(String[] names, final int on, final Pick pick) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.box(this, Ui.back, 22));
        int m = Ui.dp(this, 3);
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            TextView t = Ui.text(this, names[i], 14, i == on ? Ui.onTeal : Ui.soft, i == on);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.touchable(this, i == on ? Ui.teal : Ui.back, 20));
            t.setSelected(i == on);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (n == on) {
                        return;
                    }
                    pick.pick(n);
                    changed();
                    recreate();
                }
            });
            r.addView(t, Ui.at(0, Ui.dp(this, 42), 1, m, m, m, m));
        }
        return r;
    }

    private interface Turn {
        void turn(boolean on);
    }

    private Switch turn(String what, boolean on, final Turn t) {
        Switch s = new Switch(this);
        s.setText(what);
        s.setTextColor(Ui.text);
        s.setTextSize(15);
        s.setMinHeight(Ui.dp(this, 48));
        s.setSwitchPadding(Ui.dp(this, 12));
        s.setChecked(on);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean now) {
                t.turn(now);
                changed();
            }
        });
        return s;
    }

    /** The floating button follows the settings at once. */
    private void changed() {
        if (FloatingService.instance != null) {
            FloatingService.instance.update();
        }
    }

    private void floatingOptions(boolean on) {
        floating.removeAllViews();
        if (!on) {
            return;
        }
        if (!prefs.floatShown()) {
            floating.addView(Ui.button(this, prefs.tr("نمایش دوبارهٔ دکمه", "Show the button again"), true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.floatShown(true);
                    changed();
                    refresh();
                }
            }), Ui.wide(Ui.dp(this, 10)));
        }
        floating.addView(Ui.text(this, prefs.tr(
                "لمس کنید و صحبت کنید؛ با لمس دوباره تمام می‌شود. می‌توانید آن را نگه دارید و صحبت کنید، یا بکشید و جابه‌جا کنید.",
                "Tap it and speak; tap again to finish. You can also hold it while you speak, or drag it elsewhere."), 14, Ui.soft, false), Ui.wide(Ui.dp(this, 8)));
        floating.addView(turn(prefs.tr("پایان خودکار پس از سکوت", "Finish by itself when I stop speaking"), prefs.floatAuto(), new Turn() {
            @Override
            public void turn(boolean v) {
                prefs.floatAuto(v);
            }
        }), Ui.wide(Ui.dp(this, 8)));
        floating.addView(turn(prefs.tr("نمایش فقط هنگام باز بودن کیبورد", "Show it only while a keyboard is open"), prefs.floatWithKeyboard(), new Turn() {
            @Override
            public void turn(boolean v) {
                prefs.floatWithKeyboard(v);
            }
        }), Ui.wide(0));
        floating.addView(Ui.button(this, prefs.tr("خاموش کردن دکمهٔ شناور", "Turn the floating button off"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (FloatingService.instance != null) {
                    FloatingService.instance.disableSelf(); // gives the permission back as well
                }
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        refresh();
                    }
                }, 400);
            }
        }), Ui.wide(Ui.dp(this, 10)));
    }

    private static int place(String[] all, String v) {
        for (int i = 0; i < all.length; i++) {
            if (all[i].equals(v)) {
                return i;
            }
        }
        return 0;
    }

    private void build() {
        Ui.load(prefs);
        built = look();
        Ui.bars(getWindow(), Ui.back, Ui.dark, Ui.back, Ui.dark);
        final boolean fa = prefs.persian();
        LinearLayout page = Ui.column(this);
        page.setLayoutDirection(fa ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        page.setTextDirection(fa ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        int p = Ui.dp(this, 18);
        page.setPadding(p, Ui.dp(this, 22), p, Ui.dp(this, 26));

        page.addView(Ui.text(this, prefs.tr("صدانویس", "SedaNevis"), 30, Ui.text, true), Ui.wide(0));
        page.addView(Ui.text(this, prefs.tr("کیبورد صوتی آفلاین فارسی و انگلیسی", "Offline voice keyboard for Persian and English"), 15, Ui.accent, false), Ui.wide(0));

        LinearLayout start = card(page, null, null);
        intro = Ui.text(this, "", 15, Ui.soft, false);
        start.addView(intro, Ui.wide(0));
        stepRow(start, MIC, prefs.tr("اجازهٔ میکروفون", "Allow the microphone"), prefs.tr("اجازه", "Allow"), 8);

        LinearLayout button = card(page, prefs.tr("دکمهٔ شناور", "Floating button"), prefs.tr(
                "یک میکروفون محو کنار صفحه. کیبورد خودتان، مثلاً Gboard، سر جایش می‌ماند.",
                "A faint microphone at the edge of the screen. Your own keyboard, such as Gboard, stays in place."));
        stepRow(button, FLOATING, prefs.tr("اجازهٔ نمایش دکمه و نوشتن", "Allow it to show and to write"), prefs.tr("فعال کردن", "Turn on"), 8);
        restricted = Ui.text(this, prefs.tr("پیام «Restricted setting» آمد یا گزینه خاکستری است؟", "Is it greyed out, or a “Restricted setting”?"), 14, Ui.accent, true);
        restricted.setGravity(Gravity.CENTER_VERTICAL);
        restricted.setMinHeight(Ui.dp(this, 44));
        restricted.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restrictedHelp();
            }
        });
        button.addView(restricted, Ui.wide(Ui.dp(this, 2)));
        floating = Ui.column(this);
        button.addView(floating, Ui.wide(0));

        LinearLayout keyboard = card(page, prefs.tr("کیبورد صدانویس", "SedaNevis keyboard"), prefs.tr(
                "یک کیبورد کامل با میکروفون بزرگ، به‌جای کیبورد گوشی.",
                "A keyboard with a large microphone, in place of the phone's keyboard."));
        stepRow(keyboard, KEYBOARD_ON, prefs.tr("فعال کردن در تنظیمات", "Turn it on in the settings"), prefs.tr("تنظیمات", "Settings"), 8);
        stepRow(keyboard, KEYBOARD_CHOSEN, prefs.tr("انتخاب به‌عنوان کیبورد", "Choose it as the keyboard"), prefs.tr("انتخاب", "Choose"), 2);
        keyboard.addView(turn(prefs.tr("بازگشت به کیبورد قبلی پس از نوشتن", "Return to the previous keyboard after writing"), prefs.back(), new Turn() {
            @Override
            public void turn(boolean v) {
                prefs.back(v);
            }
        }), Ui.wide(Ui.dp(this, 4)));

        LinearLayout look = card(page, prefs.tr("ظاهر برنامه", "Appearance"), null);
        final String[] themes = {"light", "dark", ""};
        look.addView(Ui.text(this, prefs.tr("تم", "Theme"), 14, Ui.soft, false), Ui.wide(Ui.dp(this, 10)));
        look.addView(choices(new String[] {prefs.tr("روشن", "Light"), prefs.tr("تیره", "Dark"), prefs.tr("مانند گوشی", "System")},
                place(themes, prefs.theme()), new Pick() {
                    @Override
                    public void pick(int i) {
                        prefs.theme(themes[i]);
                    }
                }), Ui.wide(Ui.dp(this, 6)));
        final String[] uis = {"fa", "en", ""};
        look.addView(Ui.text(this, prefs.tr("زبان برنامه (Language)", "Language (زبان برنامه)"), 14, Ui.soft, false), Ui.wide(Ui.dp(this, 14)));
        look.addView(choices(new String[] {"فارسی", "English", prefs.tr("مانند گوشی", "System")}, place(uis, prefs.ui()), new Pick() {
            @Override
            public void pick(int i) {
                prefs.ui(uis[i]);
            }
        }), Ui.wide(Ui.dp(this, 6)));

        LinearLayout speech = card(page, prefs.tr("گفتار", "Speech"), null);
        speech.addView(Ui.text(this, prefs.tr("زبان گفتار", "Spoken language"), 14, Ui.soft, false), Ui.wide(Ui.dp(this, 10)));
        String l = prefs.lang();
        speech.addView(choices(new String[] {prefs.tr("خودکار", "Automatic"), prefs.tr("فارسی", "Persian"), prefs.tr("انگلیسی", "English")},
                l == null ? 0 : l.equals("fa") ? 1 : 2, new Pick() {
                    @Override
                    public void pick(int i) {
                        prefs.lang(i == 0 ? null : i == 1 ? "fa" : "en");
                    }
                }), Ui.wide(Ui.dp(this, 6)));
        speech.addView(Ui.text(this, prefs.tr("واژه‌های اختصاصی: نام‌ها و اصطلاحات تخصصی خود را بنویسید تا درست نوشته شوند.",
                "My own words: add your names and technical terms, so that they are written correctly."), 14, Ui.soft, false), Ui.wide(Ui.dp(this, 16)));
        speech.addView(Ui.button(this, prefs.tr("ویرایش فهرست واژه‌ها", "Edit the list of words"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editWords();
            }
        }), Ui.wide(Ui.dp(this, 10)));

        TextView offline = Ui.text(this, prefs.tr("صدای شما از گوشی بیرون نمی‌رود: برنامه اصلاً اجازهٔ اینترنت ندارد.",
                "Your voice never leaves the phone: the app does not even have the internet permission."), 13, Ui.dim, false);
        offline.setGravity(Gravity.CENTER);
        page.addView(offline, Ui.wide(Ui.dp(this, 20)));
        View.OnClickListener about = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        };
        page.addView(Ui.button(this, prefs.tr("دربارهٔ صدانویس", "About SedaNevis"), false, about), Ui.wide(Ui.dp(this, 16)));
        TextView maker = Ui.text(this, prefs.tr("ساخته شده توسط داریوش برزوئی", "Made by Daryoosh Borzuei"), 14, Ui.accent, true);
        maker.setGravity(Gravity.CENTER);
        maker.setMinHeight(Ui.dp(this, 48));
        maker.setOnClickListener(about);
        page.addView(maker, Ui.wide(Ui.dp(this, 6)));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.back);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        Ui.fit(root, true);
        setContentView(root);
    }

    private void editWords() {
        final EditText e = new EditText(this);
        e.setHint(prefs.tr("هر واژه در یک خط، مثلاً:\nاگزرژی\nTRNSYS", "One per line, such as:\nexergy\nTRNSYS"));
        e.setHintTextColor(Ui.dim);
        e.setTextColor(Ui.text);
        e.setTextSize(16);
        e.setMinLines(6);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setBackground(Ui.box(this, Ui.back, 12));
        int q = Ui.dp(this, 14);
        e.setPadding(q, q, q, q);
        e.setText(prefs.words());
        LinearLayout box = Ui.column(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, p / 2, p, 0);
        box.addView(e, Ui.wide(0));
        show(dialog()
                .setTitle(prefs.tr("واژه‌های اختصاصی", "My own words"))
                .setView(box)
                .setPositiveButton(prefs.tr("ذخیره", "Save"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        prefs.words(e.getText().toString().trim());
                    }
                })
                .setNegativeButton(prefs.tr("انصراف", "Cancel"), null));
    }
}
