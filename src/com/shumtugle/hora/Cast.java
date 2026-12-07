package com.shumtugle.hora;

import android.content.Context;

import java.io.File;

/**
 * The voices. Each one is a short bundled sample in a numbered slot, with a
 * portrait, which is fictional, and a short description.
 */
final class Cast {
    static final int COUNT = 5;
    /**
     * Voices made after the first five: faces, scenes and names like the cast's, and the same
     * roles. Numbers keep their places, so samples, portraits and saved choices stay put.
     */
    static final int BETA_F = COUNT + 1;
    static final int BETA_M = COUNT + 2;
    static final int LOW_M = COUNT + 3;
    static final int BETA_F2 = COUNT + 4;
    static final int HUSKY_M = COUNT + 5;
    /**
     * Earlier sounds of three faces, kept to compare with: each has its source's face, scenes,
     * name, lines and manner, only with the sample that face had before. They stand in the row
     * only while the developer room is open.
     */
    static final int ECHO_HOST = COUNT + 6;
    static final int ECHO_SECOND = COUNT + 7;
    static final int ECHO_FOURTH = COUNT + 8;
    /** The highest voice number. */
    static final int LAST = ECHO_FOURTH;
    /** How many voices stand in the row while the developer room is closed. */
    private static final int STANDING = 8;
    /** Roles: who reads outside dialogue, and the two sides of a dialogue. */
    static final int NARRATOR = 0;
    static final int SPEAKER_A = 1;
    static final int SPEAKER_B = 2;
    /** Reads notifications into headphones; a voice of its own, apart from the book. */
    static final int HERALD = 3;
    /** Hosts the talk and the Voice screen: the one who answers. */
    static final int TALK = 4;
    /** Says the route's turns and time; until chosen, the notifications' voice. */
    static final int ROUTE = 5;

    private Cast() {
    }

    /**
     * Voices whose sample is byte for byte another voice's: the package carries it once, and the
     * build refuses to drop a copy that is not the same. Each pair is {voice, voice it shares with}.
     */
    static final int[][] SHARED_SAMPLE = {{9, 2}, {10, 7}};

    /** File name of the sample for a voice numbered from 1. */
    static String slot(int voice) {
        for (int[] pair : SHARED_SAMPLE) {
            if (pair[0] == voice) {
                return "voice" + pair[1] + ".wav";
            }
        }
        return "voice" + voice + ".wav";
    }

    /** The voice's scenes live here, numbered from 1. */
    static String sceneDir(int voice) {
        return "cards/" + origin(voice);
    }

    /** File name of the voice's scene number n, counted from 1. */
    static String sceneFile(int n) {
        return n + ".webp";
    }

    /** Path of the voice's scene number n among the assets. */
    static String scenePath(int voice, int n) {
        return sceneDir(voice) + "/" + sceneFile(n);
    }

    /**
     * The name on screen: the person's own name for the voice, or the one it came with. A voice
     * from the developer room is marked as a beta, so an echo never looks like its source in a list.
     */
    static String name(Context c, int voice) {
        String n = plainName(c, voice);
        return beta(voice) ? c.getString(R.string.voice_echo_name, n, c.getString(R.string.voices_beta)) : n;
    }

    /**
     * The name without the beta mark: the person's own name for the voice, or for an echo its
     * face's name as the face is called now, or else the one it came with. For saved talks,
     * lists said aloud and matching what the person says.
     */
    static String plainName(Context c, int voice) {
        String own = Prefs.voiceName(c, voice);
        if (!own.isEmpty()) {
            return own;
        }
        if (echo(voice)) {
            return plainName(c, origin(voice));
        }
        return givenName(c, voice);
    }

    /** Whether a voice is an earlier sample of another one's face. */
    static boolean echo(int voice) {
        return origin(voice) != voice;
    }

    /** Whether a voice stands in the row only while the developer room is open. */
    static boolean beta(int voice) {
        return exists(voice) && place(voice) >= STANDING;
    }

    /** The name as the voice says it: the person's own name for it, or the one in the speech language. */
    static String spokenName(Context c, int voice) {
        String own = Prefs.voiceName(c, voice);
        if (!own.isEmpty()) {
            return own;
        }
        if (echo(voice)) {
            return spokenName(c, origin(voice));
        }
        return say(c, R.array.voice_names, voice);
    }

    /** The name a voice came with, before anyone renamed it; an echo has its face's name. */
    static String givenName(Context c, int voice) {
        String[] names = c.getResources().getStringArray(R.array.voice_names);
        int v = origin(voice);
        return v >= 1 && v <= names.length ? names[v - 1] : String.valueOf(voice);
    }

    /** The voice whose face, scenes, lines and manner a voice has: an echo's source, else itself. */
    static int origin(int voice) {
        switch (voice) {
            case ECHO_HOST:
                return HOST;
            case ECHO_SECOND:
                return 2;
            case ECHO_FOURTH:
                return 4;
            default:
                return voice;
        }
    }

    /** The voice that came with a plain label for a name; it asks for a name when first chosen. */
    static final int RENAMABLE = 3;
    /** The first voice, named after the app; the person may give her another name too, unasked. */
    static final int HOST = 1;

    /** Every voice may be given a name of the person's own. */
    static boolean renamable(int voice) {
        return exists(voice);
    }

    /**
     * The order the troupe stands in on screen, by voice number: the main
     * female voice, the main male one, then the rest. Numbers stay what they
     * were, so samples, portraits and saved choices keep their places.
     */
    private static final int[] ORDER = {1, 5, 2, 4, 3, BETA_F, BETA_M, LOW_M,
        BETA_F2, HUSKY_M, ECHO_HOST, ECHO_SECOND, ECHO_FOURTH};

    /** The voice standing at a place in the row, counted from 0. */
    static int at(int place) {
        return ORDER[Math.max(0, Math.min(ORDER.length - 1, place))];
    }

    /**
     * How many voices stand in the row now: the standing ones, and the rest of the order too
     * while the developer room is open. The row is always a prefix of the order, so a place in
     * the row and a voice number are not the same thing.
     */
    static int size(Context c) {
        return Beta.open(c) ? ORDER.length : STANDING;
    }

    /** Whether a voice number belongs to a voice of the troupe (one that left has none). */
    static boolean exists(int voice) {
        for (int v : ORDER) {
            if (v == voice) {
                return true;
            }
        }
        return false;
    }

    /** The voices that speak of themselves as women; the rest as men. */
    private static final int[] FEMALE = {1, 2, BETA_F, BETA_F2};

    static boolean female(int voice) {
        int v = origin(voice);
        for (int f : FEMALE) {
            if (f == v) {
                return true;
            }
        }
        return false;
    }

    /** Whether a voice can be chosen now: it stands in the row. */
    static boolean available(Context c, int voice) {
        return exists(voice) && place(voice) < size(c);
    }

    /** Where a voice stands in the row, counted from 0. */
    static int place(int voice) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == voice) {
                return i;
            }
        }
        return 0;
    }

    private static final int[] PORTRAITS = {
        R.drawable.portrait_1, R.drawable.portrait_2, R.drawable.portrait_3,
        R.drawable.portrait_4, R.drawable.portrait_5, R.drawable.portrait_6, R.drawable.portrait_7,
        R.drawable.portrait_8, R.drawable.portrait_9, R.drawable.portrait_10,
    };

    /** A voice's portrait (an echo has its source's); a number with no voice shows the first voice's face. */
    static int portrait(int voice) {
        return PORTRAITS[origin(exists(voice) ? voice : HOST) - 1];
    }

    /** What a voice is, as a noun: the word that follows its name when it introduces itself. */
    static String title(Context c, int voice) {
        return say(c, R.array.voice_titles, voice);
    }

    /** What kind of voice it is: female or male, main or not. */
    static String kind(Context c, int voice) {
        return item(c, R.array.voice_kinds, voice);
    }

    /** A voice's own line from a list by voice number, in the language it speaks. */
    static String say(Context c, int array, int voice) {
        String[] all = SpeechLanguage.resources(c).getStringArray(array);
        int v = origin(voice);
        return v >= 1 && v <= all.length ? all[v - 1] : "";
    }

    private static String item(Context c, int array, int voice) {
        String[] all = c.getResources().getStringArray(array);
        int v = origin(voice);
        return v >= 1 && v <= all.length ? all[v - 1] : "";
    }

    /** Where earlier builds kept samples brought in from outside. */
    private static final String OWN_DIR = "voice-user";

    /**
     * Hora speaks only with its own voices. Samples that earlier builds took from
     * outside are removed once, and the journal says so.
     */
    static void forgetOwnSamples(Context c) {
        File dir = new File(c.getFilesDir(), OWN_DIR);
        File[] all = dir.listFiles();
        if (all == null) {
            return;
        }
        int gone = 0;
        for (File f : all) {
            if (f.delete()) {
                gone++;
            }
        }
        dir.delete();
        Diag.mark(c, "voices: samples from outside removed, " + gone);
    }

    /**
     * A scene of the voice at work, picked at random, cut wide around the
     * face and hands; null when none is bundled for it.
     */
    static android.graphics.Bitmap card(Context c, int voice, java.util.Random pick) {
        String dir = sceneDir(voice);
        try {
            String[] all = c.getAssets().list(dir);
            if (all == null || all.length == 0) {
                return null;
            }
            java.io.InputStream in = c.getAssets().open(dir + "/" + all[pick.nextInt(all.length)]);
            android.graphics.Bitmap whole;
            try {
                whole = android.graphics.BitmapFactory.decodeStream(in);
            } finally {
                in.close();
            }
            if (whole == null) {
                return null;
            }
            int w = whole.getWidth();
            int h = Math.min(whole.getHeight(), Math.round(w / 1.5f));
            int top = Math.min(whole.getHeight() - h, Math.round(whole.getHeight() * 0.03f));
            return android.graphics.Bitmap.createBitmap(whole, 0, top, w, h);
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    private static final android.util.SparseArray<android.graphics.Bitmap> TALL =
            new android.util.SparseArray<android.graphics.Bitmap>();

    /** The voice's first scene, cut tall around the face; kept once made. */
    static synchronized android.graphics.Bitmap tallCard(Context c, int voice) {
        android.graphics.Bitmap made = TALL.get(voice);
        if (made != null) {
            return made;
        }
        try {
            java.io.InputStream in = c.getAssets().open(scenePath(voice, 1));
            android.graphics.Bitmap whole;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 2;
                whole = android.graphics.BitmapFactory.decodeStream(in, null, o);
            } finally {
                in.close();
            }
            if (whole == null) {
                return null;
            }
            int w = Math.round(whole.getWidth() * 0.66f);
            int h = Math.min(whole.getHeight(), Math.round(w * 1.5f));
            int left = (whole.getWidth() - w) / 2;
            made = android.graphics.Bitmap.createBitmap(whole, left, 0, w, h);
            TALL.put(voice, made);
            return made;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
}
