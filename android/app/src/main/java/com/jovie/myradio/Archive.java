package com.jovie.myradio;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * On-demand music from the Internet Archive, limited to trusted collections:
 * the Live Music Archive (band-approved concert tapes), the Great 78 Project (restored 78s),
 * Musopen (classical) and Creative Commons netlabels.
 */
public final class Archive {
    private static final String BASE = "((collection:etree AND mediatype:etree) OR collection:georgeblood"
            + " OR collection:musopen OR (collection:netlabels AND mediatype:audio))";

    /** Browse shelves: section, label, query. */
    public static final String[][] SHELVES = {
            {"Jazz", "Jazz 78s · 1920s–50s", "collection:georgeblood AND subject:jazz"},
            {"Jazz", "Live jazz & jam", "collection:etree AND mediatype:etree AND subject:jazz"},
            {"Jazz", "Blues & R&B 78s", "collection:georgeblood AND subject:blues"},
            {"Punk & ska", "Live punk", "collection:etree AND mediatype:etree AND subject:punk"},
            {"Punk & ska", "Live ska", "collection:etree AND mediatype:etree AND subject:ska"},
            {"Punk & ska", "Netlabel punk", "collection:netlabels AND mediatype:audio AND subject:punk"},
            {"Punk & ska", "Netlabel ska", "collection:netlabels AND mediatype:audio AND subject:ska"},
            {"Classical", "Classical 78s", "collection:georgeblood AND subject:classical"},
            {"Classical", "Opera 78s", "collection:georgeblood AND subject:opera"},
            {"Classical", "Musopen recordings", "collection:musopen"},
            {"More", "Country & folk 78s", "collection:georgeblood AND (subject:country OR subject:folk)"},
            {"More", "Live rock & indie", "collection:etree AND mediatype:etree AND subject:rock"},
            {"More", "Live funk & soul", "collection:etree AND mediatype:etree AND (subject:funk OR subject:soul)"},
            {"More", "Live bluegrass & roots", "collection:etree AND mediatype:etree AND subject:bluegrass"},
    };

    public static final class Album {
        public String id = "", title = "", creator = "", date = "";
        public String art() { return "https://archive.org/services/img/" + id; }
        public String sub() {
            String d = date.length() >= 4 ? date.substring(0, Math.min(10, date.length())) : "";
            return creator.isEmpty() ? d : (d.isEmpty() ? creator : creator + " · " + d);
        }
    }

    public static final class Track {
        public String url = "", title = "", artist = "";
        public int seconds;
    }

    public static final class Detail {
        public String id = "", title = "", artist = "", about = "";
        public List<Track> tracks = new ArrayList<>();

        public String art() { return "https://archive.org/services/img/" + id; }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("title", title); o.put("artist", artist); o.put("about", about);
                JSONArray a = new JSONArray();
                for (Track t : tracks) {
                    JSONObject x = new JSONObject();
                    x.put("url", t.url); x.put("title", t.title); x.put("artist", t.artist); x.put("s", t.seconds);
                    a.put(x);
                }
                o.put("tracks", a);
            } catch (Exception ignored) { }
            return o;
        }

        public static Detail fromJson(JSONObject o) {
            Detail d = new Detail();
            d.id = o.optString("id"); d.title = o.optString("title"); d.artist = o.optString("artist");
            d.about = o.optString("about");
            JSONArray a = o.optJSONArray("tracks");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.optJSONObject(i);
                if (x == null) continue;
                Track t = new Track();
                t.url = x.optString("url"); t.title = x.optString("title"); t.artist = x.optString("artist");
                t.seconds = x.optInt("s");
                d.tracks.add(t);
            }
            return d;
        }
    }

    /** Blocking. A page (from 1) of a shelf query, most played first. Null if offline. */
    public static List<Album> shelf(String query, int page) { return search(query, page); }

    /** Blocking. Free-text search across the trusted collections. Null if offline. */
    public static List<Album> find(String text, int page) {
        String clean = text.replaceAll("[^\\p{L}\\p{N}'& .-]", " ").trim();
        if (clean.isEmpty()) return new ArrayList<>();
        StringBuilder words = new StringBuilder();
        for (String w : clean.split("\\s+")) {
            if (w.isEmpty() || w.equals("&") || w.equals("-")) continue;
            if (words.length() > 0) words.append(" AND ");
            words.append(w.replace("&", ""));
        }
        return search(BASE + " AND (" + words + ")", page);
    }

    private static List<Album> search(String q, int page) {
        try {
            String url = "https://archive.org/advancedsearch.php?q=" + URLEncoder.encode(q, "UTF-8")
                    + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=date"
                    + "&sort%5B%5D=downloads+desc&rows=50&page=" + page + "&output=json";
            JSONObject res = new JSONObject(new String(Store.get(url, 2 * 1024 * 1024), "UTF-8"));
            JSONArray docs = res.getJSONObject("response").getJSONArray("docs");
            List<Album> out = new ArrayList<>();
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                Album a = new Album();
                a.id = d.optString("identifier");
                a.title = clean(first(d.opt("title")));
                a.creator = tidyCreator(first(d.opt("creator")));
                a.date = first(d.opt("date"));
                if (!a.id.isEmpty() && !a.title.isEmpty()) out.add(a);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** Blocking. Track list and notes for one recording. Null if offline. */
    public static Detail detail(String id) {
        try {
            JSONObject m = new JSONObject(new String(Store.get("https://archive.org/metadata/" + id, 4 * 1024 * 1024), "UTF-8"));
            JSONObject md = m.optJSONObject("metadata");
            if (md == null) return null;
            Detail d = new Detail();
            d.id = id;
            d.title = clean(first(md.opt("title")));
            String creators = joinAll(md.opt("creator"));
            d.artist = tidyCreator(first(md.opt("creator")));

            // Playable files: MP3s, preferring the restored versions of 78s.
            List<JSONObject> mp3 = new ArrayList<>();
            JSONArray files = m.optJSONArray("files");
            if (files != null) for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                String fmt = f.optString("format").toLowerCase(Locale.US);
                if (fmt.equals("vbr mp3") || fmt.equals("mp3") || fmt.equals("128kbps mp3")) mp3.add(f);
            }
            boolean anyVbr = false, anyRestored = false;
            for (JSONObject f : mp3) {
                if (f.optString("format").equalsIgnoreCase("VBR MP3")) anyVbr = true;
                if (f.optString("name").toLowerCase(Locale.US).contains("restored")) anyRestored = true;
            }
            List<JSONObject> keep = new ArrayList<>();
            for (JSONObject f : mp3) {
                if (anyVbr && !f.optString("format").equalsIgnoreCase("VBR MP3")) continue;
                if (anyRestored && !f.optString("name").toLowerCase(Locale.US).contains("restored")) continue;
                keep.add(f);
            }
            Collections.sort(keep, (a, b) -> {
                int ta = trackNo(a.optString("track")), tb = trackNo(b.optString("track"));
                if (ta != tb) return Integer.compare(ta, tb);
                return a.optString("name").compareToIgnoreCase(b.optString("name"));
            });
            for (JSONObject f : keep) {
                Track t = new Track();
                String name = f.optString("name");
                t.url = "https://archive.org/download/" + Uri.encode(id) + "/" + Uri.encode(name, "/");
                String title = clean(f.optString("title"));
                if (title.isEmpty()) title = clean(name.replaceAll("\\.mp3$", "").replaceAll("^[\\d\\s._-]+", ""));
                t.title = title;
                String fc = f.optString("creator");
                t.artist = !fc.isEmpty() ? tidyCreator(fc) : d.artist;
                t.seconds = seconds(f.optString("length"));
                d.tracks.add(t);
            }

            // Notes shown under "About this recording" and in credits.
            StringBuilder about = new StringBuilder();
            line(about, "Performers", creators.replace(";", ", "));
            line(about, "Date", first(md.opt("date")));
            line(about, "Venue", first(md.opt("venue")));
            line(about, "Location", first(md.opt("coverage")));
            line(about, "Label", first(md.opt("publisher")));
            line(about, "Source", first(md.opt("source")));
            line(about, "Taped by", first(md.opt("taper")));
            String notes = stripHtml(joinAll(md.opt("notes")));
            String desc = stripHtml(joinAll(md.opt("description")));
            String more = !notes.isEmpty() ? notes : desc;
            if (!more.isEmpty()) {
                if (more.length() > 1500) more = more.substring(0, 1500).trim() + "…";
                about.append(about.length() > 0 ? "\n\n" : "").append(more);
            }
            d.about = about.toString();
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- helpers ----
    private static void line(StringBuilder b, String label, String value) {
        if (value == null || value.trim().isEmpty()) return;
        if (b.length() > 0) b.append("\n");
        b.append(label).append(": ").append(value.trim());
    }

    private static String first(Object o) {
        if (o == null) return "";
        if (o instanceof JSONArray) { JSONArray a = (JSONArray) o; return a.length() > 0 ? a.optString(0) : ""; }
        return o.toString();
    }

    private static String joinAll(Object o) {
        if (o == null) return "";
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < a.length(); i++) { if (b.length() > 0) b.append("; "); b.append(a.optString(i)); }
            return b.toString();
        }
        return o.toString();
    }

    /** "Art Tatum;Kahn;Jones" -> "Art Tatum" (78s list the performer first, then composers). */
    private static String tidyCreator(String s) {
        if (s == null) return "";
        String t = s.split(";")[0];
        if (t.indexOf(',') > 0 && t.split(",").length > 2) t = t.split(",")[0]; // "Art Tatum,James,Swift,..."
        return t.trim();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("(?i)\\s*\\(restored\\)", "").replaceAll("\\s+", " ").trim();
    }

    private static String stripHtml(String s) {
        if (s == null || s.isEmpty()) return "";
        String t = s.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?i)</p>", "\n").replaceAll("<[^>]+>", "");
        t = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ");
        return t.replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n\\s*\\n+", "\n\n").trim();
    }

    private static int trackNo(String s) {
        try { return Integer.parseInt(s.split("/")[0].trim()); } catch (Exception e) { return 9999; }
    }

    private static int seconds(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            if (s.contains(":")) {
                int total = 0;
                for (String p : s.split(":")) total = total * 60 + (int) Double.parseDouble(p);
                return total;
            }
            return (int) Double.parseDouble(s);
        } catch (Exception e) { return 0; }
    }

    public static String clock(long secs) {
        if (secs <= 0) return "";
        long h = secs / 3600, m = (secs % 3600) / 60, s = secs % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s) : String.format(Locale.US, "%d:%02d", m, s);
    }

    private Archive() { }
}
