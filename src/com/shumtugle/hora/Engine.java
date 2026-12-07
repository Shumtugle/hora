package com.shumtugle.hora;

import android.content.Context;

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
import java.util.Iterator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The AI model's engine: its libraries are fetched once, beside the model,
 * instead of travelling in the package for everyone who never talks to a
 * model. Only the small program that starts them stays in the app, as the
 * system runs programs from there alone; it finds the libraries through the
 * engine's folder. What to fetch, and each library's sum, the app's own list
 * in the assets says.
 */
final class Engine {
    /** The fetch's key; the receiver hands a finished download back by it. */
    static final String KEY = "engine:model";
    private static final String LIST = "talk/engine.json";
    private static final long MAX_FILE = 64L * 1024 * 1024;

    /** Thrown when the model would start but its engine is not on the phone yet. */
    static final class Missing extends IOException {
        Missing() {
            super("engine missing");
        }
    }

    private Engine() {
    }

    /**
     * The engine's folder, named by the start of its archive's sum: a later engine, even with the
     * same file names, lands in a folder of its own and is fetched anew, never mixed with the old.
     */
    static File dir(Context c) {
        String sum;
        try {
            sum = list(c).optString("sha256");
        } catch (IOException e) {
            sum = "";
        }
        return new File(c.getFilesDir(), "engine-" + (sum.length() >= 12 ? sum.substring(0, 12) : "unknown"));
    }

    /** Whether every library of the engine is in its folder. */
    static boolean ready(Context c) {
        try {
            for (String f : names(c)) {
                if (!new File(dir(c), f).isFile()) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Whether the engine is on its way now. */
    static boolean coming(Context c) {
        return Fetch.active(c, KEY);
    }

    /** Megabytes the engine takes to fetch; 0 when the list cannot be read. */
    static int megabytes(Context c) {
        try {
            return (int) Math.round(list(c).optLong("bytes") / 1048576.0);
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Starts fetching the engine unless it is here or coming. Quiet with a set of other files,
     * any network when the person is waiting for an answer. Not on the main thread.
     */
    static synchronized void fetch(Context c, boolean anyNetwork, boolean quiet) {
        // A download whose end was missed is taken up first; one being unpacked is waited for.
        finish(c);
        if (ready(c)) {
            return;
        }
        if (coming(c)) {
            Fetch.Progress p = Fetch.progress(c, KEY);
            boolean waitsForWifi = p != null && p.status == android.app.DownloadManager.STATUS_PAUSED
                    && p.reason == android.app.DownloadManager.PAUSED_QUEUED_FOR_WIFI;
            if (!(anyNetwork && waitsForWifi)) {
                return;
            }
            // Someone is waiting for an answer now: the fetch kept for Wi-Fi goes by any network.
            Fetch.cancel(c, KEY);
        }
        try {
            File outer = c.getExternalFilesDir("packs");
            if (outer == null) {
                throw new IOException("engine: no outer folder");
            }
            outer.mkdirs();
            JSONObject o = list(c);
            Fetch.Entry e = new Fetch.Entry();
            e.name = c.getString(R.string.engine_download_title);
            e.bytes = o.optLong("bytes");
            e.sha256 = o.optString("sha256").toLowerCase(java.util.Locale.ROOT);
            e.sources = o.getJSONArray("sources");
            Fetch.start(c, KEY, e, new File(outer, "engine.zip"), anyNetwork, quiet);
            Diag.mark(c, "engine: on its way");
        } catch (IOException | JSONException ex) {
            Diag.log(c, "engine: cannot fetch", ex);
        }
    }

    /**
     * Moves the fetch on and unpacks the libraries once the file is whole and checked. Returns
     * Fetch.DONE, WORKING, FAILED or NONE. Slow: not on the main thread.
     */
    static synchronized int finish(Context c) {
        Fetch.Outcome o = Fetch.step(c, KEY);
        if (o.state != Fetch.DONE) {
            return o.state;
        }
        try (InputStream in = new FileInputStream(o.file)) {
            unpack(c, in);
            Diag.mark(c, "engine: in place");
            return Fetch.DONE;
        } catch (IOException e) {
            Diag.log(c, "engine: unpack failed", e);
            return Fetch.FAILED;
        } finally {
            o.file.delete();
        }
    }

    /** Only the listed libraries, each checked by its sum, into a fresh folder that replaces the old one when complete. */
    private static void unpack(Context c, InputStream zipped) throws IOException {
        JSONObject sums = list(c).optJSONObject("files");
        if (sums == null) {
            throw new IOException("engine: no files in the list");
        }
        File target = dir(c);
        File fresh = new File(target.getParentFile(), target.getName() + ".new");
        delete(fresh);
        if (!fresh.mkdirs()) {
            throw new IOException("engine: cannot make " + fresh);
        }
        try (ZipInputStream z = new ZipInputStream(zipped)) {
            byte[] buf = new byte[1 << 16];
            ZipEntry en;
            while ((en = z.getNextEntry()) != null) {
                String name = new File(en.getName()).getName();
                if (en.isDirectory() || !sums.has(name)) {
                    continue;
                }
                File out = new File(fresh, name);
                long total = 0;
                try (OutputStream w = new FileOutputStream(out)) {
                    int n;
                    while ((n = z.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_FILE) {
                            throw new IOException("engine: " + name + " too large");
                        }
                        w.write(buf, 0, n);
                    }
                }
                if (!sums.optString(name).equalsIgnoreCase(LanguagePack.sha256(out))) {
                    delete(fresh);
                    throw new IOException("engine: " + name + " does not match its sum");
                }
                // Code loaded from the app's own storage is kept unwritable.
                out.setWritable(false, false);
            }
        }
        for (Iterator<String> it = sums.keys(); it.hasNext();) {
            String f = it.next();
            if (!new File(fresh, f).isFile()) {
                delete(fresh);
                throw new IOException("engine: " + f + " missing");
            }
        }
        delete(target);
        if (!fresh.renameTo(target)) {
            throw new IOException("engine: cannot put the libraries in place");
        }
        // Earlier engines, under other names, are no longer needed.
        File[] all = c.getFilesDir().listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.isDirectory() && f.getName().startsWith("engine-") && !f.equals(target)) {
                    delete(f);
                }
            }
        }
    }

    private static List<String> names(Context c) throws IOException {
        JSONObject sums = list(c).optJSONObject("files");
        List<String> out = new ArrayList<String>();
        if (sums != null) {
            for (Iterator<String> it = sums.keys(); it.hasNext();) {
                out.add(it.next());
            }
        }
        if (out.isEmpty()) {
            throw new IOException("engine: no files in the list");
        }
        return out;
    }

    private static JSONObject cached;

    private static synchronized JSONObject list(Context c) throws IOException {
        if (cached != null) {
            return cached;
        }
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(LIST), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                b.append(line).append('\n');
            }
        }
        try {
            cached = new JSONObject(b.toString());
            return cached;
        } catch (JSONException ex) {
            throw new IOException("engine: " + ex.getMessage());
        }
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) {
            for (File g : in) {
                g.setWritable(true, false);
                delete(g);
            }
        }
        f.delete();
    }
}
