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
    private TextView nName, nStatus, tabFavs, tabAll;
    private ImageView nLogo;
    private ImageButton nToggle;
    private RecyclerView list;
    private final Rows rows = new Rows();
    private ItemTouchHelper dragger;
    private boolean showAll, dragging, resolving;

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
        list = findViewById(R.id.list);

        nToggle.setOnClickListener(v -> PlayerService.send(this, new Intent(PlayerService.ACTION_TOGGLE)));
        findViewById(R.id.n_next).setOnClickListener(v -> PlayerService.send(this, new Intent(PlayerService.ACTION_NEXT)));
        findViewById(R.id.n_credits).setOnClickListener(v -> showCredits());
        findViewById(R.id.n_song).setOnClickListener(v -> showCredits());
        findViewById(R.id.fab).setOnClickListener(v -> startActivity(new Intent(this, AddActivity.class)));
        tabFavs.setOnClickListener(v -> setTab(false));
        tabAll.setOnClickListener(v -> setTab(true));

        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(rows);
        dragger = new ItemTouchHelper(new DragCallback());
        dragger.attachToRecyclerView(list);

        showAll = getPreferences(MODE_PRIVATE).getBoolean("showAll", false);
        setTab(showAll);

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
    }

    @Override protected void onStop() {
        try { unregisterReceiver(state); } catch (Exception ignored) { }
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

    private void setTab(boolean all) {
        showAll = all;
        getPreferences(MODE_PRIVATE).edit().putBoolean("showAll", all).apply();
        tabFavs.setBackgroundResource(all ? 0 : R.drawable.tab_on);
        tabAll.setBackgroundResource(all ? R.drawable.tab_on : 0);
        tabFavs.setTextColor(getColor(all ? R.color.dim : R.color.onAmber));
        tabAll.setTextColor(getColor(all ? R.color.onAmber : R.color.dim));
        reload();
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
        if (showAll) {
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

        @Override public int getItemViewType(int pos) { return items.get(pos) instanceof String ? 0 : 1; }

        @Override public int getItemCount() { return items.size(); }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            if (type == 0) return new RecyclerView.ViewHolder(inf.inflate(R.layout.row_header, parent, false)) { };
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
            ((Holder) h).bind((Store.Station) it);
        }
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
