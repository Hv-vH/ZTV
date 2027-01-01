package tv.ztv.core;

import static tv.ztv.core.Channel.ALL;

/** TV navigation is independent of WebView focus, row recycling and view recreation. */
public final class GuideCursor {
    public enum Area { CHANNELS, NETWORK, PROGRAMS, REFRESH, DATE, CALENDAR }
    private Area area = Area.CHANNELS;
    private int index;
    private int lastLocal = Channel.DEFAULT_INDEX;
    private int lastCctv = Channel.FIRST_CCTV;
    private int daysAgo;
    private int highlightedDay;
    private long broadcastDay;
    private ProgramGuide guide;
    private int row;
    private ProgramGuide.Program anchor;
    private boolean followNow = true;

    public void open(Tune playing, long now) {
        area = Area.CHANNELS;
        broadcastDay = ProgramGuide.dayStart(now);
        choose(Channel.indexOf(playing.channel.code));
        if (playing.isReplay()) {
            daysAgo = (int) Math.min(Tune.MAX_DAYS_AGO,
                    Math.max(0, (broadcastDay - ProgramGuide.dayStart(playing.position)) / ProgramGuide.DAY));
            anchor = playing.program;
            followNow = false;
        }
    }

    public Channel channel() { return ALL.get(index); }
    public int index() { return index; }
    public Area area() { return area; }
    public int daysAgo() { return daysAgo; }
    public int highlightedDay() { return highlightedDay; }
    public int row() { return row; }
    public ProgramGuide guide() { return guide; }
    public boolean browsingChannels() { return area == Area.CHANNELS || area == Area.NETWORK; }
    public int firstIndex() { return channel().isCctv() ? Channel.FIRST_CCTV : 0; }
    public int count() { return channel().isCctv() ? ALL.size() - firstIndex() : Channel.FIRST_CCTV; }

    public void rollover(long now) {
        if (ProgramGuide.dayStart(now) != broadcastDay) {
            broadcastDay = ProgramGuide.dayStart(now);
            choose(index);
            if (area == Area.CALENDAR) area = Area.PROGRAMS;
        }
    }

    public void bind(ProgramGuide next, long now) {
        if (next == null) return;
        if (!ProgramGuide.dateAt(broadcastDay - daysAgo * ProgramGuide.DAY).equals(next.date)) return;
        if (next == guide && !followNow) return;
        guide = next;
        int initial = daysAgo == 0 ? next.suggestedIndex(now) : 0;
        row = followNow ? initial : next.find(anchor, initial);
        if (!followNow) remember();
    }

    private void remember() {
        followNow = false;
        if (guide != null && !guide.programs.isEmpty()) anchor = guide.programs.get(row);
    }

    private void resetGuide() {
        guide = null;
        anchor = null;
        row = 0;
        followNow = true;
    }

    private void choose(int i) {
        index = i;
        if (channel().isCctv()) lastCctv = index;
        else lastLocal = index;
        daysAgo = 0;
        resetGuide();
    }

    public void jumpToNetwork(boolean national) {
        area = Area.CHANNELS;
        network(national);
    }

    private void network(boolean national) {
        if (national != channel().isCctv()) choose(national ? lastCctv : lastLocal);
    }

    public void horizontal(int delta) {
        switch (area) {
            case NETWORK:
                network(delta > 0);
                break;
            case CHANNELS:
                if (delta > 0) area = Area.PROGRAMS;
                break;
            case PROGRAMS:
                if (delta > 0) remember();
                area = delta > 0 ? Area.REFRESH : Area.CHANNELS;
                break;
            case REFRESH:
                if (delta < 0) area = Area.PROGRAMS;
                break;
            case DATE:
                area = delta < 0 ? Area.PROGRAMS : Area.REFRESH;
                break;
            case CALENDAR:
                if (delta < 0) area = Area.DATE;
                break;
        }
    }

    public void vertical(int delta) {
        switch (area) {
            case NETWORK:
                if (delta > 0) area = Area.CHANNELS;
                break;
            case CHANNELS:
                if (index == firstIndex() && delta < 0) area = Area.NETWORK;
                else choose(firstIndex() + (index - firstIndex() + delta + count()) % count());
                break;
            case PROGRAMS:
                if (row == 0 && delta < 0) {
                    area = channel().isCctv() ? Area.DATE : Area.REFRESH;
                } else if (guide != null && !guide.programs.isEmpty()) {
                    row = Math.max(0, Math.min(row + delta, guide.programs.size() - 1));
                    remember();
                }
                break;
            case REFRESH:
                if (delta < 0 && channel().isCctv()) area = Area.DATE;
                if (delta > 0) area = Area.PROGRAMS;
                break;
            case DATE:
                if (delta > 0) area = Area.PROGRAMS;
                break;
            case CALENDAR:
                highlightedDay = Math.max(0, Math.min(Tune.MAX_DAYS_AGO, highlightedDay + delta));
                break;
        }
    }

    /** Returns true when OK handled a local control. Refresh and playback belong to the host. */
    public boolean confirmControl() {
        if (area == Area.NETWORK) {
            area = Area.CHANNELS;
        } else if (area == Area.DATE) {
            highlightedDay = daysAgo;
            area = Area.CALENDAR;
        } else if (area == Area.CALENDAR) {
            if (daysAgo != highlightedDay) {
                daysAgo = highlightedDay;
                resetGuide();
            }
            area = Area.PROGRAMS;
        } else {
            return false;
        }
        return true;
    }

    public void showCalendar() {
        if (!channel().isCctv()) return;
        area = Area.CALENDAR;
        highlightedDay = daysAgo;
    }

    public boolean emptyProgramSelection() {
        return area == Area.PROGRAMS && (guide == null || guide.programs.isEmpty());
    }

    public Tune selection(long now) {
        if (emptyProgramSelection()) throw new IllegalStateException("No programme to select");
        return area == Area.PROGRAMS ? Tune.select(channel(), guide, row, now) : Tune.live(channel());
    }

    /** False asks the host to close the guide. */
    public boolean back() {
        if (area == Area.CHANNELS) return false;
        if (area == Area.CALENDAR) area = Area.PROGRAMS;
        else area = Area.CHANNELS;
        return true;
    }
}
