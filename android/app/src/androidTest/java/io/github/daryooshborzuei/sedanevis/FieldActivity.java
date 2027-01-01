package io.github.daryooshborzuei.sedanevis;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.EditText;

/** A field to write into, of the system or ("web") of a page. Its text goes to the log. */
public class FieldActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        show(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        show(i);
    }

    private static void log(String s) {
        Log.i("SedaNevisTest", "FIELD [" + s.replace('\n', '|') + "]");
    }

    private void show(Intent i) {
        if (i.hasExtra("web")) {
            WebView w = new WebView(this);
            w.getSettings().setJavaScriptEnabled(true);
            w.setWebChromeClient(new WebChromeClient() {
                @Override
                public boolean onConsoleMessage(ConsoleMessage m) {
                    log(m.message());
                    return true;
                }
            });
            setContentView(w);
            w.loadDataWithBaseURL(null, "<textarea style='width:95%;height:200px;font-size:20px' oninput='console.log(this.value)'></textarea>", "text/html", "utf-8", null);
            w.requestFocus();
            return;
        }
        EditText e = new EditText(this);
        e.setHint("Write here");
        e.setContentDescription("field");
        e.setMinLines(4);
        e.setGravity(Gravity.TOP);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int c, int f) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int c, int f) {}

            @Override
            public void afterTextChanged(Editable s) {
                log(s.toString());
            }
        });
        setContentView(e);
        e.requestFocus();
    }
}
