package com.jovie.myradio;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Your station library: every station you've added ("All stations", grouped by genre) and the
 * favourites among them (their own order, used by the widget and next/previous).
 * Also playback state, the station directory, and logo loading.
 */
public final class Store {
    public static final String ACTION_STATE = "com.jovie.myradio.STATE";
    private static final String PREFS = "radio";

    public static final class Station {
        public String id = "", name = "", url = "", favicon = "", dir = "", tags = "", country = "", q = "", m = "", genre = "";
        public int bitrate;
        public boolean miss, fav;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("name", name); o.put("url", url); o.put("favicon", favicon); o.put("dir", dir);
                o.put("tags", tags); o.put("country", country); o.put("q", q); o.put("m", m); o.put("genre", genre);
                o.put("bitrate", bitrate); o.put("miss", miss); o.put("fav", fav);
            } catch (Exception ignored) { }
            return o;
        }

        public static Station fromJson(JSONObject o) {
            Station s = new Station();
            s.id = o.optString("id"); s.name = o.optString("name"); s.url = o.optString("url");
            s.favicon = o.optString("favicon"); s.dir = o.optString("dir"); s.tags = o.optString("tags");
            s.country = o.optString("country"); s.q = o.optString("q"); s.m = o.optString("m");
            s.genre = o.optString("genre"); s.bitrate = o.optInt("bitrate");
            s.miss = o.optBoolean("miss"); s.fav = o.optBoolean("fav");
            return s;
        }

        public String sub() {
            StringBuilder b = new StringBuilder();
            if (!dir.isEmpty() && !dir.equalsIgnoreCase(name)) b.append(dir);
            if (!country.isEmpty()) append(b, country);
            if (!tags.isEmpty()) {
                String[] t = tags.split(",");
                append(b, t.length > 1 ? t[0] + ", " + t[1] : t[0]);
            }
            if (bitrate > 0) append(b, bitrate + " kbps");
            return b.toString();
        }

        private static void append(StringBuilder b, String s) { if (b.length() > 0) b.append(" · "); b.append(s); }
    }

    // ---- genres ----
    /** Display order of genre groups in "All stations". */
    public static final String[] GENRES = {
            "Jazz", "Classical", "Eclectic & College", "Rock & Alternative", "Americana & Folk", "Blues & Soul",
            "Hits & Oldies", "Pop", "Electronic", "Hip-Hop & R&B", "Country", "Latin", "World", "News & Talk", "Other"};

    // Directory tag words -> genre group (first match wins).
    private static final String[][] TAG_GENRE = {
            {"jazz", "Jazz"}, {"bebop", "Jazz"}, {"swing", "Jazz"}, {"bossa", "Jazz"}, {"fusion", "Jazz"},
            {"classical", "Classical"}, {"opera", "Classical"}, {"baroque", "Classical"}, {"symphon", "Classical"},
            {"college", "Eclectic & College"}, {"university", "Eclectic & College"}, {"eclectic", "Eclectic & College"},
            {"freeform", "Eclectic & College"}, {"variety", "Eclectic & College"}, {"public radio", "Eclectic & College"},
            {"community", "Eclectic & College"}, {"npr", "Eclectic & College"},
            {"americana", "Americana & Folk"}, {"folk", "Americana & Folk"}, {"bluegrass", "Americana & Folk"},
            {"singer-songwriter", "Americana & Folk"}, {"roots", "Americana & Folk"},
            {"blues", "Blues & Soul"}, {"soul", "Blues & Soul"}, {"funk", "Blues & Soul"}, {"gospel", "Blues & Soul"}, {"motown", "Blues & Soul"},
            {"80s", "Hits & Oldies"}, {"90s", "Hits & Oldies"}, {"70s", "Hits & Oldies"}, {"60s", "Hits & Oldies"},
            {"oldies", "Hits & Oldies"}, {"classic hits", "Hits & Oldies"}, {"hits", "Hits & Oldies"},
            {"alternative", "Rock & Alternative"}, {"indie", "Rock & Alternative"}, {"rock", "Rock & Alternative"},
            {"punk", "Rock & Alternative"}, {"metal", "Rock & Alternative"},
            {"hip hop", "Hip-Hop & R&B"}, {"hip-hop", "Hip-Hop & R&B"}, {"rap", "Hip-Hop & R&B"}, {"rnb", "Hip-Hop & R&B"}, {"r&b", "Hip-Hop & R&B"},
            {"electronic", "Electronic"}, {"house", "Electronic"}, {"techno", "Electronic"}, {"ambient", "Electronic"},
            {"chill", "Electronic"}, {"lounge", "Electronic"}, {"dance", "Electronic"}, {"edm", "Electronic"},
            {"country", "Country"},
            {"latin", "Latin"}, {"salsa", "Latin"}, {"reggaeton", "Latin"}, {"tropical", "Latin"},
            {"world", "World"}, {"reggae", "World"}, {"african", "World"}, {"celtic", "World"},
            {"news", "News & Talk"}, {"talk", "News & Talk"}, {"sports", "News & Talk"},
            {"pop", "Pop"}, {"top 40", "Pop"}, {"adult contemporary", "Pop"},
    };

    public static String genreFor(String tags) {
        String t = tags == null ? "" : tags.toLowerCase(Locale.US);
        for (String[] g : TAG_GENRE) if (t.contains(g[0])) return g[1];
        return "Other";
    }

    // ---- your stations ----
    // Your myTuner favourites: display name, directory search, text the match must contain, genre.
    private static final String[][] SEED = {
            {"WFMU 91.1", "WFMU", "wfmu", "Eclectic & College"},
            {"WBGO Jazz 88.3", "WBGO", "wbgo", "Jazz"},
            {"WPSC 88.7 Brave New Radio", "WPSC", "wpsc", "Eclectic & College"},
            {"WMSC 90.3", "WMSC", "wmsc", "Eclectic & College"},
            {"Alt 92.3 HD2", "Alt 92.3", "alt 92", "Rock & Alternative"},
            {"GotRadio Americana", "GotRadio Americana", "americana", "Americana & Folk"},
            {"WWOZ 90.7 New Orleans", "WWOZ", "wwoz", "Jazz"},
            {"80s 90s Hits", "80s 90s Hits", "80", "Hits & Oldies"},
            {"WFUV 90.7", "WFUV", "wfuv", "Eclectic & College"},
            {"WFDU 89.1", "WFDU", "wfdu", "Eclectic & College"},
            {"WQXR 105.9", "WQXR", "wqxr", "Classical"},
            {"WFMT 98.7", "WFMT", "wfmt", "Classical"},
            {"WRTI 90.1", "WRTI", "wrti", "Classical"},
            {"Just Jazz – Pat Metheny", "Pat Metheny", "metheny", "Jazz"},
    };

    // Streams found by hand (not in the public directory): name, stream, website label.
    private static final String[][] KNOWN = {
            {"Just Jazz – Pat Metheny", "https://drive.uber.radio/uber/jjrpatmetheny/icecast.audio", "Just Jazz Radio · Dubai"},
    };

    private static void applyKnown(Station s, String[] k) {
        s.url = k[1]; s.dir = k[2]; s.q = ""; s.m = ""; s.miss = false; s.tags = "jazz";
    }

    private static Context app; // for the on-disk logo cache

    private static SharedPreferences p(Context c) {
        if (app == null) app = c.getApplicationContext();
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String newId() { return UUID.randomUUID().toString().substring(0, 13); }

    private static String seedGenre(String name) {
        for (String[] s : SEED) if (s[0].equals(name)) return s[3];
        return "";
    }

    /** Every station you've added, in your order (the order inside each genre group). */
    public static synchronized List<Station> all(Context c) {
        SharedPreferences sp = p(c);
        String raw = sp.getString("stations", null);
        List<Station> out = new ArrayList<>();
        if (raw == null) {
            // First run, or upgrading from the favourites-only version.
            String old = sp.getString("favs", null);
            if (old != null) {
                try {
                    JSONArray a = new JSONArray(old);
                    for (int i = 0; i < a.length(); i++) out.add(Station.fromJson(a.getJSONObject(i)));
                } catch (Exception ignored) { }
            } else {
                for (String[] s : SEED) {
                    Station st = new Station();
                    st.name = s[0]; st.q = s[1]; st.m = s[2];
                    out.add(st);
                }
            }
            List<String> order = new ArrayList<>();
            for (Station s : out) {
                s.id = newId();
                s.fav = true;
                String g = seedGenre(s.name);
                s.genre = !g.isEmpty() ? g : genreFor(s.tags);
                order.add(s.id);
            }
            writeAll(sp, out);
            writeFavOrder(sp, order);
        } else {
            try {
                JSONArray a = new JSONArray(raw);
                for (int i = 0; i < a.length(); i++) out.add(Station.fromJson(a.getJSONObject(i)));
            } catch (Exception ignored) { }
        }
        boolean fixed = false;
        for (Station s : out) {
            if (!s.url.isEmpty()) continue;
            for (String[] k : KNOWN) if (s.name.equals(k[0])) { applyKnown(s, k); fixed = true; }
        }
        if (fixed) writeAll(sp, out);
        return out;
    }

    /** Favourites only, in favourites order. */
    public static synchronized List<Station> favs(Context c) {
        List<Station> all = all(c);
        Map<String, Station> byId = new HashMap<>();
        for (Station s : all) if (s.fav) byId.put(s.id, s);
        List<Station> out = new ArrayList<>();
        for (String id : favOrder(c)) { Station s = byId.remove(id); if (s != null) out.add(s); }
        for (Station s : all) if (byId.containsKey(s.id)) out.add(s); // any not yet in the order
        return out;
    }

    public static synchronized void saveAll(Context c, List<Station> list) { writeAll(p(c), list); }

    public static synchronized void saveFavOrder(Context c, List<Station> favs) {
        List<String> ids = new ArrayList<>();
        for (Station s : favs) ids.add(s.id);
        writeFavOrder(p(c), ids);
    }

    private static List<String> favOrder(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("favOrder", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private static void writeAll(SharedPreferences sp, List<Station> list) {
        JSONArray a = new JSONArray();
        for (Station s : list) a.put(s.toJson());
        sp.edit().putString("stations", a.toString()).apply();
    }

    private static void writeFavOrder(SharedPreferences sp, List<String> ids) {
        sp.edit().putString("favOrder", new JSONArray(ids).toString()).apply();
    }

    public static synchronized Station byId(Context c, String id) {
        for (Station s : all(c)) if (s.id.equals(id)) return s;
        return null;
    }

    /** Library entry with the same stream, or null. */
    public static synchronized Station byUrl(Context c, String url) {
        if (url == null || url.isEmpty()) return null;
        for (Station s : all(c)) if (s.url.equals(url)) return s;
        return null;
    }

    /** Adds a station (or finds it if it's already there) and optionally makes it a favourite. */
    public static synchronized Station add(Context c, Station s, boolean fav) {
        List<Station> all = all(c);
        Station have = null;
        for (Station x : all) if (!s.url.isEmpty() && x.url.equals(s.url)) { have = x; break; }
        if (have == null) {
            have = Station.fromJson(s.toJson());
            have.id = newId();
            have.fav = false;
            if (have.genre.isEmpty()) have.genre = genreFor(have.tags);
            all.add(have);
            writeAll(p(c), all);
        }
        if (fav && !have.fav) setFav(c, have.id, true);
        return byId(c, have.id);
    }

    public static synchronized void setFav(Context c, String id, boolean fav) {
        List<Station> all = all(c);
        for (Station s : all) if (s.id.equals(id)) s.fav = fav;
        writeAll(p(c), all);
        List<String> order = favOrder(c);
        order.remove(id);
        if (fav) order.add(id);
        writeFavOrder(p(c), order);
    }

    /** Saves changed fields of one station (matched by id). */
    public static synchronized void update(Context c, Station s) {
        List<Station> all = all(c);
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(s.id)) all.set(i, s);
        writeAll(p(c), all);
    }

    public static synchronized void remove(Context c, String id) {
        List<Station> all = all(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id.equals(id)) all.remove(i);
        writeAll(p(c), all);
        List<String> order = favOrder(c);
        order.remove(id);
        writeFavOrder(p(c), order);
    }

    /** After dragging inside one genre group: puts that group's stations in the new order. */
    public static synchronized void reorderGenre(Context c, String genre, List<String> ids) {
        List<Station> all = all(c);
        Map<String, Station> byId = new LinkedHashMap<>();
        for (Station s : all) byId.put(s.id, s);
        int k = 0;
        for (int i = 0; i < all.size() && k < ids.size(); i++) {
            if (!genreOf(all.get(i)).equals(genre)) continue;
            Station s = byId.get(ids.get(k++));
            if (s != null) all.set(i, s);
        }
        writeAll(p(c), all);
    }

    public static String genreOf(Station s) { return s.genre.isEmpty() ? "Other" : s.genre; }

    // ---- playback state shared by app, notification and widget ----
    public static Station current(Context c) {
        String raw = p(c).getString("cur", null);
        if (raw == null) return null;
        try { return Station.fromJson(new JSONObject(raw)); } catch (Exception e) { return null; }
    }

    public static void setCurrent(Context c, Station s) {
        p(c).edit().putString("cur", s == null ? null : s.toJson().toString()).apply();
    }

    public static boolean isCurrent(Context c, Station s) {
        Station cur = current(c);
        if (cur == null || s == null) return false;
        if (!cur.id.isEmpty() && cur.id.equals(s.id)) return true;
        return !cur.url.isEmpty() && cur.url.equals(s.url);
    }

    public static String status(Context c) { return p(c).getString("status", ""); }

    public static boolean playing(Context c) { return p(c).getBoolean("playing", false); }

    /** Current song from the station ("" when unknown). */
    public static String songArtist(Context c) { return p(c).getString("songArtist", ""); }

    public static String songTitle(Context c) { return p(c).getString("songTitle", ""); }

    /** "Artist – Title", or "" when the station hasn't sent one. */
    public static String songLine(Context c) {
        String a = songArtist(c), t = songTitle(c);
        if (t.isEmpty()) return a;
        return a.isEmpty() ? t : a + " – " + t;
    }

    public static void setSong(Context c, String artist, String title) {
        p(c).edit().putString("songArtist", artist).putString("songTitle", title).apply();
    }

    public static void setState(Context c, String status, boolean playing) {
        p(c).edit().putString("status", status).putBoolean("playing", playing).apply();
        notifyChanged(c);
    }

    /** Tells the app screens and widgets to redraw. */
    public static void notifyChanged(Context c) {
        c.sendBroadcast(new Intent(ACTION_STATE).setPackage(c.getPackageName()));
        RadioWidget.updateAll(c);
    }

    /** Position of the current station in the list, or -1. */
    public static int indexOfCurrent(Context c, List<Station> list) {
        for (int i = 0; i < list.size(); i++) if (isCurrent(c, list.get(i))) return i;
        return -1;
    }

    // ---- on-demand (Internet Archive) playback state ----
    public static boolean albumMode(Context c) { return "album".equals(p(c).getString("mode", "radio")); }

    public static void setRadioMode(Context c) { p(c).edit().putString("mode", "radio").apply(); }

    public static void setAlbum(Context c, Archive.Detail d, int index) {
        p(c).edit().putString("mode", "album").putString("album", d.toJson().toString())
                .putInt("albumIndex", index).putLong("albumPos", 0).apply();
    }

    public static Archive.Detail album(Context c) {
        String raw = p(c).getString("album", null);
        if (raw == null) return null;
        try { return Archive.Detail.fromJson(new JSONObject(raw)); } catch (Exception e) { return null; }
    }

    public static int albumIndex(Context c) { return p(c).getInt("albumIndex", 0); }

    public static long albumPos(Context c) { return p(c).getLong("albumPos", 0); }

    public static void setAlbumPlace(Context c, int index, long posMs) {
        p(c).edit().putInt("albumIndex", index).putLong("albumPos", posMs).apply();
    }

    /** Notes for the recording now playing (album mode), or "". */
    public static String albumAbout(Context c) {
        if (!albumMode(c)) return "";
        Archive.Detail d = album(c);
        return d == null ? "" : d.about;
    }

    // ---- hidden artists (library) ----
    public static Set<String> hidden(Context c) {
        return new HashSet<>(p(c).getStringSet("hidden", new HashSet<>()));
    }

    public static void hide(Context c, String artist) {
        Set<String> h = hidden(c);
        h.add(artist.toLowerCase(Locale.US));
        p(c).edit().putStringSet("hidden", h).apply();
    }

    // ---- listening log ----
    public static final String LOG_STATION = "station", LOG_SONG = "song", LOG_TRACK = "track";
    private static String lastLogKey;

    /**
     * Adds an entry: kind (station / song / track), title, artist, source (station or recording),
     * art (logo url), ref (station id or archive id).
     */
    public static synchronized void log(Context c, String kind, String title, String artist, String source, String art, String ref) {
        if (title == null || title.trim().isEmpty()) return;
        String key = kind + "|" + title + "|" + artist + "|" + source;
        if (key.equals(lastLogKey)) return;
        List<JSONObject> recent = readLog(c, 1);
        if (!recent.isEmpty()) {
            JSONObject l = recent.get(0);
            if (key.equals(l.optString("k") + "|" + l.optString("ti") + "|" + l.optString("ar") + "|" + l.optString("so"))) {
                lastLogKey = key;
                return;
            }
        }
        lastLogKey = key;
        try {
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis()); o.put("k", kind); o.put("ti", title.trim());
            o.put("ar", artist == null ? "" : artist.trim()); o.put("so", source == null ? "" : source);
            o.put("a", art == null ? "" : art); o.put("r", ref == null ? "" : ref);
            java.io.File f = logFile(c);
            try (java.io.FileWriter w = new java.io.FileWriter(f, true)) { w.write(o.toString() + "\n"); }
            if (f.length() > 1_500_000) trimLog(c, 4000);
        } catch (Exception ignored) { }
    }

    private static java.io.File logFile(Context c) { return new java.io.File(c.getFilesDir(), "listening_log.jsonl"); }

    /** Newest first, at most max entries. */
    public static synchronized List<JSONObject> readLog(Context c, int max) {
        List<String> lines = new ArrayList<>();
        java.io.File f = logFile(c);
        if (f.exists()) {
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f))) {
                String l;
                while ((l = r.readLine()) != null) if (!l.trim().isEmpty()) lines.add(l);
            } catch (Exception ignored) { }
        }
        List<JSONObject> out = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0 && out.size() < max; i--) {
            try { out.add(new JSONObject(lines.get(i))); } catch (Exception ignored) { }
        }
        return out;
    }

    private static void trimLog(Context c, int keep) {
        List<JSONObject> newest = readLog(c, keep);
        try (java.io.FileWriter w = new java.io.FileWriter(logFile(c), false)) {
            for (int i = newest.size() - 1; i >= 0; i--) w.write(newest.get(i).toString() + "\n");
        } catch (Exception ignored) { }
    }

    public static synchronized void deleteLogEntry(Context c, long time) {
        List<JSONObject> all = readLog(c, Integer.MAX_VALUE);
        try (java.io.FileWriter w = new java.io.FileWriter(logFile(c), false)) {
            for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).optLong("t") != time) w.write(all.get(i).toString() + "\n");
        } catch (Exception ignored) { }
        lastLogKey = null;
    }

    public static synchronized void clearLog(Context c) {
        //noinspection ResultOfMethodCallIgnored
        logFile(c).delete();
        lastLogKey = null;
    }

    // ---- station directory (radio-browser.info) ----
    private static final String[] HOSTS = {
            "de1.api.radio-browser.info", "nl1.api.radio-browser.info",
            "at1.api.radio-browser.info", "all.api.radio-browser.info"};

    /** Blocking. Search by name. Most-listened first, or null if the directory can't be reached. */
    public static List<Station> lookup(String query) {
        try { return directory("name=" + URLEncoder.encode(query, "UTF-8")); } catch (Exception e) { return null; }
    }

    /** Blocking. Popular stations for a genre tag, optionally US only. */
    public static List<Station> byTag(String tag, boolean usOnly) {
        try {
            return directory("tag=" + URLEncoder.encode(tag, "UTF-8") + (usOnly ? "&countrycode=US" : ""));
        } catch (Exception e) { return null; }
    }

    private static List<Station> directory(String params) {
        String qs = "/json/stations/search?" + params + "&limit=80&hidebroken=true&order=clickcount&reverse=true";
        for (String h : HOSTS) {
            try {
                String body = new String(get("https://" + h + qs, 1024 * 1024), "UTF-8");
                JSONArray a = new JSONArray(body);
                List<Station> out = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String url = o.optString("url_resolved");
                    String name = o.optString("name").trim();
                    if (url.isEmpty() || name.isEmpty() || !seen.add(name.toLowerCase(Locale.US))) continue;
                    Station s = new Station();
                    s.name = name; s.dir = name; s.url = url;
                    s.favicon = o.optString("favicon");
                    s.country = o.optString("countrycode");
                    s.tags = o.optString("tags");
                    s.bitrate = o.optInt("bitrate");
                    s.genre = genreFor(s.tags);
                    out.add(s);
                }
                return out;
            } catch (Exception ignored) { }
        }
        return null;
    }

    /** Blocking. Finds streams for preloaded stations that don't have one yet. Returns true if anything changed. */
    public static boolean resolveMissing(Context c) {
        boolean changed = false;
        for (Station f : all(c)) {
            if (!f.url.isEmpty() || f.q.isEmpty() || f.miss) continue;
            List<Station> r = lookup(f.q);
            if (r == null) break; // offline: try again next time
            Station hit = null;
            for (Station s : r) if (s.name.toLowerCase(Locale.US).contains(f.m)) { hit = s; break; }
            synchronized (Store.class) {
                Station now = byId(c, f.id);
                if (now == null || !now.url.isEmpty()) continue; // removed or fixed meanwhile
                if (hit != null) {
                    now.url = hit.url; now.favicon = hit.favicon; now.dir = hit.name; now.country = hit.country;
                    now.tags = hit.tags; now.bitrate = hit.bitrate; now.q = ""; now.m = ""; now.miss = false;
                } else {
                    now.miss = true;
                }
                update(c, now);
            }
            changed = true;
        }
        return changed;
    }

    /** Blocking. Turns a .pls / .m3u playlist link into the stream inside it; other links come back unchanged. */
    public static String resolvePlaylist(String url) {
        String path = url.toLowerCase(Locale.US).replaceAll("[?#].*$", "");
        if (!path.endsWith(".pls") && !path.endsWith(".m3u")) return url;
        try {
            String body = new String(get(url, 64 * 1024), "UTF-8");
            for (String line : body.split("\\r?\\n")) {
                String l = line.trim();
                int eq = l.indexOf('=');
                if (l.toLowerCase(Locale.US).startsWith("file") && eq > 0) l = l.substring(eq + 1).trim();
                if (l.startsWith("http://") || l.startsWith("https://")) return l;
            }
        } catch (Exception ignored) { }
        return url;
    }

    // ---- logos ----
    private static final LruCache<String, Bitmap> LOGOS = new LruCache<>(40);

    public static Bitmap cachedLogo(String url) { return url == null || url.isEmpty() ? null : LOGOS.get(url); }

    private static java.io.File logoFile(String url) {
        return app == null ? null : new java.io.File(app.getCacheDir(), "logo_" + Integer.toHexString(url.hashCode()) + ".png");
    }

    /** Blocking. Memory, then disk, then network. */
    public static Bitmap logo(String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap b = LOGOS.get(url);
        if (b != null) return b;
        java.io.File f = logoFile(url);
        if (f != null && f.exists()) {
            b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) { LOGOS.put(url, b); return b; }
        }
        try {
            byte[] data = get(url, 2 * 1024 * 1024);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 192 && o.outHeight / (sample * 2) >= 192) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null) return null;
            if (b.getWidth() > 256 || b.getHeight() > 256) {
                float k = 256f / Math.max(b.getWidth(), b.getHeight());
                b = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * k)), Math.max(1, (int) (b.getHeight() * k)), true);
            }
            LOGOS.put(url, b);
            if (f != null) {
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
                catch (Exception ignored) { }
            }
            return b;
        } catch (Throwable t) { return null; }
    }

    public static final String USER_AGENT = "MyRadio/1.1 ( https://github.com/theoneandonlyjovie/radio )";

    static byte[] get(String url, int max) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(8000);
        con.setReadTimeout(10000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", USER_AGENT);
        con.setRequestProperty("Accept", "application/json, */*");
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > max) throw new Exception("too big");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            con.disconnect();
        }
    }

    private Store() { }
}
