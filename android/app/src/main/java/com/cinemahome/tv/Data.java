package com.cinemahome.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Small blocking fetchers (call off the main thread). Weather: Open-Meteo, no key. Quotes: Yahoo chart API. */
public final class Data {
    public static final class Weather {
        public int temp, low, high, code; public String text = "", sunset = ""; public boolean night;
    }
    public static final class Quote {
        public final String symbol, name; public final double price, changePct; public final double[] closes;
        Quote(String s, String n, double p, double c, double[] cl) { symbol = s; name = n; price = p; changePct = c; closes = cl; }
    }

    public static Weather weather(double lat, double lon) throws Exception {
        String url = String.format(Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,is_day"
            + "&daily=sunset,temperature_2m_min,temperature_2m_max&temperature_unit=celsius&timezone=auto&forecast_days=1", lat, lon);
        JSONObject o = new JSONObject(get(url));
        Weather w = new Weather();
        JSONObject cur = o.getJSONObject("current");
        w.temp = (int) Math.round(cur.getDouble("temperature_2m"));
        w.code = cur.getInt("weather_code");
        w.text = describe(w.code);
        w.night = cur.optInt("is_day", 1) == 0;
        JSONObject d = o.getJSONObject("daily");
        w.low = (int) Math.round(d.getJSONArray("temperature_2m_min").getDouble(0));
        w.high = (int) Math.round(d.getJSONArray("temperature_2m_max").getDouble(0));
        w.sunset = clock(d.getJSONArray("sunset").getString(0));
        return w;
    }

    public static Quote quote(String symbol) throws Exception {
        String url = "https://query1.finance.yahoo.com/v8/finance/chart/" + symbol + "?range=1d&interval=5m";
        JSONObject res = new JSONObject(get(url)).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
        JSONObject meta = res.getJSONObject("meta");
        double price = meta.getDouble("regularMarketPrice");
        double prev = meta.has("chartPreviousClose") ? meta.getDouble("chartPreviousClose") : meta.optDouble("previousClose", price);
        double pct = prev > 0 ? (price - prev) / prev * 100 : 0;
        double[] closes = new double[0];
        try {
            JSONArray cl = res.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close");
            java.util.List<Double> xs = new java.util.ArrayList<>();
            for (int i = 0; i < cl.length(); i++) if (!cl.isNull(i)) xs.add(cl.getDouble(i));
            xs.add(price);
            closes = new double[xs.size()]; for (int i = 0; i < closes.length; i++) closes[i] = xs.get(i);
        } catch (Exception ignored) { }
        String name = meta.optString("shortName", meta.optString("longName", ""));
        return new Quote(symbol, name, price, pct, closes);
    }

    /** "2026-11-28T16:38" -> "4:38" */
    static String clock(String iso) {
        try {
            int t = iso.indexOf('T'); int h = Integer.parseInt(iso.substring(t + 1, t + 3)); String m = iso.substring(t + 4, t + 6);
            h = h % 12 == 0 ? 12 : h % 12; return h + ":" + m;
        } catch (Exception e) { return ""; }
    }

    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code == 1) return "Mostly clear";
        if (code == 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code >= 85 && code <= 86) return "Snow showers";
        if (code >= 95) return "Thunderstorms";
        return "";
    }

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/124 Safari/537.36 CinemaHome/0.1");
        c.setRequestProperty("Accept", "application/json");
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    /** drawable name for a weather code */
    public static int icon(int code, boolean night) {
        if (code == 0 || code == 1) return night ? R.drawable.ic_moon : R.drawable.ic_sun;
        if (code == 2) return R.drawable.ic_partly;
        if (code == 3) return R.drawable.ic_cloud;
        if (code == 45 || code == 48) return R.drawable.ic_fog;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return R.drawable.ic_snow;
        if (code >= 95) return R.drawable.ic_storm;
        return R.drawable.ic_rain;
    }

    private Data() { }
    @SuppressWarnings("unused") private static final JSONArray UNUSED = null;
}
