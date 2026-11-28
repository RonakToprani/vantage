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
        String tail = url.substring(url.lastIndexOf('/') + 1);
        int dash = tail.indexOf('-');
        return dash > 0 ? tail.substring(0, dash) : tail;
    }

    public static synchronized Map<String, Info> feed(long maxAgeMs) {
        if (System.currentTimeMillis() - lastFetch < maxAgeMs && !last.isEmpty()) return last;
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
            last = m; lastFetch = System.currentTimeMillis();
        } catch (Exception ignored) { }
        return last;
    }

    /** The station logo as a bitmap (about 300 px), from the cache dir or downloaded once. */
    public static synchronized Bitmap logo(Context ctx, String id) {
        if (logos.containsKey(id)) return logos.get(id);
        File dir = new File(ctx.getCacheDir(), "stations"); dir.mkdirs();
        File f = new File(dir, id + ".img");
        try {
            if (!f.isFile()) {
                Info in = feed(24 * 3600_000L).get(id);
                if (in == null || in.logoUrl.isEmpty()) return null;
                HttpURLConnection c = (HttpURLConnection) new URL(in.logoUrl).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 CinemaHome/0.3");
                File tmp = new File(f.getPath() + ".part");
                try (InputStream s = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                    byte[] b = new byte[16384]; int n; while ((n = s.read(b)) > 0) o.write(b, 0, n);
                } finally { c.disconnect(); }
                if (!tmp.renameTo(f)) tmp.delete();
            }
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 1;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b != null && b.getWidth() > 320) b = Bitmap.createScaledBitmap(b, 320, 320 * b.getHeight() / b.getWidth(), true);
            logos.put(id, b);
            return b;
        } catch (Exception e) { return null; }
    }

    private Stations() { }
}
