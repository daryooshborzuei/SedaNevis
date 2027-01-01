package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Collections;

/** The floating button. Tap: start, tap again: finish. Hold: speak while it is held. Drag: move it. */
final class FloatView extends View {
    interface Actions {
        Dictation.State state();

        float level();

        void tap();

        /** Held down: true if a dictation has begun. */
        boolean hold();

        void release(boolean cancel);

        /** True if it may be moved now. */
        boolean dragFrom();

        void dragTo(float x, float y);

        void drop(float x, float y);
    }

    private static final int HOLD_MS = 320;
    /** Faint at rest, so that what is below can be read. */
    private static final float FAINT = 0.45f;

    private final MicArt art = new MicArt();
    private final Actions actions;
    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            if (actions.hold()) {
                mode = Mode.HOLD;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        }
    };

    private enum Mode { NONE, DOWN, HOLD, DRAG, OVER }

    private Mode mode = Mode.NONE;
    private float downX;
    private float downY;
    /** From the finger to the middle of the button. */
    private float offX;
    private float offY;

    FloatView(Context c, Actions a) {
        super(c);
        actions = a;
        setClickable(true);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        actions.tap();
        return true;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (Build.VERSION.SDK_INT >= 29) { // dragging it from the edge is not the "back" gesture
            setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, r - l, b - t)));
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getRawX();
        float y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = Mode.DOWN;
                downX = x;
                downY = y;
                offX = getWidth() / 2f - e.getX();
                offY = getHeight() / 2f - e.getY();
                postDelayed(hold, HOLD_MS);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                double far = Math.hypot(x - downX, y - downY);
                if (mode == Mode.DOWN && far > 1.5 * ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    removeCallbacks(hold);
                    mode = actions.dragFrom() ? Mode.DRAG : Mode.OVER;
                }
                if (mode == Mode.DRAG) {
                    actions.dragTo(x + offX, y + offY);
                } else if (mode == Mode.HOLD && far > Ui.dp(getContext(), 140)) {
                    mode = Mode.OVER;
                    actions.release(true);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                Mode m = mode;
                mode = Mode.NONE;
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (m == Mode.DOWN && up) {
                    performClick();
                } else if (m == Mode.HOLD) {
                    actions.release(!up);
                } else if (m == Mode.DRAG) {
                    actions.drop(x + offX, y + offY);
                }
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(hold);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        Dictation.State s = actions.state();
        setAlpha(s == Dictation.State.IDLE && mode == Mode.NONE ? FAINT : 1f);
        float big = Math.min(getWidth(), getHeight()) / 2f;
        float body = Math.min(big - 3 * d, (s == Dictation.State.IDLE ? 21 : 25) * d);
        if (art.draw(c, getWidth() / 2f, getHeight() / 2f, body, big, s, actions.level())) {
            postInvalidateOnAnimation();
        }
    }

    /** Where the button is dropped to put it away. */
    static final class Bin extends View {
        /** The middle of its circle, from the top in dp. */
        static final int MIDDLE = 36;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String label;
        boolean hot;
        Point middle;

        Bin(Context c, String label) {
            super(c);
            this.label = label;
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float x = getWidth() / 2f;
            float y = MIDDLE * d;
            float r = (hot ? 34 : 27) * d;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(hot ? Ui.RED : 0xE6202428);
            c.drawCircle(x, y, r, paint);
            paint.setColor(Ui.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.4f * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            float k = 8 * d;
            c.drawLine(x - k, y - k, x + k, y + k, paint);
            c.drawLine(x - k, y + k, x + k, y - k, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(14 * d);
            paint.setShadowLayer(4 * d, 0, 0, 0xFF000000);
            c.drawText(label, x, 92 * d, paint);
            paint.clearShadowLayer();
        }
    }
}
