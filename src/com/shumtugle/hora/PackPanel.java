package com.shumtugle.hora;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;

/**
 * One pack on a screen: what is there and what can be done next. Fetched by
 * Wi-Fi unless asked otherwise, or taken from a file the person already has.
 * The screen that holds the panel passes on its resume, pause and results.
 */
final class PackPanel {
    /** What a panel shows and acts on: a language pack, or a piece of the app fetched apart. */
    interface Item {
        String key();

        boolean installed(Context c);

        long size(Context c);

        void start(Context c, boolean anyNetwork) throws Exception;

        int finish(Context c);

        void unpack(Context c, InputStream in) throws java.io.IOException;

        void remove(Context c);
    }

    /** A language pack as a panel's item. */
    static Item pack(final String id) {
        return new Item() {
            @Override
            public String key() {
                return LanguagePack.key(id);
            }

            @Override
            public boolean installed(Context c) {
                return LanguagePack.installed(c, id);
            }

            @Override
            public long size(Context c) {
                return LanguagePack.size(c, id);
            }

            @Override
            public void start(Context c, boolean anyNetwork) throws Exception {
                LanguagePack.start(c, id, anyNetwork);
            }

            @Override
            public int finish(Context c) {
                return LanguagePack.finish(c, id);
            }

            @Override
            public void unpack(Context c, InputStream in) throws java.io.IOException {
                LanguagePack.unpack(c, id, in);
            }

            @Override
            public void remove(Context c) {
                LanguagePack.remove(c, id);
            }
        };
    }

    /** A piece of the app as a panel's item. */
    static Item piece(final Piece p) {
        return new Item() {
            @Override
            public String key() {
                return p.key();
            }

            @Override
            public boolean installed(Context c) {
                return p.ready(c);
            }

            @Override
            public long size(Context c) {
                return p.size(c);
            }

            @Override
            public void start(Context c, boolean anyNetwork) {
                p.fetch(c, anyNetwork, false);
            }

            @Override
            public int finish(Context c) {
                return p.finish(c);
            }

            @Override
            public void unpack(Context c, InputStream in) throws java.io.IOException {
                p.unpack(c, in);
            }

            @Override
            public void remove(Context c) {
                p.remove(c);
            }
        };
    }

    private final Activity a;
    private final String id;
    private final Item item;
    private final int request;
    private final int megabytes;
    private final int badFile;
    private final int note;
    private final boolean removable;
    private final Runnable changed;
    private final LinearLayout box;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Set while something slow runs (reading the list, unpacking); the panel shows it instead of the state. */
    private int busy;
    /** The last trouble in words, shown until the next action. */
    private String trouble;
    private boolean shown;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            show();
        }
    };

    /**
     * @param request  the request code for choosing a file, unique on the screen
     * @param megabytes the size said on the download button
     * @param badFile  what to say when a chosen file is not this pack
     * @param note     a line under the installed state, or 0
     * @param changed  run on the main thread when the pack came or went, or null
     */
    PackPanel(Activity a, String id, int request, int megabytes, int badFile, int note, boolean removable,
              Runnable changed) {
        this(a, id, pack(id), request, megabytes, badFile, note, removable, changed);
    }

    /** The same for any item; id names it in the journal and the thread. */
    PackPanel(Activity a, String id, Item item, int request, int megabytes, int badFile, int note, boolean removable,
              Runnable changed) {
        this.a = a;
        this.id = id;
        this.item = item;
        this.request = request;
        this.megabytes = megabytes;
        this.badFile = badFile;
        this.note = note;
        this.removable = removable;
        this.changed = changed;
        box = Ui.column(a);
    }

    View view() {
        return box;
    }

    void resume() {
        shown = true;
        // A download that ended while the screen was closed is finished here too.
        settle();
        show();
    }

    void pause() {
        shown = false;
        main.removeCallbacks(tick);
    }

    private void settle() {
        Fetch.Progress p = Fetch.progress(a, item.key());
        if (p != null && (p.status == DownloadManager.STATUS_SUCCESSFUL || p.status == DownloadManager.STATUS_FAILED)) {
            work(R.string.lang_installing, new Job() {
                @Override
                public String run() {
                    return item.finish(a) == Fetch.FAILED ? a.getString(R.string.lang_failed) : null;
                }
            });
        }
    }

    private void show() {
        main.removeCallbacks(tick);
        box.removeAllViews();
        LinearLayout plate = Kit.plate(a);
        box.addView(plate, Kit.wide());
        if (busy != 0) {
            plate.addView(Kit.status(a, a.getString(busy), Kit.Mood.UNKNOWN));
            return;
        }
        Fetch.Progress p = Fetch.progress(a, item.key());
        if (p != null && p.status != DownloadManager.STATUS_SUCCESSFUL && p.status != DownloadManager.STATUS_FAILED) {
            plate.addView(Kit.status(a, downloading(p), Kit.Mood.UNKNOWN));
            box.addView(Kit.link(a, a.getString(R.string.lang_cancel), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Fetch.cancel(a, item.key());
                    show();
                }
            }), Kit.below(a, 8));
            if (shown) {
                main.postDelayed(tick, 1000);
            }
            return;
        }
        if (p != null) {
            // Done or failed, but not settled yet: settled now.
            settle();
            return;
        }
        boolean pack = item.installed(a);
        // The voice may still live where an older build put it: it is here all the same.
        if (pack || (LanguagePack.NATIVE.equals(id) && Voice.ready(a))) {
            plate.addView(Kit.status(a, pack ? a.getString(R.string.lang_installed,
                    Math.round(item.size(a) / 1e6)) : a.getString(R.string.lang_builtin), Kit.Mood.FINE));
            if (note != 0) {
                TextView line = Ui.text(a, a.getString(note), 14, Palette.MUTED);
                line.setPadding(Ui.dp(a, Kit.PAD), 0, Ui.dp(a, Kit.PAD), Ui.dp(a, 16));
                plate.addView(line);
            }
            if (removable && pack) {
                box.addView(Kit.link(a, a.getString(R.string.lang_remove), new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // Off the window's thread: a fetch of the same part may hold it for a moment.
                        work(R.string.lang_removing, new Job() {
                            @Override
                            public String run() {
                                item.remove(a);
                                return null;
                            }
                        });
                    }
                }), Kit.below(a, 8));
            }
            return;
        }
        plate.addView(Kit.status(a, trouble != null ? trouble : a.getString(R.string.lang_absent),
                trouble != null ? Kit.Mood.TROUBLE : Kit.Mood.UNKNOWN));
        box.addView(Kit.primary(a, a.getString(R.string.pack_get_wifi, megabytes), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetch(false);
            }
        }), Kit.below(a, 16));
        box.addView(Kit.link(a, a.getString(R.string.lang_get_now), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetch(true);
            }
        }), Kit.below(a, 8));
        box.addView(Kit.link(a, a.getString(R.string.lang_from_file), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), request);
            }
        }));
    }

    private String downloading(Fetch.Progress p) {
        if (p.status == DownloadManager.STATUS_PAUSED
                && p.reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI) {
            return a.getString(R.string.lang_waiting_wifi);
        }
        if (p.status == DownloadManager.STATUS_PAUSED) {
            return a.getString(R.string.lang_waiting_net);
        }
        if (p.total <= 0) {
            return a.getString(R.string.lang_starting);
        }
        return a.getString(R.string.lang_downloading, (int) (p.done * 100 / p.total));
    }

    private void fetch(final boolean anyNetwork) {
        trouble = null;
        work(R.string.lang_asking, new Job() {
            @Override
            public String run() {
                try {
                    item.start(a, anyNetwork);
                    return null;
                } catch (Exception e) {
                    Diag.log(a, "pack: list unavailable for " + id, e);
                    return a.getString(R.string.lang_no_list);
                }
            }
        });
    }

    /** A file chosen for this panel; false when the result is not its own. */
    boolean result(int code, int result, Intent data) {
        if (code != request) {
            return false;
        }
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        final Uri uri = data.getData();
        trouble = null;
        work(R.string.lang_installing, new Job() {
            @Override
            public String run() {
                try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                    item.unpack(a, in);
                    Diag.mark(a, "pack: " + id + " taken from a file");
                    return null;
                } catch (Exception e) {
                    Diag.log(a, "pack: file refused for " + id, e);
                    return a.getString(badFile);
                }
            }
        });
        return true;
    }

    private interface Job {
        /** Does the slow part; returns trouble in words, or null when all went well. */
        String run();
    }

    private void work(int what, final Job job) {
        if (busy != 0) {
            return;
        }
        busy = what;
        show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String t = job.run();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = 0;
                        trouble = t;
                        if (!a.isFinishing()) {
                            show();
                        }
                        if (t == null && changed != null) {
                            changed.run();
                        }
                    }
                });
            }
        }, "pack-" + id).start();
    }
}
