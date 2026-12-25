package com.moinul.vexlo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayDeque;
import java.util.Deque;

/** Small live download-speed sparkline (last ~60 samples). */
public final class SpeedGraphView extends View {
    private final Deque<Float> samples = new ArrayDeque<>(); // bytes/sec
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SpeedGraphView(Context ctx) {
        super(ctx);
        line.setColor(Color.rgb(45, 226, 196));
        line.setStrokeWidth(4f);
        line.setStyle(Paint.Style.STROKE);
        fill.setColor(Color.argb(48, 45, 226, 196));
        fill.setStyle(Paint.Style.FILL);
        grid.setColor(Color.argb(36, 255, 255, 255));
        grid.setStrokeWidth(1.5f);
    }

    public void addSample(float bytesPerSec) {
        samples.addLast(Math.max(0f, bytesPerSec));
        while (samples.size() > 60) samples.removeFirst();
        invalidate();
    }

    public void clear() { samples.clear(); invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        for (int i = 1; i <= 3; i++) {
            float y = h * i / 4f;
            canvas.drawLine(0, y, w, y, grid);
        }
        if (samples.size() < 2) return;
        float max = 1024f;
        for (float v : samples) max = Math.max(max, v);
        Path path = new Path();
        Path area = new Path();
        int i = 0;
        for (float v : samples) {
            float x = w * i / 59f;
            float y = h - (v / max) * (h - 8f) - 4f;
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, h); area.lineTo(x, y); }
            else { path.lineTo(x, y); area.lineTo(x, y); }
            i++;
        }
        area.lineTo(w * (samples.size() - 1) / 59f, h);
        area.close();
        canvas.drawPath(area, fill);
        canvas.drawPath(path, line);
    }
}
