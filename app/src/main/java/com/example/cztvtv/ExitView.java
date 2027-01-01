package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;

/** A modal choice over the still-playing channel. Back is always a cancellation. */
@SuppressLint("ViewConstructor")
final class ExitView extends TvCanvas {
    private final LinearGradient surface = new LinearGradient(300, 162, 627, 360,
            0xff1c293a, 0xff10151e, Shader.TileMode.CLAMP);
    private boolean exit;

    ExitView(Context context, Fonts fonts) {
        super(context, fonts);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    void show() {
        exit = false;
        describe();
        reveal();
    }

    boolean exits() { return exit; }

    void select(boolean value) {
        if (exit == value) return;
        exit = value;
        describe();
        focusMoved(true);
    }

    private void describe() {
        setContentDescription("确定退出 Velune？  " + (exit ? "退出应用" : "继续观看"));
    }

    @Override void drawScreen(Canvas c) {
        c.drawColor(0x9903070c);
        box(c, 292, 167, 376, 206, 24, 0x42c7e1ff);
        paint.setShader(surface);
        box(c, 293, 168, 374, 204, 23, FROST);
        paint.setShader(null);
        picture(c, fonts.mark, 457, 188, 46, 46);
        center(c, "确定退出 Velune？", 482, 259, 23, fonts.strong, FROST);
        button(c, 319, "继续观看", !exit);
        button(c, 486, "退出应用", exit);
    }

    private void button(Canvas c, float x, String text, boolean selected) {
        float y = 319 + (selected ? 2 * (1 - focusProgress) : 0);
        box(c, x, y - 22, 155, 44, 12, selected ? FROST : 0x19ffffff);
        center(c, text, x + 77.5f, y, 16, fonts.strong, selected ? DARK : FROST);
    }
}
