package com.shumtugle.hora;

import android.content.Context;

import io.github.shumtugle.machine.Machine;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * English into Russian on the phone itself, for text another app hands over
 * to be read aloud in Russian; and Finnish into Russian through English, for
 * notifications, when the person asks for it. The engine travels in the package (64-bit
 * phones, Android 9 and later); its model is fetched once, like the voice's
 * packs, from where the app's own list in the assets says. Paragraphs go to
 * it in batches, the empty lines between them kept, so the reading keeps its
 * breath; text already in Russian goes through untouched.
 *
 * Every call that translates or unpacks blocks: never on the window's thread.
 */
final class Translator {
    /** One direction of translation: its model's files, where they live and how they are fetched. */
    static final class Pair {
        final String from;
        final String into;
        /** The fetch's key; the receiver hands a finished download back by it. */
        final String key;
        final String list;
        final int title;
        final String model;
        final String vocab;
        final String shortlist;
        /** The only names unpacked; anything else in the archive stays out. */
        final List<String> files;
        final List<String> needed;
        /** The open model, 0 while closed. */
        long handle;

        Pair(String from, String into, String list, int title) {
            this.from = from;
            this.into = into;
            this.key = "translate:" + from + "-" + into;
            this.list = list;
            this.title = title;
            String p = from + into;
            model = "model." + p + ".intgemm.alphas.bin";
            vocab = "vocab." + p + ".spm";
            shortlist = "lex.50.50." + p + ".s2t.bin";
            files = Arrays.asList(model, vocab, shortlist, "NOTICE.txt", "LICENSE-mpl-2.0.txt");
            needed = Arrays.asList(model, vocab, shortlist);
        }
    }

    static final Pair EN_RU = new Pair("en", "ru", "talk/translate.json", R.string.translate_download_title);
    static final Pair FI_EN = new Pair("fi", "en", "talk/translate-fi.json", R.string.translate_fi_download_title);

    /** The fetch's key of English into Russian, as earlier builds knew it. */
    static final String KEY = EN_RU.key;
    private static final long MAX_FILE = 100L * 1024 * 1024;
    private static final int BATCH = 24;
    /** The most of a Finnish notification put through the models. */
    private static final int FINNISH_MOST = 600;

    private Translator() {
    }

    /** The pair a fetch's key names; null for none of them. */
    static Pair byKey(String key) {
        return EN_RU.key.equals(key) ? EN_RU : FI_EN.key.equals(key) ? FI_EN : null;
    }

    /** Whether this phone can run the engine at all. */
    static boolean possible() {
        return Machine.here();
    }

    /** Why it cannot, for the journal. */
    static String why() {
        return Machine.why();
    }

    static File dir(Context c) {
        return dir(c, EN_RU);
    }

    static File dir(Context c, Pair p) {
        return new File(new File(c.getFilesDir(), "translate"), p.from + "-" + p.into);
    }

    /** Whether the model is on the phone. */
    static boolean ready(Context c) {
        return ready(c, EN_RU);
    }

    static boolean ready(Context c, Pair p) {
        for (String f : p.needed) {
            if (!new File(dir(c, p), f).isFile()) {
                return false;
            }
        }
        return true;
    }

    /** Whether the model is on its way now. */
    static boolean coming(Context c) {
        return coming(c, EN_RU);
    }

    static boolean coming(Context c, Pair p) {
        return Fetch.active(c, p.key);
    }

    /** The model's size as the list gives it, in whole megabytes; 0 when the list cannot be read. */
    static int megabytes(Context c) {
        return megabytes(c, EN_RU);
    }

    static int megabytes(Context c, Pair p) {
        try {
            return (int) Math.round(entry(c, p).bytes / 1048576.0);
        } catch (IOException e) {
            return 0;
        }
    }

    /** Starts fetching the model, over any network: it is small, and the person asked for it just now. */
    static void fetch(Context c) throws IOException {
        fetch(c, EN_RU, true);
    }

    /** Starts fetching a pair's model; over Wi-Fi only unless anyNetwork. */
    static void fetch(Context c, Pair p, boolean anyNetwork) throws IOException {
        // The system's downloader writes only into the app's outer folder, as for the voice's packs.
        File dir = c.getExternalFilesDir("packs");
        if (dir == null) {
            throw new IOException("translate: no outer folder");
        }
        dir.mkdirs();
        Fetch.start(c, p.key, entry(c, p), new File(dir, "translate-" + p.from + "-" + p.into + ".zip"), anyNetwork);
        Diag.mark(c, "translate: model " + p.from + "-" + p.into + " on its way");
    }

    /** The list's one item, from the assets: the model's name, size, sum and addresses. */
    private static Fetch.Entry entry(Context c, Pair p) throws IOException {
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(p.list), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                b.append(line).append('\n');
            }
        }
        try {
            JSONObject o = new JSONObject(b.toString());
            Fetch.Entry e = new Fetch.Entry();
            e.name = c.getString(p.title);
            e.bytes = o.optLong("bytes");
            e.sha256 = o.optString("sha256").toLowerCase(java.util.Locale.ROOT);
            e.sources = o.getJSONArray("sources");
            if (e.sources.length() == 0 || e.sha256.length() != 64) {
                throw new IOException("translate: incomplete list");
            }
            return e;
        } catch (JSONException ex) {
            throw new IOException("translate: " + ex.getMessage());
        }
    }

    /**
     * Moves the fetch on and unpacks the model once the file is whole and checked. Returns
     * Fetch.DONE, WORKING, FAILED or NONE. Slow: not on the main thread.
     */
    static int finish(Context c) {
        return finish(c, EN_RU);
    }

    static synchronized int finish(Context c, Pair p) {
        Fetch.Outcome o = Fetch.step(c, p.key);
        if (o.state != Fetch.DONE) {
            return o.state;
        }
        try (InputStream in = new FileInputStream(o.file)) {
            unpack(c, p, in);
            Diag.mark(c, "translate: model " + p.from + "-" + p.into + " in place");
            return Fetch.DONE;
        } catch (IOException e) {
            Diag.log(c, "translate: unpack failed", e);
            return Fetch.FAILED;
        } finally {
            o.file.delete();
        }
    }

    /** Only the known names, flat, into a fresh folder that replaces the old one only when complete. */
    private static void unpack(Context c, Pair p, InputStream zipped) throws IOException {
        File target = dir(c, p);
        File fresh = new File(target.getParentFile(), target.getName() + ".new");
        delete(fresh);
        if (!fresh.mkdirs()) {
            throw new IOException("translate: cannot make " + fresh);
        }
        try (ZipInputStream z = new ZipInputStream(zipped)) {
            byte[] buf = new byte[1 << 16];
            ZipEntry en;
            while ((en = z.getNextEntry()) != null) {
                String name = new File(en.getName()).getName();
                if (en.isDirectory() || !p.files.contains(name)) {
                    continue;
                }
                long total = 0;
                try (OutputStream out = new FileOutputStream(new File(fresh, name))) {
                    int n;
                    while ((n = z.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_FILE) {
                            throw new IOException("translate: " + name + " too large");
                        }
                        out.write(buf, 0, n);
                    }
                }
            }
        }
        for (String f : p.needed) {
            if (!new File(fresh, f).isFile()) {
                delete(fresh);
                throw new IOException("translate: " + f + " missing");
            }
        }
        close(p);
        delete(target);
        if (!fresh.renameTo(target)) {
            throw new IOException("translate: cannot put the model in place");
        }
    }

    /** Whether the text is only a link: an address and hardly a sentence of words around it. */
    static boolean onlyLink(String s) {
        String rest = s.replaceAll("https?://\\S+", " ");
        if (rest.length() == s.length()) {
            return false;
        }
        int letters = 0;
        for (int i = 0; i < rest.length(); i++) {
            if (Character.isLetter(rest.charAt(i))) {
                letters++;
            }
        }
        return letters < 60;
    }

    /** Whether most of the letters are Cyrillic: such text is read as it is. */
    static boolean russian(String s) {
        int cyr = 0;
        int all = 0;
        for (int i = 0; i < s.length() && all < 4000; i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) {
                all++;
                if (Character.UnicodeBlock.of(ch) == Character.UnicodeBlock.CYRILLIC) {
                    cyr++;
                }
            }
        }
        return all > 0 && cyr * 2 > all;
    }

    private static synchronized long open(Context c, Pair p) throws IOException {
        if (p.handle != 0) {
            return p.handle;
        }
        if (!possible()) {
            throw new IOException("engine: " + why());
        }
        if (!ready(c, p)) {
            throw new IOException("no model " + p.from + "-" + p.into);
        }
        File d = dir(c, p);
        long t0 = System.currentTimeMillis();
        long h = Machine.open(p.from, p.into, new File(d, p.model).getPath(), new File(d, p.vocab).getPath(),
                new File(d, p.shortlist).getPath(), 2);
        if (h == 0) {
            throw new IOException("model " + p.from + "-" + p.into + " refused: " + Machine.error());
        }
        p.handle = h;
        Diag.mark(c, "translate: " + p.from + "-" + p.into + " opened in " + (System.currentTimeMillis() - t0) + " ms");
        return h;
    }

    /** Lets every model go; the next text opens what it needs again. */
    static synchronized void close() {
        close(EN_RU);
        close(FI_EN);
    }

    private static synchronized void close(Pair p) {
        if (p.handle != 0) {
            Machine.close(p.handle);
            p.handle = 0;
        }
    }

    /**
     * Whether Finnish can be put into the voice's language here and now: the engine runs and
     * the models it takes are on the phone (Finnish into English, and English into Russian
     * when the voice speaks Russian).
     */
    static boolean finnishReady(Context c, boolean intoRussian) {
        return possible() && ready(c, FI_EN) && (!intoRussian || ready(c, EN_RU));
    }

    /** Whether a pair's model is being unpacked just now, its download already let go. */
    static boolean unpacking(Context c, Pair p) {
        File target = dir(c, p);
        return new File(target.getParentFile(), target.getName() + ".new").exists();
    }

    /**
     * A short Finnish text in Russian through English, or in English alone when the voice
     * speaks English: one or two models one after the other, let go afterwards. For
     * notifications, which are few and far between. Blocks.
     */
    static synchronized String fromFinnish(Context c, String fi, boolean intoRussian) throws IOException {
        // Only the start is said anyway: a long letter is cut before it is translated, at a word.
        if (fi.length() > FINNISH_MOST) {
            int space = fi.lastIndexOf(' ', FINNISH_MOST);
            fi = fi.substring(0, space > FINNISH_MOST / 2 ? space : FINNISH_MOST);
        }
        try {
            String[] en = Machine.turn(open(c, FI_EN), new String[] {fi});
            if (en == null || en.length != 1) {
                throw new IOException("engine: " + Machine.error());
            }
            if (!intoRussian) {
                return en[0];
            }
            // One model at a time: the voice's process holds the voices and maybe a language model too.
            close(FI_EN);
            String[] ru = Machine.turn(open(c, EN_RU), en);
            if (ru == null || ru.length != 1) {
                throw new IOException("engine: " + Machine.error());
            }
            return ru[0];
        } finally {
            close();
        }
    }

    /**
     * The text in Russian, paragraph by paragraph: a line break in the text stays a line
     * break, an empty line stays empty. Text already in Russian is given back as it is.
     */
    static synchronized String text(Context c, String all) throws IOException {
        if (all == null || all.trim().isEmpty() || russian(all)) {
            return all;
        }
        long m = open(c, EN_RU);
        String[] lines = all.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        ArrayList<Integer> where = new ArrayList<Integer>();
        ArrayList<String> batch = new ArrayList<String>();
        String[] out = lines.clone();
        long t0 = System.currentTimeMillis();
        int letters = 0;
        for (int i = 0; i <= lines.length; i++) {
            boolean end = i == lines.length;
            if (!end && !lines[i].trim().isEmpty()) {
                where.add(i);
                batch.add(lines[i].trim());
                letters += lines[i].length();
            }
            if (!batch.isEmpty() && (end || batch.size() >= BATCH)) {
                String[] got = Machine.turn(m, batch.toArray(new String[0]));
                if (got == null || got.length != batch.size()) {
                    throw new IOException("engine: " + Machine.error());
                }
                for (int k = 0; k < got.length; k++) {
                    out[where.get(k)] = got[k];
                }
                where.clear();
                batch.clear();
            }
        }
        Diag.mark(c, "translate: " + letters + " letters in " + (System.currentTimeMillis() - t0) + " ms");
        StringBuilder b = new StringBuilder(all.length() + 64);
        for (int i = 0; i < out.length; i++) {
            if (i > 0) {
                b.append('\n');
            }
            b.append(out[i]);
        }
        return b.toString();
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) {
            for (File g : in) {
                delete(g);
            }
        }
        f.delete();
    }
}
