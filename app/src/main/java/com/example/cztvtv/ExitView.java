package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;

/** A modal choice over the still-playing channel. Back is always a cancellation. */
@SuppressLint("ViewConstructor")
final class ExitView extends TvCanvas {
    private final FocusLens focus = new FocusLens(this);
    private final Runnable backdrop;
    private boolean exit;

    ExitView(Context context, Fonts fonts, Runnable backdrop) {
        super(context, fonts);
        this.backdrop = backdrop;
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    void show() {
        exit = false;
        focus.place(317, 318, 157, 44, true);
        describe();
        reveal();
    }

    boolean exits() { return exit; }

    void select(boolean value) {
        if (exit == value) {
            edge(true, value ? 1 : -1);
            return;
        }
        exit = value;
        focus.place(exit ? 486 : 317, 318, 157, 44, false);
        describe();
        motion.start();
    }

    private void describe() {
        setContentDescription("确定退出 Velune？  " + (exit ? "退出应用" : "继续观看"));
    }

    @Override void transition(float amount) {
        setAlpha(smooth(amount * 1.17f));
        backdrop.run();
    }

    private float zoom() {
        return .84f + .16f * presence.value() + .0024f * presence.speed();
    }

    void backdrop(PlaybackSurface surface) {
        float scale = zoom();
        surface.backdrop(480 - 187 * scale, 270 - 104 * scale + (1 - presence.value()) * 26,
                374 * scale, 208 * scale, 28 * scale, smooth((presence.value() - .1f) * 1.3f));
    }

    @Override void drawScreen(Canvas c) {
        c.drawColor(0x7403070c);
        float amount = presence.value();
        float scale = zoom();
        c.translate(0, (1 - amount) * 26);
        c.scale(scale, scale, 480, 270);
        glass.sheet(c, 293, 166, 374, 208, 28, (1 - amount) + (exit ? .2f : 0));
        picture(c, fonts.mark, 452, 183 - (1 - amount) * 12, 56, 56);
        center(c, "确定退出 Velune？", 482, 261, 23, fonts.strong, FROST);
        glass.button(c, 317, 296, 157, 44, 22);
        glass.button(c, 486, 296, 157, 44, 22);
        titles(c, FROST);
        focus.draw(c, 22, 1);
        int save = focus.clip(c);
        titles(c, DARK);
        c.restoreToCount(save);
    }

    private void titles(Canvas c, int color) {
        center(c, "继续观看", 395.5f, 318, 16, fonts.strong, color);
        center(c, "退出应用", 564.5f, 318, 16, fonts.strong, color);
    }
}
