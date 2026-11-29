package com.cinemahome.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.PowerManager;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;

/**
 * Home-button workaround. Fire OS always sends Home to Amazon's launcher, and a normal app may not
 * switch activities for 5 s after Home. An accessibility service may, however, draw a full-screen
 * overlay instantly, so this service shows the home screen as an overlay the moment Amazon's launcher
 * comes to the front (or, when Home is pressed inside Vantage itself, before the launcher has even
 * drawn) and hides it when any other app does. A few seconds later MainActivity takes over
 * underneath so Amazon's launcher is paused rather than left running behind the overlay; both hosts
 * share the photo, weather and quotes, so the swap is invisible. The Fire TV Home tile parks on
 * Amazon's screen for 45 s. Enabled with
 *   settings put secure enabled_accessibility_services com.cinemahome.tv/com.cinemahome.tv.HomeWatch ; settings put secure accessibility_enabled 1
 */
public class HomeWatch extends AccessibilityService {
    private static final String TAG = "HomeWatch";
    static final String AMAZON_HOME = "com.amazon.tv.launcher";
    private static final String HOME_CLASS = "com.amazon.tv.launcher.ui.HomeActivity_vNext";
    static final long PARK_MS = 45_000;
    /** Fire OS queues the activity start until its post-Home lock lifts and then runs it, so one
     *  request is enough; the late retries only cover a request dropped around a wake. */
    private static final long[] HANDOFF_AT = {0, 8_000, 16_000};
    static volatile long pauseUntil = 0;
    private static volatile long pauseStarted = 0;
    private static HomeWatch instance;

    private java.util.Set<String> triggers = new java.util.HashSet<>();
    private WindowManager wm;
    private FrameLayout overlay;
    private HomeController home;
    private boolean shown = false, screenOn = true, lastWasHome = false, awaitingLauncher = false;
    private String frontPkg = "";   // package of the last window that came to the front (ours included)
    private int handoffTries = 0;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    private static long now() { return System.currentTimeMillis(); }

    /** MainActivity calls this when it is on screen: the overlay has done its job. */
    static void activityReady() { HomeWatch w = instance; if (w != null) w.hide(false, true); }

    /** True while the overlay is on screen (MainActivity then hands the music over instead of stopping it). */
    static boolean isShown() { HomeWatch w = instance; return w != null && w.shown; }

    /** Called by the Fire TV Home tile: stay on Amazon's home until the next Home press. */
    static void parkOnAmazonHome() { pauseUntil = now() + PARK_MS; pauseStarted = now(); HomeWatch w = instance; if (w != null) w.lastWasHome = true; }

    /**
     * MainActivity calls this the moment the user presses Home (onUserLeaveHint), before Amazon's
     * launcher has drawn: the overlay goes up at once, so Amazon's screen is never seen. Taken back
     * after 3 s if the launcher never announces itself (the leave was something else).
     */
    static void homePressed() {
        HomeWatch w = instance;
        if (w == null) return;
        pauseUntil = 0;   // Home from inside Vantage is unambiguous, parked or not
        Runnable r = () -> {
            w.awaitingLauncher = true; w.lastWasHome = true;
            w.show();
            w.handler.removeCallbacks(w.unconfirmed);
            w.handler.postDelayed(w.unconfirmed, 3000);
        };
        // Synchronous when called from the UI thread, so the overlay is already up when the
        // activity's onPause runs and the music is handed over instead of stopped.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) r.run(); else w.handler.post(r);
    }
    private final Runnable unconfirmed = () -> { if (awaitingLauncher) { awaitingLauncher = false; Log.i(TAG, "launcher never came: hide"); hide(false, false); } };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        triggers = new java.util.HashSet<>(Config.load(this).triggers);
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) { info.packageNames = null; info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED; setServiceInfo(info); }
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        screenOn = pm == null || pm.isInteractive();
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_SCREEN_OFF);
        try { registerReceiver(power, f); } catch (Exception ignored) { }
        instance = this;
        String v = "?"; try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        Log.i(TAG, "connected, Vantage " + v + " screenOn=" + screenOn);
        handler.postDelayed(this::build, 500); // ready before the first Home press
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        String pkg = e.getPackageName() == null ? "" : e.getPackageName().toString();
        String cls = e.getClassName() == null ? "" : e.getClassName().toString();
        if (pkg.equals("android")) return;
        frontPkg = pkg;
        if (pkg.equals(getPackageName())) return;
        long now = now();
        boolean parked = now < pauseUntil;
        Log.i(TAG, "win " + pkg + " " + cls + " shown=" + shown + " parked=" + parked + " screenOn=" + screenOn);
        if (!triggers.contains(pkg)) { lastWasHome = false; pauseUntil = 0; HomeController.appAppeared(); hide(false, false); return; } // left Amazon's home for an app: parking over
        boolean isHome = cls.equals(HOME_CLASS) || !pkg.equals(AMAZON_HOME);
        if (parked) {
            // Parked on Amazon's home at the user's request. Amazon's home screen announcing itself
            // again while it was already the front window is what a Home press looks like: resume.
            boolean homePress = isHome && lastWasHome && now - pauseStarted > 1500;
            lastWasHome = isHome;
            if (!homePress) return;
            pauseUntil = 0;
        }
        lastWasHome = isHome;
        if (isHome) { awaitingLauncher = false; handler.removeCallbacks(unconfirmed); show(); }
    }

    /* ---------------- sleep / wake ---------------- */

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            screenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
            Log.i(TAG, "screen " + (screenOn ? "on" : "off") + " shown=" + shown);
            if (!screenOn) { handler.removeCallbacks(handoff); if (shown && home != null) home.stop(false); return; }
            // Awake again. If the overlay stayed up through the sleep, bring it back to life and
            // retry the hand-off (attempts made while asleep were dropped); otherwise look at what is in
            // front: Fire OS often wakes onto Amazon's home without announcing it.
            if (shown) { home.start(); armHandoff(); }
            else { handler.removeCallbacks(checkFront); handler.postDelayed(checkFront, 1500); }
        }
    };

    /** Fire OS reports no window list to accessibility services here, so the front app is the last
     *  one that announced a window; after a wake that is usually Amazon's home or Vantage itself. */
    private final Runnable checkFront = () -> {
        if (shown || !screenOn || now() < pauseUntil) return;
        Log.i(TAG, "front after wake: " + frontPkg);
        if (triggers.contains(frontPkg)) { lastWasHome = true; show(); }
    };

    /* ---------------- overlay ---------------- */

    private final Runnable handoff = new Runnable() {
        @Override public void run() {
            if (!shown || !screenOn || handoffTries >= HANDOFF_AT.length) return;
            try {
                Intent i = new Intent(HomeWatch.this, MainActivity.class).putExtra(MainActivity.EXTRA_HANDOFF, true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            } catch (Exception ex) { Log.w(TAG, "handoff", ex); }
            handoffTries++;
            if (handoffTries < HANDOFF_AT.length) handler.postDelayed(this, HANDOFF_AT[handoffTries] - HANDOFF_AT[handoffTries - 1]);
        }
    };

    /** The activity start waits out Fire OS's ~5 s post-Home lock (every further Home press restarts
     *  that clock); when it lands, MainActivity takes the views over and dismisses the overlay. */
    private void armHandoff() { handoffTries = 0; handler.removeCallbacks(handoff); handler.post(handoff); }

    /** Built once per service lifetime; the shared views move in whenever the overlay is shown. */
    private void build() {
        if (overlay != null) return;
        overlay = Host.container(this);
        home = Host.home(this);
    }

    private void show() {
        build();
        if (!shown) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
            lp.gravity = Gravity.TOP | Gravity.START;
            try { wm.addView(overlay, lp); shown = true; Log.i(TAG, "overlay shown screenOn=" + screenOn); }
            catch (Exception ex) { shown = false; Log.w(TAG, "overlay failed", ex); return; }
            Host.moveTo(this, overlay);
            home.onAmazonHome = () -> hide(true, false);
            home.arrived();
            // Asleep: the overlay waits silently; the wake handler starts music and the hand-off.
            if (screenOn) { home.start(); armHandoff(); }
        }
    }

    private void hide(boolean userAsked, boolean keepMusic) {
        if (userAsked) { pauseUntil = now() + PARK_MS; pauseStarted = now(); lastWasHome = true; }
        awaitingLauncher = false; handler.removeCallbacks(unconfirmed);
        if (!shown) return;
        Log.i(TAG, "overlay hide user=" + userAsked + " keepMusic=" + keepMusic);
        handler.removeCallbacks(handoff);
        try { home.stop(keepMusic); } catch (Exception ignored) { }
        try { wm.removeView(overlay); } catch (Exception ignored) { }
        shown = false;
    }

    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(Intent intent) {
        hide(false, false);
        try { unregisterReceiver(power); } catch (Exception ignored) { }
        handler.removeCallbacksAndMessages(null);
        overlay = null; home = null; instance = null;
        return super.onUnbind(intent);
    }
}
