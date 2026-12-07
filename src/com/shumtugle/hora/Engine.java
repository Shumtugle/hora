package com.shumtugle.hora;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * The AI model's engine: its libraries are a piece fetched once, beside the
 * model, instead of travelling in the package for everyone who never talks to
 * a model. Only the small program that starts them stays in the app, as the
 * system runs programs from there alone; it finds the libraries through the
 * engine's folder.
 */
final class Engine {
    /** Thrown when the model would start but its engine is not on the phone yet. */
    static final class Missing extends IOException {
        Missing() {
            super("engine missing");
        }
    }

    private Engine() {
    }

    static File dir(Context c) {
        return Piece.ENGINE.dir(c);
    }

    static boolean ready(Context c) {
        return Piece.ENGINE.ready(c);
    }

    static boolean coming(Context c) {
        return Piece.ENGINE.coming(c);
    }

    static int megabytes(Context c) {
        return Piece.ENGINE.megabytes(c);
    }

    static String key() {
        return Piece.ENGINE.key();
    }

    /** Starts fetching the engine unless it is here or coming. Not on the main thread. */
    static void fetch(Context c, boolean anyNetwork, boolean quiet) {
        Piece.ENGINE.fetch(c, anyNetwork, quiet);
    }
}
