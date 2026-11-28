package com.cinemahome.tv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/** Activity host: used from the app tile, on boot, and when the overlay service is not enabled. */
public class MainActivity extends Activity {
    private HomeController home;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);
        hideSystemUi();
        home = new HomeController(this, findViewById(android.R.id.content));
        home.onAmazonHome = () -> {
            HomeWatch.pauseUntil = System.currentTimeMillis() + 60_000;
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(HomeWatch.AMAZON_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Exception ignored) { }
        };
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) { return home.onKey(e) || super.dispatchKeyEvent(e); }
    @Override protected void onResume() { super.onResume(); home.resetToCentre(); HomeWatch.activityReady(); home.start(); }
    @Override protected void onPause() { home.stop(); super.onPause(); }
    @Override protected void onDestroy() { home.destroy(); super.onDestroy(); }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi(); }
}
