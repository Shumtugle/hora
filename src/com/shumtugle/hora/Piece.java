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
import java.util.Iterator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * A part of Hora fetched once instead of travelling in the package: the model's
 * engine, the microphone's recognizer, the large stress list. What to fetch, from
 * where, and each file's sum, the app's own list in the assets says. A piece lands
 * in a folder named after its archive's sum, so a later one never mixes with the
 * one before; the folder appears only when every file is in it and checked.
 */
final class Piece {
    static final Piece ENGINE = new Piece("engine", "talk/engine.json", R.string.engine_download_title, true,
            "engine:model");
    static final Piece HEAR = new Piece("hear", "talk/hear.json", R.string.hear_download_title, false, null);
    static final Piece STRESS = new Piece("stress", "talk/stress.json", R.string.stress_download_title, false, null);
    private static final Piece[] ALL = {ENGINE, HEAR, STRESS};

    private static final long MAX_FILE = 128L * 1024 * 1024;
    /** Written last into a piece's folder: a folder without it is not taken for whole. */
    private static final String WHOLE = ".whole";

    private final String id;
    private final String listAsset;
    private final int title;
    /** Code the system loads: kept unwritable once in place. */
    private final boolean code;
    /** The key an earlier build fetched this piece under, or null. */
    private final String oldKey;
    /** Read once; guarded by its own lock, never by the long unpacking. */
    private volatile JSONObject list;
    private final Object listLock = new Object();

    private Piece(String id, String listAsset, int title, boolean code, String oldKey) {
        this.id = id;
        this.listAsset = listAsset;
        this.title = title;
        this.code = code;
        this.oldKey = oldKey;
    }

    /** The fetch's key; the receiver hands a finished download back by it. */
    String key() {
        return "piece:" + id;
    }

    /** The piece a fetch key belongs to, or null. */
    static Piece byKey(String key) {
        for (Piece p : ALL) {
            if (p.key().equals(key)) {
                return p;
            }
        }
        return null;
    }

    /** The archive's sum as the list gives it; it names the folder and tells versions apart. */
    String sum(Context c) {
        try {
            return list(c).optString("sha256");
        } catch (IOException e) {
            return "";
        }
    }

    File dir(Context c) {
        String s = sum(c);
        return new File(c.getFilesDir(), id + "-" + (s.length() >= 12 ? s.substring(0, 12) : "unknown"));
    }

    File file(Context c, String name) {
        return new File(dir(c), name);
    }

    /** Whether every file of the piece is in its folder. */
    boolean ready(Context c) {
        if (!new File(dir(c), WHOLE).isFile()) {
            return false;
        }
        try {
            JSONObject files = files(c);
            for (Iterator<String> it = files.keys(); it.hasNext();) {
                if (!new File(dir(c), it.next()).isFile()) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Whether the piece is on its way now. */
    boolean coming(Context c) {
        return Fetch.active(c, key());
    }

    /** Megabytes to fetch; 0 when the list cannot be read. */
    int megabytes(Context c) {
        try {
            return (int) Math.round(list(c).optLong("bytes") / 1048576.0);
        } catch (IOException e) {
            return 0;
        }
    }

    long bytes(Context c) {
        try {
            return list(c).optLong("bytes");
        } catch (IOException e) {
            return 0;
        }
    }

    /** Bytes the piece takes on the phone; 0 when absent. */
    long size(Context c) {
        long n = 0;
        File[] all = dir(c).listFiles();
        if (all != null) {
            for (File f : all) {
                n += f.length();
            }
        }
        return n;
    }

    /**
     * Starts fetching the piece unless it is here or coming. A download whose end was missed is
     * taken up first, and one being unpacked is waited for. When someone waits now (any network),
     * a fetch kept for Wi-Fi goes by any network instead. Not on the main thread.
     */
    synchronized void fetch(Context c, boolean anyNetwork, boolean quiet) {
        adopt(c);
        if (oldKey != null && Fetch.active(c, oldKey)) {
            // A download an earlier build started under another name would fight this one for its file.
            Fetch.cancel(c, oldKey);
        }
        finish(c);
        if (ready(c)) {
            return;
        }
        if (coming(c)) {
            Fetch.Progress p = Fetch.progress(c, key());
            boolean waitsForWifi = p != null && p.status == android.app.DownloadManager.STATUS_PAUSED
                    && p.reason == android.app.DownloadManager.PAUSED_QUEUED_FOR_WIFI;
            if (!(anyNetwork && waitsForWifi)) {
                return;
            }
            Fetch.cancel(c, key());
        }
        try {
            File outer = c.getExternalFilesDir("packs");
            if (outer == null) {
                throw new IOException(id + ": no outer folder");
            }
            outer.mkdirs();
            JSONObject o = list(c);
            Fetch.Entry e = new Fetch.Entry();
            e.name = c.getString(title);
            e.bytes = o.optLong("bytes");
            e.sha256 = o.optString("sha256").toLowerCase(java.util.Locale.ROOT);
            e.sources = o.getJSONArray("sources");
            Fetch.start(c, key(), e, new File(outer, id + ".zip"), anyNetwork, quiet);
            Diag.mark(c, id + ": on its way");
        } catch (IOException | JSONException ex) {
            Diag.log(c, id + ": cannot fetch", ex);
        }
    }

    /**
     * Moves the fetch on and unpacks the piece once the file is whole and checked. Returns
     * Fetch.DONE, WORKING, FAILED or NONE. Slow: not on the main thread.
     */
    synchronized int finish(Context c) {
        // Both of the app's processes may move a fetch on; the lock file lets one at a time.
        try (java.io.RandomAccessFile lockFile = new java.io.RandomAccessFile(
                new File(c.getFilesDir(), id + ".lock"), "rw");
             java.nio.channels.FileLock held = lockFile.getChannel().lock()) {
            Fetch.Outcome o = Fetch.step(c, key());
            if (o.state != Fetch.DONE) {
                return o.state;
            }
            try (InputStream in = new FileInputStream(o.file)) {
                unpack(c, in);
                Diag.mark(c, id + ": in place");
                return Fetch.DONE;
            } catch (IOException e) {
                Diag.log(c, id + ": unpack failed", e);
                return Fetch.FAILED;
            } finally {
                o.file.delete();
            }
        } catch (IOException e) {
            Diag.log(c, id + ": no lock", e);
            return Fetch.FAILED;
        }
    }

    /** Takes the piece from an archive the person already has, checked file by file. Slow. */
    synchronized void unpack(Context c, InputStream zipped) throws IOException {
        JSONObject sums = files(c);
        File target = dir(c);
        File fresh = new File(target.getParentFile(), target.getName() + ".new");
        delete(fresh);
        if (!fresh.mkdirs()) {
            throw new IOException(id + ": cannot make " + fresh);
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
                try (FileOutputStream w = new FileOutputStream(out)) {
                    int n;
                    while ((n = z.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_FILE) {
                            throw new IOException(id + ": " + name + " too large");
                        }
                        w.write(buf, 0, n);
                    }
                    // On the disk before the folder is called whole.
                    w.getFD().sync();
                }
                if (!sums.optString(name).equalsIgnoreCase(LanguagePack.sha256(out))) {
                    delete(fresh);
                    throw new IOException(id + ": " + name + " does not match its sum");
                }
                if (code) {
                    // Code loaded from the app's own storage is kept unwritable.
                    out.setWritable(false, false);
                }
            }
        }
        for (Iterator<String> it = sums.keys(); it.hasNext();) {
            String f = it.next();
            if (!new File(fresh, f).isFile()) {
                delete(fresh);
                throw new IOException(id + ": " + f + " missing");
            }
        }
        try (FileOutputStream w = new FileOutputStream(new File(fresh, WHOLE))) {
            w.write(sum(c).getBytes("US-ASCII"));
            w.getFD().sync();
        }
        delete(target);
        if (!fresh.renameTo(target)) {
            throw new IOException(id + ": cannot put it in place");
        }
        forgetOthers(c, target);
    }

    /**
     * A folder an earlier build filled before folders were marked whole: taken as it is when every
     * file matches its sum, rather than fetched again. Slow: not on the main thread.
     */
    private void adopt(Context c) {
        File d = dir(c);
        if (new File(d, WHOLE).isFile() || !d.isDirectory()) {
            return;
        }
        try {
            JSONObject sums = files(c);
            for (Iterator<String> it = sums.keys(); it.hasNext();) {
                String name = it.next();
                File f = new File(d, name);
                if (!f.isFile() || !sums.optString(name).equalsIgnoreCase(LanguagePack.sha256(f))) {
                    return;
                }
            }
            try (FileOutputStream w = new FileOutputStream(new File(d, WHOLE))) {
                w.write(sum(c).getBytes("US-ASCII"));
                w.getFD().sync();
            }
            Diag.mark(c, id + ": an earlier copy taken as whole");
        } catch (IOException e) {
            Diag.log(c, id + ": earlier copy not taken", e);
        }
    }

    /** Removes the piece from the phone, with whatever was made from it. */
    synchronized void remove(Context c) {
        delete(dir(c));
        forgetOthers(c, null);
        if (this == STRESS) {
            BigStress.forget(c);
        }
    }

    /** Earlier versions of the piece, under other names, are no longer needed. */
    private void forgetOthers(Context c, File keep) {
        File[] all = c.getFilesDir().listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.isDirectory() && f.getName().startsWith(id + "-") && !f.equals(keep)) {
                    delete(f);
                }
            }
        }
    }

    private JSONObject files(Context c) throws IOException {
        JSONObject sums = list(c).optJSONObject("files");
        if (sums == null || sums.length() == 0) {
            throw new IOException(id + ": no files in the list");
        }
        return sums;
    }

    private JSONObject list(Context c) throws IOException {
        JSONObject l = list;
        if (l != null) {
            return l;
        }
        synchronized (listLock) {
            return readList(c);
        }
    }

    private JSONObject readList(Context c) throws IOException {
        if (list != null) {
            return list;
        }
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open(listAsset), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                b.append(line).append('\n');
            }
        }
        try {
            list = new JSONObject(b.toString());
            return list;
        } catch (JSONException ex) {
            throw new IOException(id + ": " + ex.getMessage());
        }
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
