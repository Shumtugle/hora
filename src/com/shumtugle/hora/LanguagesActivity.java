package com.shumtugle.hora;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;

/**
 * The voice and the languages it reads in. The voice itself (the native
 * speech model) and each further language are fetched separately from the
 * app, by Wi-Fi unless asked otherwise, or taken from a file. The room only
 * says what is there and what can be done next.
 */
public final class LanguagesActivity extends Activity {
    private static final int PICK_VOICE = 71;
    private static final int PICK_ENGLISH = 72;
    private static final int PICK_DECODER = 73;
    private static final int PICK_STRESS = 74;
    private static final int PICK_HEAR = 75;

    private int built;
    private PackPanel voice;
    private PackPanel english;
    private PackPanel decoder;
    private PackPanel stress;
    private PackPanel hear;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        built = Ui.prepare(this);
        LinearLayout list = Kit.room(this, getString(R.string.lang_title));
        list.addView(Kit.lead(this, getString(R.string.lang_lead)));
        list.addView(Kit.section(this, getString(R.string.lang_russian)));
        voice = new PackPanel(this, LanguagePack.NATIVE, PICK_VOICE, 100, R.string.voice_pack_bad_file,
                R.string.voice_pack_note, false, null);
        list.addView(voice.view(), Kit.wide());
        list.addView(Kit.section(this, getString(R.string.lang_english)));
        english = new PackPanel(this, LanguagePack.ENGLISH, PICK_ENGLISH, 100, R.string.lang_bad_file,
                R.string.lang_not_yet, true, null);
        list.addView(english.view(), Kit.wide());
        // Parts fetched apart from the voice: the large stress list and the microphone's recognizer.
        list.addView(Kit.section(this, getString(R.string.stress_download_title)));
        stress = new PackPanel(this, "stress", PackPanel.piece(Piece.STRESS), PICK_STRESS,
                Piece.STRESS.megabytes(this), R.string.piece_bad_file, R.string.stress_note, true, null);
        list.addView(stress.view(), Kit.wide());
        list.addView(Kit.section(this, getString(R.string.hear_download_title)));
        hear = new PackPanel(this, "hear", PackPanel.piece(Piece.HEAR), PICK_HEAR,
                Piece.HEAR.megabytes(this), R.string.piece_bad_file, R.string.hear_note, true, null);
        list.addView(hear.view(), Kit.wide());
        // The full sound decoder: fetched on its own; the switch for it is in Settings, under Reading,
        // while the developer room is open. Outside the room neither is offered.
        decoder = new PackPanel(this, LanguagePack.DECODER, PICK_DECODER, 20, R.string.decoder_pack_bad_file,
                0, true, null);
        if (Beta.open(this)) {
            list.addView(Kit.section(this, getString(R.string.lab_decoder)));
            list.addView(decoder.view(), Kit.wide());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Ui.stale(this, built)) {
            return;
        }
        voice.resume();
        english.resume();
        decoder.resume();
        stress.resume();
        hear.resume();
    }

    @Override
    protected void onPause() {
        voice.pause();
        english.pause();
        decoder.pause();
        stress.pause();
        hear.pause();
        super.onPause();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (!voice.result(request, result, data) && !english.result(request, result, data)
                && !stress.result(request, result, data) && !hear.result(request, result, data)) {
            decoder.result(request, result, data);
        }
    }
}
