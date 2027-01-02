package com.example.cztvtv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import static android.graphics.Shader.TileMode.CLAMP;
import static com.example.cztvtv.TvCanvas.unit;

/**
 * Native material for small controls and sheets. The face transmits its backdrop.
 * Two grazing highlights move in opposite directions to the lens. Text stays on
 * the flat plane. The same shaders work on Android 6 and the Android 11 TV.
 */
final class Glass {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mask = new Path();
    private final Matrix local = new Matrix();
    private final Shader pearl = new LinearGradient(0, 0, .18f, 1,
            new int[]{0xf3ffffff,0xf0edf7ff,0xf0ddedfc,0xf8edfaff},
            new float[]{0,.32f,.84f,1}, CLAMP);
    private final Shader smoke = new LinearGradient(0, 0, .3f, 1,
            new int[]{0xb4344050,0xc0192535,0xc7111926,0xca1c2836},
            new float[]{0,.27f,.81f,1}, CLAMP);
    private final Shader tint = new LinearGradient(0, 0, 0, 1,
            new int[]{0x40f4fbff,0x1cc3d8f7,0x23c0dcff,0x38dbedff},
            new float[]{0,.42f,.85f,1}, CLAMP);
    private final Shader rim = new LinearGradient(0, 0, .38f, 1,
            new int[]{0xcdffffff,0x52d6edff,0x20c9dfff,0x69e6f9ff,0xc9ffffff},
            new float[]{0,.16f,.57f,.89f,1}, CLAMP);
    private final Shader glint = new RadialGradient(0,0,1,
            new int[]{0xfdffffff,0x72f0fdff,0x00cdf4ff}, new float[]{0,.38f,1},CLAMP);
    private final Shader ice = new RadialGradient(0,0,1,0xc881d8ff,0x0063c4ff,CLAMP);

    // Transform each unit shader in place. Never allocate a bitmap or read back the video.
    private void gradient(Shader shader, float x, float y, float w, float h, int alpha) {
        local.setScale(w, h);
        local.postTranslate(x, y);
        shader.setLocalMatrix(local);
        paint.setShader(shader);
        paint.setAlpha(alpha);
    }

    void sheet(Canvas c, float x, float y, float w, float h, float r, float light) {
        shade(c, x, y, w, h, r, 1.8f);
        gradient(smoke, x, y, w, h, 255);
        round(c, x, y, w, h, r);
        gradient(ice, x + w * (.14f + .16f * light), y - .08f * h, w * .83f, h * .75f, 45);
        round(c, x, y, w, h, r);
        gradient(glint, x + .91f * w, y + h * 1.02f, .5f * w, .35f * h, 29);
        round(c, x, y, w, h, r);
        border(c, x, y, w, h, r, light, 190);
    }

    void button(Canvas c, float x, float y, float w, float h, float r) {
        gradient(tint, x, y, w, h, 218);
        round(c, x, y, w, h, r);
        border(c, x, y, w, h, r, 0, 105);
    }

    void lens(Canvas c, float x, float y, float w, float h, float r, float light) {
        shade(c, x, y, w, h, r, .68f);
        gradient(pearl, x, y, w, h, 255);
        round(c, x, y, w, h, r);
        gradient(ice, x + (.83f - .3f * light) * w, y + h, .5f * w, 1.07f * h, 112);
        round(c, x, y, w, h, r);
        gradient(glint, x + (.18f + .28f * light) * w, y, .45f * w, 1.22f * h, 235);
        round(c, x, y, w, h, r);
        border(c, x, y, w, h, r, light, 255);
    }

    private void border(Canvas c, float x, float y, float w, float h, float r, float light, int alpha) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.85f);
        gradient(rim, x, y, w, h, alpha);
        round(c, x, y, w, h, r);
        paint.setStrokeWidth(1.1f);
        gradient(glint, x + w * (.19f + .24f * light), y, w * .42f, h * .58f, alpha);
        round(c, x, y, w, h, r);
        gradient(glint, x + w * (.86f - .27f * light), y + h, w * .36f, h * .42f, alpha * 2 / 3);
        round(c, x, y, w, h, r);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    private void shade(Canvas c, float x, float y, float w, float h, float r, float size) {
        for (int i = 3; i > 0; i--) {
            float d = i * i * size;
            paint.setColor(((4 - i) * 10) << 24);
            round(c, x - d, y - d + size * i * 2, w + d * 2, h + d * 2, r + d);
        }
    }

    private void round(Canvas c, float x, float y, float w, float h, float r) {
        c.drawRoundRect(x, y, x + w, y + h, r, r, paint);
    }

    int clip(Canvas c, float x, float y, float w, float h, float r) {
        int save = c.save();
        mask.rewind();
        mask.addRoundRect(x, y, x + w, y + h, r, r, Path.Direction.CW);
        c.clipPath(mask);
        return save;
    }

    static float response(float speed, float range) {
        return unit(Math.abs(speed) / range) * Math.signum(speed);
    }
}
