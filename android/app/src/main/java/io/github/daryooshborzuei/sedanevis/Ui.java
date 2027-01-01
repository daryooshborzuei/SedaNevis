package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colors and small building blocks, shared by all screens. */
final class Ui {
    static final int BACK = 0xFF181B20;
    static final int CARD = 0xFF23282F;
    static final int KEY = 0xFF2C323A;
    static final int LINE = 0xFF39414B;
    static final int TEAL = 0xFF45D0B4;
    static final int RED = 0xFFFF6B5E;
    static final int WHITE = 0xFFF4F7F7;
    static final int SOFT = 0xFFC4CCD2;
    static final int DIM = 0xFF97A1AA;
    static final int DARK = 0xFF0A2E2C;

    private Ui() {}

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
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(c, color, radius), box(c, 0xFFFFFFFF, radius));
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
        TextView b = text(c, s, 15, main ? DARK : WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 20), dp(c, 8), dp(c, 20), dp(c, 8));
        b.setBackground(touchable(c, main ? TEAL : KEY, 24));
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
    }
}
