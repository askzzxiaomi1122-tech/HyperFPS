package com.hyperfps;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Floating glass tab bar with a "liquid lens" on the selected tab.
 * The lens magnifies the icon and label under it, stretches while it moves, grows while you
 * hold it, and can be dragged to another tab. It magnifies the bar's own content (a second,
 * accent coloured copy), it does not refract whatever is behind the bar.
 */
final class LensNav extends FrameLayout {
    interface Listener {
        void onSelect(int idx);
    }

    private final int n;
    private final LinearLayout base;
    private final LinearLayout copy;
    private final ImageView[] baseIc;
    private final TextView[] baseTx;
    private final Drawable bar;
    private final boolean flat;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spec = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF lens = new RectF();
    private final Path lensPath = new Path();

    private final int padSide;
    private final int barInset;
    private final int slop;

    private int selected;
    private int targetIdx = -1;
    private float lensX;
    private boolean placed;
    private float grow;
    private float stretch;
    private float downX;
    private float dragOffset;
    private boolean dragging;
    private ValueAnimator moveAnim;
    private ValueAnimator growAnim;
    private Listener listener;

    LensNav(Context c, int[] icons, String[] labels) {
        super(c);
        n = icons.length;
        flat = !Ui.glassOn;
        padSide = Ui.dp(c, 6);
        barInset = flat ? 0 : Ui.dp(c, 8);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        setClipChildren(false);

        bar = flat ? Ui.round(c, Ui.CARD, 0)
                : new GlassDrawable(c, 34, Ui.light ? 0xE6FFFFFF : 0xB0141A2A,
                        Ui.light ? 0xB3FFFFFF : 0x88101524, Ui.light);

        base = new LinearLayout(c);
        copy = new LinearLayout(c);
        baseIc = new ImageView[n];
        baseTx = new TextView[n];
        for (LinearLayout row : new LinearLayout[]{base, copy}) {
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(padSide, 0, padSide, 0);
        }
        for (int i = 0; i < n; i++) {
            baseIc[i] = new ImageView(c);
            baseTx[i] = Ui.text(c, labels[i], 11, Ui.SUB, true);
            base.addView(item(c, baseIc[i], baseTx[i], icons[i]),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            ImageView ci = new ImageView(c);
            TextView ct = Ui.text(c, labels[i], 11, Ui.ACCENT, true);
            ci.setColorFilter(Ui.ACCENT);
            copy.addView(item(c, ci, ct, icons[i]),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        addView(base, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(copy, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        copy.setVisibility(INVISIBLE);   // only drawn inside the lens, by hand

        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Ui.dp(c, 2) * 0.8f);
        rim2.setStyle(Paint.Style.STROKE);
        rim2.setStrokeWidth(Math.max(1f, Ui.dp(c, 1)));
        paintColors();
    }

    private LinearLayout item(Context c, ImageView ic, TextView tx, int res) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        ic.setImageResource(res);
        l.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)));
        tx.setGravity(Gravity.CENTER);
        tx.setSingleLine(true);
        tx.setPadding(0, Ui.dp(c, 2), 0, 0);
        l.addView(tx);
        return l;
    }

    void setListener(Listener l) {
        listener = l;
    }

    private void paintColors() {
        for (int i = 0; i < n; i++) {
            int col = i == selected ? Ui.ACCENT : Ui.SUB;
            baseIc[i].setColorFilter(col);
            baseTx[i].setTextColor(col);
        }
    }

    private float itemW() {
        return Math.max(1f, (getWidth() - 2f * padSide) / n);
    }

    private float lensW() {
        return itemW() - Ui.dp(getContext(), 4);
    }

    private float targetX(int idx) {
        return padSide + idx * itemW() + (itemW() - lensW()) / 2f;
    }

    /** Moves the lens to a tab. Call it whenever the shown tab changes. */
    void setSelected(int idx, boolean animate) {
        selected = idx;
        paintColors();
        if (getWidth() == 0) {
            placed = false;
            targetIdx = idx;
            return;
        }
        if (idx == targetIdx && placed && !dragging) return;
        targetIdx = idx;
        float to = targetX(idx);
        if (!animate || !placed) {
            if (moveAnim != null) moveAnim.cancel();
            lensX = to;
            placed = true;
            invalidate();
            return;
        }
        animateTo(to);
    }

    private void animateTo(float to) {
        if (moveAnim != null) moveAnim.cancel();
        final float from = lensX;
        moveAnim = ValueAnimator.ofFloat(0f, 1f);
        moveAnim.setDuration(420);
        moveAnim.setInterpolator(new OvershootInterpolator(1.15f));
        final float unit = Ui.dp(getContext(), 36);
        moveAnim.addUpdateListener(a -> {
            float nx = from + (to - from) * (float) a.getAnimatedValue();
            stretch = Math.min(0.3f, Math.abs(nx - lensX) / unit * 1.6f);
            lensX = nx;
            invalidate();
        });
        moveAnim.start();
    }

    private void animateGrow(float to) {
        if (growAnim != null) growAnim.cancel();
        growAnim = ValueAnimator.ofFloat(grow, to);
        growAnim.setDuration(240);
        growAnim.setInterpolator(new DecelerateInterpolator());
        growAnim.addUpdateListener(a -> {
            grow = (float) a.getAnimatedValue();
            invalidate();
        });
        growAnim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        bar.setBounds(0, barInset, w, h - barInset);
        if (!placed && targetIdx >= 0) {
            lensX = targetX(targetIdx);
            placed = true;
        } else if (placed && !dragging && targetIdx >= 0) {
            lensX = targetX(targetIdx);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return true;
    }

    @Override
    @SuppressWarnings("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        float lw = lensW();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                dragging = false;
                dragOffset = e.getX() - (lensX + lw / 2f);
                if (!flat) animateGrow(1f);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!flat && !dragging && Math.abs(e.getX() - downX) > slop) {
                    dragging = true;
                    if (moveAnim != null) moveAnim.cancel();
                    dragOffset = 0f;
                }
                if (dragging) {
                    float nx = e.getX() - lw / 2f;
                    nx = Math.max(padSide, Math.min(getWidth() - padSide - lw, nx));
                    stretch = Math.min(0.3f, Math.abs(nx - lensX) / Ui.dp(getContext(), 18) * 0.6f);
                    lensX = nx;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!flat) animateGrow(0f);
                int idx;
                if (dragging) {
                    idx = Math.round((lensX - padSide) / itemW());
                } else {
                    idx = (int) ((e.getX() - padSide) / itemW());
                }
                idx = Math.max(0, Math.min(n - 1, idx));
                boolean wasDragging = dragging;
                dragging = false;
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    setSelected(selected, true);
                    return true;
                }
                if (wasDragging) {
                    targetIdx = -1;     // force the lens to settle even if the tab did not change
                }
                setSelected(idx, true);
                if (listener != null) listener.onSelect(idx);
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        bar.draw(canvas);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (flat || !placed || getWidth() == 0) return;
        drawLens(canvas);
    }

    private void drawLens(Canvas canvas) {
        float h0 = getHeight() - Ui.dp(getContext(), 4);
        float w0 = lensW();
        float cx = lensX + w0 / 2f;
        float cy = getHeight() / 2f;

        float w = w0 * (1f + stretch + 0.08f * grow);
        float h = h0 * (1f - stretch * 0.45f + 0.04f * grow);
        lens.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        float r = h / 2f;
        lensPath.reset();
        lensPath.addRoundRect(lens, r, r, Path.Direction.CW);

        // glass body
        fill.setShader(new LinearGradient(0, lens.top, 0, lens.bottom,
                Ui.light ? 0x66FFFFFF : 0x38FFFFFF, Ui.light ? 0x22FFFFFF : 0x10FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawPath(lensPath, fill);

        // magnified copy of the bar content, only inside the lens
        int save = canvas.save();
        canvas.clipPath(lensPath);
        float mag = 1.2f + 0.22f * grow;
        canvas.scale(mag, mag, cx, cy);
        copy.draw(canvas);
        canvas.restoreToCount(save);

        // top highlight
        spec.setShader(new LinearGradient(0, lens.top, 0, lens.top + h * 0.5f,
                0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawPath(lensPath, spec);

        // rim with a faint colour fringe, like light bending at the edge
        rim.setShader(new SweepGradient(cx, cy,
                new int[]{0xDDFFFFFF, 0x8078E6FF, 0x30FFFFFF, 0x80FF9AE6, 0xDDFFFFFF},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}));
        canvas.drawPath(lensPath, rim);

        RectF in = new RectF(lens);
        float inset = Ui.dp(getContext(), 2);
        in.inset(inset, inset);
        Path inner = new Path();
        inner.addRoundRect(in, Math.max(1f, r - inset), Math.max(1f, r - inset), Path.Direction.CW);
        rim2.setColor(Ui.light ? 0x223B4A78 : 0x22FFFFFF);
        canvas.drawPath(inner, rim2);
    }
}
