package io.github.daryooshborzuei.sedanevis;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** What the app is and who made it. */
public final class AboutActivity extends Activity {
    private static final String GITHUB = "github.com/daryooshborzuei";

    @Override
    protected void onCreate(Bundle b) {
        final Prefs prefs = new Prefs(this);
        setTheme(prefs.dark() ? R.style.App : R.style.AppLight);
        super.onCreate(b);
        Ui.load(prefs);
        final boolean fa = prefs.persian();
        String version = "1.0";
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            version = v.substring(0, v.lastIndexOf('.'));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            // keep the default
        }
        Ui.bars(getWindow(), Head.TOP, true, Ui.back, Ui.dark);

        LinearLayout page = Ui.column(this);
        page.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout head = Ui.column(this);
        head.setBackground(null);
        final Head art = new Head(this);
        head.addView(art, Ui.at(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 150), 0, 0, 0, 0, 0));
        line(head, prefs.tr("صدانویس", "SedaNevis"), 30, Ui.WHITE, true, 0);
        line(head, prefs.tr("کیبورد صوتی آفلاین فارسی و انگلیسی", "Offline voice keyboard for Persian and English"), 14.5f, 0xFFCEEEE8, false, 4);
        line(head, prefs.tr("نسخهٔ " + Prefs.digits(version), "Version " + version), 13, 0xFFCEEEE8, false, 2);
        head.setPadding(0, 0, 0, Ui.dp(this, 46));
        head.setBackground(new Head.Back(getResources().getDisplayMetrics().density));
        page.addView(head, Ui.wide(0));

        line(page, prefs.tr("ایده، طراحی و ساخت", "Idea, design and development"), 15, Ui.accent, false, 26);
        line(page, fa ? "داریوش برزوئی" : "Daryoosh Borzuei", 34, Ui.text, true, 4);
        line(page, fa ? "Daryoosh Borzuei" : "داریوش برزوئی", 15, Ui.dim, false, 2);
        View bar = new View(this);
        bar.setBackground(Ui.box(this, Ui.teal, 2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 3));
        p.topMargin = Ui.dp(this, 16);
        page.addView(bar, p);
        line(page, prefs.tr("با این باور که نوشتن باید به سادگیِ حرف زدن باشد؛\nرایگان، متن‌باز و بدون نیاز به اینترنت.",
                "Writing should be as easy as speaking:\nfree, open source, and without the internet."), 16, Ui.soft, false, 20);

        TextView git = Ui.button(this, GITHUB, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://" + GITHUB)));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(AboutActivity.this, GITHUB, Toast.LENGTH_LONG).show();
                }
            }
        });
        git.setTextDirection(View.TEXT_DIRECTION_LTR);
        p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, 26);
        page.addView(git, p);
        line(page, "Speech recognition: TinyASR  •  Apache License 2.0", 12, Ui.dim, false, 34);
        line(page, "Voice activity detection: Silero VAD  •  MIT License", 12, Ui.dim, false, 2);
        View end = new View(this);
        page.addView(end, new LinearLayout.LayoutParams(1, Ui.dp(this, 26)));

        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(Ui.back);
        s.setClipToPadding(false);
        s.addView(page);
        // behind the system's bars: the header's color above, the page's below
        final View above = new View(this);
        final View below = new View(this);
        above.setBackgroundColor(Head.TOP);
        below.setBackgroundColor(Ui.back);
        int match = ViewGroup.LayoutParams.MATCH_PARENT;
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.back);
        root.addView(above, new LinearLayout.LayoutParams(match, 0));
        root.addView(s, new LinearLayout.LayoutParams(match, 0, 1));
        root.addView(below, new LinearLayout.LayoutParams(match, 0));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            @SuppressWarnings("deprecation")
            public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                above.getLayoutParams().height = i.getSystemWindowInsetTop();
                below.getLayoutParams().height = i.getSystemWindowInsetBottom();
                v.setPadding(i.getSystemWindowInsetLeft(), 0, i.getSystemWindowInsetRight(), 0);
                v.requestLayout();
                return i;
            }
        });
        setContentView(root);
    }

    private void line(LinearLayout l, String s, float size, int color, boolean bold, int top) {
        TextView t = Ui.text(this, s, size, color, bold);
        t.setGravity(Gravity.CENTER);
        int side = Ui.dp(this, 24);
        l.addView(t, Ui.at(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, side, Ui.dp(this, top), side, 0));
    }

    /** The microphone between sound waves, as in the Windows program. */
    private static final class Head extends View {
        static final int TOP = 0xFF168073;
        static final int END = 0xFF0A3E42;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Head(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float x = getWidth() / 2f;
            float y = 78 * d;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33F4F7F7);
            int most = (int) (x / (11 * d)) - 1;
            for (int n = -most; n <= most; n++) {
                int far = Math.abs(n);
                if (far < 6) {
                    continue;
                }
                double tall = (5 + 26 * (0.5 + 0.5 * Math.sin(n * 1.35)) * (0.55 + 0.45 * Math.cos(n * 0.52))) * Math.max(0, 1 - (far - 6) / 15.0);
                float t = (float) Math.max(2.5, tall) * d;
                r.set(x + n * 11 * d - 2 * d, y - t, x + n * 11 * d + 2 * d, y + t);
                c.drawRoundRect(r, 2 * d, 2 * d, paint);
            }
            paint.setColor(0x24F4F7F7);
            c.drawCircle(x, y, 56 * d, paint);
            paint.setColor(Ui.WHITE);
            c.drawCircle(x, y, 46 * d, paint);
            float k = 46 / 37f * d;
            paint.setColor(END);
            r.set(x - 6.5f * k, y - 21 * k, x + 6.5f * k, y + 4 * k);
            c.drawRoundRect(r, 6.5f * k, 6.5f * k, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(3.2f * k);
            r.set(x - 12.5f * k, y - 14.5f * k, x + 12.5f * k, y + 10.5f * k);
            c.drawArc(r, 0, 180, false, paint);
            c.drawLine(x, y + 10.5f * k, x, y + 17.5f * k, paint);
            c.drawLine(x - 6.5f * k, y + 18 * k, x + 6.5f * k, y + 18 * k, paint);
        }

        /** The header's color, with a gently curved lower edge. */
        static final class Back extends android.graphics.drawable.Drawable {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            private final float d;

            Back(float d) {
                this.d = d;
            }

            @Override
            protected void onBoundsChange(android.graphics.Rect b) {
                paint.setShader(new LinearGradient(0, 0, b.width() * 0.3f, b.height(), TOP, END, Shader.TileMode.CLAMP));
                path.reset();
                path.lineTo(b.width(), 0);
                path.lineTo(b.width(), b.height() - 26 * d);
                path.quadTo(b.width() / 2f, b.height() + 20 * d, 0, b.height() - 26 * d);
                path.close();
            }

            @Override
            public void draw(Canvas c) {
                c.drawPath(path, paint);
            }

            @Override
            public void setAlpha(int a) {}

            @Override
            public void setColorFilter(android.graphics.ColorFilter f) {}

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        }
    }
}
