package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;

/** The settings, kept on the phone only. */
final class Prefs {
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** "fa", "en" or null: detect it. */
    String lang() {
        return p.getString("lang", null);
    }

    void lang(String v) {
        p.edit().putString("lang", v).apply();
    }

    /** One word or name per line. */
    String words() {
        return p.getString("words", "");
    }

    void words(String v) {
        p.edit().putString("words", v).apply();
    }

    /** The app's own language: "fa", "en", or "" for the phone's. */
    String ui() {
        if (p.contains("ui_fa")) { // chosen in version 1.0
            return p.getBoolean("ui_fa", true) ? "fa" : "en";
        }
        return p.getString("ui", "");
    }

    void ui(String v) {
        p.edit().remove("ui_fa").putString("ui", v).apply();
    }

    boolean persian() {
        String v = ui();
        return (v.isEmpty() ? Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage() : v).equals("fa");
    }

    /** "dark", "light", or "" for the phone's. */
    String theme() {
        return p.getString("theme", "dark");
    }

    void theme(String v) {
        p.edit().putString("theme", v).apply();
    }

    boolean dark() {
        String v = theme();
        return v.isEmpty()
                ? (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                : v.equals("dark");
    }

    // the floating button

    /** False: put away by dragging it to the cross. */
    boolean floatShown() {
        return p.getBoolean("float_shown", true);
    }

    void floatShown(boolean v) {
        p.edit().putBoolean("float_shown", v).apply();
    }

    /** Only while a keyboard is open, else always. */
    boolean floatWithKeyboard() {
        return p.getBoolean("float_keyboard", false);
    }

    void floatWithKeyboard(boolean v) {
        p.edit().putBoolean("float_keyboard", v).apply();
    }

    /** Finish by itself when the user falls silent. */
    boolean floatAuto() {
        return p.getBoolean("float_auto", true);
    }

    void floatAuto(boolean v) {
        p.edit().putBoolean("float_auto", v).apply();
    }

    boolean floatRight() {
        return p.getBoolean("float_right", true);
    }

    /** The height of its middle, 0 (top) .. 1. */
    float floatHeight() {
        return p.getFloat("float_y", 0.42f);
    }

    void floatAt(boolean right, float y) {
        p.edit().putBoolean("float_right", right).putFloat("float_y", y).apply();
    }

    /** Return to the previous keyboard once a text is written. */
    boolean back() {
        return p.getBoolean("back", false);
    }

    void back(boolean v) {
        p.edit().putBoolean("back", v).apply();
    }

    String tr(String fa, String en) {
        return persian() ? fa : en;
    }

    static String digits(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            b.append(c >= '0' && c <= '9' ? (char) ('۰' + c - '0') : c == '.' ? '٫' : c);
        }
        return b.toString();
    }
}
