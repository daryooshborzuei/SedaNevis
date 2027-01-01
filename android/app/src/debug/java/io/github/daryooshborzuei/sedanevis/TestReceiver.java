package io.github.daryooshborzuei.sedanevis;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Debug builds only: lets test-floating.sh speak recorded sentences, change settings and ask where the button is. */
public final class TestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            Prefs p = new Prefs(c);
            if (i.hasExtra("wav")) {
                Dictation.testAudio = wav(c, i.getStringExtra("wav"));
            }
            if (i.hasExtra("theme")) {
                p.theme(i.getStringExtra("theme"));
            }
            if (i.hasExtra("ui")) {
                p.ui(i.getStringExtra("ui"));
            }
            if (i.hasExtra("auto")) {
                p.floatAuto(i.getBooleanExtra("auto", true));
            }
            if (i.hasExtra("with_keyboard")) {
                p.floatWithKeyboard(i.getBooleanExtra("with_keyboard", false));
            }
            if (i.hasExtra("shown")) {
                p.floatShown(i.getBooleanExtra("shown", true));
            }
            FloatingService s = FloatingService.instance;
            if (s != null) {
                s.update();
            }
            WindowManager.LayoutParams at = s == null || s.button == null ? null : s.at;
            Log.i("SedaNevisTest", "BUTTON " + i.getStringExtra("n") + " " + (s == null ? "off" : at == null ? "hidden" : (at.x + at.width / 2) + " " + (at.y + at.height / 2)));
        } catch (Exception e) {
            Log.e("SedaNevisTest", "receiver", e);
        }
    }

    static short[] wav(Context c, String name) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (InputStream i = c.getAssets().open(name + ".wav")) {
            byte[] b = new byte[65536];
            for (int n; (n = i.read(b)) > 0; ) {
                o.write(b, 0, n);
            }
        }
        byte[] b = o.toByteArray();
        int at = 12;
        while (b[at] != 'd' || b[at + 1] != 'a' || b[at + 2] != 't' || b[at + 3] != 'a') {
            at++;
        }
        short[] x = new short[(b.length - at - 8) / 2];
        for (int i = 0; i < x.length; i++) {
            x[i] = (short) ((b[at + 8 + 2 * i] & 0xFF) | b[at + 9 + 2 * i] << 8);
        }
        return x;
    }
}
