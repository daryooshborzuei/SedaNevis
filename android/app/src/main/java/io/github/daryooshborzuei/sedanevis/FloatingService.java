package io.github.daryooshborzuei.sedanevis;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * The floating button: dictation with whatever keyboard the user has. An accessibility service, because only that may
 * write into the field of another app. It asks Android for nothing but the coming and going of windows (to keep clear
 * of the keyboard), and looks at a field only at the moment a dictation is written into it.
 */
public final class FloatingService extends AccessibilityService implements Dictation.Listener, FloatView.Actions {
    /** While the user has the service turned on. */
    static FloatingService instance;

    private static final int REST = 52;
    private static final int ACTIVE = 84;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private Dictation dictation;
    private WindowManager wm;
    // package-private: the tests ask where it is
    FloatView button;
    WindowManager.LayoutParams at;
    private LinearLayout pill;
    private TextView say;
    private KeyView cross;
    private FloatView.Bin bin;
    /** Where the open keyboard is, or null. */
    private Rect keyboard;
    private boolean holding;
    private boolean dragging;
    private final Runnable hush = new Runnable() {
        @Override
        public void run() {
            removePill();
        }
    };
    private final Runnable look = new Runnable() {
        @Override
        public void run() {
            lookForKeyboard();
        }
    };
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                dictation.cancel(FloatingService.this); // never listens in the pocket
            }
            update();
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = new Prefs(this);
        dictation = Dictation.get(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screen, f);
        instance = this;
        lookForKeyboard();
        update();
    }

    @Override
    public boolean onUnbind(Intent i) {
        end();
        return super.onUnbind(i);
    }

    @Override
    public void onDestroy() {
        end();
        super.onDestroy();
    }

    private void end() {
        if (instance != this) {
            return;
        }
        instance = null;
        dictation.cancel(this);
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(screen);
        removePill();
        removeButton();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        main.removeCallbacks(look);
        main.postDelayed(look, 120); // the keyboard slides in
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                update();
            }
        }, 200);
    }

    private void lookForKeyboard() {
        Rect found = null;
        List<AccessibilityWindowInfo> all = getWindows();
        if (all != null) {
            for (AccessibilityWindowInfo w : all) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    Rect r = new Rect();
                    w.getBoundsInScreen(r);
                    if (r.height() > dp(60)) {
                        found = r;
                    }
                }
            }
        }
        if (found == null ? keyboard != null : !found.equals(keyboard)) {
            keyboard = found;
            update();
        }
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private boolean busy() {
        return dictation.state(this) != Dictation.State.IDLE;
    }

    /** Brings the button in line with the settings, the theme and the screen. */
    void update() {
        if (instance != this || dragging) {
            return;
        }
        Ui.load(prefs);
        boolean locked = ((KeyguardManager) getSystemService(KEYGUARD_SERVICE)).isKeyguardLocked();
        boolean show = prefs.floatShown() && !locked && (!prefs.floatWithKeyboard() || keyboard != null || busy() || pill != null);
        if (!show) {
            if (locked) {
                dictation.cancel(this);
            }
            removePill();
            removeButton();
            return;
        }
        if (button == null) {
            button = new FloatView(this, this);
            at = window(0);
            place();
            wm.addView(button, at);
        } else {
            place();
            wm.updateViewLayout(button, at);
        }
        button.setContentDescription(prefs.tr("صدانویس: شروع و پایان صحبت", "SedaNevis: start and finish speaking"));
        button.invalidate();
        if (pill != null) {
            placePill();
        }
    }

    private WindowManager.LayoutParams window(int more) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | more,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            p.setFitInsetsTypes(0); // positions are those of the whole screen
        }
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    /** The part of the screen without the system's bars. */
    @SuppressWarnings("deprecation")
    private Rect space() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics m = wm.getCurrentWindowMetrics();
            Insets i = m.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Rect r = new Rect(m.getBounds());
            r.left += i.left;
            r.top += i.top;
            r.right -= i.right;
            r.bottom -= i.bottom;
            return r;
        }
        Point p = new Point();
        wm.getDefaultDisplay().getSize(p);
        return new Rect(0, dp(24), p.x, p.y);
    }

    private void place() {
        Rect s = space();
        int size = dp(busy() ? ACTIVE : REST);
        int y = Math.round(s.top + s.height() * prefs.floatHeight());
        if (keyboard != null) {
            y = Math.min(y, keyboard.top - dp(REST) / 2 - dp(10)); // not over the keys
        }
        y = Math.max(s.top + dp(REST) / 2, Math.min(s.bottom - dp(REST) / 2, y));
        at.width = size;
        at.height = size;
        at.x = prefs.floatRight() ? s.right - size - dp(1) : s.left + dp(1);
        at.y = y - size / 2;
    }

    private void removeButton() {
        if (button != null) {
            wm.removeViewImmediate(button);
            button = null;
        }
        removeBin();
    }

    // the words next to the button, with a cross to cancel

    private void tell(String s, boolean canCancel, int forMs) {
        main.removeCallbacks(hush);
        if (button == null) { // it has gone with the keyboard meanwhile
            if (forMs > 0) {
                Toast.makeText(this, s, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (pill == null) {
            pill = Ui.row(this);
            pill.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            pill.setPadding(dp(14), 0, dp(4), 0);
            pill.setElevation(dp(4));
            pill.setBackground(Ui.box(this, Ui.card, 24));
            say = Ui.text(this, "", 14, Ui.text, false);
            say.setMaxWidth(dp(210));
            say.setMaxLines(3);
            say.setPadding(0, dp(6), dp(10), dp(6));
            say.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            pill.addView(say, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cross = new KeyView(this, KeyView.Icon.CANCEL, "", prefs.tr("انصراف", "Cancel"), Ui.button, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dictation.cancel(FloatingService.this);
                }
            });
            cross.setBackground(Ui.touchable(this, Ui.button, 20));
            pill.addView(cross, new LinearLayout.LayoutParams(dp(40), dp(40)));
            pill.setMinimumHeight(dp(48));
            say.setText(s);
            cross.setVisibility(canCancel ? View.VISIBLE : View.GONE);
            wm.addView(pill, pillAt());
        } else {
            say.setText(s);
            cross.setVisibility(canCancel ? View.VISIBLE : View.GONE);
            placePill();
        }
        if (forMs > 0) {
            main.postDelayed(hush, forMs);
        }
    }

    private WindowManager.LayoutParams pillAt() {
        WindowManager.LayoutParams p = window(0);
        pill.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        p.x = prefs.floatRight() ? at.x - pill.getMeasuredWidth() - dp(2) : at.x + at.width + dp(2);
        p.y = at.y + at.height / 2 - pill.getMeasuredHeight() / 2;
        return p;
    }

    private void placePill() {
        wm.updateViewLayout(pill, pillAt());
    }

    private void removePill() {
        main.removeCallbacks(hush);
        if (pill != null) {
            wm.removeViewImmediate(pill);
            pill = null;
            if (button != null) {
                update();
            }
        }
    }

    // the finger on the button

    @Override
    public Dictation.State state() {
        return dictation.state(this);
    }

    @Override
    public float level() {
        return dictation.level;
    }

    @Override
    public void tap() {
        Dictation.State s = state();
        if (s == Dictation.State.IDLE) {
            holding = false;
            dictation.start(this, prefs.floatAuto());
        } else if (s != Dictation.State.WORKING) {
            dictation.stop(this);
        }
    }

    @Override
    public boolean hold() {
        if (state() != Dictation.State.IDLE) {
            return false;
        }
        holding = true;
        dictation.start(this, false);
        return state() != Dictation.State.IDLE;
    }

    @Override
    public void release(boolean cancel) {
        if (cancel) {
            dictation.cancel(this);
        } else {
            dictation.stop(this);
        }
    }

    @Override
    public boolean dragFrom() {
        if (busy()) {
            return false;
        }
        dragging = true;
        removePill();
        Rect s = space();
        bin = new FloatView.Bin(this, prefs.tr("پنهان کردن", "Hide"));
        WindowManager.LayoutParams p = window(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.width = dp(120);
        p.height = dp(110);
        p.x = s.centerX() - p.width / 2;
        p.y = s.bottom - p.height - dp(24);
        bin.middle = new Point(s.centerX(), p.y + dp(FloatView.Bin.MIDDLE));
        wm.addView(bin, p);
        return true;
    }

    @Override
    public void dragTo(float x, float y) {
        at.x = Math.round(x) - at.width / 2;
        at.y = Math.round(y) - at.height / 2;
        wm.updateViewLayout(button, at);
        boolean over = overBin(x, y);
        if (over != bin.hot) {
            bin.hot = over;
            bin.invalidate();
            if (over) {
                button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        }
    }

    private boolean overBin(float x, float y) {
        return Math.hypot(x - bin.middle.x, y - bin.middle.y) < dp(76);
    }

    @Override
    public void drop(float x, float y) {
        dragging = false;
        boolean over = bin != null && overBin(x, y);
        removeBin();
        if (over) {
            prefs.floatShown(false);
            Toast.makeText(this, prefs.tr("دکمه پنهان شد؛ از برنامهٔ صدانویس دوباره نمایشش دهید", "Hidden; show it again from the SedaNevis app"),
                    Toast.LENGTH_LONG).show();
        } else {
            Rect s = space();
            prefs.floatAt(x > s.centerX(), Math.max(0, Math.min(1, (y - s.top) / s.height())));
        }
        update();
    }

    private void removeBin() {
        if (bin != null) {
            wm.removeViewImmediate(bin);
            bin = null;
        }
    }

    // the dictation

    @Override
    public void onState(Dictation.State s) {
        if (instance != this) {
            return;
        }
        switch (s) {
            case STARTING:
                update();
                tell(prefs.tr("روشن شدن میکروفون…", "Starting the microphone…"), true, 0);
                break;
            case RECORDING:
                tell(holding ? prefs.tr("صحبت کنید و بعد رها کنید", "Speak, then release")
                        : prefs.floatAuto() ? prefs.tr("صحبت کنید…", "Speak…")
                        : prefs.tr("صحبت کنید؛ برای پایان دوباره بزنید", "Speak; tap again to finish"), true, 0);
                break;
            case WORKING:
                tell(prefs.tr("در حال نوشتن…", "Writing…"), true, 0);
                break;
            default:
                removePill();
                update();
        }
    }

    @Override
    public void onText(String text) {
        if (instance == this && !Writer.write(this, text)) {
            Writer.copy(this, text);
            tell(prefs.tr("جای نوشتن پیدا نشد؛ متن کپی شد و می‌توانید بچسبانیدش", "No text field was found; the text is copied, ready to paste"), false, 4500);
        }
    }

    @Override
    public void onProblem(Dictation.Problem p) {
        if (instance != this) {
            return;
        }
        tell(Dictation.say(prefs, p), false, 3000);
        if (p == Dictation.Problem.NO_PERMISSION) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
