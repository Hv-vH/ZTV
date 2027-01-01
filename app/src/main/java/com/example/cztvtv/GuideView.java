package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.io.PrintWriter;
import java.util.ArrayDeque;

import tv.ztv.core.Channel;
import tv.ztv.core.GuideCursor;
import tv.ztv.core.ProgramAvailability;
import tv.ztv.core.ProgramGuide;
import tv.ztv.core.ProgramGuideManager;
import tv.ztv.core.Tune;

import static tv.ztv.core.GuideCursor.Area.*;

/** A five-row viewport. A menu toggle never inflates, measures or binds the full schedule. */
@SuppressLint("ViewConstructor") // Constructed from code with a shared font cache, never inflated.
final class GuideView extends TvCanvas {
    private static final int VISIBLE_ROWS = 5;
    private static final int STEP = 51;
    private static final int FIRST_Y = 255;
    private static final float X = 42, DIVIDER = 331, GUIDE_X = 355, END = 918;
    private static final String[] GROUP_COUNTS = {
            String.valueOf(Channel.FIRST_CCTV), String.valueOf(Channel.ALL.size() - Channel.FIRST_CCTV)};
    private final LinearGradient panel = new LinearGradient(0,200,0,540,0xff080b11,0xff0c1019,Shader.TileMode.CLAMP);
    private final ProgramGuideManager manager;
    final GuideCursor cursor = new GuideCursor();
    private final String[] titles = new String[Channel.ALL.size()];
    private final String[] dates = new String[Tune.MAX_DAYS_AGO + 1];
    private final String[] badges = new String[Channel.ALL.size()];
    private final String[] shortDays = {"今天", "昨天", "前天"};
    private long now;
    private long dateStart;
    private String today;
    private Tune watching;
    private String name, status, clock, onAirTime;
    private float progress;
    private int channelStart, programStart;
    private float fromY, targetY;
    private boolean movingChannels;
    private String footer;
    private long menuKeyTime;
    private final ArrayDeque<String> measurements = BuildConfig.DEBUG ? new ArrayDeque<>() : null;
    private final ProgramAvailability availability;
    private WebPlayer.Stage stage;

    GuideView(Context context, Fonts fonts, ProgramGuideManager manager, ProgramAvailability availability) {
        super(context, fonts);
        this.manager = manager;
        this.availability = availability;
        for (int i = 0; i < badges.length; i++) {
            badges[i] = (i < 9 ? "0" : "") + (i + 1);
        }
    }

    void show(Tune tune, WebPlayer.Stage stage, long eventTime) {
        watch(tune, stage);
        cursor.open(tune, now);
        channelStart = programStart = -1;
        menuKeyTime = eventTime;
        update(false);
        reveal();
    }

    // A bounded, in-memory trace for the developer benchmark. Some Android TVs
    // rotate their system logs faster than adb can stream a key burst.
    void measure(String tag, String message) {
        if (measurements == null) return;
        if (measurements.size() == 512) measurements.removeFirst();
        measurements.addLast(tag + ": " + message);
        Log.d(tag, message);
    }

    void dumpMeasurements(PrintWriter writer) {
        if (measurements != null) for (String line : measurements) writer.println(line);
    }

    void watch(Tune tune, WebPlayer.Stage stage) {
        watching = tune;
        this.stage = stage;
        now = System.currentTimeMillis();
    }

    private static int viewport(int position, int count) {
        return Math.max(0, Math.min(position - VISIBLE_ROWS / 2, count - VISIBLE_ROWS));
    }

    void update(boolean smooth) {
        now = System.currentTimeMillis();
        cursor.rollover(now);
        ProgramGuideManager.State state = manager.state(cursor.channel().code, cursor.daysAgo());
        cursor.bind(state.guide(), now);
        ProgramGuide g = cursor.guide();
        int oldChannels = channelStart, oldPrograms = programStart;
        channelStart = cursor.firstIndex() + viewport(cursor.index() - cursor.firstIndex(), cursor.count());
        programStart = g == null ? 0 : viewport(cursor.row(), g.programs.size());
        boolean channels = cursor.area() == CHANNELS;
        int position = channels ? cursor.index() - channelStart : cursor.row() - programStart;
        float next = FIRST_Y + STEP * position;
        boolean move = smooth && (channels || cursor.area() == PROGRAMS) && channels == movingChannels
                && (channels ? oldChannels == channelStart : oldPrograms == programStart)
                && next != targetY && Math.abs(next - targetY) <= STEP;
        // Keep the dark selected text on its own light background throughout the motion.
        fromY = move ? next + Math.signum(targetY - next) * 4 : next;
        targetY = next;
        movingChannels = channels;
        if (dateStart != ProgramGuide.dayStart(now)) {
            dateStart = ProgramGuide.dayStart(now);
            for (int i = 0; i < dates.length; i++) dates[i] = ProgramGuide.displayDayLabel(dateStart - i * ProgramGuide.DAY);
            today = dates[0];
        }
        clock = ProgramGuide.displayTime(now);
        for (int i = channelStart; i < channelStart + VISIBLE_ROWS; i++) {
            titles[i] = manager.currentTitle(Channel.ALL.get(i).code);
        }
        updateHero();
        int count = g == null ? 0 : g.programs.size();
        if (state.failed()) footer = count > 0 ? "更新失败 · 已保留上次节目" : "稍后自动重试";
        else if (state.loading()) footer = "更新中…";
        else footer = count == 0 ? "" : (cursor.row() + 1) + "  /  " + count;
        String accessible;
        switch (cursor.area()) {
            case PROGRAMS:
                if (count > 0) {
                    ProgramGuide.Program item = g.programs.get(cursor.row());
                    accessible = ProgramGuide.displayTime(item.startTime) + " " + item.title + " "
                            + label(g, cursor.row());
                } else accessible = state.failed() ? "暂时无法获取节目单" : "暂无节目";
                break;
            case DATE: accessible = dates[cursor.daysAgo()]; break;
            case REFRESH: accessible = "刷新节目单"; break;
            case NETWORK: accessible = cursor.channel().isCctv() ? "央视" : "浙江"; break;
            case CALENDAR: accessible = dates[cursor.highlightedDay()]; break;
            default: accessible = cursor.channel().title; break;
        }
        if (!accessible.contentEquals(getContentDescription() == null ? "" : getContentDescription())) {
            setContentDescription(accessible);
            if (isShown()) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        focusMoved(move);
    }

    private void updateHero() {
        boolean replay = watching.isReplay();
        Channel c = watching.channel;
        ProgramGuide live = manager.state(c.code).guide();
        int current = live == null ? -1 : live.currentIndex(now);
        name = replay ? watching.program.title : manager.currentTitle(c.code);
        String state;
        switch (stage) {
            case RESTRICTED: state = "暂不可播"; break;
            case FAILED: case BLOCKED: state = "未连接"; break;
            case CONNECTING: case RECOVERING: state = "正在连接"; break;
            case PREPARING: case BUFFERING: state = "正在缓冲"; break;
            case PAUSED: state = "已暂停"; break;
            default: state = replay ? "正在回看" : "正在看";
        }
        status = state + "    " + c.title;
        if (name == null || name.isEmpty()) {
            name = c.title;
            status = state;
        }
        if (replay || current >= 0) {
            long start = replay ? watching.program.startTime : live.programs.get(current).startTime;
            long end = replay ? watching.end : live.endTime(current);
            long point = replay ? watching.position : now;
            progress = Math.max(0, Math.min(1, (float) (point - start) / Math.max(1, end - start)));
            onAirTime = timeRange(start, end);
        } else {
            onAirTime = null;
        }
    }

    static String timeRange(long start, long end) {
        return ProgramGuide.displayTime(start) + " – " + ProgramGuide.displayEnd(start, end);
    }

    @Override void drawScreen(Canvas c) {
        paint.setShader(panel);
        paint.setColor(FROST);
        c.drawRect(-100,207,1060,620,paint);
        paint.setShader(null);
        brand(c, X, 33);
        box(c, X + 126, 25, .8f, 17, .4f, 0x52ffffff);
        text(c, today, X + 146, 34, 13, fonts.regular, 0xffcbd5e5);
        text(c, clock, X + 161 + width(today, 13, fonts.regular), 34, 15, fonts.numeric, FROST);
        signal(c, X + 1, 78, COOL);
        text(c, status, X + 24, 78, 14, fonts.strong, COOL);
        multiline(c, name, X - 1, 115, 576, 31, fonts.strong, FROST, 2, 26);
        if (onAirTime != null) {
            text(c, onAirTime, X, 154, 13, fonts.numeric, FROST);
            box(c, X + 104, 152, 148, 3, 2, 0x55ffffff);
            box(c, X + 104, 152, 148 * progress, 3, 2, COOL);
            dot(c, X + 104 + progress * 148, 153.5f, 3, FROST);
        }
        drawHeadings(c);
        box(c, X, 225, END - X, .6f, 0, LINE);
        box(c, DIVIDER, 238, .5f, 236, 0, LINE);
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            drawChannel(c, channelStart + row, FIRST_Y + STEP * row);
        }
        drawSchedule(c);
        drawFooter(c);
        if (cursor.area() == CALENDAR) drawDates(c);
        if (BuildConfig.DEBUG && menuKeyTime != 0) {
            measure("VeluneMenu", "keyToDrawMs=" + (SystemClock.uptimeMillis() - menuKeyTime));
            menuKeyTime = 0;
        }
    }

    private void drawHeadings(Canvas c) {
        boolean national = cursor.channel().isCctv();
        for (int i = 0; i < 2; i++) {
            boolean selected = (i == 1) == national;
            boolean focus = selected && cursor.area() == NETWORK;
            float x = X + i * 85;
            if (focus) box(c, x - 8, 185, 82, 33, 10, FROST);
            else if (selected) box(c, x, 222, 32, 2.5f, 1, COOL);
            text(c, i == 0 ? "浙江" : "央视", x, 201, 17, fonts.strong,
                    focus ? DARK : selected ? FROST : MUTED);
            text(c, GROUP_COUNTS[i], x + 43, 202, 12, fonts.numeric,
                    focus ? DARK_MUTED : selected ? COOL : DIM);
        }
        fit(c, cursor.channel().title, GUIDE_X, 201, 278, 18, fonts.strong, FROST);
        if (national) {
            boolean selected = cursor.area() == DATE;
            String day = cursor.daysAgo() == 0 ? "今天" : dates[cursor.daysAgo()];
            float w = width(day, 14, fonts.regular) + 45;
            if (selected) box(c, END - 86 - w, 185, w, 32, 10, FROST);
            glyph(c, "calendar", END - 70 - w, 201, selected ? DARK : MUTED);
            text(c, day, END - 56 - w, 201, 14, fonts.regular, selected ? DARK : FROST);
            box(c, END - 81, 193, .6f, 16, .3f, LINE);
        } else {
            right(c, "今天", END - 95, 201, 14, fonts.regular, MUTED);
        }
        boolean refresh = cursor.area() == REFRESH;
        if (refresh) box(c, END - 73, 185, 75, 32, 10, FROST);
        glyph(c, "refresh", END - 55, 201, refresh ? DARK : MUTED);
        text(c, "刷新", END - 40, 201, 14, fonts.regular, refresh ? DARK : FROST);
    }

    private void focus(Canvas c, float x, float w) {
        float y = fromY + (targetY - fromY) * focusProgress;
        box(c, x, y - 22, w, 46, 11, 0x65000000);
        box(c, x, y - 23, w, 46, 11, FROST);
    }

    private void drawChannel(Canvas c, int index, float y) {
        Channel channel = Channel.ALL.get(index);
        boolean selected = cursor.index() == index;
        boolean focused = selected && cursor.area() == CHANNELS;
        boolean active = watching.channel == channel && (stage == WebPlayer.Stage.PLAYING
                || stage == WebPlayer.Stage.PAUSED);
        if (focused) focus(c, X - 8, DIVIDER - X - 12);
        else if (selected) box(c, X - 8, y - 23, DIVIDER - X - 12, 46, 11, 0x20ffffff);
        int primary = focused ? DARK : FROST;
        int secondary = focused ? DARK_MUTED : MUTED;
        float x = X + 6;
        text(c, badges[index], x, y, 16, fonts.numeric, active && !focused ? COOL : secondary);
        x += 40;
        String current = titles[index];
        boolean hasTitle = current != null && !current.isEmpty();
        fit(c, channel.title, x, hasTitle ? y - 8 : y, DIVIDER - x - (active ? 56 : 32),
                channel.isCctv() ? 15 : 16, fonts.strong, primary);
        if (hasTitle) fit(c, current, x, y + 11, DIVIDER - x - (active ? 56 : 32), 12, fonts.regular, secondary);
        if (active) signal(c, DIVIDER - 49, y, focused ? 0xff12679a : COOL);
    }

    private String label(ProgramGuide guide, int index) {
        if (guide.programs.get(index).startTime > now) return "待播";
        if (isRestricted(guide, index)) return "受限";
        if (guide.endTime(index) > now) return "直播";
        return Tune.canReplay(cursor.channel(), guide, index, now) ? "回看" : "已播";
    }

    private boolean isRestricted(ProgramGuide guide, int index) {
        return availability.restricted(cursor.channel(), guide, index, now);
    }

    private void drawSchedule(Canvas c) {
        ProgramGuide g = cursor.guide();
        if (g == null || g.programs.isEmpty()) {
            ProgramGuideManager.State state = manager.state(cursor.channel().code, cursor.daysAgo());
            String msg = state.loading() || state.lastAttemptMissing() ? "正在获取节目单…"
                    : state.failed() ? "节目单暂时无法获取" : "当天暂无节目";
            center(c, msg, 634, 344, 18, fonts.strong, FROST);
            center(c, "可继续切台，或按右键选择刷新", 634, 375, 13, fonts.regular, MUTED);
            return;
        }
        int current = g.currentIndex(now);
        for (int i = 0; i < VISIBLE_ROWS; i++) {
            int index = programStart + i;
            if (index >= g.programs.size()) break;
            ProgramGuide.Program p = g.programs.get(index);
            float y = FIRST_Y + i * STEP;
            boolean focused = cursor.area() == PROGRAMS && cursor.row() == index;
            boolean live = current == index && !isRestricted(g, index);
            boolean past = g.endTime(index) <= now;
            if (focused) focus(c, GUIDE_X - 8, END - GUIDE_X + 8);
            int time = focused ? DARK_MUTED : live ? COOL : MUTED;
            int title = focused ? DARK : live ? FROST : past ? 0xffb4bdcb : 0xffdbe1ec;
            text(c, ProgramGuide.displayTime(p.startTime), GUIDE_X + 5, y - 8, 15, fonts.numeric, time);
            text(c, ProgramGuide.displayEnd(p.startTime, g.endTime(index)), GUIDE_X + 5, y + 10, 11.5f, fonts.numeric,
                    focused ? DARK_MUTED : DIM);
            float x = GUIDE_X + 73;
            multiline(c, p.title, x, y, END - x - 86, 16, live || focused ? fonts.strong : fonts.regular,
                    title, 2, 18);
            if (live) {
                signal(c, END - 66, y, focused ? 0xff12679a : COOL);
            } else if (past && cursor.channel().isCctv() && !isRestricted(g, index)) {
                glyph(c, "replay", END - 59, y, time);
            }
            right(c, label(g, index), END - 14, y, 13, fonts.strong, time);
        }
    }

    private void drawFooter(Canvas c) {
        box(c, X, 487, END - X, .6f, 0, LINE);
        float x = X;
        switch (cursor.area()) {
            case NETWORK:
                x = hint(c, x, 510, "← →", "选择分组");
                hint(c, x, 510, "↓", "频道"); break;
            case CHANNELS:
                x = hint(c, x, 510, "OK", "看直播");
                x = hint(c, x, 510, "→", "节目单");
                x = hint(c, x, 510, "频道 ±", "切换分组");
                x = hint(c, x, 510, "↑", "到顶部选分组");
                hint(c, x, 510, "返回", "关闭"); break;
            case PROGRAMS:
                x = hint(c, x, 510, "OK", cursor.emptyProgramSelection() ? "刷新节目单"
                        : isRestricted(cursor.guide(), cursor.row()) ? "重新尝试"
                        : Tune.canReplay(cursor.channel(), cursor.guide(), cursor.row(), now) ? "回看节目" : "看直播");
                x = hint(c, x, 510, "←", "频道");
                x = hint(c, x, 510, "→", "刷新");
                if (cursor.channel().isCctv()) hint(c, x, 510, "→ ↑", "选择日期");
                break;
            case REFRESH:
                x = hint(c, x, 510, "OK", "更新节目单");
                x = hint(c, x, 510, "←", "返回节目");
                if (cursor.channel().isCctv()) hint(c, x, 510, "↑", "选择日期");
                break;
            default:
                x = hint(c, x, 510, "OK", "选择日期");
                hint(c, x, 510, "返回", "取消");
        }
        right(c, footer, END, 510, 12.5f, fonts.regular, MUTED);
    }

    private void drawDates(Canvas c) {
        c.drawColor(0x9e00030c);
        box(c, 604, 64, 316, 415, 20, SURFACE);
        text(c, "节目日期", 630, 102, 22, fonts.strong, FROST);
        right(c, "北京时间", 893, 104, 13, fonts.regular, MUTED);
        for (int day = 0; day < dates.length; day++) {
            float y = 153 + day * 46;
            boolean focused = day == cursor.highlightedDay();
            if (focused) box(c, 617, y - 21, 290, 42, 11, FROST);
            text(c, dates[day], 632, y, 16, fonts.strong, focused ? DARK : FROST);
            if (day < 3) right(c, shortDays[day], 863, y, 13, fonts.regular, focused ? DARK_MUTED : MUTED);
            if (day == cursor.daysAgo()) glyph(c, "check", 884, y, focused ? DARK : COOL);
        }
    }
}
