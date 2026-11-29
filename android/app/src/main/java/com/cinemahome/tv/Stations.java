package com.cinemahome.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * SomaFM's public channel feed: the station's own logo (downloaded once, cached on the TV) and
 * what is playing right now. Blocking calls; use from the io thread.
 */
public final class Stations {
    public static final class Info { public String title = "", nowPlaying = "", logoUrl = ""; }

    private static final String FEED = "https://somafm.com/channels.json";
    private static final Map<String, Bitmap> logos = new HashMap<>();
    private static Map<String, Info> last = new HashMap<>();
    private static long lastFetch = 0;

    /** station id from a stream url such as https://ice1.somafm.com/fluid-128-mp3 */
    public static String idOf(String url) {
        if (!url.contains("somafm.com/")) return "u" + Integer.toHexString(url.hashCode());   // other streams: never collide with a SomaFM id
        String tail = url.substring(url.lastIndexOf('/') + 1);
        int dash = tail.indexOf('-');
        return dash > 0 ? tail.substring(0, dash) : tail;
    }

    /** A logo already in memory, or null; for the dial to draw without waiting. */
    public static Bitmap cached(String id) { synchronized (logos) { return logos.get(id); } }
    private static final Map<String, Long> failedAt = new HashMap<>();

    /** The network call runs outside the class lock, so logo lookups never wait behind it. */
    public static Map<String, Info> feed(long maxAgeMs) {
        synchronized (Stations.class) { if (System.currentTimeMillis() - lastFetch < maxAgeMs && !last.isEmpty()) return last; }
        try {
            JSONArray ch = new JSONObject(Data.get(FEED)).getJSONArray("channels");
            Map<String, Info> m = new HashMap<>();
            for (int i = 0; i < ch.length(); i++) {
                JSONObject c = ch.getJSONObject(i);
                Info in = new Info();
                in.title = c.optString("title", ""); in.nowPlaying = c.optString("lastPlaying", "");
                in.logoUrl = c.optString("xlimage", c.optString("largeimage", ""));
                m.put(c.optString("id"), in);
            }
            synchronized (Stations.class) { last = m; lastFetch = System.currentTimeMillis(); }
        } catch (Exception ignored) { }
        synchronized (Stations.class) { return last; }
    }

    /** The station logo as a bitmap (about 300 px): SomaFM's from its feed, otherwise the config's
     *  "logo" (a url, or asset:name.png shipped with the app), otherwise a tile with the station's
     *  name. Cached on disk after the first download. Only the map is locked; I/O runs outside it. */
    public static Bitmap logo(Context ctx, Music.Station st) {
        String id = st.id;
        synchronized (logos) {
            if (logos.containsKey(id)) return logos.get(id);
            Long f = failedAt.get(id);
            if (f != null && System.currentTimeMillis() - f < 60_000) return placeholder(st.name);   // do not hammer a dead link
        }
        File dir = new File(ctx.getCacheDir(), "stations"); dir.mkdirs();
        File f = new File(dir, id + ".img");
        try {
            if (st.logo.startsWith("asset:")) {
                Bitmap b;
                try (InputStream in = ctx.getAssets().open("logos/" + st.logo.substring(6))) { b = BitmapFactory.decodeStream(in); }
                if (b != null && b.getWidth() > 320) b = Bitmap.createScaledBitmap(b, 320, 320 * b.getHeight() / b.getWidth(), true);
                if (b == null) b = placeholder(st.name);
                synchronized (logos) { logos.put(id, b); }
                return b;
            }
            if (!f.isFile()) {
                Map<String, Info> fm = feed(24 * 3600_000L);
                Info in = fm.get(id);
                String url = in != null && !in.logoUrl.isEmpty() ? in.logoUrl : st.logo;
                if (url.isEmpty()) {
                    // No artwork anywhere: a name tile. Kept only if the feed actually answered; with
                    // the network down a SomaFM logo is simply tried again next time.
                    Bitmap p = placeholder(st.name);
                    if (!fm.isEmpty() || !st.logo.isEmpty() || !url.isEmpty()) synchronized (logos) { logos.put(id, p); }
                    return p;
                }
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 Vantage/0.4");
                File tmp = new File(f.getPath() + ".part");
                try (InputStream s = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                    byte[] b = new byte[16384]; int n; while ((n = s.read(b)) > 0) o.write(b, 0, n);
                } finally { c.disconnect(); }
                if (!tmp.renameTo(f)) tmp.delete();
            }
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 1;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b != null && b.getWidth() > 320) b = Bitmap.createScaledBitmap(b, 320, 320 * b.getHeight() / b.getWidth(), true);
            if (b == null) b = placeholder(st.name);
            synchronized (logos) { logos.put(id, b); }
            return b;
        } catch (Exception e) {
            synchronized (logos) { failedAt.put(id, System.currentTimeMillis()); }
            return placeholder(st.name);
        }
    }

    /** A dark tile with the station's name, for stations that publish no artwork. */
    public static Bitmap placeholder(String name) {
        int s = 320;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, s, s, 0xFF2A3946, 0xFF0B1117, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, s, s, p);
        p.setShader(null); p.setColor(0xFFF3F5F7); p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        String[] words = name.trim().split("\\s+");
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String w : words) { if (cur.length() > 0 && cur.length() + w.length() > 12) { lines.add(cur.toString()); cur = new StringBuilder(); } if (cur.length() > 0) cur.append(' '); cur.append(w); }
        if (cur.length() > 0) lines.add(cur.toString());
        float size = lines.size() > 2 ? 34 : 40;
        p.setTextSize(size);
        float widest = 0; for (String l : lines) widest = Math.max(widest, p.measureText(l.toUpperCase(java.util.Locale.US)));
        if (widest > s * 0.84f) { size *= s * 0.84f / widest; p.setTextSize(size); }
        float lh = size * 1.25f, y = s / 2f - lh * (lines.size() - 1) / 2f + size / 3f;
        for (String l : lines) { c.drawText(l.toUpperCase(java.util.Locale.US), s / 2f, y, p); y += lh; }
        p.setColor(0x33FFFFFF); p.setStrokeWidth(2); c.drawLine(s * 0.3f, s * 0.82f, s * 0.7f, s * 0.82f, p);
        return b;
    }

    /** What a non-SomaFM station is playing, from the stream's own ICY metadata: one short connection
     *  that reads up to the first title block. Blocking; empty when the server sends none. */
    public static String icyTitle(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(4000); c.setReadTimeout(4000);
            c.setRequestProperty("Icy-MetaData", "1");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 Vantage/0.4");
            int mi = c.getHeaderFieldInt("icy-metaint", 0);
            if (mi <= 0 || mi > 1 << 15) return "";                 // real servers send 1024-16000
            long deadline = System.nanoTime() + 6_000_000_000L;      // the whole read, trickling servers included
            try (InputStream in = c.getInputStream()) {
                byte[] skip = new byte[8192];
                for (int left = mi, n; left > 0 && System.nanoTime() < deadline && (n = in.read(skip, 0, Math.min(left, skip.length))) > 0; ) left -= n;
                if (System.nanoTime() >= deadline) return "";
                int len = in.read();
                if (len <= 0) return "";
                byte[] b = new byte[len * 16];
                for (int off = 0, n; off < b.length && System.nanoTime() < deadline && (n = in.read(b, off, b.length - off)) > 0; ) off += n;
                String s = new String(b, "UTF-8");
                int i = s.indexOf("StreamTitle='");
                if (i < 0) return "";
                int j = s.indexOf("';", i + 13);
                return (j < 0 ? "" : s.substring(i + 13, j)).trim();
            }
        } catch (Exception e) { return ""; }
        finally { if (c != null) c.disconnect(); }
    }

    /** Stream titles arrive in whatever case the station types them; all-capitals ones are shown in title case. */
    public static String tidy(String t) {
        t = t.trim();
        boolean caps = !t.isEmpty() && t.equals(t.toUpperCase(java.util.Locale.US)) && !t.equals(t.toLowerCase(java.util.Locale.US));
        if (!caps) return t;
        StringBuilder b = new StringBuilder(t.length());
        boolean start = true;
        for (char ch : t.toCharArray()) {
            b.append(start ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
            start = !Character.isLetterOrDigit(ch) && ch != '\'';
        }
        return b.toString();
    }

    private Stations() { }
}
