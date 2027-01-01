package io.github.daryooshborzuei.sedanevis;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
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

/** Turns the keyboard on, step by step, and holds the settings. */
public final class MainActivity extends Activity {
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Prefs prefs;
    private final TextView[] badge = new TextView[3];
    private final TextView[] act = new TextView[3];
    private TextView ready;
    private boolean asked;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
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
        return new boolean[] {mic, on, on && now != null && now.startsWith(getPackageName() + "/")};
    }

    private void refresh() {
        boolean[] d = done();
        boolean next = true; // the first step that is not done yet is the one to press
        for (int i = 0; i < 3; i++) {
            badge[i].setText(d[i] ? "✓" : prefs.persian() ? Prefs.digits("" + (i + 1)) : "" + (i + 1));
            badge[i].setTextColor(d[i] ? Ui.DARK : Ui.WHITE);
            badge[i].setBackground(Ui.box(this, d[i] ? Ui.TEAL : Ui.KEY, 16));
            act[i].setVisibility(d[i] ? View.GONE : View.VISIBLE);
            act[i].setBackground(Ui.touchable(this, next && !d[i] ? Ui.TEAL : Ui.KEY, 24));
            act[i].setTextColor(next && !d[i] ? Ui.DARK : Ui.WHITE);
            next &= d[i];
        }
        ready.setText(next
                ? prefs.tr("همه‌چیز آماده است. در هر برنامه‌ای روی جای نوشتن بزنید، میکروفون را نگه دارید و صحبت کنید.",
                        "Everything is ready. Tap where you write in any app, hold the microphone and speak.")
                : prefs.tr("برای شروع، این سه مرحله را یک بار انجام دهید.", "To begin, take these three steps once."));
    }

    private void step(int i) {
        if (i == 0) {
            if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                // refused for good: only the system settings can change it
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            } else {
                asked = true;
                requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
            }
        } else if (i == 1) {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } else {
            keyboards().showInputMethodPicker();
        }
    }

    private LinearLayout card(LinearLayout page, String title) {
        LinearLayout c = Ui.column(this);
        c.setBackground(Ui.box(this, Ui.CARD, 18));
        int p = Ui.dp(this, 18);
        c.setPadding(p, p, p, p);
        if (title != null) {
            c.addView(Ui.text(this, title, 17, Ui.WHITE, true), Ui.wide(0));
        }
        page.addView(c, Ui.wide(Ui.dp(this, 14)));
        return c;
    }

    private interface Pick {
        void pick(int i);
    }

    /** A row of choices, one of them on. */
    private View choices(String[] names, final int on, final Pick pick) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.box(this, Ui.BACK, 22));
        int m = Ui.dp(this, 3);
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            TextView t = Ui.text(this, names[i], 14, i == on ? Ui.DARK : Ui.SOFT, i == on);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.touchable(this, i == on ? Ui.TEAL : Ui.BACK, 20));
            t.setSelected(i == on);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick.pick(n);
                    build();
                    refresh();
                }
            });
            r.addView(t, Ui.at(0, Ui.dp(this, 42), 1, m, m, m, m));
        }
        return r;
    }

    private void build() {
        final boolean fa = prefs.persian();
        LinearLayout page = Ui.column(this);
        page.setLayoutDirection(fa ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        page.setTextDirection(fa ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        int p = Ui.dp(this, 18);
        page.setPadding(p, Ui.dp(this, 22), p, Ui.dp(this, 26));

        page.addView(Ui.text(this, prefs.tr("صدانویس", "SedaNevis"), 30, Ui.WHITE, true), Ui.wide(0));
        page.addView(Ui.text(this, prefs.tr("کیبورد صوتی آفلاین فارسی و انگلیسی", "Offline voice keyboard for Persian and English"), 15, Ui.TEAL, false), Ui.wide(0));

        LinearLayout setup = card(page, null);
        ready = Ui.text(this, "", 15, Ui.SOFT, false);
        setup.addView(ready, Ui.wide(0));
        String[] what = {
                prefs.tr("اجازهٔ میکروفون", "Allow the microphone"),
                prefs.tr("فعال کردن کیبورد صدانویس", "Turn the SedaNevis keyboard on"),
                prefs.tr("انتخاب صدانویس به‌عنوان کیبورد", "Choose SedaNevis as the keyboard")};
        String[] verb = {prefs.tr("اجازه", "Allow"), prefs.tr("تنظیمات", "Settings"), prefs.tr("انتخاب", "Choose")};
        for (int i = 0; i < 3; i++) {
            final int n = i;
            LinearLayout r = Ui.row(this);
            badge[i] = Ui.text(this, "", 15, Ui.WHITE, true);
            badge[i].setGravity(Gravity.CENTER);
            r.addView(badge[i], new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
            TextView t = Ui.text(this, what[i], 15, Ui.WHITE, false);
            int s = Ui.dp(this, 12);
            r.addView(t, Ui.at(0, WRAP, 1, s, 0, s, 0));
            act[i] = Ui.button(this, verb[i], false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    step(n);
                }
            });
            r.addView(act[i], new LinearLayout.LayoutParams(WRAP, WRAP));
            r.setMinimumHeight(Ui.dp(this, 52));
            setup.addView(r, Ui.wide(Ui.dp(this, 10)));
        }

        LinearLayout tryIt = card(page, prefs.tr("امتحان کنید", "Try it"));
        EditText e = field(prefs.tr("اینجا بزنید، میکروفون را نگه دارید و صحبت کنید", "Tap here, hold the microphone and speak"), 2);
        tryIt.addView(e, Ui.wide(Ui.dp(this, 12)));

        LinearLayout lang = card(page, prefs.tr("زبان گفتار", "Spoken language"));
        String l = prefs.lang();
        lang.addView(choices(new String[] {prefs.tr("تشخیص خودکار", "Automatic"), prefs.tr("فارسی", "Persian"), prefs.tr("انگلیسی", "English")},
                l == null ? 0 : l.equals("fa") ? 1 : 2, new Pick() {
                    @Override
                    public void pick(int i) {
                        prefs.lang(i == 0 ? null : i == 1 ? "fa" : "en");
                    }
                }), Ui.wide(Ui.dp(this, 12)));

        LinearLayout words = card(page, prefs.tr("واژه‌های اختصاصی", "My own words"));
        words.addView(Ui.text(this, prefs.tr("نام‌ها و اصطلاحات تخصصی خود را بنویسید تا درست نوشته شوند.",
                "Add your names and technical terms, so that they are written correctly."), 14, Ui.SOFT, false), Ui.wide(Ui.dp(this, 4)));
        words.addView(Ui.button(this, prefs.tr("ویرایش فهرست", "Edit the list"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editWords();
            }
        }), Ui.wide(Ui.dp(this, 12)));

        LinearLayout more = card(page, null);
        Switch back = new Switch(this);
        back.setText(prefs.tr("بازگشت به کیبورد قبلی پس از نوشتن متن", "Return to the previous keyboard after writing"));
        back.setTextColor(Ui.WHITE);
        back.setTextSize(15);
        back.setMinHeight(Ui.dp(this, 48));
        back.setChecked(prefs.back());
        back.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.back(on);
            }
        });
        more.addView(back, Ui.wide(0));
        more.addView(Ui.text(this, prefs.tr("زبان برنامه (Language)", "Language (زبان برنامه)"), 15, Ui.WHITE, false), Ui.wide(Ui.dp(this, 10)));
        more.addView(choices(new String[] {"فارسی", "English"}, fa ? 0 : 1, new Pick() {
            @Override
            public void pick(int i) {
                prefs.persian(i == 0);
            }
        }), Ui.wide(Ui.dp(this, 8)));

        page.addView(Ui.button(this, prefs.tr("دربارهٔ صدانویس", "About SedaNevis"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        }), Ui.wide(Ui.dp(this, 18)));
        TextView offline = Ui.text(this, prefs.tr("صدای شما از گوشی بیرون نمی‌رود: برنامه اصلاً اجازهٔ اینترنت ندارد.",
                "Your voice never leaves the phone: the app does not even have the internet permission."), 13, Ui.DIM, false);
        offline.setGravity(Gravity.CENTER);
        page.addView(offline, Ui.wide(Ui.dp(this, 16)));

        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setClipToPadding(false);
        s.addView(page);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BACK);
        root.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // the page, not the field, has the focus at first: the keyboard stays closed
        root.setFocusableInTouchMode(true);
        Ui.fit(root, true);
        setContentView(root);
        root.requestFocus();
    }

    private EditText field(String hint, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Ui.DIM);
        e.setTextColor(Ui.WHITE);
        e.setTextSize(16);
        e.setMinLines(lines);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setBackground(Ui.box(this, Ui.BACK, 12));
        int p = Ui.dp(this, 14);
        e.setPadding(p, p, p, p);
        return e;
    }

    private void editWords() {
        final EditText e = field(prefs.tr("هر واژه در یک خط، مثلاً:\nاگزرژی\nTRNSYS", "One per line, such as:\nexergy\nTRNSYS"), 6);
        e.setText(prefs.words());
        LinearLayout box = Ui.column(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, p / 2, p, 0);
        box.addView(e, Ui.wide(0));
        new AlertDialog.Builder(this)
                .setTitle(prefs.tr("واژه‌های اختصاصی", "My own words"))
                .setView(box)
                .setPositiveButton(prefs.tr("ذخیره", "Save"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        prefs.words(e.getText().toString().trim());
                    }
                })
                .setNegativeButton(prefs.tr("انصراف", "Cancel"), null)
                .show();
    }
}
