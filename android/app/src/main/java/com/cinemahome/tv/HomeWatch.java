package com.cinemahome.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.PixelFormat;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;

/**
 * Home-button workaround. Fire OS always sends Home to Amazon's launcher, and a normal app may not
 * switch activities for 5 s after Home. An accessibility service may, however, draw a full-screen
 * overlay instantly, so this service shows the home screen as an overlay the moment Amazon's launcher
 * comes to the front and hides it when any other app does. Back (or the Fire TV Home tile) hides it
 * for a minute so Amazon's screen can be used. Enabled with
 *   settings put secure enabled_accessibility_services com.cinemahome.tv/com.cinemahome.tv.HomeWatch ; settings put secure accessibility_enabled 1
 */
public class HomeWatch extends AccessibilityService {
    static final String AMAZON_HOME = "com.amazon.tv.launcher";
    static volatile long pauseUntil = 0;
    private static HomeWatch instance;

    /** MainActivity calls this when it is on screen: the overlay has done its job. */
    static void activityReady() { HomeWatch w = instance; if (w != null) w.hide(false, true); }

    private java.util.Set<String> triggers = new java.util.HashSet<>();
    private WindowManager wm;
    private FrameLayout overlay;
    private HomeController home;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        triggers = new java.util.HashSet<>(Config.load(this).triggers);
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) { info.packageNames = null; info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED; setServiceInfo(info); }
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        instance = this;
        handler.postDelayed(this::build, 500); // ready before the first Home press
    }

    private static final String HOME_CLASS = "com.amazon.tv.launcher.ui.HomeActivity_vNext";
    private boolean lastWasHome = false;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        String pkg = e.getPackageName() == null ? "" : e.getPackageName().toString();
        String cls = e.getClassName() == null ? "" : e.getClassName().toString();
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (pkg.equals(getPackageName()) || pkg.equals("android")) return;
        long now = System.currentTimeMillis();
        boolean isHome = triggers.contains(pkg) && (cls.equals(HOME_CLASS) || !pkg.equals(AMAZON_HOME));
        if (!triggers.contains(pkg)) { lastWasHome = false; pauseUntil = 0; hide(false, false); return; } // left Amazon's home for an app: parking over
        if (now < pauseUntil) {
            // Parked on Amazon's home at the user's request. Amazon's home screen announcing itself
            // again while it was already the front window is what a Home press looks like: resume.
            boolean homePress = isHome && lastWasHome && now - pauseStarted > 1500;
            lastWasHome = isHome;
            if (!homePress) return;
            pauseUntil = 0;
        }
        lastWasHome = isHome;
        if (isHome) show();
    }

    private static volatile long pauseStarted = 0;

    /** Called by the activity's Back / Fire TV Home tile: stay on Amazon's home until the next Home press. */
    static final long PARK_MS = 45_000;
    static void parkOnAmazonHome() { pauseUntil = System.currentTimeMillis() + PARK_MS; pauseStarted = System.currentTimeMillis(); HomeWatch w = instance; if (w != null) w.lastWasHome = true; }

    private boolean shown = false;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private int handoffTries = 0;
    private final Runnable handoff = new Runnable() {
        @Override public void run() {
            if (!shown || handoffTries++ >= 8) return;
            try {
                android.content.Intent i = new android.content.Intent(HomeWatch.this, MainActivity.class);
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            } catch (Exception ignored) { }
            handler.postDelayed(this, 2500);
        }
    };

    /** Built once per service lifetime; later presses only attach the same view, so they are instant. */
    private void build() {
        if (overlay != null) return;
        Context themed = new ContextThemeWrapper(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        overlay = new FrameLayout(themed) {
            @Override public boolean dispatchKeyEvent(KeyEvent ev) { return (home != null && home.onKey(ev)) || super.dispatchKeyEvent(ev); }
        };
        LayoutInflater.from(themed).inflate(R.layout.activity_home, overlay, true);
        home = new HomeController(themed, overlay);
        home.onAmazonHome = () -> hide(true, false);
    }

    private void show() {
        if (shown) return;
        build();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        try { wm.addView(overlay, lp); shown = true; home.resetToCentre(); home.start(); android.util.Log.i("HomeWatch", "overlay shown"); }
        catch (Exception ex) { shown = false; android.util.Log.w("HomeWatch", "overlay failed", ex); }
        // The activity start is deferred by the post-Home app-switch lock (~5 s); when it lands,
        // MainActivity.onResume dismisses the overlay and Amazon's launcher pauses underneath.
        // Retried a few times: on wake-from-sleep the first request is sometimes dropped.
        handoffTries = 0;
        handler.removeCallbacks(handoff);
        handler.post(handoff);
    }

    private void hide(boolean userAsked, boolean keepMusic) {
        if (userAsked) { pauseUntil = System.currentTimeMillis() + PARK_MS; pauseStarted = System.currentTimeMillis(); lastWasHome = true; }
        if (!shown) return;
        android.util.Log.i("HomeWatch", "overlay hide user=" + userAsked + " keepMusic=" + keepMusic);
        handler.removeCallbacks(handoff);
        try { home.stop(keepMusic); wm.removeView(overlay); } catch (Exception ignored) { }
        shown = false;
    }

    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent intent) { hide(false, false); if (home != null) home.destroy(); overlay = null; home = null; instance = null; return super.onUnbind(intent); }
}
