package com.cinemahome.tv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home screen. Two states: the centre view (clock, greeting, weather, markets) and browse (hero in
 * the corner, app row shown). Transitions are transform/alpha only; data refreshes on timers.
 */
/** All home-screen behaviour, hosted either by MainActivity or by the HomeWatch overlay. */
public class HomeController {
    private final Context ctx;
    private final View root;
    /** called when the user asks for Amazon's home (Back in overlay mode, or the Fire TV Home tile) */
    public Runnable onAmazonHome;
    private static final long WEATHER_EVERY = 15 * 60_000L, QUOTES_EVERY = 30_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** Photo downloads can take a while; they must not hold up weather, quotes and banners. */
    private final ExecutorService photoIo = Executors.newSingleThreadExecutor();
    /** Now-playing lookups (a short connection to the stream) likewise get their own thread, so the
     *  dial's logos and everything else never wait behind a slow station. */
    private final ExecutorService npIo = Executors.newSingleThreadExecutor();
    private int npGen = 0;
    private Config cfg;
    private Music music;
    private ImageView bg, wxIcon;
    private TextView wx, caption, who, greeting, status, musicLabel;
    private LinearLayout row, markets, detailRows, hero, rowBlock;
    private View detail, shade, radio;
    private LinearLayout dial;
    private TextView dialGenre, dialName;
    /** Shared between the overlay and the activity (same process), so the two hosts show the same thing. */
    private static final Map<String, Data.Quote> quotes = new LinkedHashMap<>();
    private static final Object PHOTO = new Object();
    private static int cachedSlot = Integer.MIN_VALUE;
    private static Bitmap cachedPhoto;
    private static String cachedCaption = "";
    private static String lastWxLine;
    private static int lastWxIcon;
    private int photoIndex = -1, sceneHour = -1;
    private long lastLaunch = 0;
    private String photoCaption = "", netLine = "";
    private boolean browsing = false;
    private View lastTile;

    public HomeController(Context ctx, View root) {
        this.ctx = ctx; this.root = root;
        cfg = Config.load(ctx);
        music = Music.get(ctx, cfg.stations, cfg.musicVolume);

        bg = root.findViewById(R.id.bg); wxIcon = root.findViewById(R.id.wxIcon); wx = root.findViewById(R.id.wx);
        who = root.findViewById(R.id.who); greeting = root.findViewById(R.id.greeting); status = root.findViewById(R.id.status);
        musicLabel = root.findViewById(R.id.music); caption = root.findViewById(R.id.caption);
        row = root.findViewById(R.id.row); markets = root.findViewById(R.id.markets);
        detail = root.findViewById(R.id.detail); detailRows = root.findViewById(R.id.detailRows);
        hero = root.findViewById(R.id.hero); rowBlock = root.findViewById(R.id.rowBlock); shade = root.findViewById(R.id.shade);
        who.setText(cfg.name);
        markets.setForeground(focusRing(dp(6)));
        radio = root.findViewById(R.id.radio); dial = root.findViewById(R.id.dial); dialGenre = root.findViewById(R.id.dialGenre); dialName = root.findViewById(R.id.dialName);
        musicLabel.setFocusable(true);
        musicLabel.setPadding(dp(8), dp(5), dp(8), dp(5));
        musicLabel.setBackground(focusRing(dp(5)));
        shade.setAlpha(0.35f);

        buildRow();
        tickAmPm();
        photoIndex = photoSlot();
        Bitmap ready = null;
        synchronized (PHOTO) { if (cachedSlot == photoIndex && cachedPhoto != null) { ready = cachedPhoto; photoCaption = cachedCaption; } }
        if (ready != null) bg.setImageBitmap(ready); else photoIo.execute(this::loadBackground);
        if (lastWxLine != null) { wx.setText(lastWxLine); wxIcon.setImageResource(lastWxIcon); wxIcon.setVisibility(View.VISIBLE); }
        for (Data.Quote q : quotes.values()) showQuote(q);
        tickMinute();
        main.post(this::refreshWeather);
        main.post(this::refreshQuotes);
        main.postDelayed(this::rotatePhoto, 60_000L);
        hero.post(() -> hero.requestFocus());
    }

    public void start() { applyMusic(); }
    public void stop() { stop(false); }
    public void stop(boolean keepMusic) { if (!keepMusic) music.stop(); }
    public void destroy() { main.removeCallbacksAndMessages(null); io.shutdownNow(); photoIo.shutdownNow(); npIo.shutdownNow(); }

    /** Centre view, instantly (no animation): used when the screen (re)appears so both hosts look identical. */
    public void resetToCentre() {
        browsing = false;
        hero.animate().cancel(); rowBlock.animate().cancel(); shade.animate().cancel();
        hero.setTranslationX(0); hero.setTranslationY(0); hero.setScaleX(1); hero.setScaleY(1);
        rowBlock.setAlpha(0); rowBlock.setTranslationY(dp(30)); shade.setAlpha(0.35f);
        for (int id : new int[]{R.id.time}) { android.widget.TextClock t = root.findViewById(id); if (t != null) t.setFormat12Hour(t.getFormat12Hour()); }
        tickAmPmNow();
        hero.requestFocus();
        int idx = photoSlot();
        if (idx != photoIndex) { photoIndex = idx; photoIo.execute(this::loadBackground); }
    }
    public void focusHome() { resetToCentre(); }

    /** Starts from Vantage itself carry this flag, so the activity's onUserLeaveHint is only ever the Home button. */
    static final int LAUNCH_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION;

    /** True just after the user opened something from a tile (so a user-leave is not the Home button). */
    public boolean justOpenedApp() { return System.currentTimeMillis() - lastLaunch < 2500; }

    /** An app the user opened from the overlay during Fire OS's post-Home lock, until its window
     *  appears: the activity's own queued start may land on top of it (see MainActivity.onResume). */
    private static Intent queuedLaunch; private static long queuedAt;
    static void appAppeared() { queuedLaunch = null; }
    static boolean launchPending() { return queuedLaunch != null && System.currentTimeMillis() - queuedAt < 15_000; }
    public Intent takeQueuedLaunch() {
        Intent i = queuedLaunch; queuedLaunch = null;
        return i != null && System.currentTimeMillis() - queuedAt < 15_000 ? i : null;
    }

    /** The views have just (re)appeared in a host: make the caption match the focused tile again. */
    public void arrived() {
        View f = root.findFocus();
        if (browsing && f != null && f.getTag() instanceof String) caption.setText((String) f.getTag());
    }

    /** Which photo is current, from the clock, so every host agrees. */
    private int photoSlot() { return (int) ((System.currentTimeMillis() / (cfg.homeIntervalMin * 60_000L)) % 100000); }
    private void tickAmPmNow() { TextView t = root.findViewById(R.id.ampm); t.setText(Calendar.getInstance().get(Calendar.AM_PM) == Calendar.AM ? "AM" : "PM"); }

    /* ---------------- centre <-> browse ---------------- */

    private void setBrowsing(boolean on) {
        if (browsing == on) return;
        browsing = on;
        float s = 0.58f;
        hero.setPivotX(0); hero.setPivotY(0);
        float tx = on ? dp(56) - hero.getLeft() : 0, ty = on ? dp(28) - hero.getTop() : 0;
        hero.animate().translationX(tx).translationY(ty).scaleX(on ? s : 1).scaleY(on ? s : 1).setDuration(320).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        rowBlock.animate().alpha(on ? 1 : 0).translationY(on ? 0 : dp(30)).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
        shade.animate().alpha(on ? 1f : 0.35f).setDuration(300).start();
        if (on) { View t = lastTile != null ? lastTile : row.getChildAt(0); if (t != null) t.requestFocus(); }
        else { markets.clearFocus(); hero.setFocusable(true); hero.requestFocus(); }
    }

    /* ---------------- app row ---------------- */

    private void buildRow() {
        PackageManager pm = ctx.getPackageManager();
        Set<String> seen = new HashSet<>();
        for (Config.App app : cfg.apps) { seen.add(app.pkg); addTile(pm, app); }
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> all = pm.queryIntentActivities(q, 0);
        Collections.sort(all, (x, y) -> String.valueOf(x.loadLabel(pm)).compareToIgnoreCase(String.valueOf(y.loadLabel(pm))));
        for (ResolveInfo ri : all) {
            String pkg = ri.activityInfo.packageName;
            if (seen.contains(pkg) || pkg.equals(ctx.getPackageName()) || pkg.equals("com.amazon.tv.launcher")) continue;
            seen.add(pkg);
            addTile(pm, new Config.App(String.valueOf(ri.loadLabel(pm)), pkg, ""));
            if (row.getChildCount() >= 18) break;
        }
        addSystemTile("Fire TV Home", () -> { if (onAmazonHome != null) onAmazonHome.run(); });
        addSystemTile("Settings", () -> { try { ctx.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(LAUNCH_FLAGS)); } catch (Exception ignored) { } });
        View scroll = root.findViewById(R.id.scroll);
        scroll.setFocusable(false);
        scroll.setFocusableInTouchMode(false);
        rowBlock.setTranslationY(dp(30));
        hero.setFocusable(true);
    }

    private void addTile(PackageManager pm, Config.App app) {
        int tileW = dp(159), tileH = dp(90), gap = dp(13), radius = dp(7);
        final Intent launch = pm.getLeanbackLaunchIntentForPackage(app.pkg) != null
            ? pm.getLeanbackLaunchIntentForPackage(app.pkg) : pm.getLaunchIntentForPackage(app.pkg);
        if (launch == null) return;

        FrameLayout tile = new FrameLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
        lp.setMarginEnd(gap);
        tile.setLayoutParams(lp);
        tile.setFocusable(true);
        tile.setBackgroundColor(0xFF10161C);
        tile.setElevation(dp(6));
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
        tile.setClipToOutline(true);
        tile.setForeground(focusRing(radius));

        ImageView art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView label = new TextView(ctx);
        label.setText(app.label);
        label.setTextColor(0xFFF3F5F7);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        label.setShadowLayer(8, 0, 1, 0x80000000);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.BOTTOM);
        llp.setMargins(dp(10), 0, 0, dp(8));
        tile.addView(label, llp);

        final String sub = app.sub == null || app.sub.isEmpty() ? "" : "  ·  " + app.sub;
        tile.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
            if (has) { caption.setText(app.label + sub); lastTile = v; }
        });
        tile.setTag(app.label + sub);
        tile.setOnClickListener(v -> {
            caption.setText("Opening " + app.label + "…"); lastLaunch = System.currentTimeMillis();
            if (HomeWatch.isShown()) { queuedLaunch = launch; queuedAt = lastLaunch; }
            try { ctx.startActivity(launch.addFlags(LAUNCH_FLAGS)); } catch (Exception ignored) { }
        });
        row.addView(tile);

        io.execute(() -> {
            Drawable d = banner(pm, launch);
            if (d != null) main.post(() -> { art.setImageDrawable(d); label.setVisibility(View.GONE); });
        });
    }

    /** A plain dark tile with a label, for system destinations that have no banner. */
    private void addSystemTile(String label, Runnable action) {
        int tileW = dp(159), tileH = dp(90), gap = dp(13), radius = dp(7);
        FrameLayout tile = new FrameLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
        lp.setMarginEnd(gap);
        tile.setLayoutParams(lp);
        tile.setFocusable(true);
        tile.setBackgroundColor(0xCC10161C);
        tile.setElevation(dp(6));
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
        tile.setClipToOutline(true);
        tile.setForeground(focusRing(radius));
        TextView t = text(label, 11f, 0xFFF3F5F7, "sans-serif-medium");
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        tile.addView(t, tlp);
        tile.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
            if (has) { caption.setText(label); lastTile = v; }
        });
        tile.setTag(label);
        tile.setOnClickListener(v -> { lastLaunch = System.currentTimeMillis(); action.run(); });
        row.addView(tile);
    }

    private Drawable banner(PackageManager pm, Intent launch) {
        try {
            ResolveInfo ri = pm.resolveActivity(launch, 0);
            if (ri == null) return null;
            Drawable d = ri.activityInfo.loadBanner(pm);
            if (d == null) d = ri.activityInfo.applicationInfo.loadBanner(pm);
            return d;
        } catch (Exception e) { return null; }
    }

    private Drawable focusRing(int radius) {
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.RECTANGLE);
        ring.setCornerRadius(radius);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(2), 0xEBFFFFFF);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, ring);
        s.addState(new int[]{}, new GradientDrawable());
        return s;
    }

    /* ---------------- background ---------------- */

    private void loadBackground() {
        final int slot = photoIndex;
        Bitmap b = null; String cap = "";
        synchronized (PHOTO) { if (cachedSlot == slot && cachedPhoto != null) { b = cachedPhoto; cap = cachedCaption; } }
        if (b == null) {
            Photos.Photo p = Photos.pick(ctx, slot);
            if (p != null) { b = Scene.loadPhoto(p.file); cap = p.caption; }
            if (b != null) synchronized (PHOTO) { cachedSlot = slot; cachedPhoto = b; cachedCaption = cap; }
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (b == null) { b = Scene.dusk(hour); sceneHour = hour; } else sceneHour = -1;
        final Bitmap shown = b; final String shownCap = cap;
        main.post(() -> {
            photoCaption = shownCap;
            Drawable cur = bg.getDrawable();
            boolean same = cur instanceof android.graphics.drawable.BitmapDrawable && ((android.graphics.drawable.BitmapDrawable) cur).getBitmap() == shown;
            if (same) { bg.setAlpha(1f); updateStatus(); return; }     // already on screen: no fade
            bg.animate().alpha(0f).setDuration(350).withEndAction(() -> {
                bg.setImageBitmap(shown);
                bg.animate().alpha(1f).setDuration(700).start();
            }).start();
            updateStatus();
        });
        Photos.prefetch(ctx, slot + 1);
    }

    private void rotatePhoto() {
        int idx = photoSlot();
        if (idx != photoIndex) { photoIndex = idx; photoIo.execute(this::loadBackground); }
        main.postDelayed(this::rotatePhoto, 60_000L);
    }

    /* ---------------- data ---------------- */

    private void refreshWeather() {
        io.execute(() -> {
            try {
                Data.Weather w = Data.weather(cfg.lat, cfg.lon);
                double ph = Astro.phase(System.currentTimeMillis());
                String line = w.text + "  " + w.temp + "°     H " + w.high + "°  L " + w.low + "°     Sunset " + w.sunset + "     " + Astro.name(ph);
                final int icon = Data.icon(w.code, w.night);
                main.post(() -> { lastWxLine = line; lastWxIcon = icon; wx.setText(line); wxIcon.setImageResource(icon); wxIcon.setVisibility(View.VISIBLE); });
            } catch (Exception e) {
                main.post(() -> wx.setText("Weather unavailable"));
            }
        });
        main.postDelayed(this::refreshWeather, WEATHER_EVERY);
    }

    private void refreshQuotes() {
        io.execute(() -> {
            for (final String sym : cfg.tickers) {
                try {
                    final Data.Quote q = Data.quote(sym);
                    main.post(() -> { quotes.put(sym, q); showQuote(q); if (detail.getVisibility() == View.VISIBLE) fillDetail(); });
                } catch (Exception ignored) { }
            }
        });
        main.postDelayed(this::refreshQuotes, QUOTES_EVERY);
    }

    private static String price(double p) { return p >= 1000 ? String.format(Locale.US, "%,.0f", p) : p < 10 ? String.format(Locale.US, "%.3f", p) : String.format(Locale.US, "%.2f", p); }
    private static String change(double pct) { return (pct >= 0 ? "▲ " : "▼ ") + String.format(Locale.US, "%.2f%%", Math.abs(pct)); }

    private void showQuote(Data.Quote q) {
        String tag = "q:" + q.symbol;
        LinearLayout line = markets.findViewWithTag(tag);
        if (line == null) {
            line = new LinearLayout(ctx);
            line.setTag(tag);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            line.setLayoutParams(lp);
            for (int i = 0; i < 3; i++) {
                TextView t = new TextView(ctx);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
                t.setTextColor(i == 1 ? 0xFFFFFFFF : i == 0 ? 0xE6FFFFFF : 0xB3FFFFFF);
                t.setTypeface(android.graphics.Typeface.create(i == 1 ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
                t.setMinWidth(dp(i == 0 ? 44 : i == 1 ? 54 : 44));
                t.setGravity(i == 0 ? Gravity.START : Gravity.END);
                t.setLetterSpacing(i == 0 ? .04f : 0f);
                t.setFontFeatureSettings("tnum");
                t.setShadowLayer(10, 0, 1, 0x99000000);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.setMarginStart(i == 0 ? 0 : dp(14));
                line.addView(t, tlp);
            }
            markets.addView(line);
        }
        ((TextView) line.getChildAt(0)).setText(q.symbol.replace("-USD", ""));
        ((TextView) line.getChildAt(1)).setText(price(q.price));
        ((TextView) line.getChildAt(2)).setText(change(q.changePct));
    }

    /* ---------------- markets detail ---------------- */

    private void showDetail(boolean on) {
        if (on) { fillDetail(); detail.setAlpha(0f); detail.setVisibility(View.VISIBLE); detail.animate().alpha(1f).setDuration(180).start(); }
        else detail.animate().alpha(0f).setDuration(150).withEndAction(() -> detail.setVisibility(View.GONE)).start();
    }

    private void fillDetail() {
        detailRows.removeAllViews();
        for (Data.Quote q : quotes.values()) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
            TextView sym = text(q.symbol.replace("-USD", ""), 15f, 0xFFF3F5F7, "sans-serif-light"); sym.setWidth(dp(110));
            TextView name = text(q.name, 8.5f, 0x80F3F5F7, "sans-serif"); name.setWidth(dp(200)); name.setSingleLine(true);
            Spark sp = new Spark(ctx);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(220), dp(34)); slp.setMarginEnd(dp(40));
            sp.setLayoutParams(slp); sp.set(q.closes);
            TextView p = text(price(q.price), 15f, 0xFFF3F5F7, "sans-serif-light"); p.setWidth(dp(120)); p.setGravity(Gravity.END); p.setFontFeatureSettings("tnum");
            TextView c = text(change(q.changePct), 9f, 0xB8F3F5F7, "sans-serif"); c.setWidth(dp(90)); c.setGravity(Gravity.END); c.setFontFeatureSettings("tnum");
            r.addView(sym); r.addView(name); r.addView(sp); r.addView(p); r.addView(c);
            detailRows.addView(r);
            View rule = new View(ctx); rule.setBackgroundColor(0x1FFFFFFF);
            detailRows.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
    }

    private TextView text(String s, float sp, int color, String family) {
        TextView t = new TextView(ctx);
        t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
        t.setTypeface(android.graphics.Typeface.create(family, android.graphics.Typeface.NORMAL));
        return t;
    }

    /* ---------------- radio dial ---------------- */

    private void showRadio(boolean on) {
        if (on) { renderDial(); radio.setAlpha(0f); radio.setVisibility(View.VISIBLE); radio.animate().alpha(1f).setDuration(180).start(); }
        else radio.animate().alpha(0f).setDuration(150).withEndAction(() -> radio.setVisibility(View.GONE)).start();
    }

    private void renderDial() {
        dial.removeAllViews();
        List<Music.Station> st = music.stations();
        int sel = music.index(), n = st.size();
        for (int off = -2; off <= 2; off++) {
            if (n == 0) break;
            final Music.Station x = st.get(Math.floorMod(sel + off, n));
            int d = Math.abs(off), size = dp(d == 0 ? 150 : d == 1 ? 92 : 64);
            final ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setAlpha(d == 0 ? 1f : d == 1 ? 0.7f : 0.4f);
            iv.setBackgroundColor(0x22FFFFFF);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10)); }
            });
            iv.setClipToOutline(true);
            if (d == 0) iv.setElevation(dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginStart(off == -2 ? 0 : dp(18));
            iv.setLayoutParams(lp);
            dial.addView(iv);
            Bitmap have = Stations.cached(x.id);
            if (have != null) iv.setImageBitmap(have);       // already loaded: no flash, no queue
            else io.execute(() -> { final Bitmap b = Stations.logo(ctx, x); if (b != null) main.post(() -> iv.setImageBitmap(b)); });
        }
        dialName.setText(music.name());
        dialGenre.setText(music.genre().toUpperCase(Locale.US));
        pollNowPlaying();
    }

    private String nowPlaying = "";

    private void pollNowPlaying() {
        npGen++;                                  // lookups for the previous station are stale
        nowPlaying = "";                          // and so is its song title
        main.removeCallbacks(nowPlayingTick);
        main.post(nowPlayingTick);
    }

    private final Runnable nowPlayingTick = new Runnable() {
        @Override public void run() {
            if (!musicOn()) return;
            final String id = music.id(), url = music.url(), name = music.name();
            final int gen = npGen;
            npIo.execute(() -> {
                if (gen != npGen) return;             // the user has tuned on since this was queued
                Stations.Info in = Stations.feed(40_000).get(id);
                String t = in != null ? in.nowPlaying : Stations.tidy(Stations.icyTitle(url));
                if (t.equalsIgnoreCase(name) || t.toLowerCase(Locale.US).contains("http") || t.contains("ADWTAG")) t = "";   // station idents and ad markers, not songs
                final String np = t;
                main.post(() -> {
                    if (gen != npGen) return;
                    nowPlaying = np; applyMusicLabel();
                    if (radio.getVisibility() == View.VISIBLE) dialGenre.setText(np.isEmpty() ? music.genre().toUpperCase(Locale.US) : np);
                });
            });
            main.postDelayed(this, 45_000);
        }
    };

    private void applyMusicLabel() {
        boolean on = musicOn();
        musicLabel.setText(on ? "♪  " + music.name().toUpperCase(Locale.US) + (nowPlaying.isEmpty() ? "" : "   ·   " + nowPlaying) : "MUSIC OFF");
    }

    /* ---------------- greeting, status, music ---------------- */

    private void tickMinute() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String g = h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night";
        greeting.setText(cfg.name.isEmpty() ? g + "." : g + ", " + cfg.name + ".");
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi != null && wi.getIpAddress() != 0) {
                int ip = wi.getIpAddress();
                netLine = String.format(Locale.US, "WI-FI  %d dBm   ·   %d.%d.%d.%d", wi.getRssi(), ip & 255, (ip >> 8) & 255, (ip >> 16) & 255, (ip >> 24) & 255);
            }
        } catch (Exception ignored) { }
        updateStatus();
        if (sceneHour >= 0 && h != sceneHour) photoIo.execute(this::loadBackground);
        main.postDelayed(this::tickMinute, 60_000);
    }

    private void updateStatus() {
        status.setText(photoCaption.isEmpty() ? netLine : photoCaption.toUpperCase(Locale.US) + "   ·   " + netLine);
    }

    private void tickAmPm() {
        TextView t = root.findViewById(R.id.ampm);
        t.setText(Calendar.getInstance().get(Calendar.AM_PM) == Calendar.AM ? "AM" : "PM");
        main.postDelayed(this::tickAmPm, 30_000);
    }

    private boolean musicOn() { return ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("music", true); }

    private void applyMusic() {
        boolean on = musicOn();
        android.util.Log.i("Music", "pref on=" + on);
        if (on) { music.start(); pollNowPlaying(); } else { music.stop(); nowPlaying = ""; }
        applyMusicLabel();
    }

    /** @return true when the event was consumed */
    public boolean onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            android.util.Log.i("Music", "media key " + k + " repeat=" + e.getRepeatCount());
            if (e.getRepeatCount() > 0) return true;
            boolean want = k == KeyEvent.KEYCODE_MEDIA_PLAY ? true : k == KeyEvent.KEYCODE_MEDIA_PAUSE ? false : !musicOn();
            ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("music", want).apply();
            applyMusic(); return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || k == KeyEvent.KEYCODE_MEDIA_NEXT || k == KeyEvent.KEYCODE_MEDIA_REWIND || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            music.next(k == KeyEvent.KEYCODE_MEDIA_REWIND || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? -1 : 1);
            if (!musicOn()) { ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("music", true).apply(); }
            applyMusic(); return true;
        }
        if (radio.getVisibility() == View.VISIBLE) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                music.next(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                if (!musicOn()) ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("music", true).apply();
                applyMusic(); renderDial(); return true;
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) { showRadio(false); return true; }
            return true;
        }
        if (detail.getVisibility() == View.VISIBLE) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) { showDetail(false); return true; }
            return true;
        }
        View f = root.findFocus();
        if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && f == musicLabel) { showRadio(true); return true; }
        if (!browsing) {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && f == musicLabel) { markets.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_UP && f == markets) { musicLabel.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) { setBrowsing(true); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT && f != markets && f != musicLabel) { musicLabel.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && (f == markets || f == musicLabel)) { hero.requestFocus(); return true; }
            if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && f == markets) { showDetail(true); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (k == KeyEvent.KEYCODE_BACK) return true; // Back never leaves the home screen; use the Fire TV Home tile
        } else {
            if (k == KeyEvent.KEYCODE_DPAD_UP && f == markets) { musicLabel.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && f == musicLabel) { markets.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_BACK) { setBrowsing(false); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_UP && f != null && f.getParent() == row) { markets.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && f == markets) { (lastTile != null ? lastTile : row.getChildAt(0)).requestFocus(); return true; }
            if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && f == markets) { showDetail(true); return true; }
        }
        return false;
    }

    /* ---------------- misc ---------------- */

    private int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics())); }

}
