package io.github.daryooshborzuei.sedanevis;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The keyboard: a microphone and the few keys a dictation needs. */
public final class VoiceKeyboard extends InputMethodService implements Dictation.Listener, MicView.Actions {
    private Prefs prefs;
    private Dictation dictation;
    private TextView status;
    private TextView lang;
    private MicView mic;
    private KeyView undo;
    /** The last text written, for undo. */
    private String last;
    private boolean handsFree;
    private String built;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        dictation = Dictation.get(this);
    }

    /** What the keys were built for: they are built anew when it changes. */
    private String look() {
        return prefs.persian() + " " + prefs.dark();
    }

    private interface Act {
        void run();
    }

    private KeyView key(KeyView.Icon icon, String label, String about, int back, final Act act) {
        return new KeyView(this, icon, label, about, back, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                act.run();
            }
        });
    }

    private KeyView mark(final String s) {
        return key(KeyView.Icon.NONE, s, s, Ui.key, new Act() {
            @Override
            public void run() {
                mark(s, true);
            }
        });
    }

    /** A punctuation mark goes right after the last word. */
    private void mark(String s, boolean close) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            if (close && before != null && before.length() == 1 && before.charAt(0) == ' ') {
                ic.deleteSurroundingText(1, 0);
            }
            ic.commitText(s, 1);
            last = null;
            refresh();
        }
    }

    @Override
    public View onCreateInputView() {
        Ui.load(prefs);
        built = look();
        if (getWindow().getWindow() != null) {
            Ui.bars(getWindow().getWindow(), 0, true, Ui.keyboard, Ui.dark);
        }
        int match = ViewGroup.LayoutParams.MATCH_PARENT;
        int g = Ui.dp(this, 3);
        int keyH = Ui.dp(this, 46);
        int side = Ui.dp(this, 58);

        LinearLayout all = Ui.column(this);
        all.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        all.setBackgroundColor(Ui.keyboard);
        all.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        Ui.fit(all, false);

        LinearLayout top = Ui.row(this);
        lang = Ui.text(this, "", 13, Ui.accent, true);
        lang.setGravity(Gravity.CENTER);
        lang.setBackground(Ui.touchable(this, Ui.key, 18));
        lang.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        lang.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String l = prefs.lang();
                prefs.lang(l == null ? "fa" : l.equals("fa") ? "en" : null);
                refresh();
            }
        });
        status = Ui.text(this, "", 14, Ui.soft, false);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(2);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // screen readers say what happens
        status.setTypeface(Typeface.DEFAULT);
        KeyView settings = key(KeyView.Icon.SETTINGS, "", prefs.tr("تنظیمات", "Settings"), Ui.keyboard, new Act() {
            @Override
            public void run() {
                openApp();
            }
        });
        top.addView(lang, Ui.at(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36), 0, g, 0, g, 0));
        top.addView(status, Ui.at(0, match, 1, g, 0, g, 0));
        top.addView(settings, Ui.at(Ui.dp(this, 48), Ui.dp(this, 40), 0, g, 0, g, 0));
        all.addView(top, Ui.at(match, Ui.dp(this, 44), 0, 0, 0, 0, 0));

        LinearLayout middle = Ui.row(this);
        undo = key(KeyView.Icon.UNDO, "", "", Ui.key, new Act() {
            @Override
            public void run() {
                if (state() != Dictation.State.IDLE) {
                    cancel();
                } else {
                    undo();
                }
            }
        });
        mic = new MicView(this, dictation, this);
        mic.setContentDescription(prefs.tr("میکروفون: شروع و پایان صحبت", "Microphone: start and finish speaking"));
        KeyView delete = key(KeyView.Icon.BACKSPACE, "", prefs.tr("پاک کردن", "Delete"), Ui.key, new Act() {
            @Override
            public void run() {
                last = null;
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                refresh();
            }
        }).repeating();
        middle.addView(undo, Ui.at(side, side, 0, g, 0, g, 0));
        middle.addView(mic, Ui.at(0, match, 1, 0, 0, 0, 0));
        middle.addView(delete, Ui.at(side, side, 0, g, 0, g, 0));
        all.addView(middle, Ui.at(match, Ui.dp(this, 148), 0, 0, 0, 0, 0));

        LinearLayout marks = Ui.row(this);
        for (String s : new String[] {"،", ".", "؟", "!", ":", "؛", ",", "?"}) {
            marks.addView(mark(s), Ui.at(0, match, 1, g, 0, g, 0));
        }
        all.addView(marks, Ui.at(match, Ui.dp(this, 42), 0, 0, 0, 0, 0));

        LinearLayout bottom = Ui.row(this);
        bottom.addView(key(KeyView.Icon.KEYBOARD, "", prefs.tr("کیبورد قبلی", "Previous keyboard"), Ui.key, new Act() {
            @Override
            public void run() {
                previousKeyboard();
            }
        }), Ui.at(side, match, 0, g, 0, g, 0));
        bottom.addView(key(KeyView.Icon.SPACE, "", prefs.tr("فاصله", "Space"), Ui.key, new Act() {
            @Override
            public void run() {
                mark(" ", false);
            }
        }), Ui.at(0, match, 1, g, 0, g, 0));
        bottom.addView(key(KeyView.Icon.ENTER, "", prefs.tr("ورود", "Enter"), Ui.key, new Act() {
            @Override
            public void run() {
                enter();
            }
        }), Ui.at(Ui.dp(this, 78), match, 0, g, 0, g, 0));
        all.addView(bottom, Ui.at(match, keyH, 0, 0, Ui.dp(this, 6), 0, 0));
        refresh();
        return all;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (!look().equals(built)) {
            setInputView(onCreateInputView());
        }
        dictation.prepare();
        if (!restarting) {
            last = null;
        }
        refresh();
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        if (state() != Dictation.State.WORKING) {
            dictation.cancel(this); // never listens behind a closed keyboard
        }
    }

    @Override
    public void onDestroy() {
        dictation.cancel(this);
        super.onDestroy();
    }

    /** Typing is done in the app's own field, also on a small screen in landscape. */
    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    private void refresh() {
        if (status == null) {
            return;
        }
        Dictation.State s = state();
        String l = prefs.lang();
        lang.setText(l == null ? prefs.tr("خودکار", "Auto") : l.equals("fa") ? "فارسی" : "English");
        boolean busy = s != Dictation.State.IDLE;
        undo.set(busy ? KeyView.Icon.CANCEL : KeyView.Icon.UNDO, "", busy ? prefs.tr("انصراف", "Cancel") : prefs.tr("برداشتن آخرین متن", "Take back the last text"));
        undo.setEnabled(busy || last != null);
        switch (s) {
            case STARTING:
                status.setText(prefs.tr("روشن شدن میکروفون…", "Starting the microphone…"));
                break;
            case RECORDING:
                status.setText(handsFree
                        ? prefs.tr("صحبت کنید؛ برای پایان دوباره بزنید", "Speak; tap again to finish")
                        : prefs.tr("صحبت کنید و بعد رها کنید", "Speak, then release"));
                break;
            case WORKING:
                status.setText(prefs.tr("در حال نوشتن…", "Writing…"));
                break;
            default:
                status.setText(prefs.tr("نگه دارید و صحبت کنید", "Hold and speak"));
        }
        mic.invalidate();
    }

    // the microphone

    @Override
    public Dictation.State state() {
        return dictation.state(this);
    }

    @Override
    public void begin() {
        handsFree = false;
        dictation.start(this, false);
    }

    @Override
    public void end() {
        dictation.stop(this);
    }

    @Override
    public void cancel() {
        dictation.cancel(this);
    }

    @Override
    public void handsFree() {
        handsFree = true;
        refresh();
    }

    // the answers

    @Override
    public void onState(Dictation.State s) {
        refresh();
    }

    @Override
    public void onText(String text) {
        InputConnection ic = isInputViewShown() ? getCurrentInputConnection() : null;
        if (ic == null) {
            // the keyboard was closed meanwhile: don't lose the text
            ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            c.setPrimaryClip(ClipData.newPlainText("SedaNevis", text));
            Toast.makeText(this, prefs.tr("متن در کلیپ‌بورد است", "The text is on the clipboard"), Toast.LENGTH_LONG).show();
            return;
        }
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        last = (Dictation.space(before) ? " " : "") + text;
        ic.commitText(last, 1);
        refresh();
        if (prefs.back()) {
            previousKeyboard();
        }
    }

    @Override
    public void onProblem(Dictation.Problem p) {
        status.setText(Dictation.say(prefs, p));
        if (p == Dictation.Problem.NO_PERMISSION) {
            openApp();
        }
    }

    // the keys

    private void undo() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && last != null) {
            CharSequence before = ic.getTextBeforeCursor(last.length(), 0);
            if (before != null && last.contentEquals(before)) {
                ic.deleteSurroundingText(last.length(), 0);
            }
        }
        last = null;
        refresh();
    }

    private void enter() {
        last = null;
        if (!sendDefaultEditorAction(true)) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
        refresh();
    }

    @SuppressWarnings("deprecation")
    private void previousKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean done = Build.VERSION.SDK_INT >= 28
                ? switchToPreviousInputMethod()
                : imm.switchToLastInputMethod(getWindow().getWindow().getAttributes().token);
        if (!done) {
            imm.showInputMethodPicker();
        }
    }

    private void openApp() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
