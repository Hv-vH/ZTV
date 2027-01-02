package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.animation.LinearInterpolator;
import java.util.List;

import tv.ztv.core.ProgramGuide;
import tv.ztv.core.ProgramGuideManager;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.Spring;
import tv.ztv.core.TransportCursor;
import tv.ztv.core.TransportCursor.Action;
import tv.ztv.core.TransportCursor.Area;
import tv.ztv.core.Tune;

/** One continuous timeline, with actions below it and a separate quality selector. */
@SuppressLint("ViewConstructor")
final class TransportView extends TvCanvas {
    private static final float LEFT = 49, RIGHT = 911, TRACK = 412, ACTION_Y = 481;
    private final LinearGradient dark = new LinearGradient(0,181,0,540,
            new int[]{0x00040810,0x41050911,0xb3040a12,0xa5070e1a,0xb2040810},
            new float[]{0,.15f,.37f,.62f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient soft = new LinearGradient(0,300,0,540,
            new int[]{0x0005080e,0x9505080e,0xc505080e,0xdc05080e},
            new float[]{0,.44f,.79f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient water = new LinearGradient(LEFT,0,RIGHT,0,0xff65c8ff,0xffaff0ff,Shader.TileMode.CLAMP);
    private final ProgramGuideManager manager;
    private final Runnable backdrop;
    private final ValueAnimator spin = ValueAnimator.ofFloat(0, 360);
    private final TransportCursor cursor = new TransportCursor();
    private final Spring collision = motion.spring(24, .54, .035);
    private final Spring rubber = motion.spring(20, .55, .036);
    private final Spring thumb = motion.spring(33, .89, .04);
    private final Spring captionX = motion.spring(27, .88, .05);
    private final Spring captionWidth = motion.spring(32, .84, .05);
    private final Spring lift = motion.spring(32, .86, .001);
    private final Spring sheet = motion.spring(26, .91, .001);
    private final Spring optionScroll = motion.spring(36, .90, .001);
    private final Spring extent = motion.spring(28, .96, .001);
    private final FocusLens buttons = new FocusLens(this);
    private final FocusLens options = new FocusLens(this);
    private final float[] positions = new float[4];
    private final float[] widths = new float[4];
    private final String[] sizes = new String[10];
    private Tune tune;
    private PlaybackInfo info = PlaybackInfo.EMPTY;
    private String title, channel, start, end, size, choice, requested, clock, day, hint, caption;
    private String timeRange, dimensions;
    private float progress, live, angle, rowEnd, sheetX, sheetY, sheetHeight;
    private boolean controls, paused, seeking;
    private int direction;
    private long dayStart;

    TransportView(Context context, Fonts fonts, ProgramGuideManager manager, Runnable backdrop) {
        super(context, fonts);
        this.backdrop = backdrop;
        this.manager = manager;
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.addUpdateListener(a -> {
            angle = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    void show(Tune next, PlaybackInfo data, boolean user, boolean isPaused, String pending) {
        boolean cold = getVisibility() != VISIBLE;
        controls = user;
        cursor.reset();
        if (cold) {
            extent.snap(user ? 1 : 0);
            collision.snap(0);
            rubber.snap(0);
            sheet.snap(0);
        }
        extent.to(user ? 1 : 0);
        update(next, data, isPaused, pending);
        reveal();
    }

    void update(Tune next, PlaybackInfo data, boolean isPaused, String pending) {
        tune = next;
        info = data;
        paused = isPaused;
        boolean replay = tune.isReplay();
        cursor.update(replay, data.choices.size());
        long now = System.currentTimeMillis();
        long time = replay ? tune.position : now;
        title = replay ? tune.program.title : manager.currentTitle(tune.channel.code);
        channel = tune.channel.title;
        if (title == null) {
            title = channel;
            channel = null;
        }
        ProgramGuide guide = manager.state(tune.channel.code).guide();
        int current = guide == null ? -1 : guide.currentIndex(time);
        clock = ProgramGuide.displayClock(time);
        if (replay && dayStart != ProgramGuide.dayStart(time)) {
            dayStart = ProgramGuide.dayStart(time);
            day = ProgramGuide.displayDayLabel(time);
        }
        if (replay || current >= 0) {
            long a = replay ? tune.program.startTime : guide.programs.get(current).startTime;
            long b = replay ? tune.end : guide.endTime(current);
            progress = fraction(time - a, b - a);
            live = fraction(now - a, b - a);
            start = ProgramGuide.displayTime(a);
            end = ProgramGuide.displayEnd(a, b);
        } else {
            progress = live = 1;
            start = "直播";
            end = "";
        }
        timeRange = start + (end.isEmpty() ? "" : " – " + end);
        dimensions = info.width > 0 ? info.width + " × " + info.height : "";
        size = data.height > 0 ? data.height + "p" : "";
        requested = data.selected;
        if (pending != null) {
            for (PlaybackInfo.Quality q : data.choices) if (q.id.equals(pending)) requested = q.label;
        }
        choice = requested.isEmpty() ? "画质" : (pending == null ? "画质  ·  " : "继续后  ·  ") + requested;
        hint = replay ? "左右快退快进   ·   OK " + (paused ? "继续" : "暂停")
                : tune.channel.isCctv() && current >= 0 ? "向左回看   ·   向下选择" : "向下选择";
        for (int i = 0; i < data.choices.size(); i++) sizes[i] = data.choices.get(i).size();
        layoutControls(!open());
        describe();
        invalidate();
    }

    private static float fraction(long part, long duration) {
        return Math.max(0, Math.min(1, (float) part / Math.max(1, duration)));
    }

    private void layoutControls(boolean snap) {
        float x = LEFT;
        for (int i = 0; i < cursor.count(); i++) {
            positions[i] = x;
            widths[i] = width(label(cursor.action(i)), 15, fonts.strong) + 60;
            x += widths[i] + 11;
        }
        rowEnd = x;
        int index = cursor.index();
        buttons.place(positions[index], ACTION_Y, widths[index], 40, snap || lift.value() >= 1);
        float emphasis = timeline() ? 1 : 0;
        if (snap) lift.snap(emphasis);
        else lift.to(emphasis);
        layoutCaption(snap);
        int count = info.choices.size();
        if (count == 0) sheet.snap(0);
        else {
            int option = cursor.option();
            int first = Math.max(0, Math.min(option - 3, count - 7));
            int lastButton = cursor.count() - 1;
            sheetHeight = Math.min(7, count) * 47 + 99;
            sheetY = 453 - sheetHeight;
            sheetX = Math.max(LEFT - 14, Math.min(RIGHT - 292, positions[lastButton] + widths[lastButton] / 2 - 146));
            boolean opening = sheet.value() == 0;
            if (opening) optionScroll.snap(first);
            else optionScroll.to(first);
            options.place(sheetX + 13, sheetY + 106 + (option - first) * 47, 266, 42, opening);
            sheet.to(cursor.area() == Area.QUALITY ? 1 : 0);
        }
        if (open()) motion.start();
    }

    private void layoutCaption(boolean snap) {
        caption = seeking ? (tune.isReplay() ? (direction < 0 ? "快退  " : "快进  ") : "直播  ") + clock : clock;
        float w = width(caption, 14, fonts.strong) + 25;
        float point = mix(LEFT, RIGHT, progress);
        float middle = Math.max(LEFT + w / 2, Math.min(RIGHT - w / 2, point));
        if (snap || !seeking && Math.abs(point - thumb.value()) > (RIGHT - LEFT) * .75f) {
            thumb.snap(point);
            captionX.snap(middle);
            captionWidth.snap(w);
        } else {
            thumb.to(point);
            captionX.to(middle);
            captionWidth.to(w);
        }
    }

    void bump(int sign) {
        collision.kick(490 * sign, 520);
        rubber.kick(246 * sign, 280);
        motion.start();
    }

    /** Update immediately, even when the page is still handling the previous jump. */
    void seekTo(Tune next, int sign) {
        direction = sign;
        seeking = true;
        cursor.reset();
        update(next, info, paused && next.isReplay(), null);
        if (!spin.isStarted() && Motion.durationScale(getContext()) > 0) {
            spin.setDuration(Motion.duration(getContext(), 760));
            spin.start();
        }
    }

    void settled() {
        seeking = false;
        spin.cancel();
        layoutCaption(false);
        motion.start();
        invalidate();
    }

    void pauseAtTarget(boolean value) {
        if (tune != null && tune.isReplay()) update(tune, info, value, null);
    }

    @Override void hide() {
        spin.cancel();
        seeking = false;
        super.hide();
    }

    private String label(Action a) {
        switch (a) {
            case TOGGLE: return paused ? "继续" : "暂停";
            case LIVE: return "回到直播";
            case QUALITY: return choice;
            default: return "节目单";
        }
    }

    private String icon(Action a) {
        switch (a) {
            case TOGGLE: return paused ? "play" : "pause";
            case LIVE: return "replay";
            case QUALITY: return "quality";
            default: return "list";
        }
    }

    private void describe() {
        String focus = cursor.area() == Area.TIMELINE ? "进度 " + clock
                : cursor.area() == Area.QUALITY ? "画质 " + info.choices.get(cursor.option()).label
                : label(action());
        setContentDescription(title + (controls ? "  " + focus : ""));
    }

    boolean controls() { return controls && open(); }
    boolean choosingQuality() { return open() && cursor.area() == Area.QUALITY; }
    boolean timeline() { return cursor.area() == Area.TIMELINE; }
    Action action() { return cursor.selected(); }
    String selectedId() { return info.choices.get(cursor.option()).id; }

    void move(boolean horizontal, int delta) {
        Area area = cursor.area();
        int index = cursor.index(), option = cursor.option();
        if (horizontal) cursor.horizontal(delta);
        else cursor.vertical(delta);
        if (area == cursor.area() && index == cursor.index() && option == cursor.option()) edge(horizontal, delta);
        layoutControls(false);
        describe();
        invalidate();
    }

    void quality(boolean visible) {
        if (visible) {
            int current = 0;
            for (int i = 0; i < info.choices.size(); i++) {
                if (info.choices.get(i).label.equals(requested)) current = i;
            }
            cursor.openQuality(current);
        } else cursor.closeQuality();
        layoutControls(false);
        describe();
        invalidate();
    }

    @Override void transition(float amount) {
        super.transition(amount);
        backdrop.run();
    }

    void backdrop(PlaybackSurface surface) {
        float expanded = unit(extent.value()), t = unit(sheet.value());
        float visible = smooth(expanded) * smooth(presence.value() * 1.18f);
        if (visible <= .01f) {
            surface.clearBackdrop();
            return;
        }
        float shift = (1 - presence.value()) * 540 * .053f;
        if (t > .4f) {
            int source = cursor.count() - 1;
            surface.backdrop(mix(positions[source], sheetX, t), shift + mix(ACTION_Y - 19, sheetY, t),
                    mix(widths[source], 292, t), mix(38, sheetHeight, t), mix(19, 23, t),
                    visible * smooth((t - .4f) / .55f));
        } else {
            surface.backdrop(27, 361 + shift + 76.5f * (1 - expanded), 906, 157, 27,
                    visible * (1 - smooth(t / .4f)));
        }
    }

    @Override void drawScreen(Canvas c) {
        if (tune == null) return;
        float expanded = unit(extent.value());
        float panelAlpha = 1 - smooth(sheet.value() * 1.32f);
        shade(c, soft, 1 - expanded);
        shade(c, dark, expanded);
        if (panelAlpha > 0) {
            int save = c.save();
            if (panelAlpha < 1) c.saveLayerAlpha(0, 225, 960, 540, Math.round(255 * panelAlpha));
            drawHeading(c, mix(410, 290, expanded));
            c.translate(0, 76.5f * (1 - expanded));
            if (expanded > 0) {
                int material = c.save();
                if (expanded < 1) c.saveLayerAlpha(0, 337, 960, 540, Math.round(255 * smooth(expanded)));
                glass.sheet(c, 27, 361, 906, 157, 27,
                        1 - presence.value() + Glass.response(thumb.speed(), 440));
                c.restoreToCount(material);
            }
            drawTimeline(c, expanded);
            c.restoreToCount(save);
        }
        if (expanded > 0 && panelAlpha > 0) {
            int save = c.save();
            if (expanded < 1 || panelAlpha < 1) {
                c.translate(0, (1 - expanded) * 96);
                c.saveLayerAlpha(0, 426, 960, 540, Math.round(255 * smooth(expanded) * panelAlpha));
            }
            drawActions(c);
            c.restoreToCount(save);
        }
        if (sheet.value() > 0 && !info.choices.isEmpty()) drawQuality(c);
    }

    private void drawHeading(Canvas c, float y) {
        if (paused) glyph(c, "pause", LEFT + 7, y, COOL);
        else if (tune.isReplay()) glyph(c, "replay", LEFT + 7, y, COOL);
        else signal(c, LEFT, y, COOL);
        text(c, paused ? "已暂停" : tune.isReplay() ? "回看" : "直播", LEFT + 23, y, 14, fonts.strong, COOL);
        if (channel != null) text(c, channel, LEFT + (paused ? 86 : 71), y, 15, fonts.strong, FROST);
        if (tune.isReplay()) right(c, day, RIGHT, y, 14, fonts.regular, FROST);
        else right(c, size, RIGHT, y, 15, fonts.numeric, FROST);
        multiline(c, title, LEFT - 1, y + 39, RIGHT - LEFT, 27, fonts.strong, FROST, 2, 24);
    }

    private void drawActions(Canvas c) {
        float t = unit(lift.value());
        for (int i = 0; i < cursor.count(); i++) {
            glass.button(c, positions[i], ACTION_Y - 20, widths[i], 40, 20);
        }
        buttonLabels(c, FROST);
        if (t < 1) {
            int save = c.save();
            if (t > 0) {
                c.saveLayerAlpha(22, 444, 937, 519, Math.round((1 - t) * 255));
                c.translate(0, -7 * t);
            }
            buttons.draw(c, 21, 1 - .09f * t);
            buttons.clip(c);
            buttonLabels(c, DARK);
            c.restoreToCount(save);
        }
        if (t > 0 && rowEnd + width(hint, 13, fonts.regular) < RIGHT) {
            right(c, hint, RIGHT, ACTION_Y, 13, fonts.regular, opacity(MUTED, t));
        }
    }

    private void buttonLabels(Canvas c, int color) {
        for (int i = 0; i < cursor.count(); i++) {
            Action action = cursor.action(i);
            float x = positions[i];
            glyph(c, icon(action), x + 23, ACTION_Y, color);
            text(c, label(action), x + 41, ACTION_Y, 15, fonts.strong, color);
        }
    }

    private void drawTimeline(Canvas c, float expanded) {
        float t = unit(lift.value()) * expanded;
        float left = mix(161, LEFT, smooth(expanded));
        float length = RIGHT - left, h = 3 + t;
        float offset = Math.max(-12, Math.min(12, collision.value()));
        float x = left + length * unit((thumb.value() - LEFT) / (RIGHT - LEFT)) + offset;
        float tug = rubber.value() * .46f;
        float begin = left + Math.min(0, tug);
        float last = RIGHT + Math.max(0, tug);
        box(c, begin, TRACK - h / 2, last - begin, h, 2, 0x59ffffff);
        if (tune.isReplay() && live < 1) {
            box(c, begin, TRACK - h / 2, length * live, h, 2, 0x6892ddff);
            dot(c, left + length * live, TRACK, 3, COOL);
        }
        paint.setShader(water);
        box(c, begin, TRACK - h / 2, Math.max(0, x - begin), h, 2, FROST);
        paint.setShader(null);
        float drift = Glass.response(thumb.speed(), 450);
        float stretch = Math.abs(offset) * .20f + Math.abs(drift) * 2.5f;
        float radius = (3.2f + .8f * expanded + 3 * t) * (1 - pressure.value() * .12f);
        if (t > 0) {
            float halo = radius + t * 4.5f + stretch;
            dot(c, x, TRACK, halo + 2, 0x1785d9ff);
            dot(c, x, TRACK, halo, 0x5285d9ff);
        }
        glass.lens(c, x - radius - stretch, TRACK - radius + stretch * .36f,
                (radius + stretch) * 2, 2 * (radius - stretch * .36f), radius, drift);
        if (seeking) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(2.1f);
            paint.setColor(COOL);
            c.drawArc(x - 12, TRACK - 12, x + 12, TRACK + 12, angle, 112, false, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (t > 0) {
            float w = captionWidth.value();
            float middle = Math.max(LEFT + w / 2, Math.min(RIGHT - w / 2, captionX.value())) + rubber.value();
            float y = 384 - stretch * .8f + (1 - t) * 12 + edgeY.value() * .5f;
            int save = c.save();
            if (t < 1) {
                c.saveLayerAlpha(30, 360, 930, 418, Math.round(255 * t));
                c.scale(.74f + .26f * t, .74f + .26f * t, middle, y);
            }
            if (seeking) box(c, middle - w / 2, y - 13, w, 26, 13, COOL);
            else glass.lens(c, middle - w / 2, y - 13, w, 26, 13, drift + offset * .07f);
            glass.clip(c, middle - w / 2, y - 13, w, 26, 13);
            center(c, caption, middle, y, 14, fonts.strong, DARK);
            c.restoreToCount(save);
        }
        if (expanded < .42f) {
            text(c, timeRange, LEFT, TRACK, 14, fonts.numeric, opacity(FROST, 1 - smooth(expanded / .42f)));
        }
        if (expanded > 0) {
            int color = opacity(FROST, smooth(expanded));
            text(c, start, LEFT, 436, 13, fonts.numeric, color);
            right(c, end, RIGHT, 436, 13, fonts.numeric, color);
        }
    }

    private void drawQuality(Canvas c) {
        int anchor = cursor.count() - 1;
        float t = smooth(sheet.value() * 1.32f);
        int source = c.save();
        if (t < 1) c.saveLayerAlpha(20, 440, 940, 524, Math.round(t * 255));
        float x = positions[anchor], w = widths[anchor];
        glass.lens(c, x, ACTION_Y - 20, w, 40, 20, 1 - t);
        glyph(c, "quality", x + 23, ACTION_Y, DARK);
        text(c, choice, x + 41, ACTION_Y, 15, fonts.strong, DARK);
        c.restoreToCount(source);
        int save = expand(c, sheet.value(), positions[anchor], ACTION_Y, widths[anchor],
                sheetX, sheetY, 292, sheetHeight, false);
        text(c, "播放画质", sheetX + 27, sheetY + 37, 21, fonts.strong, FROST);
        right(c, size, sheetX + 266, sheetY + 38, 14, fonts.numeric, COOL);
        text(c, paused ? "继续播放后切换" : "当前画面", sheetX + 27, sheetY + 66, 12, fonts.regular, MUTED);
        right(c, dimensions, sheetX + 266, sheetY + 66, 13, fonts.numeric, MUTED);
        c.clipRect(sheetX, sheetY + 81, sheetX + 292, sheetY + sheetHeight - 9);
        qualityLabels(c, false);
        options.draw(c, 14, 1, optionScroll.speed());
        options.clip(c);
        qualityLabels(c, true);
        c.restoreToCount(save);
    }

    private void qualityLabels(Canvas c, boolean ink) {
        List<PlaybackInfo.Quality> list = info.choices;
        for (int i = 0; i < list.size(); i++) {
            float y = sheetY + 106 + (i - optionScroll.value()) * 47;
            if (y < sheetY + 60 || y > sheetY + sheetHeight + 12) continue;
            PlaybackInfo.Quality q = list.get(i);
            fit(c, q.label, sheetX + 29, y, 123, 16, fonts.strong, ink ? DARK : FROST);
            right(c, sizes[i], sheetX + 222, y, 13, fonts.regular, ink ? DARK_MUTED : MUTED);
            if (requested.equals(q.label)) glyph(c, "check", sheetX + 253, y, ink ? DARK : COOL);
        }
    }
}
