package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Shared rendering primitives in a 960 × 540 design grid. Typography is rasterised at panel resolution. */
abstract class TvCanvas extends View {
    static final int INK = 0xff080b11, SURFACE = 0xff161b24, FROST = 0xfff7faff;
    static final int MUTED = 0xffa8b2c3, COOL = 0xff85d9ff, DIM = 0xff8591a6, DARK = 0xff10151e;
    static final int LINE = 0x2effffff, DARK_MUTED = 0xff465364;
    static final DecelerateInterpolator EASE = new DecelerateInterpolator(2f);
    static final class Fonts {
        final Typeface regular;
        final Typeface strong;
        final Typeface numeric;
        final Bitmap mark;
        final Drawable wordmark;
        Fonts(Context context) {
            regular = Typeface.createFromAsset(context.getAssets(), "fonts/ztv_han_regular.ttf");
            strong = Typeface.createFromAsset(context.getAssets(), "fonts/ztv_han_medium.ttf");
            numeric = Typeface.createFromAsset(context.getAssets(), "fonts/plex_sans_regular.ttf");
            mark = BitmapFactory.decodeResource(context.getResources(), R.drawable.velune);
            wordmark = context.getDrawable(R.drawable.tv_wordmark);
        }
    }

    final Fonts fonts;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path icon = new Path();
    private final RectF bounds = new RectF();
    private final float fontScale;
    private float scale;
    private float left;
    private float top;
    private final ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f);
    float focusProgress = 1f;

    TvCanvas(Context context, Fonts fonts) {
        super(context);
        this.fonts = fonts;
        fontScale = Math.min(1.12f, Math.max(1f, getResources().getConfiguration().fontScale));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setVisibility(GONE);
        motion.setDuration(160);
        motion.setInterpolator(EASE);
        motion.addUpdateListener(value -> {
            focusProgress = (float) value.getAnimatedValue();
            invalidate();
        });
    }

    static boolean motionAllowed() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    final void focusMoved(boolean smooth) {
        motion.cancel();
        focusProgress = 1f;
        if (smooth && isShown() && motionAllowed()) motion.start();
        invalidate();
    }

    void reveal() {
        boolean hidden = getVisibility() != VISIBLE;
        setVisibility(VISIBLE);
        if (hidden && motionAllowed()) {
            setAlpha(0.72f);
            animate().alpha(1f).setDuration(160).setInterpolator(EASE).start();
        }
        requestFocus();
        invalidate();
    }

    void hide() {
        animate().cancel();
        motion.cancel();
        focusProgress = 1;
        setAlpha(1);
        setVisibility(GONE);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        scale = Math.min(w / 960f, h / 540f);
        left = (w - 960 * scale) / 2;
        top = (h - 540 * scale) / 2;
    }

    @Override protected final void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        drawScreen(canvas);
        canvas.restoreToCount(save);
    }

    abstract void drawScreen(Canvas c);

    static LinearGradient vertical(float start, float end, int from, int to) {
        return new LinearGradient(0, start, 0, end, from, to, Shader.TileMode.CLAMP);
    }

    final void shade(Canvas c, Shader shader) {
        paint.setColor(Color.WHITE);
        paint.setShader(shader);
        c.drawRect(-120, -120, 1080, 660, paint);
        paint.setShader(null);
    }

    final void box(Canvas c, float x, float y, float w, float h, float radius, int color) {
        paint.setColor(color);
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, paint);
    }

    final void dot(Canvas c, float x, float y, float radius, int color) {
        paint.setColor(color);
        c.drawCircle(x, y, radius, paint);
    }

    final void picture(Canvas c, Bitmap bitmap, float x, float y, float w, float h) {
        bounds.set(x, y, x + w, y + h);
        paint.setColor(Color.WHITE);
        c.drawBitmap(bitmap, null, bounds, paint);
    }

    final void brand(Canvas c, float x, float centerY) {
        picture(c, fonts.mark, x, centerY - 16, 32, 32);
        int save = c.save();
        c.translate(x + 38, centerY - 15.5f);
        c.scale(.48f, .48f);
        fonts.wordmark.setBounds(0, 0, 156, 64);
        fonts.wordmark.draw(c);
        c.restoreToCount(save);
    }

    final void type(Typeface face, float size, int color) {
        paint.setColor(color);
        paint.setTextSize(size * fontScale);
        paint.setTypeface(face);
    }

    final void text(Canvas c, String s, float x, float centerY, float size, Typeface face, int color) {
        if (s == null || s.isEmpty()) return;
        type(face, size, color);
        c.drawText(s, x, centerY - (paint.ascent() + paint.descent()) / 2, paint);
    }

    final float width(String s, float size, Typeface face) {
        type(face, size, FROST);
        return paint.measureText(s);
    }

    final void right(Canvas c, String s, float x, float y, float size, Typeface face, int color) {
        text(c, s, x - width(s, size, face), y, size, face, color);
    }

    final void center(Canvas c, String s, float x, float y, float size, Typeface face, int color) {
        text(c, s, x - width(s, size, face) / 2, y, size, face, color);
    }

    final void fit(Canvas c, String s, float x, float y, float maxWidth, float size, Typeface face, int color) {
        if (s == null) return;
        type(face, size, color);
        int count = paint.breakText(s, true, maxWidth, null);
        float baseline = y - (paint.ascent() + paint.descent()) / 2;
        if (count >= s.length()) {
            c.drawText(s, x, baseline, paint);
        } else {
            count = paint.breakText(s, true, maxWidth - paint.measureText("…"), null);
            c.drawText(s, 0, count, x, baseline, paint);
            c.drawText("…", x + paint.measureText(s, 0, count), baseline, paint);
        }
    }

    final void multiline(Canvas c, String s, float x, float y, float space, float size,
                         Typeface face, int color, int lines, float spacing) {
        if (s == null || s.isEmpty()) return;
        type(face, size, color);
        float w = paint.measureText(s);
        if (w <= space) { text(c, s, x, y, size, face, color); return; }
        // A two-line title needs clearance between glyphs, including at larger system font scales.
        size = Math.min(size, Math.min(spacing * .95f / fontScale,
                Math.max(11.5f, size * space * lines * .96f / w)));
        type(face, size, color);
        int offset = 0, used = 0;
        while (offset < s.length() && used < lines) {
            offset += Math.max(1, paint.breakText(s, offset, s.length(), true, space, null));
            used++;
        }
        float baseline = y - (used - 1) * spacing * .5f - (paint.ascent() + paint.descent()) / 2;
        offset = 0;
        for (int i = 0; i < used; i++) {
            int end = offset + Math.max(1, paint.breakText(s, offset, s.length(), true, space, null));
            if (i == used - 1 && end < s.length()) {
                fit(c, s.substring(offset), x, y + (used - 1) * spacing * .5f, space, size, face, color);
            } else c.drawText(s, offset, end, x, baseline + spacing * i, paint);
            offset = end;
        }
    }

    final void signal(Canvas c, float x, float y, int color) {
        box(c, x, y - 3, 2, 6, 1, color);
        box(c, x + 4, y - 6, 2, 12, 1, color);
        box(c, x + 8, y - 4, 2, 8, 1, color);
        box(c, x + 12, y - 2, 2, 4, 1, color);
    }

    final void glyph(Canvas c, String name, float x, float y, int color) {
        int save = c.save();
        c.translate(x, y);
        paint.setColor(color);
        paint.setStrokeWidth(1.65f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        icon.rewind();
        switch (name) {
            case "refresh":
                c.drawArc(-6.2f,-6.2f,6.2f,6.2f,-34,300,false,paint);
                icon.moveTo(1,-3); icon.lineTo(6,-3); icon.lineTo(6,-8); break;
            case "calendar":
                c.drawRoundRect(-7,-6,7,7,2,2,paint);
                c.drawLine(-7,-1.7f,7,-1.7f,paint);
                c.drawLine(-3.5f,-8,-3.5f,-4,paint); c.drawLine(3.5f,-8,3.5f,-4,paint);
                break;
            case "list":
                for (int i = -5; i <= 5; i += 5) {
                    c.drawPoint(-7, i, paint);
                    c.drawLine(-3, i, 7, i, paint);
                }
                break;
            case "play":
                paint.setStyle(Paint.Style.FILL);
                icon.moveTo(-4,-7); icon.lineTo(7,0); icon.lineTo(-4,7); icon.close(); break;
            case "pause":
                paint.setStrokeWidth(3);
                c.drawLine(-3,-5,-3,5,paint); c.drawLine(3,-5,3,5,paint); break;
            case "quality":
                c.drawRoundRect(-8,-6,8,6,1.8f,1.8f,paint);
                c.drawLine(-4,2,4,2,paint); break;
            case "check":
                icon.moveTo(-6,0); icon.lineTo(-2,4); icon.lineTo(6,-5); break;
            case "replay":
                c.drawArc(-6,-6,6,6,-140,300,false,paint);
                icon.moveTo(-5,-8); icon.lineTo(-5,-3); icon.lineTo(0,-3); break;
            default: break;
        }
        c.drawPath(icon, paint);
        paint.setStyle(Paint.Style.FILL);
        c.restoreToCount(save);
    }

    final float hint(Canvas c, float x, float y, String key, String action) {
        float w = Math.max(22, width(key, 11, fonts.strong) + 13);
        box(c, x, y - 9, w, 18, 5, 0x24ffffff);
        center(c, key, x + w / 2, y, 11, fonts.strong, FROST);
        text(c, action, x + w + 7, y, 12, fonts.regular, MUTED);
        return x + w + width(action, 12, fonts.regular) + 27;
    }
}
