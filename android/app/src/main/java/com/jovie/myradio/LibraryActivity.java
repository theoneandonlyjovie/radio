package com.jovie.myradio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browse and search free recordings (Internet Archive), open one, play its tracks. */
public class LibraryActivity extends Activity {
    public static final String EXTRA_SHELF = "shelf";
    public static final String EXTRA_ALBUM = "album";
    public static final String EXTRA_QUERY = "query";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private LinearLayout shelves, results, albumView, tracks;
    private TextView msg, title;
    private View more;
    private EditText q;

    // What the results list is showing (so "Load more" and Back work).
    private String listTitle;
    private String shelfQuery, searchText;
    private int page;
    private boolean inAlbum, listShown, loading;
    private Archive.Detail album;
    private final List<Archive.Album> listed = new ArrayList<>();

    private final BroadcastReceiver state = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (inAlbum) markPlaying(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_library);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                return android.view.WindowInsets.CONSUMED;
            });
        }
        shelves = findViewById(R.id.shelves);
        results = findViewById(R.id.results);
        albumView = findViewById(R.id.albumView);
        tracks = findViewById(R.id.aTracks);
        msg = findViewById(R.id.msg);
        title = findViewById(R.id.title);
        more = findViewById(R.id.more);
        q = findViewById(R.id.q);

        findViewById(R.id.back).setOnClickListener(v -> goBack());
        findViewById(R.id.go).setOnClickListener(v -> search());
        q.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) { search(); return true; }
            return false;
        });
        more.setOnClickListener(v -> loadPage(page + 1));
        findViewById(R.id.aPlay).setOnClickListener(v -> playFrom(0));
        findViewById(R.id.aAboutToggle).setOnClickListener(v -> {
            View about = findViewById(R.id.aAbout);
            boolean show = about.getVisibility() != View.VISIBLE;
            about.setVisibility(show ? View.VISIBLE : View.GONE);
            ((TextView) v).setText(show ? "About this recording ▴" : "About this recording ▾");
        });
        buildShelves();

        Intent in = getIntent();
        if (in.hasExtra(EXTRA_ALBUM)) openAlbum(in.getStringExtra(EXTRA_ALBUM), null);
        else if (in.hasExtra(EXTRA_SHELF)) openShelf(in.getIntExtra(EXTRA_SHELF, 0));
        else if (in.hasExtra(EXTRA_QUERY)) { q.setText(in.getStringExtra(EXTRA_QUERY)); search(); }
        else showShelves();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(Store.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(state, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(state, f);
    }

    @Override protected void onStop() {
        try { unregisterReceiver(state); } catch (Exception ignored) { }
        super.onStop();
    }

    @Override protected void onDestroy() { bg.shutdownNow(); super.onDestroy(); }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { goBack(); }

    private void goBack() {
        if (inAlbum && listShown) { showList(); return; }
        if (!inAlbum && listShown && getIntent().getExtras() == null) { showShelves(); return; }
        finish();
    }

    // ---- shelves ----
    private void buildShelves() {
        float dp = getResources().getDisplayMetrics().density;
        String section = null;
        GridLayout grid = null;
        for (int i = 0; i < Archive.SHELVES.length; i++) {
            String[] s = Archive.SHELVES[i];
            if (!s[0].equals(section)) {
                section = s[0];
                TextView h = (TextView) LayoutInflater.from(this).inflate(R.layout.row_header, shelves, false);
                h.setText(section);
                shelves.addView(h);
                grid = new GridLayout(this);
                grid.setColumnCount(2);
                shelves.addView(grid);
            }
            TextView t = new TextView(this);
            t.setText(s[1]);
            t.setTextColor(getColor(R.color.ink));
            t.setTextSize(15);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding((int) (14 * dp), 0, (int) (8 * dp), 0);
            t.setBackgroundResource(R.drawable.input_bg);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = (int) (56 * dp);
            lp.setMargins((int) (3 * dp), (int) (3 * dp), (int) (3 * dp), (int) (3 * dp));
            t.setLayoutParams(lp);
            final int idx = i;
            t.setOnClickListener(v -> openShelf(idx));
            grid.addView(t);
        }
    }

    private void showShelves() {
        inAlbum = false;
        listShown = false;
        title.setText("Library");
        shelves.setVisibility(View.VISIBLE);
        albumView.setVisibility(View.GONE);
        results.removeAllViews();
        listed.clear();
        more.setVisibility(View.GONE);
        msg.setVisibility(View.GONE);
        ((ScrollView) findViewById(R.id.scroll)).scrollTo(0, 0);
    }

    // ---- lists (a shelf or a search) ----
    private void openShelf(int i) {
        String[] s = Archive.SHELVES[i];
        shelfQuery = s[2];
        searchText = null;
        listTitle = s[1];
        startList();
    }

    private void search() {
        String text = q.getText().toString().trim();
        if (text.isEmpty()) return;
        hideKeyboard();
        searchText = text;
        shelfQuery = null;
        listTitle = "“" + text + "”";
        startList();
    }

    private void startList() {
        listed.clear();
        results.removeAllViews();
        showList();
        loadPage(1);
    }

    private void showList() {
        inAlbum = false;
        listShown = true;
        title.setText(listTitle);
        shelves.setVisibility(View.GONE);
        albumView.setVisibility(View.GONE);
        results.setVisibility(View.VISIBLE);
        more.setVisibility(listed.size() >= 50 * Math.max(page, 1) ? View.VISIBLE : View.GONE);
        msg.setVisibility(listed.isEmpty() ? msg.getVisibility() : View.GONE);
    }

    private void loadPage(int p) {
        if (loading) return;
        loading = true;
        page = p;
        more.setVisibility(View.GONE);
        showMsg(p == 1 ? "Loading…" : "Loading more…");
        String shelf = shelfQuery, text = searchText;
        bg.execute(() -> {
            List<Archive.Album> r = shelf != null ? Archive.shelf(shelf, p) : Archive.find(text, p);
            main.post(() -> {
                loading = false;
                if (isFinishing()) return;
                if (r == null) { showMsg("Couldn't reach the Internet Archive. Check your connection."); return; }
                Set<String> hidden = Store.hidden(this);
                int added = 0;
                for (Archive.Album a : r) {
                    if (hidden.contains(a.creator.toLowerCase(Locale.US))) continue;
                    listed.add(a);
                    results.addView(albumRow(a));
                    added++;
                }
                if (listed.isEmpty()) showMsg("Nothing found. Try a band or composer name, or fewer words.");
                else msg.setVisibility(View.GONE);
                more.setVisibility(r.size() >= 50 && !inAlbum ? View.VISIBLE : View.GONE);
            });
        });
    }

    private View albumRow(Archive.Album a) {
        View row = LayoutInflater.from(this).inflate(R.layout.row_station, results, false);
        ((TextView) row.findViewById(R.id.r_name)).setText(a.title);
        TextView sub = row.findViewById(R.id.r_sub);
        sub.setText(a.sub());
        sub.setMaxLines(1);
        setLogo(row.findViewById(R.id.r_logo), a.art());
        row.setOnClickListener(v -> openAlbum(a.id, a));
        row.setOnLongClickListener(v -> {
            if (a.creator.isEmpty()) return true;
            new AlertDialog.Builder(this)
                    .setMessage("Hide everything by " + a.creator + " from the library?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Hide", (d, w) -> {
                        Store.hide(this, a.creator);
                        List<Archive.Album> keep = new ArrayList<>();
                        for (Archive.Album x : listed) if (!x.creator.equalsIgnoreCase(a.creator)) keep.add(x);
                        listed.clear();
                        results.removeAllViews();
                        for (Archive.Album x : keep) { listed.add(x); results.addView(albumRow(x)); }
                    })
                    .show();
            return true;
        });
        return row;
    }

    // ---- one recording ----
    private void openAlbum(String id, Archive.Album hint) {
        inAlbum = true;
        album = null;
        shelves.setVisibility(View.GONE);
        results.setVisibility(View.GONE);
        more.setVisibility(View.GONE);
        albumView.setVisibility(View.VISIBLE);
        title.setText(hint != null ? hint.creator.isEmpty() ? "Recording" : hint.creator : "Recording");
        ((TextView) findViewById(R.id.aTitle)).setText(hint != null ? hint.title : "");
        ((TextView) findViewById(R.id.aArtist)).setText(hint != null ? hint.sub() : "");
        setLogo(findViewById(R.id.aArt), "https://archive.org/services/img/" + id);
        findViewById(R.id.aAbout).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.aAboutToggle)).setText("About this recording ▾");
        tracks.removeAllViews();
        findViewById(R.id.aPlay).setEnabled(false);
        showMsg("Loading tracks…");
        ((ScrollView) findViewById(R.id.scroll)).scrollTo(0, 0);
        bg.execute(() -> {
            Archive.Detail d = Archive.detail(id);
            main.post(() -> {
                if (isFinishing() || !inAlbum) return;
                if (d == null) { showMsg("Couldn't load this recording. Check your connection."); return; }
                album = d;
                ((TextView) findViewById(R.id.aTitle)).setText(d.title);
                ((TextView) findViewById(R.id.aArtist)).setText(d.artist + (hint != null && hint.date.length() >= 4 ? " · " + hint.sub().replace(hint.creator + " · ", "") : ""));
                if (hint == null) title.setText(d.artist.isEmpty() ? "Recording" : d.artist);
                ((TextView) findViewById(R.id.aAbout)).setText(d.about.isEmpty() ? "No notes for this recording." : d.about);
                findViewById(R.id.aPlay).setEnabled(!d.tracks.isEmpty());
                if (d.tracks.isEmpty()) { showMsg("This recording has no playable tracks."); return; }
                msg.setVisibility(View.GONE);
                long total = 0;
                for (Archive.Track t : d.tracks) total += t.seconds;
                ((Button) findViewById(R.id.aPlay)).setText("Play all · " + d.tracks.size() + (d.tracks.size() == 1 ? " track" : " tracks")
                        + (total > 0 ? " · " + Archive.clock(total) : ""));
                for (int i = 0; i < d.tracks.size(); i++) tracks.addView(trackRow(d.tracks.get(i), i));
                markPlaying();
            });
        });
    }

    private View trackRow(Archive.Track t, int i) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight((int) (52 * dp));
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setPadding(0, (int) (6 * dp), 0, (int) (6 * dp));
        TextView n = new TextView(this);
        n.setText(String.valueOf(i + 1));
        n.setTextColor(getColor(R.color.dim));
        n.setTextSize(14);
        n.setMinWidth((int) (32 * dp));
        TextView name = new TextView(this);
        name.setText(t.title);
        name.setTextColor(getColor(R.color.ink));
        name.setTextSize(16);
        name.setTag("track");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        name.setLayoutParams(lp);
        TextView len = new TextView(this);
        len.setText(Archive.clock(t.seconds));
        len.setTextColor(getColor(R.color.dim));
        len.setTextSize(13);
        len.setPadding((int) (8 * dp), 0, 0, 0);
        row.addView(n);
        row.addView(name);
        row.addView(len);
        row.setOnClickListener(v -> playFrom(i));
        return row;
    }

    /** Highlights the track that's playing, if it's from this recording. */
    private void markPlaying() {
        if (album == null) return;
        boolean here = Store.albumMode(this) && Store.album(this) != null && album.id.equals(Store.album(this).id);
        int cur = here ? Store.albumIndex(this) : -1;
        for (int i = 0; i < tracks.getChildCount(); i++) {
            View name = tracks.getChildAt(i).findViewWithTag("track");
            if (name instanceof TextView) ((TextView) name).setTextColor(getColor(i == cur ? R.color.amber : R.color.ink));
        }
    }

    private void playFrom(int index) {
        if (album == null || album.tracks.isEmpty()) return;
        PlayerService.send(this, new Intent(PlayerService.ACTION_PLAY_ALBUM)
                .putExtra(PlayerService.EXTRA_ALBUM, album.toJson().toString())
                .putExtra(PlayerService.EXTRA_INDEX, index));
    }

    // ---- helpers ----
    private void showMsg(String s) { msg.setVisibility(View.VISIBLE); msg.setText(s); }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        View f = getCurrentFocus();
        if (im != null && f != null) { im.hideSoftInputFromWindow(f.getWindowToken(), 0); f.clearFocus(); }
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
}
