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
 * to be read aloud in Russian. The engine travels in the package (64-bit
 * phones, Android 9 and later); its model is fetched once, like the voice's
 * packs, from where the app's own list in the assets says. Paragraphs go to
 * it in batches, the empty lines between them kept, so the reading keeps its
 * breath; text already in Russian goes through untouched.
 *
 * Every call that translates or unpacks blocks: never on the window's thread.
 */
final class Translator {
    /** The fetch's key; the receiver hands a finished download back by it. */
    static final String KEY = "translate:en-ru";
    private static final String LIST = "talk/translate.json";
    private static final String MODEL = "model.enru.intgemm.alphas.bin";
    private static final String VOCAB = "vocab.enru.spm";
    private static final String SHORTLIST = "lex.50.50.enru.s2t.bin";
    /** The only names unpacked; anything else in the archive stays out. */
    private static final List<String> FILES = Arrays.asList(MODEL, VOCAB, SHORTLIST, "NOTICE.txt",
            "LICENSE-mpl-2.0.txt");
    private static final List<String> NEEDED = Arrays.asList(MODEL, VOCAB, SHORTLIST);
    private static final long MAX_FILE = 100L * 1024 * 1024;
    private static final int BATCH = 24;

    private static long model;

    private Translator() {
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
        return new File(new File(c.getFilesDir(), "translate"), "en-ru");
    }

    /** Whether the model is on the phone. */
    static boolean ready(Context c) {
        for (String f : NEEDED) {
            if (!new File(dir(c), f).isFile()) {
                return false;
            }
        }
        return true;
    }

    /** Whether the model is on its way now. */
    static boolean coming(Context c) {
        return Fetch.active(c, KEY);
    }

    /** The model's size as the list gives it, in whole megabytes; 0 when the list cannot be read. */
    static int megabytes(Context c) {
        try {
            return (int) Math.round(entry(c).bytes / 1048576.0);
        } catch (IOException e) {
            return 0;
        }
    }

    /** Starts fetching the model, over any network: it is small, and the person asked for it just now. */
    static void fetch(Context c) throws IOException {
        // The system's downloader writes only into the app's outer folder, as for the voice's packs.
        File dir = c.getExternalFilesDir("packs");
        if (dir == null) {
            throw new IOException("translate: no outer folder");
        }
        dir.mkdirs();
        Fetch.start(c, KEY, entry(c), new File(dir, "translate-en-ru.zip"), true);
        Diag.mark(c, "translate: model on its way");
    }

    /** The list's one item, from the assets: the model's name, size, sum and addresses. */
    private static Fetch.Entry entry(Context c) throws IOException {
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(LIST), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                b.append(line).append('\n');
            }
        }
        try {
            JSONObject o = new JSONObject(b.toString());
            Fetch.Entry e = new Fetch.Entry();
            e.name = c.getString(R.string.translate_download_title);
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
    static synchronized int finish(Context c) {
        Fetch.Outcome o = Fetch.step(c, KEY);
        if (o.state != Fetch.DONE) {
            return o.state;
        }
        try (InputStream in = new FileInputStream(o.file)) {
            unpack(c, in);
            Diag.mark(c, "translate: model in place");
            return Fetch.DONE;
        } catch (IOException e) {
            Diag.log(c, "translate: unpack failed", e);
            return Fetch.FAILED;
        } finally {
            o.file.delete();
        }
    }

    /** Only the known names, flat, into a fresh folder that replaces the old one only when complete. */
    private static void unpack(Context c, InputStream zipped) throws IOException {
        File target = dir(c);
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
                if (en.isDirectory() || !FILES.contains(name)) {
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
        for (String f : NEEDED) {
            if (!new File(fresh, f).isFile()) {
                delete(fresh);
                throw new IOException("translate: " + f + " missing");
            }
        }
        close();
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

    private static synchronized long open(Context c) throws IOException {
        if (model != 0) {
            return model;
        }
        if (!possible()) {
            throw new IOException("engine: " + why());
        }
        if (!ready(c)) {
            throw new IOException("no model");
        }
        File d = dir(c);
        long t0 = System.currentTimeMillis();
        model = Machine.open("en", "ru", new File(d, MODEL).getPath(), new File(d, VOCAB).getPath(),
                new File(d, SHORTLIST).getPath(), 2);
        if (model == 0) {
            throw new IOException("model refused: " + Machine.error());
        }
        Diag.mark(c, "translate: opened in " + (System.currentTimeMillis() - t0) + " ms");
        return model;
    }

    /** Lets the model go; the next text opens it again. */
    static synchronized void close() {
        if (model != 0) {
            Machine.close(model);
            model = 0;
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
        long m = open(c);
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
