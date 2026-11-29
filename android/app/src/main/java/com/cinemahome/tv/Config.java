package com.cinemahome.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings. The bundled assets/config.json is the default; a copy at
 * /sdcard/Android/data/com.cinemahome.tv/files/config.json overrides it, so tickers, location and the
 * app row can be changed with `adb push` and a relaunch, no rebuild.
 */
public final class Config {
    public static final class App {
        public final String label, pkg, sub;
        App(String label, String pkg, String sub) { this.label = label; this.pkg = pkg; this.sub = sub; }
    }

    public String name = "";
    public String locationLabel = "";
    public double lat = 0, lon = 0;
    public final List<String> tickers = new ArrayList<>();
    public final List<App> apps = new ArrayList<>();
    public int homeIntervalMin = 10;
    public int saverIntervalSec = 45;
    public final List<Music.Station> stations = new ArrayList<>();
    public float musicVolume = 0.35f;
    public final List<String> triggers = new ArrayList<>();

    public static Config load(Context ctx) {
        Config c = new Config();
        String json = null;
        try {
            File override = new File(ctx.getExternalFilesDir(null), "config.json");
            if (override.isFile()) json = read(new FileInputStream(override));
        } catch (Exception ignored) { }
        try {
            if (json == null) json = read(ctx.getAssets().open("config.json"));
            JSONObject o = new JSONObject(json);
            c.name = o.optString("name", "");
            JSONObject loc = o.optJSONObject("location");
            if (loc != null) { c.locationLabel = loc.optString("label", ""); c.lat = loc.optDouble("lat", 0); c.lon = loc.optDouble("lon", 0); }
            JSONArray t = o.optJSONArray("tickers");
            if (t != null) for (int i = 0; i < t.length(); i++) c.tickers.add(t.getString(i));
            JSONArray a = o.optJSONArray("apps");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                c.apps.add(new App(x.optString("label"), x.optString("pkg"), x.optString("sub", "")));
            }
            JSONObject m = o.optJSONObject("music");
            if (m != null) {
                c.musicVolume = (float) m.optDouble("volume", 0.35);
                JSONArray st = m.optJSONArray("stations");
                if (st != null) for (int i = 0; i < st.length(); i++) { JSONObject x = st.getJSONObject(i); c.stations.add(Music.station(x.optString("name"), x.optString("genre", ""), x.optString("url"), x.optString("logo", ""))); }
            }
            JSONObject br = o.optJSONObject("buttonRemap");
            if (br != null) { JSONArray tr = br.optJSONArray("triggers"); if (tr != null) for (int i = 0; i < tr.length(); i++) c.triggers.add(tr.getString(i)); }
            JSONObject p = o.optJSONObject("photos");
            if (p != null) { c.homeIntervalMin = p.optInt("homeIntervalMin", 10); c.saverIntervalSec = p.optInt("saverIntervalSec", 45); }
        } catch (Exception ignored) { }
        return c;
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream s = in) {
            byte[] buf = new byte[8192]; int n; StringBuilder sb = new StringBuilder();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            while ((n = s.read(buf)) > 0) bo.write(buf, 0, n);
            sb.append(new String(bo.toByteArray(), StandardCharsets.UTF_8));
            return sb.toString();
        }
    }
}
