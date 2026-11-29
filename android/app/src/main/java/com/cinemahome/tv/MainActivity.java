package com.cinemahome.tv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * Activity host: used from the app tile, on boot, and after a Home press once Fire OS allows the
 * app switch (the HomeWatch overlay covers the first seconds). Hosts the shared views from {@link Host}.
 */
public class MainActivity extends Activity {
    static final String EXTRA_HANDOFF = "handoff";
    private HomeController home;
    private FrameLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        container = Host.container(this);
        setContentView(container);
        hideSystemUi();
        home = Host.home(this);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) { return home.onKey(e) || super.dispatchKeyEvent(e); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); }

    @Override
    protected void onResume() {
        super.onResume();
        // A hand-off start that was queued before the user chose the Fire TV Home tile: stay out of the way.
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_HANDOFF, false)) {
            setIntent(new Intent());
            if (System.currentTimeMillis() < HomeWatch.pauseUntil) { android.util.Log.i("HomeWatch", "activity: parked, stepping back"); moveTaskToBack(true); return; }
        }
        home.onAmazonHome = () -> {
            HomeWatch.parkOnAmazonHome();
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(HomeWatch.AMAZON_HOME).addFlags(HomeController.LAUNCH_FLAGS);
            try { startActivity(i); } catch (Exception ignored) { }
        };
        boolean fromOverlay = HomeWatch.isShown();
        Host.moveTo(this, container);
        home.arrived();
        home.start();
        if (fromOverlay) {
            // The overlay keeps a still of the last frame until this window has drawn the live views.
            afterFirstDraw(container, HomeWatch::activityReady);
            container.postDelayed(HomeWatch::activityReady, 1000);
        }
        // An app the user opened from the overlay during Fire OS's post-Home lock is normally queued
        // right behind this activity's own start and appears by itself; if it has not after a second,
        // put it in front.
        container.postDelayed(() -> {
            Intent queued = resumed ? home.takeQueuedLaunch() : null;
            if (queued != null) { android.util.Log.i("HomeWatch", "activity: re-firing queued app launch"); try { startActivity(queued); } catch (Exception ignored) { } }
        }, 1000);
        resumed = true;
    }
    private boolean resumed = false;

    /** Window transitions are off (theme), but when one does run, the overlay must outlast it. */
    @Override public void onEnterAnimationComplete() { super.onEnterAnimationComplete(); if (resumed) container.postDelayed(HomeWatch::activityReady, 40); }

    /** The user is leaving by their own hand: the Home button (Vantage's own starts carry
     *  FLAG_ACTIVITY_NO_USER_ACTION, and the tile timestamp is a second guard). Hand the views to
     *  the overlay before Amazon's launcher can draw. */
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        boolean opened = home.justOpenedApp() || HomeController.launchPending();
        android.util.Log.i("HomeWatch", "activity: user leave, openedApp=" + opened);
        if (!opened) HomeWatch.homePressed();
    }

    /** The music stops with the activity unless the overlay has already taken the views over. */
    @Override protected void onPause() { resumed = false; home.stop(!Host.hostedBy(container)); super.onPause(); }

    private static void afterFirstDraw(View v, Runnable r) {
        final ViewTreeObserver.OnDrawListener[] l = new ViewTreeObserver.OnDrawListener[1];
        l[0] = () -> v.post(() -> {
            try { v.getViewTreeObserver().removeOnDrawListener(l[0]); } catch (Exception ignored) { }
            v.postDelayed(r, 40);
        });
        v.getViewTreeObserver().addOnDrawListener(l[0]);
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi(); }
}
