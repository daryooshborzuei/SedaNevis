package io.github.daryooshborzuei.sedanevis;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.InputMethod;
import android.annotation.TargetApi;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.SurroundingText;

/** Puts a text at the cursor of the app in front, whichever keyboard is in use. */
final class Writer {
    private static final String TAG = "SedaNevis";

    private Writer() {}

    static boolean write(AccessibilityService s, String text) {
        if (Build.VERSION.SDK_INT >= 33 && Api33.write(s, text)) {
            return true;
        }
        AccessibilityNodeInfo n = s.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (n == null || !n.isEditable()) {
            return false;
        }
        // before Android 8 an empty field gives its hint as its text, and there is no telling
        CharSequence old = Build.VERSION.SDK_INT >= 26 && !n.isShowingHintText() && n.getText() != null ? n.getText() : "";
        int a = n.getTextSelectionStart();
        int b = n.getTextSelectionEnd();
        boolean known = Build.VERSION.SDK_INT >= 26 && !n.isPassword() && (old.length() == 0 || a >= 0 && b >= 0 && Math.max(a, b) <= old.length());
        int from = Math.max(0, Math.min(a, b));
        int to = Math.max(0, Math.max(a, b));
        if (old.length() == 0) {
            from = to = 0;
        }
        String add = known && Dictation.space(old.subSequence(0, from)) ? " " + text : text;
        if (known) {
            Bundle v = new Bundle();
            v.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old.subSequence(0, from) + add + old.subSequence(to, old.length()));
            if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, v)) {
                Bundle c = new Bundle();
                c.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, from + add.length());
                c.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, from + add.length());
                n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, c);
                Log.i(TAG, "written: set text");
                return true;
            }
        }
        return paste(s, n, add);
    }

    private static boolean paste(AccessibilityService s, AccessibilityNodeInfo n, String text) {
        final ClipboardManager c = (ClipboardManager) s.getSystemService(Context.CLIPBOARD_SERVICE);
        // what the user had copied can be put back only where Android still lets us read it
        final ClipData before = Build.VERSION.SDK_INT < 29 ? c.getPrimaryClip() : null;
        copy(s, text);
        if (!n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            return false;
        }
        Log.i(TAG, "written: paste");
        if (before != null) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    c.setPrimaryClip(before);
                }
            }, 1000);
        }
        return true;
    }

    static void copy(Context s, String text) {
        ((ClipboardManager) s.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("SedaNevis", text));
    }

    /** From Android 13 on an accessibility service can write next to the keyboard in use, as a keyboard does. */
    @TargetApi(33)
    private static final class Api33 {
        static boolean write(AccessibilityService s, String text) {
            InputMethod im = s.getInputMethod();
            if (im == null || !im.getCurrentInputStarted()) {
                return false;
            }
            InputMethod.AccessibilityInputConnection ic = im.getCurrentInputConnection();
            if (ic == null) {
                return false;
            }
            SurroundingText t = ic.getSurroundingText(1, 0, 0);
            int from = t == null ? 0 : Math.max(0, Math.min(t.getSelectionStart(), t.getSelectionEnd()));
            boolean space = t != null && Dictation.space(t.getText().subSequence(0, Math.min(from, t.getText().length())));
            ic.commitText(space ? " " + text : text, 1, null);
            Log.i(TAG, "written: input connection");
            return true;
        }
    }
}
