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
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override void drawScreen(Canvas c) {
        box(c, 797, 32, 119, 50, 12, 0xf0101622);
        text(c, "频道", 814, 57, 14, fonts.strong, MUTED);
        text(c, digit, 865, 56, 26, fonts.numeric, FROST);
        box(c, 884, 67, 14, 2, 1, COOL);
    }
}
