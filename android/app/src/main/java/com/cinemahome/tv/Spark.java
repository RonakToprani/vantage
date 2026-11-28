package com.cinemahome.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** A tiny sparkline. Draws once per data change; no animation. */
public class Spark extends View {
    private double[] v = new double[0];
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public Spark(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(3f); line.setStrokeCap(Paint.Cap.ROUND); line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(0xCCF3F5F7); dot.setColor(0xFFF3F5F7);
    }

    public void set(double[] values) { v = values == null ? new double[0] : values; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        if (v.length < 2) return;
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (double d : v) { if (d < min) min = d; if (d > max) max = d; }
        if (max - min < 1e-9) max = min + 1;
        float w = getWidth() - 8, h = getHeight() - 8;
        path.reset();
        for (int i = 0; i < v.length; i++) {
            float x = 4 + w * i / (v.length - 1), y = 4 + h - (float) ((v[i] - min) / (max - min)) * h;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, line);
        float lx = 4 + w, ly = 4 + h - (float) ((v[v.length - 1] - min) / (max - min)) * h;
        c.drawCircle(lx, ly, 4.5f, dot);
    }
}
