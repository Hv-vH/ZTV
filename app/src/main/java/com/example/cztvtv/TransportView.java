package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.provider.Settings;
import android.view.animation.LinearInterpolator;
import java.util.List;

import tv.ztv.core.ProgramGuide;
import tv.ztv.core.ProgramGuideManager;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.TransportCursor;
import tv.ztv.core.TransportCursor.Action;
import tv.ztv.core.TransportCursor.Area;
import tv.ztv.core.Tune;

/** One continuous timeline, with actions below it and a separate quality selector. */
@SuppressLint("ViewConstructor")
final class TransportView extends TvCanvas {
    private static final float LEFT = 47, RIGHT = 913, TRACK = 414;
    private final LinearGradient dark = new LinearGradient(0,192,0,540,
            new int[]{0x0005080e,0x9205080e,0xe805080e,0xfc05080e},
            new float[]{0,.36f,.76f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient soft = new LinearGradient(0,315,0,540,
            new int[]{0x0005080e,0xa305080e,0xe005080e,0xf505080e},
            new float[]{0,.42f,.79f,1}, Shader.TileMode.CLAMP);
    private final ProgramGuideManager manager;
    private final ValueAnimator bounce = ValueAnimator.ofFloat(0, 1, -.16f, 0);
    private final ValueAnimator spin = ValueAnimator.ofFloat(0, 360);
    private final ValueAnimator glide = ValueAnimator.ofFloat(0, 1);
    private final TransportCursor cursor = new TransportCursor();
    private Tune tune;
    private PlaybackInfo info = PlaybackInfo.EMPTY;
    private String title, channel, start, end, size, choice, requested, clock, day, hint;
    private float progress, live, thumb, from, offset, angle;
    private boolean controls, paused, seeking;
    private int direction, collision;
    private long dayStart;

    TransportView(Context context, Fonts fonts, ProgramGuideManager manager) {
        super(context, fonts);
        this.manager = manager;
        bounce.setInterpolator(new LinearInterpolator());
        bounce.addUpdateListener(a -> {
            offset = collision * 11f * (float) a.getAnimatedValue();
            invalidate();
        });
        spin.setDuration(duration(760, 550));
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.addUpdateListener(a -> {
            angle = (float) a.getAnimatedValue();
            invalidate();
        });
        glide.setDuration(duration(150, 110));
        glide.setInterpolator(EASE);
        glide.addUpdateListener(a -> {
            thumb = from + (progress - from) * (float) a.getAnimatedValue();
            invalidate();
        });
    }

    void show(Tune next, PlaybackInfo data, boolean user, boolean isPaused, String pending) {
        controls = user;
        cursor.reset();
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
        if (!glide.isStarted()) thumb = progress;
        size = data.height > 0 ? data.height + "p" : "";
        requested = data.selected;
        if (pending != null) {
            for (PlaybackInfo.Quality q : data.choices) if (q.id.equals(pending)) requested = q.label;
        }
        choice = requested.isEmpty() ? "画质" : (pending == null ? "画质  ·  " : "继续后  ·  ") + requested;
        hint = replay ? "左右快退快进   ·   OK " + (paused ? "继续" : "暂停")
                : tune.channel.isCctv() && current >= 0 ? "向左回看   ·   向下选择" : "向下选择";
        describe();
        invalidate();
    }

    private static float fraction(long part, long duration) {
        return Math.max(0, Math.min(1, (float) part / Math.max(1, duration)));
    }

    private long duration(int normal, int minimum) {
        // On fast TV animation scales a normal bounce can disappear in just a few frames.
        float scale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : Settings.Global.getFloat(getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return Math.max(normal, Math.round(minimum / Math.max(scale, .15f)));
    }

    void bump(int sign) {
        bounce.cancel();
        collision = sign;
        offset = 0;
        if (motionAllowed()) {
            bounce.setDuration(duration(292, 200));
            bounce.start();
        }
        invalidate();
    }

    /** Update immediately, even when the page is still handling the previous jump. */
    void seekTo(Tune next, int sign) {
        float old = thumb;
        glide.cancel();
        bounce.cancel();
        direction = sign;
        offset = 0;
        seeking = true;
        cursor.reset();
        update(next, info, paused && next.isReplay(), null);
        if (motionAllowed()) {
            if (!spin.isStarted()) spin.start();
            from = old;
            glide.start();
        }
    }

    void settled() {
        seeking = false;
        spin.cancel();
        invalidate();
    }

    void pauseAtTarget(boolean value) {
        if (tune != null && tune.isReplay()) update(tune, info, value, null);
    }

    @Override void hide() {
        glide.cancel();
        spin.cancel();
        bounce.cancel();
        controls = seeking = false;
        offset = 0;
        cursor.reset();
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

    boolean controls() { return controls && isShown(); }
    boolean choosingQuality() { return isShown() && cursor.area() == Area.QUALITY; }
    boolean timeline() { return cursor.area() == Area.TIMELINE; }
    Action action() { return cursor.selected(); }
    String selectedId() { return info.choices.get(cursor.option()).id; }

    void move(boolean horizontal, int delta) {
        if (horizontal) cursor.horizontal(delta);
        else cursor.vertical(delta);
        describe();
        focusMoved(true);
    }

    void quality(boolean visible) {
        if (visible) {
            int current = 0;
            for (int i = 0; i < info.choices.size(); i++) {
                if (info.choices.get(i).label.equals(requested)) current = i;
            }
            cursor.openQuality(current);
        } else cursor.closeQuality();
        describe();
        invalidate();
    }

    @Override void drawScreen(Canvas c) {
        if (tune == null) return;
        shade(c, controls ? dark : soft);
        if (choosingQuality()) {
            drawQuality(c);
            return;
        }
        float y = controls ? 308 : 410;
        if (paused) glyph(c, "pause", LEFT + 7, y, COOL);
        else if (tune.isReplay()) glyph(c, "replay", LEFT + 7, y, COOL);
        else signal(c, LEFT, y, COOL);
        text(c, paused ? "已暂停" : tune.isReplay() ? "回看" : "直播", LEFT + 23, y, 14, fonts.strong, COOL);
        if (channel != null) text(c, channel, LEFT + (paused ? 86 : 71), y, 15, fonts.strong, FROST);
        if (tune.isReplay()) right(c, day, RIGHT, y, 14, fonts.regular, FROST);
        else right(c, size, RIGHT, y, 15, fonts.numeric, FROST);
        multiline(c, title, LEFT - 1, y + 39, RIGHT - LEFT, 27, fonts.strong, FROST, 2, 24);
        if (!controls) {
            text(c, start + (end.isEmpty() ? "" : " – " + end), LEFT, y + 78, 14, fonts.numeric, FROST);
            box(c, 161, y + 77, 751, 3, 1.5f, 0x55ffffff);
            box(c, 161, y + 77, 751 * progress, 3, 1.5f, COOL);
            dot(c, 161 + 751 * progress, y + 78.5f, 3.2f, FROST);
            return;
        }
        drawTimeline(c);
        float x = LEFT;
        for (int i = 0; i < cursor.count(); i++) {
            Action a = cursor.action(i);
            String label = label(a);
            float w = width(label, 15, fonts.strong) + 60;
            boolean on = !timeline() && i == cursor.index();
            int ink = on ? DARK : FROST;
            float bump = on ? 1.8f * (1f - focusProgress) : 0;
            box(c, x, 463 + bump, w, 40, 11, on ? FROST : 0x992e3849);
            glyph(c, icon(a), x + 23, 483 + bump, ink);
            text(c, label, x + 41, 483 + bump, 15, fonts.strong, ink);
            x += w + 10;
        }
        if (timeline() && x + width(hint, 13, fonts.regular) < RIGHT) {
            right(c, hint, RIGHT, 483, 13, fonts.regular, MUTED);
        }
    }

    private void drawTimeline(Canvas c) {
        boolean on = timeline();
        float length = RIGHT - LEFT, h = on ? 4 : 3;
        float x = LEFT + length * thumb + offset;
        box(c, LEFT, TRACK - h / 2, length, h, 2, 0x50ffffff);
        if (tune.isReplay() && live < 1) {
            box(c, LEFT, TRACK - h / 2, length * live, h, 2, 0x7192ddff);
            dot(c, LEFT + length * live, TRACK, 3, COOL);
        }
        box(c, LEFT, TRACK - h / 2, Math.max(0, x - LEFT), h, 2, COOL);
        if (on) {
            float radius = 7f - Math.abs(offset) * .12f;
            dot(c, x, TRACK, radius + 4, 0x4685d9ff);
            dot(c, x, TRACK, radius, FROST);
            if (seeking) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(2.1f);
                paint.setColor(COOL);
                c.drawArc(x - 11, TRACK - 11, x + 11, TRACK + 11, angle, 112, false, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            String caption = seeking ? (tune.isReplay() ? (direction < 0 ? "快退  " : "快进  ") : "直播  ") + clock : clock;
            float w = width(caption, 13, fonts.strong) + 21;
            float middle = Math.max(LEFT + w / 2, Math.min(RIGHT - w / 2, x));
            box(c, middle - w / 2, 378, w, 24, 7, seeking ? COOL : FROST);
            center(c, caption, middle, 390, 13, fonts.strong, DARK);
        } else dot(c, x, TRACK, 4, FROST);
        text(c, start, LEFT, 437, 13, fonts.numeric, FROST);
        right(c, end, RIGHT, 437, 13, fonts.numeric, FROST);
    }

    private void drawQuality(Canvas c) {
        c.drawColor(0x51030810);
        List<PlaybackInfo.Quality> list = info.choices;
        int option = cursor.option();
        int first = Math.max(0, Math.min(option - 3, list.size() - 7));
        int rows = Math.min(7, list.size());
        float y = 490 - rows * 47 - 99;
        box(c, 620, y, 292, rows * 47 + 99, 20, SURFACE);
        text(c, "播放画质", 647, y + 37, 21, fonts.strong, FROST);
        right(c, size, 886, y + 38, 14, fonts.numeric, COOL);
        text(c, paused ? "继续播放后切换" : "当前画面", 647, y + 66, 12, fonts.regular, MUTED);
        right(c, info.width + " × " + info.height, 886, y + 66, 13, fonts.numeric, MUTED);
        for (int i = 0; i < rows; i++) {
            int j = first + i;
            PlaybackInfo.Quality q = list.get(j);
            float row = y + 106 + i * 47;
            boolean on = j == option;
            if (on) box(c, 633, row - 21, 266, 42, 10, FROST);
            text(c, q.label, 649, row, 16, fonts.strong, on ? DARK : FROST);
            text(c, q.size(), 714, row, 13, fonts.regular, on ? DARK_MUTED : MUTED);
            if (requested.equals(q.label)) glyph(c, "check", 873, row, on ? DARK : COOL);
        }
    }
}
