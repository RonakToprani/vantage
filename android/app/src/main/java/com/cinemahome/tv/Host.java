package com.cinemahome.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * The one home-screen view tree and its controller. The HomeWatch overlay and MainActivity take
 * turns hosting the same views, so a Home press (or the hand-off from the overlay to the activity)
 * changes nothing on screen: the apps row, focus, scroll position and open panels all stay as they
 * were. The host that gives the views up is left with a still of the last frame, so there is no
 * blank frame while the other host draws.
 */
final class Host {
    private static FrameLayout root;
    private static HomeController home;
    private static Bitmap still;

    static synchronized HomeController home(Context any) { ensure(any); return home; }

    private static void ensure(Context any) {
        if (root != null) return;
        Context themed = new ContextThemeWrapper(any.getApplicationContext(), android.R.style.Theme_Material_NoActionBar_Fullscreen);
        root = new FrameLayout(themed) {
            @Override public boolean dispatchKeyEvent(KeyEvent ev) { return (home != null && home.onKey(ev)) || super.dispatchKeyEvent(ev); }
        };
        LayoutInflater.from(themed).inflate(R.layout.activity_home, root, true);
        home = new HomeController(themed, root);
    }

    /** A container a host puts on screen: black, with a still of the last frame under the live views. */
    static FrameLayout container(Context ctx) {
        FrameLayout c = new FrameLayout(ctx);
        c.setBackgroundColor(0xFF000000);
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        c.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return c;
    }

    /** True when the live views are inside this container. */
    static boolean hostedBy(FrameLayout c) { return root != null && root.getParent() == c; }

    /** Move the live views into a container; whoever had them keeps a still of the current frame. */
    static void moveTo(Context any, FrameLayout to) {
        ensure(any);
        ViewParent p = root.getParent();
        if (p == to) return;
        View focused = root.findFocus();
        if (p instanceof FrameLayout) {
            FrameLayout from = (FrameLayout) p;
            Bitmap s = snapshot();
            if (s != null && from.getChildCount() > 0 && from.getChildAt(0) instanceof ImageView) ((ImageView) from.getChildAt(0)).setImageBitmap(s);
            from.removeView(root);
        } else if (p instanceof ViewGroup) ((ViewGroup) p).removeView(root);
        to.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (focused != null) focused.requestFocus();
    }

    /** The screen as it looks now, drawn into one reused buffer. */
    private static Bitmap snapshot() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return null;
        try {
            if (still == null || still.getWidth() != w || still.getHeight() != h) still = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(still));
            return still;
        } catch (Throwable t) { return null; }
    }

    private Host() { }
}
