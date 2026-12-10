package com.hyperfps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/** Line graph of one session: FPS (filled line) and temperature (dashed line). Touch to read a value. */
final class GraphView extends View {
    private float[] fps = new float[0];
    private float[] temp = new float[0];
    private int seconds;
    private float touchX = -1f;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint area = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path fillPath = new Path();
    private final Path tpath = new Path();

    GraphView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.2f * d);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        tline.setStyle(Paint.Style.STROKE);
        tline.setStrokeWidth(1.6f * d);
        tline.setPathEffect(new DashPathEffect(new float[]{6f * d, 5f * d}, 0f));
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Math.max(1f, d * 0.8f));
        txt.setTextSize(10.5f * d);
        cursor.setStrokeWidth(Math.max(1f, d));
    }

    void setData(float[] fps, float[] temp, int seconds) {
        this.fps = fps == null ? new float[0] : fps;
        this.temp = temp == null ? new float[0] : temp;
        this.seconds = seconds;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            touchX = e.getX();
            invalidate();
            return true;
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            touchX = -1f;
            invalidate();
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        float left = 30f * d;
        float right = 8f * d;
        float top = 18f * d;
        float bottom = 18f * d;
        float pw = w - left - right;
        float ph = h - top - bottom;
        if (pw <= 0 || ph <= 0) return;

        grid.setColor(Ui.light ? 0x22000000 : 0x26FFFFFF);
        txt.setColor(Ui.SUB);

        if (fps.length < 2) {
            txt.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Not enough data", w / 2f, h / 2f, txt);
            return;
        }

        float max = 60f;
        for (float v : fps) max = Math.max(max, v);
        float yMax = (float) Math.ceil(max / 30f) * 30f;

        // grid and left labels
        txt.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= 3; i++) {
            float y = top + ph * i / 3f;
            canvas.drawLine(left, y, left + pw, y, grid);
            canvas.drawText(String.valueOf(Math.round(yMax * (3 - i) / 3f)), left - 5f * d, y + 4f * d, txt);
        }

        int n = fps.length;
        path.reset();
        fillPath.reset();
        for (int i = 0; i < n; i++) {
            float x = left + pw * i / (n - 1f);
            float y = top + ph * (1f - Math.min(1f, fps[i] / yMax));
            if (i == 0) {
                path.moveTo(x, y);
                fillPath.moveTo(x, top + ph);
                fillPath.lineTo(x, y);
            } else {
                path.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }
        fillPath.lineTo(left + pw, top + ph);
        fillPath.close();
        area.setShader(new LinearGradient(0, top, 0, top + ph,
                (Ui.ACCENT & 0x00FFFFFF) | 0x66000000, (Ui.ACCENT & 0x00FFFFFF), Shader.TileMode.CLAMP));
        canvas.drawPath(fillPath, area);
        line.setColor(Ui.ACCENT);
        canvas.drawPath(path, line);

        // temperature (own scale)
        if (temp.length == n && n >= 2) {
            float tmin = Float.MAX_VALUE;
            float tmax = -Float.MAX_VALUE;
            for (float v : temp) {
                if (v <= 0f) continue;
                tmin = Math.min(tmin, v);
                tmax = Math.max(tmax, v);
            }
            if (tmax > tmin || tmax > 0f) {
                float lo = tmin - 1f;
                float span = Math.max(4f, tmax + 1f - lo);
                tpath.reset();
                boolean started = false;
                for (int i = 0; i < n; i++) {
                    if (temp[i] <= 0f) continue;
                    float x = left + pw * i / (n - 1f);
                    float y = top + ph * (1f - (temp[i] - lo) / span);
                    if (!started) {
                        tpath.moveTo(x, y);
                        started = true;
                    } else {
                        tpath.lineTo(x, y);
                    }
                }
                tline.setColor(Ui.WARN);
                canvas.drawPath(tpath, tline);
            }
        }

        // legend + time axis
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setColor(Ui.ACCENT);
        canvas.drawText("FPS", left, top - 5f * d, txt);
        txt.setColor(Ui.WARN);
        canvas.drawText("Temp", left + 34f * d, top - 5f * d, txt);
        txt.setColor(Ui.SUB);
        canvas.drawText("0s", left, h - 3f * d, txt);
        txt.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(formatTime(seconds), left + pw, h - 3f * d, txt);

        // scrub
        if (touchX >= 0f) {
            float x = Math.max(left, Math.min(left + pw, touchX));
            int idx = Math.round((x - left) / pw * (n - 1f));
            idx = Math.max(0, Math.min(n - 1, idx));
            cursor.setColor(Ui.TEXT);
            cursor.setAlpha(120);
            canvas.drawLine(x, top, x, top + ph, cursor);
            int sec = Math.round(seconds * idx / (n - 1f));
            String s = String.format(Locale.US, "%s  %d FPS", formatTime(sec), Math.round(fps[idx]));
            if (temp.length == n && temp[idx] > 0f) s += String.format(Locale.US, "  %.1f°", temp[idx]);
            txt.setColor(Ui.TEXT);
            txt.setTextAlign(x > left + pw / 2f ? Paint.Align.RIGHT : Paint.Align.LEFT);
            canvas.drawText(s, x + (x > left + pw / 2f ? -6f : 6f) * d, top + 12f * d, txt);
        }
    }

    static String formatTime(int sec) {
        if (sec < 60) return sec + "s";
        return String.format(Locale.US, "%dm %02ds", sec / 60, sec % 60);
    }
}
