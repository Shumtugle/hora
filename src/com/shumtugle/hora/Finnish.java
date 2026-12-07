package com.shumtugle.hora;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Whether a short text, a notification's, is Finnish. A cheap guess from the
 * letters and the small words alone: no model, nothing to fetch. It leans to
 * "no": letters only other languages of the region use, or more of the plain
 * English and Swedish words than Finnish ones, settle it the other way. A
 * wrong "yes" costs little, the text is only named as Finnish instead of read.
 * One Finnish-looking word is not enough, however long: names (Mäkinen,
 * Häkkinen) turn up in any language; it takes two such words, or one of the
 * small words in a text of no more than two. A word with a capital inside a
 * sentence is a name or a place and shows nothing of the language around it.
 *
 * Plain Java: checked on a desktop.
 */
final class Finnish {
    private Finnish() {
    }

    /** Small words that come in nearly every Finnish sentence and in no neighbour's. */
    private static final Set<String> WORDS = new HashSet<String>(Arrays.asList(
            "ja", "on", "ei", "se", "ole", "olen", "olet", "oli", "ovat", "että", "kun", "mutta", "tai",
            "jos", "myös", "vain", "nyt", "jo", "kanssa", "tämä", "tässä", "tänään", "huomenna", "eilen",
            "mitä", "mikä", "missä", "miten", "kuin", "klo", "kiitos", "hei", "moi", "moikka", "terve",
            "sinun", "sinulle", "sinut", "minä", "mä", "sä", "me", "te", "he", "meiltä", "meille", "teille",
            "voit", "voi", "voida", "saat", "sinua", "joka", "jotka", "kaikki", "paljon", "vielä",
            "tilaus", "tilauksesi", "lasku", "laskusi", "paketti", "pakettisi", "viesti", "uusi", "uusia",
            "kyllä", "joo", "okei", "eli", "siis", "noin", "ennen", "jälkeen", "asti", "alkaen", "lisää",
            "valmis", "tervetuloa", "tarjous", "tarjoukset", "viikon", "päivä", "aika", "hinta"));

    /** Plain words of the languages most often mistaken for it here. */
    private static final Set<String> OTHERS = new HashSet<String>(Arrays.asList(
            "the", "and", "you", "your", "is", "are", "to", "of", "for", "with", "this", "that", "on",
            "och", "att", "det", "är", "en", "ett", "för", "med", "som", "har", "inte", "jag", "du", "vi",
            "und", "der", "die", "das", "ist", "nicht", "mit", "ich", "sie", "ein", "eine",
            "ja", "ei", "on", "oli", "see", "mis", "kui", "aga", "ning", "tere", "aitäh", "homme", "täna",
            "kuidas", "läheb", "näeme", "palun", "teie", "meie", "olete", "ma", "kodus", "kodu", "sa", "läbi"));

    /** Long vowels Finnish writes twice and its neighbours seldom do. */
    private static final String[] LONG = {"aa", "ii", "uu", "yy", "ää", "öö"};

    /** Endings of the cases and forms that make Finnish words long. */
    private static final String[] ENDINGS = {
        "ssa", "ssä", "sta", "stä", "lla", "llä", "lta", "ltä", "lle", "ksi", "nsa", "nsä",
        "mme", "tte", "vat", "vät", "isen", "inen", "iset", "ista", "istä", "ille", "illa", "illä",
        "aan", "ään", "seen", "hin", "ttu", "tty", "neet", "nut", "nyt",
    };

    /** Whether the text reads as Finnish. */
    static boolean likely(String s) {
        if (s == null) {
            return false;
        }
        String t = s.toLowerCase(Locale.ROOT);
        String[] cased = s.split("[^\\p{L}.!?]+");
        int letters = 0;
        int cyrillic = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (Character.isLetter(ch)) {
                letters++;
                if (Character.UnicodeBlock.of(ch) == Character.UnicodeBlock.CYRILLIC) {
                    cyrillic++;
                }
                // Letters of Swedish, German, Estonian and the like that Finnish does without.
                if (ch == 'å' || ch == 'ü' || ch == 'õ' || ch == 'ß' || ch == 'æ' || ch == 'ø') {
                    return false;
                }
            }
        }
        if (letters < 4 || cyrillic * 4 > letters) {
            return false;
        }
        int words = 0;
        int ours = 0;
        int theirs = 0;
        int marked = 0;
        int ended = 0;
        // Words that look Finnish by any sign, each counted once.
        int looks = 0;
        // A word opens a sentence when it is the first or follows a full stop, a question or a cry.
        boolean opens = true;
        for (String raw : cased) {
            String bare = raw.replaceAll("[.!?]", "");
            boolean ends = raw.endsWith(".") || raw.endsWith("!") || raw.endsWith("?");
            if (bare.isEmpty()) {
                opens |= ends;
                continue;
            }
            String w = bare.toLowerCase(Locale.ROOT);
            boolean name = !opens && Character.isUpperCase(bare.charAt(0));
            opens = ends;
            words++;
            if (name) {
                continue;
            }
            boolean mine = WORDS.contains(w);
            boolean other = OTHERS.contains(w);
            if (mine && !other) {
                ours++;
            } else if (other && !mine) {
                theirs++;
            }
            boolean sign = mine && !other;
            if (w.indexOf('ä') >= 0 || w.indexOf('ö') >= 0) {
                marked++;
                sign = true;
            } else if (w.length() >= 5) {
                for (String l : LONG) {
                    if (w.contains(l)) {
                        marked++;
                        sign = true;
                        break;
                    }
                }
            }
            if (w.length() >= 6) {
                for (String e : ENDINGS) {
                    if (w.endsWith(e)) {
                        ended++;
                        sign = true;
                        break;
                    }
                }
            }
            if (sign) {
                looks++;
            }
        }
        if (words == 0 || theirs > ours + marked) {
            return false;
        }
        if (looks < 2 && !(ours >= 1 && words <= 2)) {
            return false;
        }
        int score = 2 * ours + marked + ended;
        return score >= 2 && score * 4 >= words;
    }
}
