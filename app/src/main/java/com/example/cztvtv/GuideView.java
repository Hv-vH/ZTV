package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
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
import tv.ztv.core.Spring;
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
    private final ViewingStage viewingStage;
    private final FocusLens focus = new FocusLens(this);
    private final FocusLens dateFocus = new FocusLens(this);
    private final Spring channelScroll = motion.spring(36, .90, .001);
    private final Spring programScroll = motion.spring(36, .90, .001);
    private final Spring network = motion.spring(33, .82, .001);
    private final Spring calendar = motion.spring(26, .91, .001);
    private final Spring refresh = motion.spring(23, .92, .06);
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
    private int networkStart = -1;
    private int programChannel = -1;
    private int programDay = -1;
    private float dateWidth;
    private String dateLabel;
    private String footer;
    private long menuKeyTime;
    private long revealTime;
    private long firstTravelMs;
    private final ArrayDeque<String> measurements = BuildConfig.DEBUG ? new ArrayDeque<>() : null;
    private final ProgramAvailability availability;
    private WebPlayer.Stage stage;

    GuideView(Context context, Fonts fonts, ProgramGuideManager manager,
              ProgramAvailability availability, ViewingStage viewingStage) {
        super(context, fonts, 20);
        this.viewingStage = viewingStage;
        this.manager = manager;
        this.availability = availability;
        for (int i = 0; i < badges.length; i++) {
            badges[i] = (i < 9 ? "0" : "") + (i + 1);
        }
    }

    void show(Tune tune, WebPlayer.Stage stage, long eventTime) {
        watch(tune, stage);
        cursor.open(tune, now);
        if (getVisibility() != VISIBLE) {
            channelStart = programStart = -1;
            calendar.snap(0);
        }
        if (BuildConfig.DEBUG) {
            menuKeyTime = revealTime = eventTime;
            firstTravelMs = -1;
        }
        update();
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

    void update() {
        now = System.currentTimeMillis();
        cursor.rollover(now);
        ProgramGuideManager.State state = manager.state(cursor.channel().code, cursor.daysAgo());
        cursor.bind(state.guide(), now);
        ProgramGuide g = cursor.guide();
        int oldChannels = channelStart, oldPrograms = programStart;
        channelStart = cursor.firstIndex() + viewport(cursor.index() - cursor.firstIndex(), cursor.count());
        programStart = g == null ? 0 : viewport(cursor.row(), g.programs.size());
        boolean first = oldChannels < 0;
        boolean newGroup = networkStart != cursor.firstIndex();
        boolean changed = cursor.index() != programChannel || cursor.daysAgo() != programDay;
        if (first || newGroup || Math.abs(oldChannels - channelStart) > 2) channelScroll.snap(channelStart);
        else channelScroll.to(channelStart);
        if (first || changed || Math.abs(oldPrograms - programStart) > 2) programScroll.snap(programStart);
        else programScroll.to(programStart);
        networkStart = cursor.firstIndex();
        programChannel = cursor.index();
        programDay = cursor.daysAgo();
        int tab = cursor.channel().isCctv() ? 1 : 0;
        if (first) network.snap(tab);
        else network.to(tab);
        if (dateStart != ProgramGuide.dayStart(now)) {
            dateStart = ProgramGuide.dayStart(now);
            for (int i = 0; i < dates.length; i++) dates[i] = ProgramGuide.displayDayLabel(dateStart - i * ProgramGuide.DAY);
            today = dates[0];
        }
        clock = ProgramGuide.displayTime(now);
        for (int i = Math.max(networkStart, channelStart - 3);
             i < Math.min(networkStart + cursor.count(), channelStart + VISIBLE_ROWS + 3); i++) {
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
            if (open()) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        dateLabel = cursor.daysAgo() == 0 ? "今天" : dates[cursor.daysAgo()];
        dateWidth = width(dateLabel, 14, fonts.regular) + 48;
        placeFocus(first, count);
        if (open()) motion.start();
        invalidate();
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

    private void placeFocus(boolean first, int count) {
        boolean datesOpen = cursor.area() == CALENDAR;
        calendar.to(datesOpen ? 1 : 0);
        if (datesOpen) {
            dateFocus.place(617, 153 + cursor.highlightedDay() * 46, 290, 42, calendar.value() == 0);
        }
        switch (cursor.area()) {
            case NETWORK:
                focus.place(X - 9 + network.target() * 85, 201, 81, 34, first); break;
            case REFRESH:
                focus.place(END - 75, 201, 77, 34, first); break;
            case DATE: case CALENDAR:
                focus.place(END - 86 - dateWidth, 201, dateWidth, 34, first); break;
            case PROGRAMS:
                if (count == 0) focus.place(500, 344, 268, 46, first);
                else focus.place(GUIDE_X - 8, FIRST_Y + STEP * (cursor.row() - programStart),
                        END - GUIDE_X + 8, 46, first);
                break;
            default:
                focus.place(X - 8, FIRST_Y + STEP * (cursor.index() - channelStart), DIVIDER - X - 12, 46, first);
        }
    }

    void move(boolean horizontal, int delta) {
        GuideCursor.Area area = cursor.area();
        int index = cursor.index(), row = cursor.row(), day = cursor.highlightedDay();
        if (horizontal) cursor.horizontal(delta);
        else cursor.vertical(delta);
        if (cursor.area() == area && cursor.index() == index && cursor.row() == row && cursor.highlightedDay() == day) {
            edge(horizontal, delta);
        }
        update();
    }

    void refreshPressed() {
        if (!refresh.moving()) refresh.snap(0);
        refresh.to(360);
        motion.start();
    }

    @Override void transition(float amount) {
        viewingStage.preview(amount);
        setAlpha(Math.max(.025f, smooth((amount - .08f) / .89f)));
    }

    @Override void drawScreen(Canvas c) {
        int page = c.save();
        float distance = 1 - presence.value();
        if (distance > 0) viewingStage.keepPreviewClear(c);
        c.translate(-26 * distance, 0);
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
        c.translate(26 * distance, distance * 68);
        glass.sheet(c, 21, 177, 918, 311, 24, distance);
        box(c, X, 225, END - X, .6f, 0, LINE);
        box(c, DIVIDER, 238, .5f, 236, 0, LINE);
        if (cursor.area() != NETWORK) box(c, X + 85 * network.value(), 222, 32, 2.5f, 1, COOL);
        drawRows(c, false);
        float flow = cursor.area() == CHANNELS ? channelScroll.speed() :
                cursor.area() == PROGRAMS ? programScroll.speed() : 0;
        focus.draw(c, 15, 1, flow);
        int glassInk = focus.clip(c);
        drawRows(c, true);
        c.restoreToCount(glassInk);
        drawFooter(c);
        c.restoreToCount(page);
        if (calendar.value() > 0) drawDates(c);
        if (BuildConfig.DEBUG && menuKeyTime != 0) {
            measure("VeluneMenu", "keyToDrawMs=" + (SystemClock.uptimeMillis() - menuKeyTime));
            menuKeyTime = 0;
        }
        if (BuildConfig.DEBUG && revealTime != 0 && open()) {
            long elapsed = SystemClock.uptimeMillis() - revealTime;
            if (firstTravelMs < 0 && presence.value() >= .01f) firstTravelMs = elapsed;
            if (presence.value() >= .9f) {
                measure("VeluneMenu", "travelMs=" + firstTravelMs + " reveal90Ms=" + elapsed);
                revealTime = 0;
            }
        }
    }

    private void drawRows(Canvas c, boolean ink) {
        if (!ink || focus.covers(X - 10, 201, END - X + 15, 36)) drawHeadings(c, ink);
        int save = c.save();
        c.clipRect(23, 229, 937, 483);
        float offset = channelScroll.value();
        int start = Math.max(networkStart, (int) Math.floor(offset));
        int finish = Math.min(networkStart + cursor.count(), start + VISIBLE_ROWS + 1);
        for (int index = start; index < finish; index++) {
            float y = FIRST_Y + STEP * (index - offset);
            if (!ink || focus.covers(X - 8, y, DIVIDER - X - 12, 46)) drawChannel(c, index, y, ink);
        }
        if (!ink || focus.covers(GUIDE_X - 8, 356, END - GUIDE_X + 8, 258)) drawSchedule(c, ink);
        c.restoreToCount(save);
    }

    private void drawHeadings(Canvas c, boolean ink) {
        boolean national = cursor.channel().isCctv();
        for (int i = 0; i < 2; i++) {
            boolean selected = (i == 1) == national;
            float x = X + i * 85;
            text(c, i == 0 ? "浙江" : "央视", x, 201, 17, fonts.strong,
                    ink ? DARK : selected ? FROST : MUTED);
            text(c, GROUP_COUNTS[i], x + 43, 202, 12, fonts.numeric,
                    ink ? DARK_MUTED : selected ? COOL : DIM);
        }
        fit(c, cursor.channel().title, GUIDE_X, 201, 278, 18, fonts.strong, ink ? DARK : FROST);
        if (national) {
            glyph(c, "calendar", END - 69 - dateWidth, 201, ink ? DARK : MUTED);
            text(c, dateLabel, END - 54 - dateWidth, 201, 14, fonts.regular, ink ? DARK : FROST);
            box(c, END - 81, 193, .6f, 16, .3f, LINE);
        } else right(c, "今天", END - 95, 201, 14, fonts.regular, ink ? DARK : MUTED);
        int save = c.save();
        c.rotate(refresh.value(), END - 55, 201);
        glyph(c, "refresh", END - 55, 201, ink ? DARK : MUTED);
        c.restoreToCount(save);
        text(c, "刷新", END - 40, 201, 14, fonts.regular, ink ? DARK : FROST);
    }

    private void drawChannel(Canvas c, int index, float y, boolean focused) {
        Channel channel = Channel.ALL.get(index);
        boolean active = watching.channel == channel && (stage == WebPlayer.Stage.PLAYING
                || stage == WebPlayer.Stage.PAUSED);
        if (!focused && cursor.index() == index && cursor.area() != CHANNELS) {
            glass.button(c, X - 8, y - 23, DIVIDER - X - 12, 46, 14);
        }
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

    private void drawSchedule(Canvas c, boolean focused) {
        ProgramGuide g = cursor.guide();
        if (g == null || g.programs.isEmpty()) {
            ProgramGuideManager.State state = manager.state(cursor.channel().code, cursor.daysAgo());
            String msg = state.loading() || state.lastAttemptMissing() ? "正在获取节目单…"
                    : state.failed() ? "节目单暂时无法获取" : "当天暂无节目";
            center(c, msg, 634, 344, 18, fonts.strong, focused ? DARK : FROST);
            center(c, "可继续切台，或按右键选择刷新", 634, 384, 13, fonts.regular, focused ? DARK_MUTED : MUTED);
            return;
        }
        int current = g.currentIndex(now);
        float offset = programScroll.value();
        int first = Math.max(0, (int) Math.floor(offset));
        int last = Math.min(g.programs.size(), first + VISIBLE_ROWS + 1);
        for (int index = first; index < last; index++) {
            float y = FIRST_Y + (index - offset) * STEP;
            if (focused && !focus.covers(GUIDE_X - 8, y, END - GUIDE_X + 8, 46)) continue;
            ProgramGuide.Program p = g.programs.get(index);
            boolean live = current == index && !isRestricted(g, index);
            boolean past = g.endTime(index) <= now;
            int time = focused ? DARK_MUTED : live ? COOL : MUTED;
            int title = focused ? DARK : live ? FROST : past ? 0xffb4bdcb : 0xffdbe1ec;
            text(c, ProgramGuide.displayTime(p.startTime), GUIDE_X + 5, y - 8, 15, fonts.numeric, time);
            text(c, ProgramGuide.displayEnd(p.startTime, g.endTime(index)), GUIDE_X + 5, y + 10, 11.5f, fonts.numeric,
                    focused ? DARK_MUTED : DIM);
            float x = GUIDE_X + 73;
            multiline(c, p.title, x, y, END - x - 86, 16, live ? fonts.strong : fonts.regular,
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
        int save = expand(c, calendar.value(), END - 86 - dateWidth, 201, dateWidth,
                604, 64, 316, 415, true);
        text(c, "节目日期", 630, 102, 22, fonts.strong, FROST);
        right(c, "北京时间", 893, 104, 13, fonts.regular, MUTED);
        dateLabels(c, false);
        dateFocus.draw(c, 15, 1);
        dateFocus.clip(c);
        dateLabels(c, true);
        c.restoreToCount(save);
    }

    private void dateLabels(Canvas c, boolean focused) {
        for (int day = 0; day < dates.length; day++) {
            float y = 153 + day * 46;
            if (focused && !dateFocus.covers(617, y, 290, 42)) continue;
            text(c, dates[day], 632, y, 16, fonts.strong, focused ? DARK : FROST);
            if (day < 3) right(c, shortDays[day], 863, y, 13, fonts.regular, focused ? DARK_MUTED : MUTED);
            if (day == cursor.daysAgo()) glyph(c, "check", 884, y, focused ? DARK : COOL);
        }
    }
}
