package com.hyperfps;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * Soft colour blobs that drift on their own and lean towards your finger.
 * Radial gradients are soft by nature, so no blur is needed.
 * hero = false: full-screen background behind the glass UI (subtle).
 * hero = true : the rounded banner on the About page (stronger, with touch ripples).
 */
final class AuroraView extends View {
    private static final int N = 5;
    private static final int RIPPLES = 4;

    private final boolean hero;
    private final Paint[] paints = new Paint[N];
    private final RadialGradient[] shaders = new RadialGradient[N];
    private final Matrix m = new Matrix();
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();

    private final float[] cx = {0.18f, 0.82f, 0.52f, 0.14f, 0.86f};
    private final float[] cy = {0.12f, 0.22f, 0.50f, 0.84f, 0.78f};
    private final float[] amp = {0.12f, 0.15f, 0.20f, 0.14f, 0.11f};
    private final float[] spd = {0.23f, 0.31f, 0.19f, 0.27f, 0.35f};
    private final float[] rad = {0.62f, 0.55f, 0.70f, 0.58f, 0.52f};

    private float t;
    private long last;
    private float sx = 0.5f, sy = 0.5f;     // eased touch point (0..1)
    private float tx = 0.5f, ty = 0.5f;     // raw touch point
    private float pull, pullTarget;         // 0..1 how strongly blobs lean to the touch
    private final float[] rx = new float[RIPPLES];
    private final float[] ry = new float[RIPPLES];
    private final long[] rt = new long[RIPPLES];
    private int ripIdx;
    private final float cornerPx;

    AuroraView(Context c, boolean hero) {
        super(c);
        this.hero = hero;
        this.cornerPx = Ui.dp(c, 28);

        int[] cols = Ui.light
                ? new int[]{0xFF7FA6FF, 0xFFC9A6FF, 0xFF7FE3EE, 0xFFFFA6C8, 0xFF9DB8FF}
                : new int[]{0xFF3D6FF0, 0xFF9A5BFF, 0xFF19C6D8, 0xFFFF5B9A, 0xFF5B8CFF};
        int a = hero ? (Ui.light ? 0xA0 : 0xC8) : (Ui.light ? 0x66 : 0x70);
        for (int i = 0; i < N; i++) {
            int rgb = cols[i] & 0x00FFFFFF;
            int c0 = rgb | (a << 24);
            int c1 = rgb | ((a * 40 / 100) << 24);
            int c2 = rgb;
            shaders[i] = new RadialGradient(0f, 0f, 1f, new int[]{c0, c1, c2},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            paints[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
        }
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Ui.dp(c, 2));
        ringPaint.setColor(0xFFFFFFFF);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1f, Ui.dp(c, 1)));
        borderPaint.setColor(Ui.light ? 0xAAFFFFFF : 0x44FFFFFF);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (hero) {
            clip.reset();
            clip.addRoundRect(0, 0, w, h, cornerPx, cornerPx, Path.Direction.CW);
            basePaint.setShader(new LinearGradient(0, 0, w, h,
                    Ui.light ? 0xFFD6E4FF : 0xFF111A3C,
                    Ui.light ? 0xFFEAD9FF : 0xFF2A1458, Shader.TileMode.CLAMP));
        }
    }

    /** Called by the activity for every touch, so the background reacts anywhere on screen. */
    void feed(MotionEvent e) {
        if (hero) return;
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        float w = Math.max(1, getWidth());
        float h = Math.max(1, getHeight());
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            tx = (e.getRawX() - loc[0]) / w;
            ty = (e.getRawY() - loc[1]) / h;
            pullTarget = 1f;
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            pullTarget = 0f;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!hero) return false;
        float w = Math.max(1, getWidth());
        float h = Math.max(1, getHeight());
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            tx = e.getX() / w;
            ty = e.getY() / h;
            pullTarget = 1f;
            if (a == MotionEvent.ACTION_DOWN) {
                rx[ripIdx] = e.getX();
                ry[ripIdx] = e.getY();
                rt[ripIdx] = System.nanoTime();
                ripIdx = (ripIdx + 1) % RIPPLES;
            }
            invalidate();
            return true;
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            pullTarget = 0f;
            invalidate();
        }
        return a == MotionEvent.ACTION_UP;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        last = 0;
        invalidate();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            last = 0;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = System.nanoTime();
        float dt = last == 0 ? 0f : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        if (animate) t += dt;

        pull += (pullTarget - pull) * Math.min(1f, dt * 5f);
        sx += (tx - sx) * Math.min(1f, dt * 8f);
        sy += (ty - sy) * Math.min(1f, dt * 8f);

        int save = -1;
        if (hero) {
            save = canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(0, 0, w, h, basePaint);
        }

        float big = Math.max(w, h);
        float lean = hero ? 0.6f : 0.2f;
        for (int i = 0; i < N; i++) {
            float px = cx[i] + amp[i] * (float) Math.sin(t * spd[i] + i * 1.7f);
            float py = cy[i] + amp[i] * (float) Math.cos(t * spd[i] * 1.13f + i * 2.3f);
            float k = pull * lean * (0.6f + 0.1f * i);
            px += (sx - px) * k;
            py += (sy - py) * k;
            float r = rad[i] * big * (1f + 0.08f * (float) Math.sin(t * 0.7f + i)) * (1f + pull * 0.12f);
            if (hero) r *= 0.8f;
            m.setScale(r, r);
            m.postTranslate(px * w, py * h);
            shaders[i].setLocalMatrix(m);
            paints[i].setShader(shaders[i]);
            canvas.drawCircle(px * w, py * h, r, paints[i]);
        }

        if (hero) {
            for (int i = 0; i < RIPPLES; i++) {
                if (rt[i] == 0) continue;
                float age = (now - rt[i]) / 1.1e9f;
                if (age >= 1f) continue;
                ringPaint.setAlpha((int) ((1f - age) * 150));
                canvas.drawCircle(rx[i], ry[i], age * big * 0.45f, ringPaint);
            }
            canvas.restoreToCount(save);
            canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, cornerPx, cornerPx, borderPaint);
        }

        if (animate) {
            if (hero) postInvalidateOnAnimation();
            else postInvalidateDelayed(33);
        }
    }
}
