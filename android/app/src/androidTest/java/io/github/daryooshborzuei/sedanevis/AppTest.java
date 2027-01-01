package io.github.daryooshborzuei.sedanevis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.content.res.AssetFileDescriptor;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

/** The engine on recorded speech, and the whole way from the microphone key to the text in a field. */
@RunWith(AndroidJUnit4.class)
public class AppTest {
    private static final String PKG = "io.github.daryooshborzuei.sedanevis";
    private final Instrumentation in = InstrumentationRegistry.getInstrumentation();
    private final Context app = in.getTargetContext();
    private UiDevice ui;

    @Before
    public void device() {
        ui = UiDevice.getInstance(in);
    }

    private short[] wav(String name) throws Exception {
        return TestReceiver.wav(app, name);
    }

    private void shot(String name) {
        in.waitForIdleSync();
        SystemClock.sleep(700);
        File d = app.getExternalFilesDir(null);
        ui.takeScreenshot(new File(d, name + ".png"), 0.35f, 90);
    }

    @Test
    public void a_engine() throws Exception {
        String[] names = {"fa", "en", "vad", "lid"};
        int[] fd = new int[4];
        long[] at = new long[4];
        long[] len = new long[4];
        AssetFileDescriptor[] f = new AssetFileDescriptor[4];
        for (int i = 0; i < 4; i++) {
            f[i] = app.getAssets().openFd(names[i] + ".model");
            fd[i] = f[i].getParcelFileDescriptor().getFd();
            at[i] = f[i].getStartOffset();
            len[i] = f[i].getLength();
        }
        long t = SystemClock.elapsedRealtime();
        long engine = Native.load(fd, at, len);
        Log.i("SedaNevisTest", "load " + (SystemClock.elapsedRealtime() - t) + " ms, native heap " + Debug.getNativeHeapAllocatedSize() / 1000000 + " MB");
        String[][] want = {
                {"fa_gyro_0", "fa", "دانشگاه"}, {"fa_gyro_3", "fa", "همکاران"}, {"en_jfk", "en", "country"}, {"en_lessac_0", "en", "meeting"}, {"fa_long", "fa", "خورشیدی"}};
        for (String[] w : want) {
            short[] x = wav(w[0]);
            long c = Native.clipNew();
            Native.clipPush(c, x, x.length);
            Native.clipEnd(c, false);
            t = SystemClock.elapsedRealtime();
            String s = Native.run(engine, c, null, "");
            Log.i("SedaNevisTest", w[0] + " " + x.length / 16 + " ms of speech in " + (SystemClock.elapsedRealtime() - t) + " ms: " + s);
            Native.clipFree(c);
            assertTrue(s, s.startsWith(w[1] + "\t") && s.contains(w[2]));
        }
        Native.free(engine);
    }

    @Test
    public void b_offline() {
        assertEquals(PackageManager.PERMISSION_DENIED, app.checkSelfPermission("android.permission.INTERNET"));
    }

    private UiObject2 find(androidx.test.uiautomator.BySelector s) {
        UiObject2 o = ui.wait(Until.findObject(s), 15000);
        if (o == null) {
            shot("failed");
        }
        assertNotNull("not on the screen: " + s, o);
        return o;
    }

    private void hold(String clip, int extra) throws Exception {
        short[] x = wav(clip);
        Dictation.testAudio = x;
        Point p = find(By.descStartsWith("میکروفون")).getVisibleCenter();
        ui.executeShellCommand("input swipe " + p.x + " " + p.y + " " + p.x + " " + p.y + " " + (x.length / 16 + extra));
    }

    private String written(String part) {
        find(By.clazz("android.widget.EditText").textContains(part));
        return ui.findObject(By.clazz("android.widget.EditText")).getText();
    }

    @Test
    public void c_keyboard() throws Exception {
        Prefs p = new Prefs(app);
        p.ui("fa");
        p.theme("dark");
        p.lang(null);
        p.words("");
        open();
        find(By.textContains("کیبورد صوتی آفلاین"));
        find(By.textContains("اول اجازهٔ میکروفون"));
        shot("1-setup");
        ui.executeShellCommand("pm grant " + PKG + " android.permission.RECORD_AUDIO");
        // the system needs a moment to notice a keyboard that has just been installed
        String id = PKG + "/.VoiceKeyboard";
        for (int i = 0; i < 20 && !ui.executeShellCommand("settings get secure default_input_method").trim().equals(id); i++) {
            Log.i("SedaNevisTest", ui.executeShellCommand("ime enable " + id).trim() + " | " + ui.executeShellCommand("ime set " + id).trim());
            SystemClock.sleep(1000);
        }
        open();
        find(By.textContains("آماده است."));
        shot("2-ready");
        app.startActivity(new Intent().setClassName(PKG + ".test", PKG + ".FieldActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        find(By.clazz("android.widget.EditText")).click();
        find(By.descStartsWith("میکروفون"));
        shot("3-keyboard");

        // held, Persian
        hold("fa_gyro_0", 1500);
        written("دانشگاه");
        shot("4-persian");
        // held, English, after it: a space between
        hold("en_lessac_0", 1500);
        String s = written("meeting");
        Log.i("SedaNevisTest", "field: " + s);
        assertTrue(s, s.contains("بروم. Hello"));
        // undo takes back the English only
        find(By.desc("برداشتن آخرین متن")).click();
        SystemClock.sleep(800);
        s = ui.findObject(By.clazz("android.widget.EditText")).getText();
        assertTrue(s, s.contains("دانشگاه") && !s.contains("Hello"));

        // tapped: hands-free until the next tap
        Dictation.testAudio = wav("fa_gyro_3");
        find(By.descStartsWith("میکروفون")).click();
        find(By.textContains("دوباره بزنید"));
        SystemClock.sleep(2500);
        shot("5-recording");
        SystemClock.sleep(4000);
        find(By.descStartsWith("میکروفون")).click();
        written("همکاران");

        // cancelled, with the key that takes back at other times
        Point left = find(By.desc("برداشتن آخرین متن")).getVisibleCenter();
        Dictation.testAudio = wav("en_lessac_0");
        find(By.descStartsWith("میکروفون")).click();
        find(By.textContains("دوباره بزنید"));
        SystemClock.sleep(3000);
        ui.click(left.x, left.y);
        SystemClock.sleep(2500);
        s = ui.findObject(By.clazz("android.widget.EditText")).getText();
        assertTrue(s, !s.contains("Hello"));

        // silence
        Dictation.testAudio = new short[16000];
        find(By.descStartsWith("میکروفون")).click();
        SystemClock.sleep(1800);
        find(By.descStartsWith("میکروفون")).click();
        find(By.textContains("گفتاری شنیده نشد"));
        shot("5b-silence");
        Dictation.testAudio = null;

        // the keys follow the theme and the language
        p.theme("light");
        p.ui("en");
        ui.pressBack();
        SystemClock.sleep(800);
        find(By.clazz("android.widget.EditText")).click();
        find(By.descStartsWith("Microphone"));
        shot("5c-light-keyboard");
        int low = find(By.desc("Space")).getVisibleBounds().bottom;
        assertTrue("the last row is behind the system's bar: " + low, low < ui.getDisplayHeight() * 0.96);
        p.theme("dark");
        p.ui("fa");
        ui.pressBack();
    }

    private void open() {
        app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    /** Scrolls the page until `s` is on it. */
    private UiObject2 down(androidx.test.uiautomator.BySelector s) {
        for (int i = 0; i < 12 && !ui.hasObject(s); i++) {
            int x = ui.getDisplayWidth() / 2;
            int h = ui.getDisplayHeight();
            ui.swipe(x, h * 7 / 10, x, h * 4 / 10, 20);
            ui.waitForIdle();
        }
        return find(s);
    }

    @Test
    public void e_look() {
        Prefs p = new Prefs(app);
        p.ui("fa");
        p.theme("dark");
        open();
        find(By.textContains("کیبورد صوتی آفلاین"));
        assertTrue("the trial field is gone", !ui.hasObject(By.clazz("android.widget.EditText")));
        down(By.text("روشن")).click();
        SystemClock.sleep(1500);
        assertEquals("light", p.theme());
        shot("8-light-settings");
        down(By.text("English")).click();
        find(By.textContains("Appearance"));
        assertEquals("en", p.ui());
        down(By.text("Made by Daryoosh Borzuei"));
        shot("9-light-end");
        open();
        find(By.textContains("Offline voice keyboard"));
        shot("7-light-english");
        find(By.text("Turn on")).click();
        find(By.textContains("only through"));
        shot("7b-turn-on");
        find(By.res("android", "button2")).click();
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            p.theme("dark");
            p.ui("fa");
            open();
            find(By.textContains("گزینه خاکستری")).click();
            find(By.textContains("سه‌نقطهٔ"));
            shot("7c-restricted");
            ui.pressBack();
        }
        p.theme("dark");
        p.ui("");
    }

    @Test
    public void d_about() {
        new Prefs(app).ui("fa");
        app.startActivity(new Intent(app, AboutActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        find(By.textContains("داریوش برزوئی"));
        shot("6-about");
        new Prefs(app).theme("light");
        app.startActivity(new Intent(app, AboutActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        SystemClock.sleep(1000);
        find(By.textContains("داریوش برزوئی"));
        shot("6b-about-light");
        new Prefs(app).theme("dark");
    }
}
