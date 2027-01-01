package io.github.daryooshborzuei.sedanevis;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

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

    /** The app's own language: Persian unless the user chose English. */
    boolean persian() {
        return p.getBoolean("ui_fa", true);
    }

    void persian(boolean v) {
        p.edit().putBoolean("ui_fa", v).apply();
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
