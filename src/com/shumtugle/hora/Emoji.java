package com.shumtugle.hora;

import java.util.ArrayList;
import java.util.List;

/**
 * Small pictures in a message, made speakable. The voice has no sound for
 * them, so without this a message of pictures alone is read as nothing. Each
 * picture is taken whole, with its skin tone, its joined parts or its flag;
 * a known one is said by its name, the same one in a row is said once with
 * how many times, the rest are left out. A message of nothing but pictures
 * is never left silent: what has no name is said as a picture, with how many.
 *
 * Plain Java: the names come from outside, and the rest is checked on a desktop.
 */
final class Emoji {
    private Emoji() {
    }

    /** The words: a picture's name, a name said again, and pictures without a name. */
    interface Words {
        /** The name of a picture, by its key (see {@link #key}); null when it has none. */
        String name(String key);

        /** A name said with how many times it came in a row. */
        String times(String name, int n);

        /** Pictures without a name, how many. */
        String unnamed(int n);

        /** A picture's name as a thing sent ("sends a rose"); null for the name itself. */
        String sent(String key);

        /** What a picture shows its sender doing, as a word for its mood; null for a thing, not a mood. */
        String mood(String key);

        /** The doing of a mood, said without the sender: once, or with several pictures. */
        String does(String mood, boolean many);

        /** Things sent: "sends" and the list. */
        String sends(String what);

        /** Too many kinds at once: "sends several emoji". */
        String several();

        /** The word that joins the last two doings: " and ". */
        String and();
    }

    /** How many doings are said at most before the rest is left out. */
    private static final int MOST = 3;

    /**
     * What the pictures in a text show their sender doing, without the sender:
     * "smiles", "laughs to tears and sends a heart", "sends a rose three
     * times". Each mood is one doing, said once or as many; the things sent go
     * together in one; pictures without a name are said only when nothing else
     * is. Empty when the text holds no picture.
     */
    static String act(String s, Words w) {
        if (s == null) {
            return "";
        }
        // In the order they first come: a mood, or the things (one place for all of them).
        ArrayList<String> order = new ArrayList<String>();
        java.util.HashMap<String, Integer> moods = new java.util.HashMap<String, Integer>();
        java.util.LinkedHashMap<String, Integer> things = new java.util.LinkedHashMap<String, Integer>();
        int unnamed = 0;
        String thingsAt = "#things";
        for (int i = 0; i < s.length(); ) {
            int e = end(s, i);
            if (e == i) {
                i += Character.charCount(s.codePointAt(i));
                continue;
            }
            String k = key(s.substring(i, e));
            i = e;
            String m = w.mood(k);
            if (m != null) {
                Integer n = moods.get(m);
                moods.put(m, n == null ? 1 : n + 1);
                if (n == null) {
                    order.add(m);
                }
                continue;
            }
            String name = w.name(k);
            if (name == null) {
                unnamed++;
                continue;
            }
            String thing = w.sent(k);
            if (thing == null) {
                thing = name;
            }
            Integer n = things.get(thing);
            things.put(thing, n == null ? 1 : n + 1);
            if (!order.contains(thingsAt)) {
                order.add(thingsAt);
            }
        }
        ArrayList<String> parts = new ArrayList<String>();
        for (String o : order) {
            if (parts.size() >= MOST) {
                break;
            }
            if (!o.equals(thingsAt)) {
                parts.add(w.does(o, moods.get(o) > 1));
                continue;
            }
            if (things.size() > MOST) {
                parts.add(w.several());
                continue;
            }
            ArrayList<String> list = new ArrayList<String>();
            for (java.util.Map.Entry<String, Integer> t : things.entrySet()) {
                list.add(t.getValue() > 1 ? w.times(t.getKey(), t.getValue()) : t.getKey());
            }
            parts.add(w.sends(join(list, w.and())));
        }
        if (parts.isEmpty() && unnamed > 0) {
            parts.add(w.sends(w.unnamed(unnamed)));
        }
        // One "and" is enough: when the things sent already have it, the doings go by commas.
        boolean inner = false;
        for (String p : parts) {
            inner |= p.contains(w.and());
        }
        return inner ? join(parts, ", ") : join(parts, w.and());
    }

    /** "a", "a and b", "a, b and c". */
    static String join(List<String> parts, String and) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                b.append(i == parts.size() - 1 ? and : ", ");
            }
            b.append(parts.get(i));
        }
        return b.toString();
    }

    private static final int JOIN = 0x200D;
    private static final int KEYCAP = 0x20E3;

    /** Whether a character is a picture by itself. */
    static boolean picture(int cp) {
        if (cp >= 0x1F1E6 && cp <= 0x1F1FF) {
            return true;
        }
        if (cp >= 0x1F3FB && cp <= 0x1F3FF) {
            return false;
        }
        if (cp >= 0x1F000 && cp <= 0x1FAFF) {
            return true;
        }
        if (cp >= 0x2600 && cp <= 0x27BF) {
            return true;
        }
        if (cp >= 0x2300 && cp <= 0x23FF) {
            return true;
        }
        switch (cp) {
            case 0x2B50:
            case 0x2B55:
            case 0x2B1B:
            case 0x2B1C:
            case 0x2B05:
            case 0x2B06:
            case 0x2B07:
            case 0x2934:
            case 0x2935:
            case 0x203C:
            case 0x2049:
            case 0x3030:
            case 0x303D:
            case 0x3297:
            case 0x3299:
                return true;
            default:
                return false;
        }
    }

    /** What follows a picture and belongs to it: its look, its skin tone, a keycap, a flag's tags. */
    private static boolean mark(int cp) {
        return cp == 0xFE0F || cp == 0xFE0E || (cp >= 0x1F3FB && cp <= 0x1F3FF) || cp == KEYCAP
                || (cp >= 0xE0020 && cp <= 0xE007F);
    }

    /** Where the picture that starts at i ends; i itself when no picture starts there. */
    static int end(String s, int i) {
        if (i >= s.length()) {
            return i;
        }
        int cp = s.codePointAt(i);
        int j = i + Character.charCount(cp);
        // A digit, a hash or a star on a key.
        if ((cp >= '0' && cp <= '9') || cp == '#' || cp == '*') {
            int k = j;
            if (k < s.length() && s.codePointAt(k) == 0xFE0F) {
                k++;
            }
            return k < s.length() && s.codePointAt(k) == KEYCAP ? k + 1 : i;
        }
        boolean shown = picture(cp);
        if (!shown && j < s.length() && s.codePointAt(j) == 0xFE0F && !Character.isLetterOrDigit(cp)
                && !Character.isWhitespace(cp)) {
            // A sign asked to look like a picture.
            shown = true;
        }
        if (!shown) {
            return i;
        }
        // A flag is two letters of the regional alphabet.
        if (cp >= 0x1F1E6 && cp <= 0x1F1FF) {
            if (j < s.length()) {
                int next = s.codePointAt(j);
                if (next >= 0x1F1E6 && next <= 0x1F1FF) {
                    return j + Character.charCount(next);
                }
            }
            return j;
        }
        while (j < s.length()) {
            int next = s.codePointAt(j);
            if (mark(next)) {
                j += Character.charCount(next);
                continue;
            }
            if (next == JOIN && j + 1 < s.length()) {
                int after = s.codePointAt(j + 1);
                if (picture(after) || after == 0x2640 || after == 0x2642) {
                    j += 1 + Character.charCount(after);
                    continue;
                }
            }
            break;
        }
        return j;
    }

    /** A picture's key for its name: its look and skin tone left out, its joined parts kept. */
    static String key(String picture) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < picture.length(); ) {
            int cp = picture.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0xFE0F || cp == 0xFE0E || (cp >= 0x1F3FB && cp <= 0x1F3FF)) {
                continue;
            }
            // A woman's or a man's version of a gesture is the gesture itself.
            if (cp == JOIN && i < picture.length()) {
                int next = picture.codePointAt(i);
                if (next == 0x2640 || next == 0x2642) {
                    i += Character.charCount(next);
                    continue;
                }
            }
            b.appendCodePoint(cp);
        }
        return b.toString();
    }

    /** The text without its pictures, for names: a sender's flower is not read as a word. */
    static String strip(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder b = new StringBuilder(s.length());
        boolean any = false;
        for (int i = 0; i < s.length(); ) {
            int e = end(s, i);
            if (e > i) {
                any = true;
                b.append(' ');
                i = e;
                continue;
            }
            int cp = s.codePointAt(i);
            b.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return any ? b.toString().replaceAll("\\s+", " ").trim() : s;
    }

    /** Whether the text holds a picture and nothing else but spaces and marks. */
    static boolean only(String s) {
        boolean any = false;
        for (int i = 0; i < s.length(); ) {
            int e = end(s, i);
            if (e > i) {
                any = true;
                i = e;
                continue;
            }
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return any;
    }

    /**
     * The text with its pictures put into words. Returns the text as it was
     * when it holds none; an empty string when nothing is left to say.
     */
    static String speak(String s, Words w) {
        if (s == null || s.isEmpty()) {
            return s == null ? "" : s;
        }
        boolean alone = only(s);
        StringBuilder out = new StringBuilder(s.length() + 16);
        boolean any = false;
        int i = 0;
        while (i < s.length()) {
            int e = end(s, i);
            if (e == i) {
                int cp = s.codePointAt(i);
                out.appendCodePoint(cp);
                i += Character.charCount(cp);
                continue;
            }
            any = true;
            // A run of pictures, spaces between them allowed.
            List<String> run = new ArrayList<String>();
            int j = i;
            while (true) {
                int k = end(s, j);
                if (k == j) {
                    break;
                }
                run.add(key(s.substring(j, k)));
                j = k;
                int sp = j;
                while (sp < s.length() && Character.isWhitespace(s.charAt(sp))) {
                    sp++;
                }
                if (sp < s.length() && end(s, sp) > sp) {
                    j = sp;
                } else {
                    break;
                }
            }
            String said = phrase(run, w, alone);
            i = j;
            if (said.isEmpty()) {
                out.append(' ');
                continue;
            }
            // A pause before and after, where words stand on either side.
            int p = out.length() - 1;
            while (p >= 0 && Character.isWhitespace(out.charAt(p))) {
                p--;
            }
            if (p >= 0 && Character.isLetterOrDigit(out.charAt(p))) {
                out.setLength(p + 1);
                out.append(", ");
            } else if (out.length() > 0 && !Character.isWhitespace(out.charAt(out.length() - 1))) {
                out.append(' ');
            }
            out.append(said);
            int n = i;
            while (n < s.length() && Character.isWhitespace(s.charAt(n))) {
                n++;
            }
            if (n < s.length() && Character.isLetterOrDigit(s.codePointAt(n))) {
                out.append(", ");
                i = n;
            }
        }
        if (!any) {
            return s;
        }
        return out.toString().replaceAll("\\s+", " ").replaceAll(" ([,.!?])", "$1").trim();
    }

    /**
     * One run said: named pictures by name, the same name in a row once with how many times;
     * the unnamed counted together, said only when the text is pictures alone.
     */
    static String phrase(List<String> run, Words w, boolean alone) {
        ArrayList<String> parts = new ArrayList<String>();
        String last = null;
        int same = 0;
        int unnamed = 0;
        for (String k : run) {
            String name = w.name(k);
            if (name == null) {
                unnamed++;
                continue;
            }
            if (name.equals(last)) {
                same++;
                continue;
            }
            if (last != null) {
                parts.add(same > 1 ? w.times(last, same) : last);
            }
            last = name;
            same = 1;
        }
        if (last != null) {
            parts.add(same > 1 ? w.times(last, same) : last);
        }
        if (alone && unnamed > 0) {
            parts.add(w.unnamed(unnamed));
        }
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(p);
        }
        return b.toString();
    }
}
