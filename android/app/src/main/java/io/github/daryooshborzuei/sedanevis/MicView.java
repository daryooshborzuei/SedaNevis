package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** The microphone: hold it while speaking, or tap it to start and again to finish. */
final class MicView extends View {
    interface Actions {
        void begin();

        void end();

        void cancel();

        /** The finger has gone up early: recording goes on until the next tap. */
        void handsFree();
    }

    private static final int TAP_MS = 350;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Dictation dictation;
    private final Actions actions;
    private float shown;
    private long downAt;
    private boolean held;

    MicView(Context c, Dictation d, Actions a) {
        super(c);
        dictation = d;
        actions = a;
        setClickable(true);
        setFocusable(true);
    }

    private boolean recording() {
        return dictation.state() == Dictation.State.STARTING || dictation.state() == Dictation.State.RECORDING;
    }

    /** From an accessibility service: every tap starts or finishes. */
    @Override
    public boolean performClick() {
        super.performClick();
        if (recording()) {
            actions.end();
        } else {
            actions.begin();
            if (recording()) {
                actions.handsFree();
            }
        }
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float d = getResources().getDisplayMetrics().density;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (Math.hypot(e.getX() - getWidth() / 2f, e.getY() - getHeight() / 2f) > 66 * d) {
                    return false;
                }
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (recording()) {
                    held = false;
                    actions.end();
                } else {
                    downAt = SystemClock.elapsedRealtime();
                    actions.begin();
                    held = recording();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (held && recording() && Math.hypot(e.getX() - getWidth() / 2f, e.getY() - getHeight() / 2f) > 130 * d) {
                    held = false;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    actions.cancel();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (held && recording()) {
                    if (SystemClock.elapsedRealtime() - downAt < TAP_MS) {
                        actions.handsFree();
                    } else {
                        actions.end();
                    }
                }
                held = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (held && recording()) {
                    actions.cancel();
                }
                held = false;
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float x = getWidth() / 2f;
        float y = getHeight() / 2f;
        float big = Math.min(getHeight() / 2f, 72 * d);
        float body = big * 0.64f;
        Dictation.State s = dictation.state();
        float want = 0;
        if (s == Dictation.State.RECORDING) {
            double db = 20 * Math.log10(Math.max(dictation.level, 1e-5));
            want = (float) Math.max(0, Math.min(1, (db + 50) / 42)); // -50 dB .. -8 dB
        }
        shown += (want - shown) * (want > shown ? 0.5f : 0.12f);
        int color = recording() ? Ui.RED : Ui.TEAL;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        if (recording()) {
            paint.setAlpha(38);
            c.drawCircle(x, y, body + (big - body) * (0.25f + 0.75f * shown), paint);
            paint.setAlpha(64);
            c.drawCircle(x, y, body + (big - body) * (0.1f + 0.45f * shown), paint);
        } else {
            paint.setAlpha(30);
            c.drawCircle(x, y, body * 1.16f, paint);
        }
        paint.setColor(s == Dictation.State.WORKING ? Ui.KEY : s == Dictation.State.STARTING ? 0xFF9A5650 : color);
        c.drawCircle(x, y, body, paint);

        if (s == Dictation.State.WORKING) {
            double t = SystemClock.uptimeMillis() / 160.0;
            for (int i = -1; i <= 1; i++) {
                paint.setColor(Ui.TEAL);
                paint.setAlpha((int) (90 + 165 * Math.max(0, Math.sin(t - i * 0.9))));
                c.drawCircle(x + i * body * 0.38f, y, body * 0.12f, paint);
            }
        } else {
            float k = body / 37f; // the microphone of the program's icon
            paint.setColor(recording() ? 0xFFFFFFFF : Ui.DARK);
            r.set(x - 7.5f * k, y - 22 * k, x + 7.5f * k, y + 5 * k);
            c.drawRoundRect(r, 7.5f * k, 7.5f * k, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(3.2f * k);
            r.set(x - 13 * k, y - 14.5f * k, x + 13 * k, y + 11.5f * k);
            c.drawArc(r, 0, 180, false, paint);
            c.drawLine(x, y + 11.5f * k, x, y + 18.5f * k, paint);
            c.drawLine(x - 7 * k, y + 19 * k, x + 7 * k, y + 19 * k, paint);
        }
        if (s != Dictation.State.IDLE || shown > 0.01f) {
            postInvalidateOnAnimation();
        }
    }
}
