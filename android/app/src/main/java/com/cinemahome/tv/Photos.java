package com.cinemahome.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Background photos. Your own (files/Pictures) win. Otherwise the daily photo archive of several
 * English-language editions (each edition picks a different image per day: landscapes, wildlife,
 * places) is cached in the app's cache dir with its location caption. The index refreshes daily;
 * images download a few at a time so the first screen never waits on a long download.
 */
public final class Photos {
    public static final class Photo {
        public final File file; public final String caption;
        Photo(File f, String c) { file = f; caption = c; }
    }

    private static final String[] EDITIONS = {"en-US", "en-GB", "en-AU", "en-CA", "en-NZ", "en-IN"};
    private static final int PER_CALL_DOWNLOADS = 6;

    public static List<Photo> list(Context ctx) {
        List<Photo> out = new ArrayList<>();
        for (File f : Scene.photos(ctx)) out.add(new Photo(f, ""));
        if (!out.isEmpty()) return out;

        File dir = new File(ctx.getCacheDir(), "daily");
        dir.mkdirs();
        File index = new File(dir, "index.json");
        try {
            if (!index.isFile() || System.currentTimeMillis() - index.lastModified() > 24 * 3600_000L) refreshIndex(dir, index);
        } catch (Exception ignored) { }
        try {
            JSONArray arr = new JSONArray(read(index));
            int downloads = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                File f = new File(dir, o.getString("file"));
                if (!f.isFile() && downloads < PER_CALL_DOWNLOADS) {
                    try { download(o.getString("url"), f); downloads++; } catch (Exception ignored) { }
                }
                if (f.isFile() && f.length() > 10_000) out.add(new Photo(f, o.optString("caption", "")));
            }
        } catch (Exception ignored) { }
        Collections.shuffle(out, new java.util.Random(index.lastModified())); // stable order for a day
        return out;
    }

    private static void refreshIndex(File dir, File index) throws Exception {
        JSONArray saved = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String mkt : EDITIONS) {
            try {
                JSONArray images = new JSONObject(Data.get("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=" + mkt)).getJSONArray("images");
                for (int i = 0; i < images.length(); i++) {
                    JSONObject img = images.getJSONObject(i);
                    String id = img.optString("hsh", img.optString("startdate", "") + mkt);
                    if (!seen.add(id)) continue;
                    String cap = img.optString("copyright", "");
                    int cut = cap.indexOf(" (©"); if (cut > 0) cap = cap.substring(0, cut);
                    saved.put(new JSONObject().put("file", id + ".jpg").put("url", "https://www.bing.com" + img.getString("url")).put("caption", cap));
                }
            } catch (Exception ignored) { }
        }
        if (saved.length() == 0) throw new Exception("no images");
        String keep = saved.toString();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.getName().endsWith(".jpg") && !keep.contains(f.getName())) f.delete();
        try (FileOutputStream fo = new FileOutputStream(index)) { fo.write(keep.getBytes("UTF-8")); }
    }

    private static void download(String url, File to) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000); c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 CinemaHome/0.3");
        File tmp = new File(to.getPath() + ".part");
        try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) fo.write(b, 0, n);
        } finally { c.disconnect(); }
        if (!tmp.renameTo(to)) tmp.delete();
    }

    private static String read(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        }
    }

    private Photos() { }
}
