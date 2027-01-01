package io.github.daryooshborzuei.sedanevis;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;

/** Draws the microphone in its disc: at rest, listening (rings follow the voice), or at work. */
final class MicArt {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float shown;

    /** Disc of radius `body` at (x, y), rings up to `big`. True while it moves and must be drawn again. */
    boolean draw(Canvas c, float x, float y, float body, float big, Dictation.State s, float level) {
        boolean on = s == Dictation.State.STARTING || s == Dictation.State.RECORDING;
        float want = 0;
        if (s == Dictation.State.RECORDING) {
            double db = 20 * Math.log10(Math.max(level, 1e-5));
            want = (float) Math.max(0, Math.min(1, (db + 50) / 42)); // -50 dB .. -8 dB
        }
        shown += (want - shown) * (want > shown ? 0.5f : 0.12f);
        int color = on ? Ui.RED : Ui.teal;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        if (on) {
            paint.setAlpha(42);
            c.drawCircle(x, y, body + (big - body) * (0.25f + 0.75f * shown), paint);
            paint.setAlpha(68);
            c.drawCircle(x, y, body + (big - body) * (0.1f + 0.45f * shown), paint);
        } else {
            paint.setAlpha(30);
            c.drawCircle(x, y, Math.min(big, body * 1.16f), paint);
        }
        paint.setColor(s == Dictation.State.WORKING ? Ui.button : s == Dictation.State.STARTING ? 0xFFA9625B : color);
        c.drawCircle(x, y, body, paint);

        if (s == Dictation.State.WORKING) {
            double t = SystemClock.uptimeMillis() / 160.0;
            for (int i = -1; i <= 1; i++) {
                paint.setColor(Ui.accent);
                paint.setAlpha((int) (90 + 165 * Math.max(0, Math.sin(t - i * 0.9))));
                c.drawCircle(x + i * body * 0.38f, y, body * 0.12f, paint);
            }
        } else {
            float k = body / 37f; // the microphone of the program's icon
            paint.setColor(on ? 0xFFFFFFFF : Ui.onTeal);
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
        return s != Dictation.State.IDLE || shown > 0.01f;
    }
}
