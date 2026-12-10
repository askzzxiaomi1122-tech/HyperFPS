package com.hyperfps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * The HyperFPS wordmark: "Hyper" on top, a larger bold "FPS" below it.
 * The upper half of "FPS" fades out gradually, as if "Hyper" is laid over it.
 */
public class LogoView extends View {
    private final Paint hyperPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fpsPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect hb = new Rect();
    private final Rect fb = new Rect();

    private int hyperColor = 0;

    /** Fixed colour for "Hyper" (0 = follow the theme). Used on top of the dark hero banner. */
    void setHyperColor(int c) {
        hyperColor = c;
        invalidate();
    }

    public LogoView(Context c) {
        super(c);
        hyperPaint.setColor(0xFFFFFFFF);
        hyperPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        fpsPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        hyperPaint.setColor(hyperColor != 0 ? hyperColor : Ui.TEXT);

        // Base sizes: FPS is a bit larger than Hyper.
        float hyperSize = h * 0.30f;
        float fpsSize = hyperSize * 1.38f;

        hyperPaint.setTextSize(hyperSize);
        fpsPaint.setTextSize(fpsSize);
        hyperPaint.getTextBounds("Hyper", 0, 5, hb);
        fpsPaint.getTextBounds("FPS", 0, 3, fb);

        // Shrink to fit the width if needed.
        float widest = Math.max(hb.width(), fb.width());
        float scale = Math.min(1f, (w * 0.92f) / widest);
        if (scale < 1f) {
            hyperSize *= scale;
            fpsSize *= scale;
            hyperPaint.setTextSize(hyperSize);
            fpsPaint.setTextSize(fpsSize);
            hyperPaint.getTextBounds("Hyper", 0, 5, hb);
            fpsPaint.getTextBounds("FPS", 0, 3, fb);
        }

        // Vertical layout. Baselines are relative to the top of the content block.
        float hyperCap = -hb.top;               // height above baseline
        float fpsCap = -fb.top;
        float overlap = hyperSize * 0.30f;      // how far FPS tucks under Hyper
        float hyperBase = hyperCap;
        float fpsTop = hyperBase - overlap;
        float fpsBase = fpsTop + fpsCap;
        float contentH = fpsBase;               // FPS has no descenders
        float offsetY = (h - contentH) / 2f;

        hyperBase += offsetY;
        fpsTop += offsetY;
        fpsBase += offsetY;

        // FPS: horizontal blue->violet colour, vertical alpha fade (clear at the top, solid from the middle down).
        float fpsX = (w - fb.width()) / 2f - fb.left;
        float fpsLeft = (w - fb.width()) / 2f;
        float fpsRight = fpsLeft + fb.width();
        float fpsMid = fpsTop + (fpsBase - fpsTop) * 0.5f;

        Shader color = new LinearGradient(fpsLeft, 0, fpsRight, 0,
                0xFF5B8CFF, 0xFF9A5BFF, Shader.TileMode.CLAMP);
        Shader fade = new LinearGradient(0, fpsTop, 0, fpsMid,
                new int[]{0x00FFFFFF, 0x66FFFFFF, 0xFFFFFFFF},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        fpsPaint.setShader(new ComposeShader(color, fade, PorterDuff.Mode.DST_IN));
        canvas.drawText("FPS", fpsX, fpsBase, fpsPaint);
        fpsPaint.setShader(null);

        // Hyper drawn last, on top.
        float hyperX = (w - hb.width()) / 2f - hb.left;
        canvas.drawText("Hyper", hyperX, hyperBase, hyperPaint);
    }
}
