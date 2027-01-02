package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/**
 * The same full-size decoder stays attached while the guide is open. Only its parent
 * RenderNode moves. Neither the site's viewport nor the media element is resized.
 */
@SuppressLint("ViewConstructor") // Constructed from code with a shared font cache, never inflated.
final class ViewingStage extends FrameLayout {
    private static final float X = 646, Y = 14, WIDTH = 272, HEIGHT = 153, CORNER = 14;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF artWindow = new RectF(-51, -30, 951, 534);
    private final Path cutout = new Path();
    private final LinearGradient sky = new LinearGradient(0, 0, 775, 0,
            new int[]{0xe4080b11,0xbd080b11,0x3c080b11,0x5a080b11,0xff080b11},
            new float[]{0,.29f,.68f,.83f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient fade = new LinearGradient(0, 0, 0, 535,
            new int[]{0x39080b11,0x00080b11,0x5a080b11,0xab080b11,TvCanvas.INK},
            new float[]{0,.12f,.34f,.63f,1}, Shader.TileMode.CLAMP);
    final PlaybackSurface surface;
    final TuneCover cover;
    private final FrameLayout screen;
    private final Runnable restoreBackdrop;
    private float progress;

    ViewingStage(Context context, TvCanvas.Fonts fonts, Runnable restoreBackdrop) {
        super(context);
        this.restoreBackdrop = restoreBackdrop;
        screen = new FrameLayout(context);
        screen.setPivotX(0);
        screen.setPivotY(0);
        surface = new PlaybackSurface(context);
        cover = new TuneCover(context, fonts);
        screen.addView(surface);
        screen.addView(cover);
        addView(screen);
        screen.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        view.getWidth() * (CORNER * progress) / TvCanvas.mix(960, WIDTH, progress));
            }
        });
    }

    void art(boolean national, Bitmap image) {
        cover.art(national, image);
        if (progress > 0) invalidate();
    }

    void preview(float amount) {
        if (progress == amount) return;
        cover.preview(amount);
        if ((amount == 0) != (progress == 0)) {
            screen.setClipToOutline(amount > 0);
            setWillNotDraw(amount == 0);
        }
        progress = amount;
        placeScreen(getWidth(), getHeight());
        screen.invalidateOutline();
        invalidate();
        // A faster overlay may have settled while the guide was still closing.
        if (amount == 0) restoreBackdrop.run();
    }

    boolean inPreview() { return progress > 0; }

    @SuppressWarnings("deprecation")
    void keepPreviewClear(Canvas c) {
        if (progress >= 1) return;
        cutout.rewind();
        float x = X * progress, y = Y * progress;
        cutout.addRoundRect(x, y, x + TvCanvas.mix(960, WIDTH, progress),
                y + TvCanvas.mix(540, HEIGHT, progress), CORNER * progress, CORNER * progress, Path.Direction.CW);
        c.clipPath(cutout, Region.Op.DIFFERENCE);
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        placeScreen(w, h);
    }

    private void placeScreen(int w, int h) {
        if (w == 0 || h == 0) return;
        float scale = Math.min(w / 960f, h / 540f);
        screen.setScaleX(TvCanvas.mix(1, WIDTH * scale / w, progress));
        screen.setScaleY(TvCanvas.mix(1, HEIGHT * scale / h, progress));
        screen.setTranslationX(((w - 960 * scale) / 2 + X * scale) * progress);
        screen.setTranslationY(((h - 540 * scale) / 2 + Y * scale) * progress);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (progress == 0) return;
        canvas.drawColor(TvCanvas.INK);
        int save = canvas.save();
        float scale = Math.min(getWidth() / 960f, getHeight() / 540f);
        canvas.translate((getWidth() - 960 * scale) / 2, (getHeight() - 540 * scale) / 2);
        canvas.scale(scale, scale);
        Bitmap art = cover.art();
        float depth = (1 - progress) * 22;
        canvas.translate(depth, depth * .6f);
        if (art != null) canvas.drawBitmap(art, null, artWindow, paint);
        canvas.translate(-depth, -depth * .6f);
        paint.setShader(sky);
        canvas.drawRect(0, 0, 960, 540, paint);
        paint.setShader(fade);
        canvas.drawRect(0, 0, 960, 540, paint);
        paint.setShader(null);
        paint.setColor(0x72ffffff);
        paint.setAlpha((int) (114 * progress));
        canvas.drawRoundRect(X * progress - .7f, Y * progress - .7f,
                TvCanvas.mix(960, X + WIDTH, progress) + .7f, TvCanvas.mix(540, Y + HEIGHT, progress) + .7f,
                CORNER * progress + .7f, CORNER * progress + .7f, paint);
        paint.setColor(0xffffffff);
        canvas.restoreToCount(save);
    }
}
