package com.cinemahome.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Radio dial. Stations come from config (free internet streams). The platform MediaPlayer decodes in
 * hardware; one stream at a time, nothing is preloaded. Volume is deliberately low.
 */
public final class Music {
    private static Music shared;
    /** One player for the whole process, so the overlay and the activity hand over without a restart. */
    public static synchronized Music get(Context ctx, List<Station> stations, float volume) {
        if (shared == null) shared = new Music(ctx.getApplicationContext(), stations, volume);
        return shared;
    }

    public static final class Station {
        public final String name, genre, url, id, logo;
        Station(String n, String g, String u, String l) { name = n; genre = g; url = u; logo = l == null ? "" : l; id = Stations.idOf(u); }
    }

    private final Context ctx;
    private final List<Station> stations = new ArrayList<>();
    private final float volume;
    private MediaPlayer mp;
    private int station = 0;
    private boolean on = false;
    private final AudioManager am;
    private final AudioManager.OnAudioFocusChangeListener focus = change -> {
        synchronized (this) {
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) release();   // another app is playing: go quiet
            else if (change == AudioManager.AUDIOFOCUS_GAIN && on && mp == null) play();
        }
    };

    public Music(Context ctx, List<Station> cfgStations, float volume) {
        this.ctx = ctx; this.volume = volume;
        this.am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        stations.addAll(cfgStations);
        station = Math.min(ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getInt("station", 0), Math.max(0, stations.size() - 1));
    }

    public static Station station(String name, String genre, String url, String logo) { return new Station(name, genre, url, logo); }
    public String id() { return stations.isEmpty() ? "" : stations.get(station).id; }
    public String name() { return stations.isEmpty() ? "" : stations.get(station).name; }
    public String url() { return stations.isEmpty() ? "" : stations.get(station).url; }
    public String genre() { return stations.isEmpty() ? "" : stations.get(station).genre; }
    public boolean isOn() { return on; }
    public List<Station> stations() { return stations; }
    public int index() { return station; }

    public synchronized void start() {
        android.util.Log.i("Music", "start on=" + on + " stations=" + stations.size() + " playing=" + (mp != null));
        if (stations.isEmpty()) return;
        if (on && mp != null) return;
        // Not playing although on: focus was lost to another app (no GAIN follows a permanent loss), so ask again.
        on = true;
        // Taking focus tells every other player (the Fire TV launcher's ad previews included) to stop.
        if (am != null && am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            // refused (happens briefly around wake); ask again shortly, but play meanwhile
            new Handler(Looper.getMainLooper()).postDelayed(() -> { synchronized (this) { if (on && am != null) am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN); } }, 3000);
        }
        play();
    }
    public synchronized void stop() { android.util.Log.i("Music", "stop"); on = false; release(); if (am != null) am.abandonAudioFocus(focus); }

    public synchronized void next(int dir) {
        if (stations.isEmpty()) return;
        station = Math.floorMod(station + dir, stations.size());
        ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putInt("station", station).apply();
        if (on) {
            boolean had = mp != null;
            play();
            if (!had && am != null) am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);   // focus was lost earlier
        }
    }

    private void release() { if (mp != null) { try { mp.stop(); } catch (Exception ignored) { } mp.release(); mp = null; } }

    private void play() {
        release();
        Station s = stations.get(station);
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setVolume(volume, volume);
            mp.setDataSource(s.url);
            mp.setOnCompletionListener(p -> { if (on) retryLater(); });
            mp.setOnErrorListener((p, what, extra) -> { if (on) retryLater(); return true; });
            mp.setOnPreparedListener(MediaPlayer::start);
            mp.prepareAsync();
        } catch (Exception e) { retryLater(); }
    }

    private void retryLater() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> { synchronized (this) { if (on) play(); } }, 10_000);
    }
}
