package com.example.cztvtv;

import android.graphics.Canvas;

import tv.ztv.core.Spring;

import static com.example.cztvtv.Glass.response;

/** A moving selection independent of the logical cursor. Invert ink only under its actual footprint. */
final class FocusLens {
    private final TvCanvas host;
    private final Spring center, row, width, height, tail;
    private float x, y, w, h, corner, magnification, offsetX, offsetY;

    FocusLens(TvCanvas host) {
        this.host = host;
        center = host.motion.spring(25, .90, .08);
        tail = host.motion.spring(20, .9, .25);
        row = host.motion.spring(32, .86, .06);
        width = host.motion.spring(25, .90, .08);
        height = host.motion.spring(32, .86, .06);
    }

    void place(float left, float midY, float span, float tall, boolean snap) {
        if (snap || width.target() == 0) {
            center.snap(left + span / 2);
            tail.snap(center.target());
            row.snap(midY);
            width.snap(span);
            height.snap(tall);
        } else {
            center.to(left + span / 2);
            tail.to(center.target());
            row.to(midY);
            width.to(span);
            height.to(tall);
        }
    }

    void draw(Canvas c, float radius, float emphasis) {
        draw(c, radius, emphasis, 0);
    }

    void draw(Canvas c, float radius, float emphasis, float scrollSpeed) {
        float vx = response(center.speed(), 1600);
        float flow = response(scrollSpeed, 14);
        float vy = response(row.speed() + flow * 600, 840);
        float trailing = Math.max(-20, Math.min(20, (center.value() - tail.value()) * .35f));
        float compression = host.pressure.value();
        float scale = (1 - compression * .035f) * emphasis;
        // Magnify only the ink seen through the lens. Keep the two columns aligned
        // and avoid a jump in letter size while it is travelling across the guide.
        float speed = Math.min(1, Math.abs(vx) + Math.abs(vy));
        float zoom = Math.min(.036f, 7f / width.value());
        magnification = 1 + zoom * (1 - speed) - compression * .029f;
        offsetX = host.edgeX.value() * .45f;
        offsetY = host.edgeY.value() * .45f;
        w = Math.max(1, (width.value() + Math.abs(vx) * 9 + Math.abs(trailing) - Math.abs(vy) * 4) * scale);
        h = Math.max(1, (height.value() + Math.abs(vy) * 5 - Math.abs(vx) * 2.5f) * scale);
        x = center.value() - trailing * .5f + host.edgeX.value() - w / 2;
        y = row.value() + host.edgeY.value() - h / 2 + flow * 3;
        corner = Math.min(radius + 4 * Math.abs(vx) + 3 * Math.abs(vy), h / 2);
        float direction = vx + vy * .72f + .13f * (host.edgeX.value() + host.edgeY.value());
        host.glass.lens(c, x, y, w, h, corner, direction + compression * .6f);
    }

    boolean covers(float left, float midY, float span, float tall) {
        return left + span > x && left < x + w && midY + tall / 2 > y && midY - tall / 2 < y + h;
    }

    int clip(Canvas c) {
        int save = host.glass.clip(c, x, y, w, h, corner);
        c.translate(offsetX, offsetY);
        c.scale(magnification, magnification, center.value(), row.value());
        return save;
    }
}
