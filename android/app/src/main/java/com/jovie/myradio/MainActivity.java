package com.jovie.myradio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private TextView nName, nStatus, tabFavs, tabAll, tabLib, tabLog;
    private ImageView nLogo;
    private ImageButton nToggle;
    private RecyclerView list;
    private final Rows rows = new Rows();
    private ItemTouchHelper dragger;
    private boolean showAll, dragging, resolving;
    private int tab; // 0 favorites, 1 all stations, 2 library, 3 log
    private PlayerService.Local svc;
    private boolean seeking;
    private final android.content.ServiceConnection conn = new android.content.ServiceConnection() {
        @Override public void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) { svc = (PlayerService.Local) b; }
        @Override public void onServiceDisconnected(android.content.ComponentName n) { svc = null; }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() { tick(); main.postDelayed(this, 500); }
    };

    private final BroadcastReceiver state = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { renderNow(); if (!dragging) reload(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }
        nName = findViewById(R.id.n_name);
        nStatus = findViewById(R.id.n_status);
        nLogo = findViewById(R.id.n_logo);
        nToggle = findViewById(R.id.n_toggle);
        tabFavs = findViewById(R.id.tabFavs);
        tabAll = findViewById(R.id.tabAll);
        tabLib = findViewById(R.id.tabLib);
        tabLog = findViewById(R.id.tabLog);
        list = findViewById(R.id.list);

        nToggle.setOnClickListener(v -> PlayerService.send(this, new Intent(PlayerService.ACTION_TOGGLE)));
        findViewById(R.id.n_next).setOnClickListener(v -> PlayerService.send(this, new Intent(PlayerService.ACTION_NEXT)));
        findViewById(R.id.n_credits).setOnClickListener(v -> showCredits());
        findViewById(R.id.n_song).setOnClickListener(v -> showCredits());
        findViewById(R.id.n_prev).setOnClickListener(v -> PlayerService.send(this, new Intent(PlayerService.ACTION_PREV)));
        findViewById(R.id.fab).setOnClickListener(v -> startActivity(new Intent(this, tab == 2 ? LibraryActivity.class : AddActivity.class)));
        tabFavs.setOnClickListener(v -> setTab(0));
        tabAll.setOnClickListener(v -> setTab(1));
        tabLib.setOnClickListener(v -> setTab(2));
        tabLog.setOnClickListener(v -> setTab(3));
        ((android.widget.SeekBar) findViewById(R.id.n_seek)).setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int p, boolean user) {
                if (user) ((TextView) findViewById(R.id.n_pos)).setText(Archive.clock(p / 1000));
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) { seeking = true; }
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {
                seeking = false;
                if (svc != null) svc.player().seekTo(sb.getProgress());
            }
        });

        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(rows);
        dragger = new ItemTouchHelper(new DragCallback());
        dragger.attachToRecyclerView(list);

        setTab(getPreferences(MODE_PRIVATE).getInt("tab", getPreferences(MODE_PRIVATE).getBoolean("showAll", false) ? 1 : 0));

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(Store.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(state, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(state, f);
        renderNow();
        reload();
        resolve();
        bindService(new Intent(this, PlayerService.class), conn, 0);
        main.post(ticker);
    }

    @Override protected void onStop() {
        try { unregisterReceiver(state); } catch (Exception ignored) { }
        main.removeCallbacks(ticker);
        try { unbindService(conn); } catch (Exception ignored) { }
        svc = null;
        super.onStop();
    }

    @Override protected void onDestroy() { bg.shutdownNow(); super.onDestroy(); }

    private void resolve() {
        if (resolving) return;
        resolving = true;
        bg.execute(() -> {
            boolean changed = Store.resolveMissing(getApplicationContext());
            main.post(() -> {
                resolving = false;
                if (changed && !isFinishing()) { reload(); RadioWidget.updateAll(this); }
            });
        });
    }

    private void setTab(int t) {
        tab = t;
        showAll = t == 1;
        getPreferences(MODE_PRIVATE).edit().putInt("tab", t).apply();
        TextView[] tabs = {tabFavs, tabAll, tabLib, tabLog};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setBackgroundResource(i == t ? R.drawable.tab_on : 0);
            tabs[i].setTextColor(getColor(i == t ? R.color.onAmber : R.color.dim));
        }
        findViewById(R.id.fab).setVisibility(t == 3 ? View.GONE : View.VISIBLE);
        reload();
        list.scrollToPosition(0);
    }

    /** Seek bar for on-demand recordings. */
    private void tick() {
        boolean album = Store.albumMode(this) && Store.current(this) != null;
        findViewById(R.id.n_seekRow).setVisibility(album ? View.VISIBLE : View.GONE);
        findViewById(R.id.n_prev).setVisibility(album ? View.VISIBLE : View.GONE);
        if (!album || svc == null || seeking) return;
        androidx.media3.exoplayer.ExoPlayer p = svc.player();
        long dur = p.getDuration(), pos = p.getCurrentPosition();
        android.widget.SeekBar sb = findViewById(R.id.n_seek);
        if (dur > 0 && dur != androidx.media3.common.C.TIME_UNSET) {
            sb.setMax((int) dur);
            sb.setProgress((int) pos);
            ((TextView) findViewById(R.id.n_dur)).setText(Archive.clock(dur / 1000));
        }
        ((TextView) findViewById(R.id.n_pos)).setText(Archive.clock(Math.max(1, pos / 1000)));
    }

    // ---- now playing ----
    private void renderNow() {
        Store.Station cur = Store.current(this);
        boolean playing = Store.playing(this);
        nName.setText(cur == null ? "Pick a station" : cur.name);
        String s = Store.status(this);
        nStatus.setText(cur == null ? "Tap a station below" : (s.isEmpty() ? "Paused" : s));
        nStatus.setTextColor(getColor(playing ? R.color.amber : R.color.dim));
        nToggle.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        setLogo(nLogo, cur == null ? "" : cur.favicon);
        String song = Store.songLine(this);
        findViewById(R.id.n_songRow).setVisibility(song.isEmpty() || cur == null ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.n_song)).setText(song);
    }

    private void showCredits() {
        String title = Store.songTitle(this), artist = Store.songArtist(this);
        if (title.isEmpty() && artist.isEmpty()) return;
        Credits.show(this, artist, title);
    }

    // ---- the list ----
    private void reload() {
        List<Object> items = new ArrayList<>();
        if (tab == 2) {
            libraryItems(items);
        } else if (tab == 3) {
            logItems(items);
        } else if (showAll) {
            List<Store.Station> all = Store.all(this);
            for (String g : Store.GENRES) {
                List<Store.Station> group = new ArrayList<>();
                for (Store.Station s : all) if (Store.genreOf(s).equals(g)) group.add(s);
                if (group.isEmpty()) continue;
                items.add(g);
                items.addAll(group);
            }
            if (all.isEmpty()) items.add("No stations yet. Tap + to search or browse by genre.");
        } else {
            List<Store.Station> favs = Store.favs(this);
            items.addAll(favs);
            if (favs.isEmpty()) items.add("No favorites yet. Tap ☆ on a station in All stations, or tap + to find more.");
        }
        rows.items = items;
        rows.notifyDataSetChanged();
    }

    /** A plain row: title, subtitle, optional picture, tap and long-press actions. */
    static final class Line {
        String title, sub, art;
        boolean highlight;
        Runnable click, longClick;
        Line(String title, String sub, String art, Runnable click) { this.title = title; this.sub = sub; this.art = art; this.click = click; }
    }

    /** One or two wide buttons in a row. */
    static final class Tools {
        String a, b;
        Runnable ra, rb;
        Tools(String a, Runnable ra, String b, Runnable rb) { this.a = a; this.ra = ra; this.b = b; this.rb = rb; }
    }

    private void libraryItems(List<Object> items) {
        items.add(new Tools("Search the library", () -> startActivity(new Intent(this, LibraryActivity.class)), null, null));
        // Recently played recordings, from the log.
        List<String> seen = new ArrayList<>();
        List<Line> recent = new ArrayList<>();
        for (org.json.JSONObject e : Store.readLog(this, 600)) {
            if (!Store.LOG_TRACK.equals(e.optString("k"))) continue;
            String id = e.optString("r");
            if (id.isEmpty() || seen.contains(id)) continue;
            seen.add(id);
            Line l = new Line(e.optString("so"), e.optString("ar") + " · " + when(e.optLong("t")), e.optString("a"),
                    () -> startActivity(new Intent(this, LibraryActivity.class).putExtra(LibraryActivity.EXTRA_ALBUM, id)));
            recent.add(l);
            if (recent.size() >= 10) break;
        }
        if (!recent.isEmpty()) { items.add("Recently played"); items.addAll(recent); }
        String section = null;
        for (int i = 0; i < Archive.SHELVES.length; i++) {
            String[] sh = Archive.SHELVES[i];
            if (!sh[0].equals(section)) { section = sh[0]; items.add(section); }
            final int idx = i;
            items.add(new Line(sh[1], null, null,
                    () -> startActivity(new Intent(this, LibraryActivity.class).putExtra(LibraryActivity.EXTRA_SHELF, idx))));
        }
    }

    private void logItems(List<Object> items) {
        List<org.json.JSONObject> log = Store.readLog(this, 500);
        items.add(new Tools("Copy log", this::copyLog, "Clear log", this::clearLog));
        if (log.isEmpty()) { items.add("Nothing yet. Songs, stations and recordings you play will show up here."); return; }
        String day = null;
        for (org.json.JSONObject e : log) {
            long t = e.optLong("t");
            String d = dayLabel(t);
            if (!d.equals(day)) { day = d; items.add(d); }
            String kind = e.optString("k"), title = e.optString("ti"), artist = e.optString("ar"), source = e.optString("so");
            String time = android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(t));
            Line l;
            if (Store.LOG_STATION.equals(kind)) {
                l = new Line("Tuned in to " + title, time, e.optString("a"), () -> replay(e));
            } else {
                String sub = time + (artist.isEmpty() ? "" : " · " + artist) + (source.isEmpty() ? "" : " · " + source);
                l = new Line(title, sub, e.optString("a"), () -> Credits.show(this, artist, title, null, ""));
            }
            l.longClick = () -> logMenu(e);
            items.add(l);
        }
    }

    private void logMenu(org.json.JSONObject e) {
        boolean station = Store.LOG_STATION.equals(e.optString("k"));
        List<String> opts = new ArrayList<>();
        if (!station) opts.add("Credits");
        opts.add(Store.LOG_TRACK.equals(e.optString("k")) ? "Open the recording" : "Play the station");
        if (!station && !e.optString("ar").isEmpty()) opts.add("Find " + e.optString("ar") + " on Hoopla (free)");
        opts.add("Delete from log");
        new AlertDialog.Builder(this)
                .setTitle(e.optString("ti"))
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    String o = opts.get(w);
                    if (o.equals("Credits")) Credits.show(this, e.optString("ar"), e.optString("ti"), null, "");
                    else if (o.startsWith("Find ")) Credits.hoopla(this, e.optString("ar"));
                    else if (o.startsWith("Delete")) { Store.deleteLogEntry(this, e.optLong("t")); reload(); }
                    else replay(e);
                })
                .show();
    }

    /** Plays the station again, or opens the recording, for a log entry. */
    private void replay(org.json.JSONObject e) {
        String ref = e.optString("r");
        if (Store.LOG_TRACK.equals(e.optString("k"))) {
            if (!ref.isEmpty()) startActivity(new Intent(this, LibraryActivity.class).putExtra(LibraryActivity.EXTRA_ALBUM, ref));
            return;
        }
        Store.Station s = Store.byId(this, ref);
        if (s == null) for (Store.Station x : Store.all(this)) if (x.name.equals(e.optString("so"))) s = x;
        if (s != null) play(s);
        else android.widget.Toast.makeText(this, "That station isn't in your list anymore.", android.widget.Toast.LENGTH_SHORT).show();
    }

    private void copyLog() {
        StringBuilder b = new StringBuilder("My Radio listening log\n");
        String day = null;
        java.text.DateFormat tf = android.text.format.DateFormat.getTimeFormat(this);
        for (org.json.JSONObject e : Store.readLog(this, 5000)) {
            String d = dayLabel(e.optLong("t"));
            if (!d.equals(day)) { day = d; b.append("\n").append(d).append("\n"); }
            b.append(tf.format(new java.util.Date(e.optLong("t")))).append("  ");
            if (Store.LOG_STATION.equals(e.optString("k"))) b.append("Tuned in to ").append(e.optString("ti"));
            else {
                b.append(e.optString("ti"));
                if (!e.optString("ar").isEmpty()) b.append(" — ").append(e.optString("ar"));
                if (!e.optString("so").isEmpty()) b.append("  (").append(e.optString("so")).append(")");
            }
            b.append("\n");
        }
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Listening log", b.toString()));
        android.widget.Toast.makeText(this, "Log copied. Paste it into a note or message.", android.widget.Toast.LENGTH_SHORT).show();
    }

    private void clearLog() {
        new AlertDialog.Builder(this)
                .setMessage("Clear your whole listening log? This can't be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (d, w) -> { Store.clearLog(this); reload(); })
                .show();
    }

    private String dayLabel(long t) {
        java.util.Calendar now = java.util.Calendar.getInstance(), c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        int days = (int) ((startOfDay(now) - startOfDay(c)) / 86_400_000L);
        if (days == 0) return "Today";
        if (days == 1) return "Yesterday";
        return new java.text.SimpleDateFormat(days < 300 ? "EEE, MMM d" : "EEE, MMM d, yyyy", java.util.Locale.getDefault()).format(new java.util.Date(t));
    }

    private static long startOfDay(java.util.Calendar c) {
        java.util.Calendar x = (java.util.Calendar) c.clone();
        x.set(java.util.Calendar.HOUR_OF_DAY, 0); x.set(java.util.Calendar.MINUTE, 0);
        x.set(java.util.Calendar.SECOND, 0); x.set(java.util.Calendar.MILLISECOND, 0);
        return x.getTimeInMillis();
    }

    private String when(long t) {
        String d = dayLabel(t);
        return d.equals("Today") ? android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(t)) : d;
    }

    private void play(Store.Station s) {
        if (!s.url.isEmpty()) {
            PlayerService.send(this, new Intent(PlayerService.ACTION_PLAY_STATION)
                    .putExtra(PlayerService.EXTRA_STATION, s.toJson().toString()));
        } else if (s.miss) {
            findStream(s);
        } else {
            resolve();
        }
    }

    private void findStream(Store.Station s) {
        String term = !s.q.isEmpty() ? s.q : s.name.replaceAll("\\s[\\d.]+.*$", "");
        startActivity(new Intent(this, AddActivity.class)
                .putExtra(AddActivity.EXTRA_QUERY, term)
                .putExtra(AddActivity.EXTRA_REPLACE_ID, s.id));
    }

    private void menu(Store.Station s) {
        String[] items = {
                s.fav ? "Remove from favorites" : "Add to favorites",
                "Change genre",
                "Change stream link",
                "Find a different stream",
                "Delete station"};
        new AlertDialog.Builder(this)
                .setTitle(s.name)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: Store.setFav(this, s.id, !s.fav); changed(); break;
                        case 1: pickGenre(s); break;
                        case 2: editLink(s); break;
                        case 3: findStream(s); break;
                        case 4:
                            new AlertDialog.Builder(this)
                                    .setMessage("Delete " + s.name + " from your stations?")
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Delete", (x, w) -> { Store.remove(this, s.id); changed(); })
                                    .show();
                            break;
                        default:
                    }
                })
                .show();
    }

    private void changed() { reload(); RadioWidget.updateAll(this); }

    private void pickGenre(Store.Station s) {
        int checked = -1;
        for (int i = 0; i < Store.GENRES.length; i++) if (Store.GENRES[i].equals(Store.genreOf(s))) checked = i;
        new AlertDialog.Builder(this)
                .setTitle("Genre for " + s.name)
                .setSingleChoiceItems(Store.GENRES, checked, (d, which) -> {
                    Store.Station now = Store.byId(this, s.id);
                    if (now != null) { now.genre = Store.GENRES[which]; Store.update(this, now); }
                    d.dismiss();
                    changed();
                })
                .show();
    }

    private void editLink(Store.Station s) {
        EditText in = new EditText(this);
        in.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI | android.text.InputType.TYPE_CLASS_TEXT);
        in.setText(s.url);
        in.setSelectAllOnFocus(true);
        in.setPadding(48, 32, 48, 32);
        new AlertDialog.Builder(this)
                .setTitle("Stream link for " + s.name)
                .setView(in)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String url = in.getText().toString().trim();
                    if (!url.startsWith("http://") && !url.startsWith("https://")) return;
                    bg.execute(() -> {
                        String stream = Store.resolvePlaylist(url);
                        main.post(() -> {
                            Store.Station now = Store.byId(this, s.id);
                            if (now == null) return;
                            now.url = stream; now.q = ""; now.m = ""; now.miss = false;
                            Store.update(this, now);
                            changed();
                            play(now);
                        });
                    });
                })
                .show();
    }

    private void setLogo(ImageView iv, String url) {
        iv.setTag(url);
        Bitmap b = Store.cachedLogo(url);
        if (b != null) { iv.setImageBitmap(b); return; }
        iv.setImageResource(R.drawable.ic_launcher_fg);
        if (url == null || url.isEmpty()) return;
        bg.execute(() -> {
            Bitmap got = Store.logo(url);
            if (got != null) main.post(() -> { if (url.equals(iv.getTag())) iv.setImageBitmap(got); });
        });
    }

    // ---- adapter: genre headers (String) and stations ----
    private class Rows extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        List<Object> items = new ArrayList<>();

        @Override public int getItemViewType(int pos) {
            Object o = items.get(pos);
            return o instanceof String ? 0 : o instanceof Store.Station ? 1 : o instanceof Line ? 2 : 3;
        }

        @Override public int getItemCount() { return items.size(); }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            if (type == 0) return new RecyclerView.ViewHolder(inf.inflate(R.layout.row_header, parent, false)) { };
            if (type == 2) return new RecyclerView.ViewHolder(inf.inflate(R.layout.row_station, parent, false)) { };
            if (type == 3) return new RecyclerView.ViewHolder(inf.inflate(R.layout.row_tools, parent, false)) { };
            return new Holder(inf.inflate(R.layout.row_station, parent, false));
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
            Object it = items.get(pos);
            if (it instanceof String) {
                TextView t = (TextView) h.itemView;
                String text = (String) it;
                boolean isNote = text.length() > 30;
                t.setText(text);
                t.setTextColor(getColor(isNote ? R.color.dim : R.color.amber));
                t.setTextSize(isNote ? 15 : 14);
                return;
            }
            if (it instanceof Line) { bindLine(h.itemView, (Line) it); return; }
            if (it instanceof Tools) { bindTools(h.itemView, (Tools) it); return; }
            ((Holder) h).bind((Store.Station) it);
        }
    }

    private void bindLine(View v, Line l) {
        ((TextView) v.findViewById(R.id.r_name)).setText(l.title);
        ((TextView) v.findViewById(R.id.r_name)).setTextColor(getColor(l.highlight ? R.color.amber : R.color.ink));
        TextView sub = v.findViewById(R.id.r_sub);
        sub.setText(l.sub == null ? "" : l.sub);
        sub.setVisibility(l.sub == null ? View.GONE : View.VISIBLE);
        ImageView logo = v.findViewById(R.id.r_logo);
        logo.setVisibility(l.art == null ? View.GONE : View.VISIBLE);
        if (l.art != null) setLogo(logo, l.art);
        v.findViewById(R.id.r_star).setVisibility(View.GONE);
        v.findViewById(R.id.r_drag).setVisibility(View.GONE);
        v.findViewById(R.id.r_add).setVisibility(View.GONE);
        v.setOnClickListener(x -> { if (l.click != null) l.click.run(); });
        v.setOnLongClickListener(x -> { if (l.longClick != null) { l.longClick.run(); return true; } return false; });
    }

    private void bindTools(View v, Tools t) {
        android.widget.Button a = v.findViewById(R.id.t1), b = v.findViewById(R.id.t2);
        a.setText(t.a);
        a.setOnClickListener(x -> t.ra.run());
        b.setVisibility(t.b == null ? View.GONE : View.VISIBLE);
        if (t.b != null) { b.setText(t.b); b.setOnClickListener(x -> t.rb.run()); }
    }

    private class Holder extends RecyclerView.ViewHolder {
        final TextView name, sub;
        final ImageView logo, drag;
        final ImageButton star;

        Holder(View v) {
            super(v);
            name = v.findViewById(R.id.r_name);
            sub = v.findViewById(R.id.r_sub);
            logo = v.findViewById(R.id.r_logo);
            drag = v.findViewById(R.id.r_drag);
            star = v.findViewById(R.id.r_star);
            star.setVisibility(View.VISIBLE);
            drag.setVisibility(View.VISIBLE);
            drag.setOnTouchListener((x, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) dragger.startDrag(this);
                return false;
            });
        }

        void bind(Store.Station s) {
            name.setText(s.name);
            name.setTextColor(getColor(Store.isCurrent(MainActivity.this, s) ? R.color.amber : R.color.ink));
            sub.setText(s.url.isEmpty() ? (s.miss ? "Stream not found · tap to search" : "Finding stream…")
                    : (s.sub().isEmpty() ? (showAll ? "Your station" : Store.genreOf(s)) : s.sub()));
            setLogo(logo, s.favicon);
            star.setImageResource(s.fav ? R.drawable.ic_star : R.drawable.ic_star_off);
            star.setContentDescription(s.fav ? "Remove from favorites" : "Add to favorites");
            star.setOnClickListener(v -> { Store.setFav(MainActivity.this, s.id, !s.fav); changed(); });
            itemView.setOnClickListener(v -> play(s));
            itemView.setOnLongClickListener(v -> { menu(s); return true; });
        }
    }

    // ---- drag to reorder (by the ≡ handle); in All stations, only within a genre ----
    private class DragCallback extends ItemTouchHelper.Callback {
        private String movedGenre;

        @Override public int getMovementFlags(RecyclerView rv, RecyclerView.ViewHolder h) {
            if (!(h instanceof Holder)) return 0;
            return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override public boolean isLongPressDragEnabled() { return false; }

        @Override public boolean isItemViewSwipeEnabled() { return false; }

        @Override public boolean canDropOver(RecyclerView rv, RecyclerView.ViewHolder cur, RecyclerView.ViewHolder target) {
            if (!(target instanceof Holder)) return false;
            if (!showAll) return true;
            Object a = rows.items.get(cur.getBindingAdapterPosition()), b = rows.items.get(target.getBindingAdapterPosition());
            return a instanceof Store.Station && b instanceof Store.Station
                    && Store.genreOf((Store.Station) a).equals(Store.genreOf((Store.Station) b));
        }

        @Override public boolean onMove(RecyclerView rv, RecyclerView.ViewHolder from, RecyclerView.ViewHolder to) {
            int f = from.getBindingAdapterPosition(), t = to.getBindingAdapterPosition();
            if (f < 0 || t < 0) return false;
            if (f < t) for (int i = f; i < t; i++) Collections.swap(rows.items, i, i + 1);
            else for (int i = f; i > t; i--) Collections.swap(rows.items, i, i - 1);
            rows.notifyItemMoved(f, t);
            return true;
        }

        @Override public void onSwiped(RecyclerView.ViewHolder h, int dir) { }

        @Override public void onSelectedChanged(RecyclerView.ViewHolder h, int action) {
            super.onSelectedChanged(h, action);
            if (action == ItemTouchHelper.ACTION_STATE_DRAG && h != null) {
                dragging = true;
                h.itemView.setAlpha(0.85f);
                Object it = rows.items.get(h.getBindingAdapterPosition());
                movedGenre = it instanceof Store.Station ? Store.genreOf((Store.Station) it) : null;
            }
        }

        @Override public void clearView(RecyclerView rv, RecyclerView.ViewHolder h) {
            super.clearView(rv, h);
            h.itemView.setAlpha(1f);
            dragging = false;
            if (showAll) {
                if (movedGenre == null) return;
                List<String> ids = new ArrayList<>();
                for (Object o : rows.items)
                    if (o instanceof Store.Station && Store.genreOf((Store.Station) o).equals(movedGenre)) ids.add(((Store.Station) o).id);
                Store.reorderGenre(MainActivity.this, movedGenre, ids);
            } else {
                List<Store.Station> favs = new ArrayList<>();
                for (Object o : rows.items) if (o instanceof Store.Station) favs.add((Store.Station) o);
                Store.saveFavOrder(MainActivity.this, favs);
                RadioWidget.updateAll(MainActivity.this); // widget strip shows the top 4
            }
        }
    }
}
