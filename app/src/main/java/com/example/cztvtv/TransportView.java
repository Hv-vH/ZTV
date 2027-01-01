package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import java.util.List;

import tv.ztv.core.ProgramGuide;
import tv.ztv.core.ProgramGuideManager;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.Tune;

/** A short on-air title, transport controls and a quality selector share the same surface. */
@SuppressLint("ViewConstructor") // Constructed from code with a shared font cache, never inflated.
final class TransportView extends TvCanvas {
    enum Action {
        GUIDE("节目单", "list"), QUALITY("画质", "quality"), LIVE("回到直播", "replay"),
        PAUSE("暂停", "pause"), PLAY("继续", "play"), EARLIER("退 30 秒", ""), LATER("进 30 秒", "");
        final String label, icon;
        Action(String label, String icon) { this.label = label; this.icon = icon; }
    }
    private static final Action[] LIVE = {Action.GUIDE};
    private static final Action[] TV = {Action.GUIDE, Action.QUALITY};
    private static final Action[] REPLAY = {Action.PAUSE, Action.EARLIER, Action.LATER, Action.LIVE, Action.GUIDE, Action.QUALITY};
    private static final Action[] REPLAY_BASIC = {Action.PAUSE, Action.EARLIER, Action.LATER, Action.LIVE, Action.GUIDE};
    private final LinearGradient dark = new LinearGradient(0,230,0,540,
            new int[]{0x0005080e,0xa805080e,0xe905080e,0xfa05080e},
            new float[]{0,.39f,.79f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient soft = new LinearGradient(0,315,0,540,
            new int[]{0x0005080e,0xa305080e,0xe005080e,0xf505080e},
            new float[]{0,.42f,.79f,1}, Shader.TileMode.CLAMP);
    private final ProgramGuideManager manager;
    private Action[] actions = LIVE;
    private Tune tune;
    private PlaybackInfo info = PlaybackInfo.EMPTY;
    private String title, channel, times, size, choice, requested;
    private float progress;
    private boolean controls, qualityMenu, paused;
    private int index, option;
    private long time;

    TransportView(Context context, Fonts fonts, ProgramGuideManager manager) {
        super(context, fonts);
        this.manager = manager;
    }

    void show(Tune next, PlaybackInfo data, boolean user, boolean isPaused, String pending) {
        controls = user;
        qualityMenu = false;
        index = 0;
        update(next, data, isPaused, pending);
        reveal();
    }

    void update(Tune next, PlaybackInfo data, boolean isPaused, String pending) {
        tune = next;
        info = data;
        paused = isPaused;
        boolean replay = tune.isReplay();
        boolean quality = !data.choices.isEmpty();
        actions = replay ? (quality ? REPLAY : REPLAY_BASIC) : (quality ? TV : LIVE);
        index = Math.min(index, actions.length - 1);
        if (!quality) qualityMenu = false;
        option = Math.max(0, Math.min(option, data.choices.size() - 1));
        time = replay ? tune.position : System.currentTimeMillis();
        title = replay ? tune.program.title : manager.currentTitle(tune.channel.code);
        channel = tune.channel.title;
        if (title == null) {
            title = channel;
            channel = null;
        }
        ProgramGuide guide = manager.state(tune.channel.code).guide();
        int current = guide == null ? -1 : guide.currentIndex(time);
        times = null;
        if (replay || current >= 0) {
            long start = replay ? tune.program.startTime : guide.programs.get(current).startTime;
            long end = replay ? tune.end : guide.endTime(current);
            progress = Math.max(0, Math.min(1, (float) (time - start) / Math.max(1, end - start)));
            times = GuideView.timeRange(start, end);
        }
        size = data.height > 0 ? data.height + "p" : "";
        requested = data.selected;
        if (pending != null) {
            for (PlaybackInfo.Quality q : data.choices) if (q.id.equals(pending)) requested = q.label;
        }
        choice = requested.isEmpty() ? "画质" : (pending == null ? "画质  ·  " : "继续后  ·  ") + requested;
        describe();
        invalidate();
    }

    private void describe() {
        setContentDescription(qualityMenu ? "画质 " + info.choices.get(option).label
                : title + (controls ? "  " + action().label : ""));
    }

    boolean controls() { return controls && isShown(); }
    boolean choosingQuality() { return qualityMenu && isShown(); }

    Action action() {
        Action current = actions[index];
        return paused && current == Action.PAUSE ? Action.PLAY : current;
    }

    String selectedId() { return info.choices.get(option).id; }

    void move(int delta) {
        if (qualityMenu) option = Math.max(0, Math.min(option + delta, info.choices.size() - 1));
        else index = Math.max(0, Math.min(index + delta, actions.length - 1));
        describe();
        focusMoved(true);
    }

    void quality(boolean visible) {
        qualityMenu = visible && !info.choices.isEmpty();
        if (qualityMenu) {
            option = 0;
            for (int i = 0; i < info.choices.size(); i++) {
                if (info.choices.get(i).label.equals(requested)) option = i;
            }
        }
        describe();
        invalidate();
    }

    @Override void drawScreen(Canvas c) {
        if (tune == null) return;
        shade(c, controls ? dark : soft);
        if (qualityMenu) {
            drawQuality(c);
            return;
        }
        int y = controls ? 352 : 410;
        float x = 46;
        signal(c, x, y, COOL);
        text(c, paused ? "已暂停" : tune.isReplay() ? "回看" : "直播", x + 23, y, 14, fonts.strong, COOL);
        if (channel != null) text(c, channel, x + (paused ? 86 : 71), y, 15, fonts.strong, FROST);
        if (tune.isReplay()) {
            right(c, ProgramGuide.displayClock(time), 912, y, 16, fonts.numeric, FROST);
            right(c, ProgramGuide.displayDayLabel(time), 829, y, 13, fonts.regular, MUTED);
        } else right(c, size, 912, y, 15, fonts.numeric, FROST);
        multiline(c, title, x, y + 40, 857, 27, fonts.strong, FROST, 2, 24);
        if (times != null) {
            text(c, times, x, y + 78, 14, fonts.numeric, FROST);
            box(c, 161, y + 77, 751, 3, 1.5f, 0x55ffffff);
            box(c, 161, y + 77, 751 * progress, 3, 1.5f, COOL);
            dot(c, 161 + 751 * progress, y + 78.5f, 3.2f, FROST);
        }
        if (!controls) return;
        for (int i = 0; i < actions.length; i++) {
            Action a = paused && actions[i] == Action.PAUSE ? Action.PLAY : actions[i];
            String label = a == Action.QUALITY ? choice : a.label;
            boolean icon = !a.icon.isEmpty();
            float w = width(label, 15, fonts.strong) + (icon ? 60 : 38);
            boolean on = i == index;
            int ink = on ? DARK : FROST;
            float bump = on ? 1.8f * (1f - focusProgress) : 0;
            box(c, x, 463 + bump, w, 40, 11, on ? FROST : 0xbb2a3240);
            if (icon) glyph(c, a.icon, x + 23, 483 + bump, ink);
            text(c, label, x + (icon ? 41 : 19), 483 + bump, 15, fonts.strong, ink);
            x += w + 10;
        }
    }

    private void drawQuality(Canvas c) {
        c.drawColor(0x51030810);
        List<PlaybackInfo.Quality> list = info.choices;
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
