package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;

/** A transient numeric prefix. Video and the currently focused guide row stay in place. */
@SuppressLint("ViewConstructor") // Constructed with the same font cache as the other native views.
final class NumberView extends TvCanvas {
    private String digit = "";

    NumberView(Context context, Fonts fonts) {
        super(context, fonts);
        setFocusableInTouchMode(false);
        setFocusable(false);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    void show(int value) {
        digit = Integer.toString(value);
        setContentDescription("频道 " + digit);
        reveal();
    }

    @Override void transition(float amount) {
        setAlpha(amount);
        setTranslationY((amount - 1) * getHeight() * .03f);
    }

    @Override void drawScreen(Canvas c) {
        glass.sheet(c, 797, 32, 119, 50, 17, 1 - presence.value());
        text(c, "频道", 814, 57, 14, fonts.strong, MUTED);
        text(c, digit, 865, 56, 26, fonts.numeric, FROST);
        box(c, 884, 67, 14, 2, 1, COOL);
    }
}
