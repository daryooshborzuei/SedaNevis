package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;

/** One key of the keyboard: a letter or a drawn icon. */
final class KeyView extends View {
    enum Icon { NONE, KEYBOARD, BACKSPACE, ENTER, SETTINGS, UNDO, CANCEL, SPACE }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Icon icon;
    private String label = "";
    private Runnable repeat;

    KeyView(Context c, Icon icon, String label, String description, int back, OnClickListener l) {
        super(c);
        this.icon = icon;
        this.label = label;
        setContentDescription(description);
        setBackground(Ui.touchable(c, back, 12));
        setOnClickListener(l);
    }

    void set(Icon icon, String label, String description) {
        if (icon == this.icon && description.contentEquals(getContentDescription())) {
            return;
        }
        this.icon = icon;
        this.label = label;
        setContentDescription(description);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED); // some versions don't notice by themselves
        invalidate();
    }

    @Override
    public void setEnabled(boolean on) {
        super.setEnabled(on);
        setAlpha(on ? 1f : 0.35f);
    }

    /** Held down, the key repeats. */
    KeyView repeating() {
        repeat = new Runnable() {
            @Override
            public void run() {
                performClick();
                handler.postDelayed(this, 55);
            }
        };
        return this;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (repeat != null) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                handler.postDelayed(repeat, 420);
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(repeat);
            }
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        paint.setColor(Ui.text);
        if (icon == Icon.NONE) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            float size = 20 * getResources().getDisplayMetrics().scaledDensity;
            paint.setTextSize(size);
            float fits = (w - 12 * d) / Math.max(1, paint.measureText(label));
            paint.setTextSize(size * Math.min(label.length() > 1 ? 0.72f : 1f, fits));
            c.drawText(label, w / 2, h / 2 - (paint.ascent() + paint.descent()) / 2, paint);
            return;
        }
        // icons on a 24 x 24 grid
        c.save();
        c.translate(w / 2, h / 2);
        c.scale(d, d);
        c.translate(-12, -12);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        path.reset();
        switch (icon) {
            case KEYBOARD:
                r.set(2, 5.5f, 22, 18.5f);
                c.drawRoundRect(r, 2.5f, 2.5f, paint);
                for (int i = 0; i < 4; i++) {
                    c.drawPoint(6 + i * 4, 9.5f, paint);
                    c.drawPoint(6 + i * 4, 12.2f, paint);
                }
                c.drawLine(8.5f, 15.3f, 15.5f, 15.3f, paint);
                break;
            case BACKSPACE:
                path.moveTo(8.5f, 5.5f);
                path.lineTo(21.5f, 5.5f);
                path.lineTo(21.5f, 18.5f);
                path.lineTo(8.5f, 18.5f);
                path.lineTo(2.5f, 12);
                path.close();
                path.moveTo(12, 9.3f);
                path.lineTo(17.4f, 14.7f);
                path.moveTo(17.4f, 9.3f);
                path.lineTo(12, 14.7f);
                break;
            case ENTER:
                path.moveTo(20, 6);
                path.lineTo(20, 13);
                path.lineTo(4.5f, 13);
                path.moveTo(9, 8.5f);
                path.lineTo(4.5f, 13);
                path.lineTo(9, 17.5f);
                break;
            case SETTINGS:
                float[] knob = {15.5f, 8, 13.5f};
                for (int i = 0; i < 3; i++) {
                    float y = 6 + i * 6;
                    c.drawLine(3, y, knob[i] - 2.6f, y, paint);
                    c.drawLine(knob[i] + 2.6f, y, 21, y, paint);
                    c.drawCircle(knob[i], y, 2.3f, paint);
                }
                break;
            case UNDO:
                path.moveTo(8.5f, 4.5f);
                path.lineTo(4, 9);
                path.lineTo(8.5f, 13.5f);
                path.moveTo(4, 9);
                path.lineTo(14.5f, 9);
                r.set(9.5f, 9, 19.5f, 19);
                path.arcTo(r, -90, 180);
                path.lineTo(9, 19);
                break;
            case CANCEL:
                path.moveTo(6, 6);
                path.lineTo(18, 18);
                path.moveTo(18, 6);
                path.lineTo(6, 18);
                break;
            case SPACE:
                path.moveTo(1, 11);
                path.lineTo(1, 15);
                path.lineTo(23, 15);
                path.lineTo(23, 11);
                break;
            default:
        }
        c.drawPath(path, paint);
        c.restore();
    }
}
