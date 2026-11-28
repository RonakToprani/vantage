package com.cinemahome.tv;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The screensaver: photos (or the dusk scene) with a large clock. Photos cross-fade through two
 * ImageViews with a single alpha animation; nothing else moves. Any key ends it (Android handles that).
 */
public class HomeDreamService extends DreamService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private ImageView a, b;
    private TextView sub;
    private Config cfg;
    private int index = 0;
    private boolean showingA = true;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        setContentView(R.layout.dream);
        cfg = Config.load(this);
        a = findViewById(R.id.photoA);
        b = findViewById(R.id.photoB);
        sub = findViewById(R.id.sub);
        ((TextView) findViewById(R.id.ampm)).setText(java.util.Calendar.getInstance().get(java.util.Calendar.AM_PM) == java.util.Calendar.AM ? "AM" : "PM");
        io.execute(this::firstFrame);
        io.execute(this::weatherLine);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        main.postDelayed(this::next, cfg.saverIntervalSec * 1000L);
    }

    @Override
    public void onDreamingStopped() {
        main.removeCallbacksAndMessages(null);
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        main.removeCallbacksAndMessages(null);
        io.shutdownNow();
        super.onDetachedFromWindow();
    }

    private Bitmap load(int i) {
        List<Photos.Photo> photos = Photos.list(this);
        Bitmap bm = photos.isEmpty() ? null : Scene.loadPhoto(photos.get(Math.floorMod(i, photos.size())).file);
        return bm != null ? bm : Scene.dusk(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY));
    }

    private void firstFrame() {
        final Bitmap bm = load(index);
        main.post(() -> { a.setImageBitmap(bm); a.setAlpha(1f); b.setAlpha(0f); });
    }

    private void next() {
        index++;
        io.execute(() -> {
            final Bitmap bm = load(index);
            main.post(() -> {
                final ImageView in = showingA ? b : a, out = showingA ? a : b;
                in.setImageBitmap(bm);
                in.animate().alpha(1f).setDuration(1400).withEndAction(() -> { out.setAlpha(0f); out.setImageDrawable(null); }).start();
                showingA = !showingA;
            });
        });
        main.postDelayed(this::next, cfg.saverIntervalSec * 1000L);
    }

    private void weatherLine() {
        try {
            Data.Weather w = Data.weather(cfg.lat, cfg.lon);
            final String s = w.text + "  " + w.temp + "°     Low " + w.low + "°";
            main.post(() -> sub.setText(s));
        } catch (Exception ignored) { }
    }
}
