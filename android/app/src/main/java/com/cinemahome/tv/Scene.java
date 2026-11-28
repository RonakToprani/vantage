package com.cinemahome.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Backgrounds. Photos come from the app's Pictures folder on the TV
 * (/sdcard/Android/data/com.cinemahome.tv/files/Pictures, fill it with `adb push`). With no photos,
 * a dusk scene is drawn once. Either way the result is one bitmap; nothing is redrawn per frame.
 */
public final class Scene {
    public static final int W = 1920, H = 1080;

    public static File photoDir(Context ctx) {
        File d = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
        if (d != null && !d.exists()) d.mkdirs();
        return d;
    }

    public static List<File> photos(Context ctx) {
        List<File> out = new ArrayList<>();
        File d = photoDir(ctx);
        File[] fs = d == null ? null : d.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs);
        for (File f : fs) {
            String n = f.getName().toLowerCase();
            if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp"))) out.add(f);
        }
        return out;
    }

    /** Decode a photo scaled to roughly the screen, centre-cropped to 16:9. */
    public static Bitmap loadPhoto(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true; BitmapFactory.decodeFile(f.getPath(), o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= W && o.outHeight / (sample * 2) >= H) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample; d.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap src = BitmapFactory.decodeFile(f.getPath(), d);
        if (src == null) return null;
        float s = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Matrix m = new Matrix();
        m.postScale(s, s);
        m.postTranslate((W - src.getWidth() * s) / 2f, (H - src.getHeight() * s) / 2f);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        c.drawBitmap(src, m, p);
        src.recycle();
        return out;
    }

    // sky palettes: night, dawn, day, evening  (6 gradient stops, glow colour, star count)
    private static final int[][] SKY = {
        {0xFF02040A, 0xFF060B14, 0xFF0B1420, 0xFF121C28, 0xFF0B1119, 0xFF04060A},
        {0xFF0B1220, 0xFF1A2B45, 0xFF4D6A8A, 0xFFC98A7A, 0xFF6E5A62, 0xFF0E131B},
        {0xFF3A5368, 0xFF5F7E96, 0xFF8AA3B5, 0xFFB9C7D1, 0xFF6C7F8C, 0xFF22303A},
        {0xFF05080D, 0xFF0D1620, 0xFF1C2B38, 0xFF3A4A55, 0xFF1A2430, 0xFF070A0E},
    };
    private static final int[] GLOW = {0x38809AC0, 0x80F2B88A, 0x50FFFFFF, 0x6BD69660};
    private static final int[] STARS = {260, 80, 0, 160};

    static int palette(int hour) { return hour < 6 || hour >= 21 ? 0 : hour < 9 ? 1 : hour < 17 ? 2 : 3; }

    /** The built-in scene for this hour: sky, glow, stars, four ridges with haze, grain. Drawn once. */
    public static Bitmap dusk(int hour) {
        int k = palette(hour);
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random rnd = new Random(7);

        p.setShader(new LinearGradient(0, 0, 0, H, SKY[k], new float[]{0f, .45f, .72f, .80f, .86f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);

        int gl = GLOW[k];
        p.setShader(new RadialGradient(W * .62f, H * .80f, 900,
            new int[]{gl, (gl & 0x00FFFFFF) | ((gl >>> 24) / 3 << 24), 0x00000000}, new float[]{0f, .35f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);

        for (int i = 0; i < STARS[k]; i++) {
            float x = rnd.nextFloat() * W, y = rnd.nextFloat() * H * .55f, r = rnd.nextFloat() * 1.1f + .2f;
            p.setColor(Color.argb((int) (38 + rnd.nextFloat() * 128), 255, 255, 255));
            c.drawCircle(x, y, r, p);
        }

        float[][] ridges = { {.80f, 60, .0016f}, {.83f, 80, .0022f}, {.87f, 95, .0031f}, {.92f, 110, .0041f} };
        int[] cols = {0xFF2A3946, 0xFF1F2C37, 0xFF141D26, 0xFF0B1117};
        for (int i = 0; i < ridges.length; i++) {
            float base = ridges[i][0], amp = ridges[i][1], f = ridges[i][2], o = i * 13.7f;
            Path path = new Path(); path.moveTo(0, H);
            for (int x = 0; x <= W; x += 6) {
                double n = Math.sin(x * f + o) * .6 + Math.sin(x * f * 2.3 + o * 1.7) * .3 + Math.sin(x * f * 5.1 + o * .4) * .1;
                path.lineTo(x, (float) (H * base + n * amp - i * 10));
            }
            path.lineTo(W, H); path.close();
            p.setColor(cols[i]); c.drawPath(path, p);
            p.setShader(new LinearGradient(0, H * base - 30, 0, H * base + 70,
                new int[]{0x00788CA0, 0x1F788CA0, 0x00788CA0}, new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, H * base - 60, W, H * base + 100, p);
            p.setShader(null);
        }

        p.setShader(new LinearGradient(0, H * .6f, 0, H, 0x00000000, 0xC7000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(new RadialGradient(W / 2f, H / 2f, H * 1.05f, new int[]{0x00000000, 0x00000000, 0x8C000000},
            new float[]{0f, .33f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);

        // film grain
        int[] px = new int[W * H];
        b.getPixels(px, 0, W, 0, 0, W, H);
        for (int i = 0; i < px.length; i++) {
            int n = rnd.nextInt(15) - 7, v = px[i];
            int r = clamp(((v >> 16) & 255) + n), g = clamp(((v >> 8) & 255) + n), bl = clamp((v & 255) + n);
            px[i] = 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
        b.setPixels(px, 0, W, 0, 0, W, H);
        return b;
    }

    private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }
    private Scene() { }
}
