package com.hyperfps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * A "glass" panel: translucent gradient fill, a soft specular sheen on the upper half and a
 * thin edge light that fades from the top-left to the bottom-right corner.
 * It is not a real backdrop blur, the animated aurora behind it is what shows through.
 */
final class GlassDrawable extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float radius;
    private final float strokePx;
    private final int fillTop;
    private final int fillBottom;
    private final boolean lightStyle;
    private float rad;
    private boolean dirty = true;
    private int alpha = 255;

    /**
     * @param radiusDp   corner radius, clamped to half of the smaller side (so a big value gives a pill)
     * @param lightStyle true when the glass sits on a light background (darker edge shading)
     */
    GlassDrawable(Context c, int radiusDp, int fillTop, int fillBottom, boolean lightStyle) {
        this.radius = Ui.dp(c, radiusDp);
        this.strokePx = Math.max(1f, c.getResources().getDisplayMetrics().density);
        this.fillTop = fillTop;
        this.fillBottom = fillBottom;
        this.lightStyle = lightStyle;
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(strokePx);
    }

    @Override
    protected void onBoundsChange(Rect b) {
        super.onBoundsChange(b);
        dirty = true;
    }

    private void build() {
        r.set(getBounds());
        r.inset(strokePx / 2f, strokePx / 2f);
        rad = Math.min(radius, Math.min(r.width(), r.height()) / 2f);
        fill.setShader(new LinearGradient(0, r.top, 0, r.bottom, fillTop, fillBottom, Shader.TileMode.CLAMP));
        sheen.setShader(new LinearGradient(0, r.top, 0, r.top + Math.max(1f, r.height() * 0.55f),
                lightStyle ? 0x66FFFFFF : 0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        if (lightStyle) {
            edge.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                    0xFFFFFFFF, 0x403B4A78, Shader.TileMode.CLAMP));
        } else {
            edge.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                    0x70FFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
        }
        dirty = false;
    }

    @Override
    public void draw(Canvas canvas) {
        if (getBounds().isEmpty()) return;
        if (dirty) build();
        fill.setAlpha(alpha);
        sheen.setAlpha(alpha);
        edge.setAlpha(alpha);
        canvas.drawRoundRect(r, rad, rad, fill);
        canvas.drawRoundRect(r, rad, rad, sheen);
        canvas.drawRoundRect(r, rad, rad, edge);
    }

    @Override
    public void setAlpha(int a) {
        alpha = a;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        fill.setColorFilter(cf);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
