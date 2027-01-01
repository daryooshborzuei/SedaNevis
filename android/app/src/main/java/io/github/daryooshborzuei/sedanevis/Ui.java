package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.os.Build;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colors and small building blocks, shared by all screens. */
final class Ui {
    static final int RED = 0xFFF2594B;
    static final int WHITE = 0xFFF4F7F7;
    // of the theme, see load
    static boolean dark;
    static int back;
    static int card;
    /** Buttons that are not the main one. */
    static int button;
    /** The main button, the microphone, and what is on them. */
    static int teal;
    static int onTeal;
    /** Teal as the color of a text. */
    static int accent;
    static int text;
    static int soft;
    static int dim;
    static int keyboard;
    static int key;

    private Ui() {}

    /** Takes the colors of the chosen theme: call it before building a screen. */
    static void load(Prefs p) {
        dark = p.dark();
        back = dark ? 0xFF181B20 : 0xFFF0F4F4;
        card = dark ? 0xFF23282F : 0xFFFFFFFF;
        button = dark ? 0xFF2F363F : 0xFFE1E9E9;
        teal = dark ? 0xFF45D0B4 : 0xFF0E8272;
        onTeal = dark ? 0xFF0A2E2C : 0xFFFFFFFF;
        accent = dark ? 0xFF45D0B4 : 0xFF0B7264;
        text = dark ? 0xFFF4F7F7 : 0xFF152120;
        soft = dark ? 0xFFC4CCD2 : 0xFF435150;
        dim = dark ? 0xFF97A1AA : 0xFF5F6D6B;
        keyboard = dark ? 0xFF181B20 : 0xFFDCE4E4;
        key = dark ? 0xFF2C323A : 0xFFFFFFFF;
    }

    /** The system bars in the given color, with icons that can be seen on it. */
    @SuppressWarnings("deprecation")
    static void bars(Window w, int top, boolean topDark, int bottom, boolean bottomDark) {
        w.setStatusBarColor(top);
        int f = w.getDecorView().getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10);
        if (!topDark) {
            f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (Build.VERSION.SDK_INT >= 26) { // dark icons at the bottom are not possible before
            w.setNavigationBarColor(bottom);
            if (!bottomDark) {
                f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        w.getDecorView().setSystemUiVisibility(f);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Drawable box(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static Drawable touchable(Context c, int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), box(c, color, radius), box(c, 0xFFFFFFFF, radius));
    }

    static TextView text(Context c, String s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) {
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }
        return t;
    }

    static TextView button(Context c, String s, boolean main, View.OnClickListener l) {
        TextView b = text(c, s, 15, main ? onTeal : Ui.text, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 20), dp(c, 8), dp(c, 20), dp(c, 8));
        b.setBackground(touchable(c, main ? teal : button, 24));
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams at(int w, int h, float weight, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    static LinearLayout.LayoutParams wide(int top) {
        return at(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, top, 0, 0);
    }

    /** Keeps the content clear of the system bars and of the keyboard, which newer Androids draw over the app. */
    @SuppressWarnings("deprecation")
    static void fit(final View v, final boolean top) {
        final int l = v.getPaddingLeft();
        final int t = v.getPaddingTop();
        final int r = v.getPaddingRight();
        final int b = v.getPaddingBottom();
        v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets i) {
                v.setPadding(l + i.getSystemWindowInsetLeft(), t + (top ? i.getSystemWindowInsetTop() : 0),
                        r + i.getSystemWindowInsetRight(), b + i.getSystemWindowInsetBottom());
                return i;
            }
        });
        // a view that comes into a window already shown (the keyboard in a new theme) is not told by itself
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.requestApplyInsets();
            }

            @Override
            public void onViewDetachedFromWindow(View view) {}
        });
    }
}
