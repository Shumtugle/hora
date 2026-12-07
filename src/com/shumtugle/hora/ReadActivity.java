package com.shumtugle.hora;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.IOException;

/**
 * Invisible entry point: shared or selected text is read aloud; a shared file goes on the shelf.
 * Through the second entry the text is put into Russian on the phone first.
 */
public final class ReadActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        if (Intent.ACTION_SEND.equals(in.getAction()) && in.getParcelableExtra(Intent.EXTRA_STREAM) != null) {
            // A file: Hora decides where it goes (books or temporary) and opens it, quiet until asked.
            startActivity(new Intent(in).setClass(this, ShelveActivity.class));
            finish();
            return;
        }
        CharSequence text = in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if (text == null) {
            text = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
        }
        if (text != null && text.toString().trim().length() > 0) {
            if (translated(in)) {
                inRussian(text.toString());
            } else {
                VoiceService.speak(this, text.toString());
            }
        }
        finish();
    }

    /** Whether the text came through the entry that puts it into Russian first. */
    private static boolean translated(Intent in) {
        return in.getComponent() != null && in.getComponent().getClassName().endsWith(".ReadTranslated");
    }

    /**
     * Text from another app, put into Russian on the phone and then read aloud. Text already in
     * Russian is read as it is; a bare address is told so; a phone the engine cannot run on reads
     * the text as it came; while the model is still on its way it is fetched, and the text is
     * asked for again.
     */
    private void inRussian(final String text) {
        final Context app = getApplicationContext();
        final String said = text.trim();
        if (Translator.onlyLink(said)) {
            Toast.makeText(app, R.string.translate_link, Toast.LENGTH_LONG).show();
            return;
        }
        if (Translator.russian(said)) {
            VoiceService.speak(app, text);
            return;
        }
        if (!Translator.possible()) {
            Diag.mark(app, "translate: impossible here, " + Translator.why());
            Toast.makeText(app, R.string.translate_impossible, Toast.LENGTH_LONG).show();
            VoiceService.speak(app, text);
            return;
        }
        if (!Translator.ready(app)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String told;
                    try {
                        // A download whose end the app missed is taken up here, or started afresh; while the
                        // receiver unpacks one, this waits for it rather than fetching a second.
                        Translator.finish(app);
                        if (Translator.ready(app)) {
                            told = app.getString(R.string.translate_ready_now);
                        } else {
                            if (!Translator.coming(app)) {
                                Translator.fetch(app);
                            }
                            int mb = Translator.megabytes(app);
                            told = app.getString(R.string.translate_coming, mb > 0 ? String.valueOf(mb) : "");
                        }
                    } catch (IOException | RuntimeException e) {
                        Diag.log(app, "translate: cannot fetch the model", e);
                        told = app.getString(R.string.translate_failed);
                    }
                    toast(app, told);
                }
            }, "translate-fetch").start();
            return;
        }
        Toast.makeText(app, R.string.translating, Toast.LENGTH_SHORT).show();
        // Translated by the voice's service, which keeps its process alive however long it takes.
        VoiceService.speakInRussian(this, text);
    }

    private static void toast(final Context c, final String text) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(c, text, Toast.LENGTH_LONG).show();
            }
        });
    }
}
