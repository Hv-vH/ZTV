package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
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
    private static final float X = 646, Y = 20, WIDTH = 272, HEIGHT = 153, CORNER = 11;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF artWindow = new RectF(0, -75, 850, 403);
    private final LinearGradient sky = new LinearGradient(0, 0, 775, 0,
            new int[]{0xf1090e17,0xd6090e17,0x75090e17,0xe8090e17,0xff090e17},
            new float[]{0,.27f,.64f,.89f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient fade = new LinearGradient(0, 0, 0, 208,
            new int[]{0x57080b11,0x18080b11,0xdd080b11,TvCanvas.INK},
            new float[]{0,.35f,.83f,1}, Shader.TileMode.CLAMP);
    final FrameLayout surface;
    final TuneCover cover;
    private final FrameLayout screen;
    private boolean compact;

    ViewingStage(Context context, TvCanvas.Fonts fonts) {
        super(context);
        screen = new FrameLayout(context);
        screen.setPivotX(0);
        screen.setPivotY(0);
        surface = new FrameLayout(context);
        cover = new TuneCover(context, fonts);
        screen.addView(surface);
        screen.addView(cover);
        addView(screen);
        screen.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        view.getWidth() * CORNER / WIDTH);
            }
        });
    }

    void art(boolean national, Bitmap image) {
        cover.art(national, image);
        if (compact) invalidate();
    }

    void preview(boolean show) {
        if (compact == show) return;
        compact = show;
        cover.preview(show);
        screen.setClipToOutline(show);
        setWillNotDraw(!show);
        placeScreen(getWidth(), getHeight());
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        placeScreen(w, h);
    }

    private void placeScreen(int w, int h) {
        if (w == 0 || h == 0) return;
        float scale = Math.min(w / 960f, h / 540f);
        screen.setScaleX(compact ? WIDTH * scale / w : 1);
        screen.setScaleY(compact ? HEIGHT * scale / h : 1);
        screen.setTranslationX(compact ? (w - 960 * scale) / 2 + X * scale : 0);
        screen.setTranslationY(compact ? (h - 540 * scale) / 2 + Y * scale : 0);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!compact) return;
        canvas.drawColor(TvCanvas.INK);
        int save = canvas.save();
        float scale = Math.min(getWidth() / 960f, getHeight() / 540f);
        canvas.translate((getWidth() - 960 * scale) / 2, (getHeight() - 540 * scale) / 2);
        canvas.scale(scale, scale);
        Bitmap art = cover.art();
        if (art != null) canvas.drawBitmap(art, null, artWindow, paint);
        paint.setShader(sky);
        canvas.drawRect(0, 0, 960, 478, paint);
        paint.setShader(fade);
        canvas.drawRect(0, 0, 960, 478, paint);
        paint.setShader(null);
        paint.setColor(0x48ffffff);
        canvas.drawRoundRect(X - .75f, Y - .75f, X + WIDTH + .75f, Y + HEIGHT + .75f,
                CORNER + .75f, CORNER + .75f, paint);
        paint.setColor(0xffffffff);
        canvas.restoreToCount(save);
    }
}
