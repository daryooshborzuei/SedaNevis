package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** The microphone: hold it while speaking, or tap it to start and again to finish. */
final class MicView extends View {
    interface Actions {
        Dictation.State state();

        void begin();

        void end();

        void cancel();

        /** The finger has gone up early: recording goes on until the next tap. */
        void handsFree();
    }

    private static final int TAP_MS = 350;

    private final MicArt art = new MicArt();
    private final Dictation dictation;
    private final Actions actions;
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
        return actions.state() == Dictation.State.STARTING || actions.state() == Dictation.State.RECORDING;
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
        float big = Math.min(getHeight() / 2f, 72 * d);
        if (art.draw(c, getWidth() / 2f, getHeight() / 2f, big * 0.64f, big, actions.state(), dictation.level)) {
            postInvalidateOnAnimation();
        }
    }
}
