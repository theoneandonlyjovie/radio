package com.jovie.myradio;

import android.app.Activity;
import android.content.Intent;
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
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The + screen: search the directory, browse it by genre, or paste a stream link. */
public class AddActivity extends Activity {
    public static final String EXTRA_QUERY = "query";
    public static final String EXTRA_REPLACE_ID = "replaceId";

    // Browse list: label shown, directory tag.
    private static final String[][] BROWSE = {
            {"Jazz", "jazz"}, {"Smooth jazz", "smooth jazz"}, {"Jazz fusion", "fusion"}, {"Bossa nova", "bossa nova"},
            {"Swing & big band", "swing"}, {"Classical", "classical"}, {"Opera", "opera"}, {"Blues", "blues"},
            {"Soul", "soul"}, {"Funk", "funk"}, {"Gospel", "gospel"}, {"Americana", "americana"},
            {"Folk", "folk"}, {"Bluegrass", "bluegrass"}, {"Country", "country"}, {"Rock", "rock"},
            {"Classic rock", "classic rock"}, {"Alternative", "alternative"}, {"Indie", "indie"},
            {"College radio", "college radio"}, {"Eclectic & freeform", "eclectic"}, {"Public radio", "public radio"},
            {"60s", "60s"}, {"70s", "70s"}, {"80s", "80s"}, {"90s", "90s"}, {"Oldies", "oldies"}, {"Pop", "pop"},
            {"Hip-hop", "hip-hop"}, {"R&B", "rnb"}, {"Reggae", "reggae"}, {"Latin", "latin"},
            {"World", "world music"}, {"Electronic", "electronic"}, {"Ambient & chill", "ambient"},
            {"Lounge", "lounge"}, {"News", "news"}, {"Talk", "talk"},
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private LinearLayout results;
    private TextView msg;
    private EditText q;
    private String replaceId;
    private String browsing; // genre tag being browsed, or null
    private int tab;
    private List<Store.Station> shown = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_add);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                View focus = getCurrentFocus();
                if (focus != null && ime.bottom > 0) v.post(() -> scrollToShow(focus));
                return android.view.WindowInsets.CONSUMED;
            });
        }
        results = findViewById(R.id.results);
        msg = findViewById(R.id.msg);
        q = findViewById(R.id.q);
        replaceId = getIntent().getStringExtra(EXTRA_REPLACE_ID);

        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.tabSearch).setOnClickListener(v -> setTab(0));
        findViewById(R.id.tabGenres).setOnClickListener(v -> setTab(1));
        findViewById(R.id.tabLink).setOnClickListener(v -> setTab(2));
        findViewById(R.id.go).setOnClickListener(v -> search());
        q.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) { search(); return true; }
            return false;
        });
        findViewById(R.id.genreBack).setOnClickListener(v -> showGenreGrid());
        ((Switch) findViewById(R.id.usOnly)).setOnCheckedChangeListener((v, on) -> { if (browsing != null) browse(browsing, label(browsing)); });
        findViewById(R.id.addTest).setOnClickListener(v -> addByLink(false));
        findViewById(R.id.addSave).setOnClickListener(v -> addByLink(true));
        for (int id : new int[]{R.id.q, R.id.addName, R.id.addUrl}) {
            findViewById(id).setOnFocusChangeListener((v, has) -> { if (has) v.postDelayed(() -> scrollToShow(v), 350); });
        }
        buildGenreGrid();

        if (replaceId != null) {
            Store.Station s = Store.byId(this, replaceId);
            ((TextView) findViewById(R.id.title)).setText("New stream for " + (s == null ? "station" : s.name));
            findViewById(R.id.tabs).setVisibility(View.GONE);
        }
        String query = getIntent().getStringExtra(EXTRA_QUERY);
        setTab(0);
        if (query != null) { q.setText(query); search(); }
    }

    @Override protected void onDestroy() { bg.shutdownNow(); super.onDestroy(); }

    private void setTab(int t) {
        tab = t;
        int[] tabs = {R.id.tabSearch, R.id.tabGenres, R.id.tabLink};
        int[] panels = {R.id.panelSearch, R.id.panelGenres, R.id.panelLink};
        for (int i = 0; i < 3; i++) {
            TextView tv = findViewById(tabs[i]);
            tv.setBackgroundResource(i == t ? R.drawable.tab_on : 0);
            tv.setTextColor(getColor(i == t ? R.color.onAmber : R.color.dim));
            findViewById(panels[i]).setVisibility(i == t ? View.VISIBLE : View.GONE);
        }
        shown = new ArrayList<>();
        results.removeAllViews();
        msg.setVisibility(View.GONE);
        if (t == 1) showGenreGrid();
    }

    // ---- search ----
    private void search() {
        String term = q.getText().toString().trim();
        if (term.isEmpty()) return;
        hideKeyboard();
        showMsg("Searching…");
        results.removeAllViews();
        bg.execute(() -> {
            List<Store.Station> r = Store.lookup(term);
            main.post(() -> {
                if (isFinishing() || tab != 0) return;
                if (r == null) { showMsg("Couldn't reach the station directory. Check your connection."); return; }
                showMsg(r.isEmpty() ? "No stations found. Try the call letters or a shorter name." : hint());
                show(r.size() > 40 ? r.subList(0, 40) : r);
            });
        });
    }

    // ---- browse by genre ----
    private void buildGenreGrid() {
        GridLayout grid = findViewById(R.id.genreGrid);
        float dp = getResources().getDisplayMetrics().density;
        for (String[] g : BROWSE) {
            TextView t = new TextView(this);
            t.setText(g[0]);
            t.setTextColor(getColor(R.color.ink));
            t.setTextSize(15);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding((int) (14 * dp), 0, (int) (8 * dp), 0);
            t.setBackgroundResource(R.drawable.input_bg);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = (int) (52 * dp);
            lp.setMargins((int) (3 * dp), (int) (3 * dp), (int) (3 * dp), (int) (3 * dp));
            t.setLayoutParams(lp);
            t.setOnClickListener(v -> browse(g[1], g[0]));
            grid.addView(t);
        }
    }

    private static String label(String tag) {
        for (String[] g : BROWSE) if (g[1].equals(tag)) return g[0];
        return tag;
    }

    private void showGenreGrid() {
        browsing = null;
        findViewById(R.id.genreGrid).setVisibility(View.VISIBLE);
        findViewById(R.id.genreBack).setVisibility(View.GONE);
        results.removeAllViews();
        msg.setVisibility(View.GONE);
    }

    private void browse(String tag, String name) {
        browsing = tag;
        findViewById(R.id.genreGrid).setVisibility(View.GONE);
        findViewById(R.id.genreBack).setVisibility(View.VISIBLE);
        boolean us = ((Switch) findViewById(R.id.usOnly)).isChecked();
        showMsg("Loading popular " + name + " stations…");
        results.removeAllViews();
        ((ScrollView) findViewById(R.id.scroll)).scrollTo(0, 0);
        bg.execute(() -> {
            List<Store.Station> r = Store.byTag(tag, us);
            main.post(() -> {
                if (isFinishing() || !tag.equals(browsing)) return;
                if (r == null) { showMsg("Couldn't reach the station directory. Check your connection."); return; }
                String bucket = Store.genreFor(tag);
                for (Store.Station s : r) if (Store.genreOf(s).equals("Other")) s.genre = bucket;
                showMsg(r.isEmpty() ? "No " + name + " stations found" + (us ? " in the US. Try turning off US only." : ".")
                        : name + (us ? " · US" : " · worldwide") + " · most listened first\n" + hint());
                show(r.size() > 60 ? r.subList(0, 60) : r);
            });
        });
    }

    private String hint() {
        return replaceId != null ? "Tap to listen · tap + to use that stream"
                : "Tap to listen · + adds to All stations · ☆ adds to Favorites";
    }

    // ---- results ----
    private void show(List<Store.Station> list) {
        shown = new ArrayList<>(list);
        results.removeAllViews();
        for (Store.Station s : shown) {
            View row = LayoutInflater.from(this).inflate(R.layout.row_station, results, false);
            ((TextView) row.findViewById(R.id.r_name)).setText(s.name);
            ((TextView) row.findViewById(R.id.r_sub)).setText(s.sub());
            setLogo(row.findViewById(R.id.r_logo), s.favicon);
            bindButtons(row, s);
            row.setOnClickListener(v -> {
                PlayerService.send(this, new Intent(PlayerService.ACTION_PLAY_STATION)
                        .putExtra(PlayerService.EXTRA_STATION, s.toJson().toString()));
                Toast.makeText(this, "Playing " + s.name, Toast.LENGTH_SHORT).show();
            });
            results.addView(row);
        }
    }

    private void bindButtons(View row, Store.Station s) {
        ImageButton add = row.findViewById(R.id.r_add), star = row.findViewById(R.id.r_star);
        add.setVisibility(View.VISIBLE);
        if (replaceId != null) {
            add.setImageResource(R.drawable.ic_add_amber);
            add.setContentDescription("Use this stream");
            add.setOnClickListener(v -> useForReplace(s));
            star.setVisibility(View.GONE);
            return;
        }
        Store.Station have = Store.byUrl(this, s.url);
        add.setImageResource(have != null ? R.drawable.ic_check : R.drawable.ic_add_amber);
        add.setContentDescription(have != null ? "In All stations" : "Add to All stations");
        add.setOnClickListener(v -> {
            if (Store.byUrl(this, s.url) == null) {
                Store.add(this, s, false);
                Toast.makeText(this, "Added to All stations · " + Store.genreOf(s), Toast.LENGTH_SHORT).show();
                Store.notifyChanged(this);
            }
            bindButtons(row, s);
        });
        star.setVisibility(View.VISIBLE);
        boolean fav = have != null && have.fav;
        star.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_off);
        star.setContentDescription(fav ? "Remove from favorites" : "Add to favorites");
        star.setOnClickListener(v -> {
            Store.Station h = Store.byUrl(this, s.url);
            if (h != null && h.fav) Store.setFav(this, h.id, false);
            else Store.add(this, s, true);
            Store.notifyChanged(this);
            bindButtons(row, s);
        });
    }

    private void useForReplace(Store.Station s) {
        Store.Station target = Store.byId(this, replaceId);
        if (target == null) { finish(); return; }
        target.url = s.url; target.favicon = s.favicon; target.dir = s.name; target.country = s.country;
        target.tags = s.tags; target.bitrate = s.bitrate; target.q = ""; target.m = ""; target.miss = false;
        Store.update(this, target);
        Store.notifyChanged(this);
        PlayerService.send(this, new Intent(PlayerService.ACTION_PLAY_STATION)
                .putExtra(PlayerService.EXTRA_STATION, target.toJson().toString()));
        Toast.makeText(this, "Updated " + target.name, Toast.LENGTH_SHORT).show();
        finish();
    }

    // ---- add by link ----
    private void addByLink(boolean save) {
        EditText nameIn = findViewById(R.id.addName), urlIn = findViewById(R.id.addUrl);
        String url = urlIn.getText().toString().trim();
        String name = nameIn.getText().toString().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            showMsg("Paste a link that starts with http:// or https://");
            urlIn.requestFocus();
            return;
        }
        if (name.isEmpty()) { String h = android.net.Uri.parse(url).getHost(); name = h == null ? "My station" : h; }
        final String finalName = name;
        showMsg("Checking the link…");
        hideKeyboard();
        bg.execute(() -> {
            String stream = Store.resolvePlaylist(url);
            main.post(() -> {
                Store.Station s = new Store.Station();
                s.name = finalName; s.url = stream; s.genre = Store.genreFor(finalName);
                if (save) {
                    Store.Station added = Store.add(this, s, false);
                    nameIn.setText(""); urlIn.setText("");
                    showMsg("Added " + finalName + " to All stations (" + Store.genreOf(added)
                            + "). Long-press it there to change the genre or make it a favorite.");
                    Store.notifyChanged(this);
                } else {
                    showMsg("Playing it now. If you hear it, tap Add station.");
                }
                PlayerService.send(this, new Intent(PlayerService.ACTION_PLAY_STATION)
                        .putExtra(PlayerService.EXTRA_STATION, s.toJson().toString()));
            });
        });
    }

    // ---- helpers ----
    private void showMsg(String s) { msg.setVisibility(View.VISIBLE); msg.setText(s); }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        View f = getCurrentFocus();
        if (im != null && f != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    private void scrollToShow(View focus) {
        ScrollView sv = findViewById(R.id.scroll);
        android.graphics.Rect r = new android.graphics.Rect();
        focus.getDrawingRect(r);
        try { sv.offsetDescendantRectToMyCoords(focus, r); } catch (IllegalArgumentException e) { return; }
        int margin = (int) (24 * getResources().getDisplayMetrics().density);
        if (r.bottom + margin > sv.getScrollY() + sv.getHeight()) sv.smoothScrollTo(0, r.bottom + margin - sv.getHeight());
        else if (r.top < sv.getScrollY()) sv.smoothScrollTo(0, Math.max(0, r.top - margin));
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
