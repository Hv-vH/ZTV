package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.widget.FrameLayout;

import androidx.annotation.RequiresApi;

/** Reuse this window's own video draw commands under the current glass surface. */
@SuppressLint("ViewConstructor")
final class PlaybackSurface extends FrameLayout {
    private final Backdrop backdrop = Build.VERSION.SDK_INT >= 29 ? new Backdrop() : null;
    private final Path mask = new Path();
    private float x, y, w, h, radius, opacity;

    PlaybackSurface(Context context) { super(context); }

    void clearBackdrop() { backdrop(0, 0, 0, 0, 0, 0); }

    boolean hasBackdrop() { return opacity > 0; }

    void backdrop(float left, float top, float width, float height, float corner, float alpha) {
        if (backdrop == null || (opacity == alpha && (alpha == 0 || x == left && y == top
                && w == width && h == height && radius == corner))) return;
        x = left;
        y = top;
        w = width;
        h = height;
        radius = corner;
        opacity = alpha;
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (Build.VERSION.SDK_INT < 29 || opacity <= 0 || !canvas.isHardwareAccelerated()
                || getWidth() == 0 || getHeight() == 0) {
            super.dispatchDraw(canvas);
            if (Build.VERSION.SDK_INT >= 29) backdrop.clear();
            return;
        }
        int width = getWidth(), height = getHeight();
        float scale = Math.min(width / 960f, height / 540f);
        float left = (width - 960 * scale) / 2 + x * scale;
        float top = (height - 540 * scale) / 2 + y * scale;
        backdrop.source.setPosition(0, 0, width, height);
        Canvas source = backdrop.source.beginRecording();
        try {
            super.dispatchDraw(source);
        } finally {
            backdrop.source.endRecording();
        }
        canvas.drawRenderNode(backdrop.source);
        int save = canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        backdrop.draw(canvas, mask, left, top, scale, w, h, radius, opacity);
        canvas.restoreToCount(save);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // A different video size can map to the same final sampling grid.
        // In that case the reduction matrices must still be recorded again.
        if (Build.VERSION.SDK_INT >= 29) backdrop.clear();
    }

    @Override protected void onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 29) backdrop.clear();
        super.onDetachedFromWindow();
    }

    /**
     * Both passes reference one display list. The hardware compositor owns every
     * intermediate layer. Never copy a frame into app memory or depend on web timers.
     */
    @RequiresApi(29)
    private static final class Backdrop {
        final RenderNode source = new RenderNode("Velune surface");
        private final RenderNode half = new RenderNode("Velune reflection");
        private final RenderNode pane = new RenderNode("Velune diffusion");
        private final RenderNode soft = new RenderNode("Velune glass");

        Backdrop() {
            Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
            source.setUseCompositingLayer(true, filter);
            half.setUseCompositingLayer(true, filter);
            ColorMatrix saturation = new ColorMatrix();
            saturation.setSaturation(1.38f);
            filter.setColorFilter(new ColorMatrixColorFilter(saturation));
            pane.setUseCompositingLayer(true, filter);
            soft.setUseCompositingLayer(true, new Paint(Paint.FILTER_BITMAP_FLAG));
            if (Build.VERSION.SDK_INT >= 31) {
                soft.setRenderEffect(RenderEffect.createBlurEffect(2.4f, 2.4f, Shader.TileMode.CLAMP));
            }
        }

        // Fixed sizes for a given display, even when the shape is changing.
        // Repeated filtered reduction avoids the crawling dots of one sparse sample.
        private void reduce(RenderNode child, RenderNode layer, int cols, int rows) {
            if (!layer.setPosition(0, 0, cols, rows) && layer.hasDisplayList()) return;
            Canvas area = layer.beginRecording();
            try {
                area.scale((float) cols / child.getWidth(), (float) rows / child.getHeight());
                area.drawRenderNode(child);
            } finally {
                layer.endRecording();
            }
        }

        void draw(Canvas c, Path mask, float left, float top, float scale, float w, float h,
                  float radius, float alpha) {
            int width = source.getWidth(), height = source.getHeight();
            int divisor = Build.VERSION.SDK_INT >= 31 ? 5 : 16;
            int cols = Math.max(1, Math.round(width / (divisor * scale)));
            int rows = Math.max(1, Math.round(height / (divisor * scale)));
            reduce(source, half, Math.max(1, width / 4), Math.max(1, height / 4));
            reduce(half, pane, cols * 2, rows * 2);
            reduce(pane, soft, cols, rows);
            // A slightly stronger magnification at the rim than on the face refracts
            // moving light through the rounded edge, without deforming native text.
            soft.setAlpha(alpha);
            for (int i = 0; i < 2; i++) {
                float inset = i * 2.5f;
                mask.rewind();
                mask.addRoundRect(inset, inset, w - inset, h - inset,
                        radius - inset, radius - inset, Path.Direction.CW);
                c.clipPath(mask);
                int save = c.save();
                float zoom = i == 0 ? 1.095f : 1.025f;
                c.scale(zoom, zoom, w / 2, h / 2);
                c.translate(-left / scale, -top / scale);
                c.scale(width / (scale * cols), height / (scale * rows));
                c.drawRenderNode(soft);
                c.restoreToCount(save);
            }
        }

        void clear() {
            if (soft.hasDisplayList()) soft.discardDisplayList();
            if (pane.hasDisplayList()) pane.discardDisplayList();
            if (half.hasDisplayList()) half.discardDisplayList();
            if (source.hasDisplayList()) source.discardDisplayList();
        }
    }
}
