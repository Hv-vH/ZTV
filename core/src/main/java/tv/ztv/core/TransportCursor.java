package tv.ztv.core;

/** Remote focus for a two-level transport bar, with the quality list on top. */
public final class TransportCursor {
    public enum Area { TIMELINE, ACTIONS, QUALITY }
    public enum Action { TOGGLE, LIVE, GUIDE, QUALITY }
    private static final Action[] LIVE = {Action.GUIDE, Action.QUALITY};
    private static final Action[] REPLAY = {Action.TOGGLE, Action.LIVE, Action.GUIDE, Action.QUALITY};
    private Action[] actions = LIVE;
    private Area area = Area.TIMELINE;
    private int count = 1, index, options, option;

    public Area area() { return area; }
    public int count() { return count; }
    public int index() { return index; }
    public int option() { return option; }
    public Action action(int i) { return actions[i]; }
    public Action selected() { return actions[index]; }

    public void reset() {
        area = Area.TIMELINE;
        index = option = 0;
    }

    public void update(boolean replay, int qualityCount) {
        Action previous = selected();
        actions = replay ? REPLAY : LIVE;
        options = Math.max(0, qualityCount);
        count = actions.length - (options > 0 ? 0 : 1);
        option = Math.max(0, Math.min(option, options - 1));
        if (area == Area.QUALITY && options == 0) area = Area.ACTIONS;
        index = 0;
        for (int i = 0; i < count; i++) if (actions[i] == previous) index = i;
    }

    public void vertical(int delta) {
        if (area == Area.QUALITY) {
            option = Math.max(0, Math.min(option + delta, options - 1));
        } else if (delta > 0 && area == Area.TIMELINE) {
            area = Area.ACTIONS;
            index = 0;
        } else if (delta < 0) {
            area = Area.TIMELINE;
        }
    }

    /** True means that this key belongs to playback, never to a button. */
    public boolean horizontal(int delta) {
        if (area == Area.TIMELINE) return true;
        if (area == Area.QUALITY) {
            if (delta < 0) closeQuality();
        } else index = Math.max(0, Math.min(index + delta, count - 1));
        return false;
    }

    public void openQuality(int selected) {
        if (area != Area.ACTIONS || selected() != Action.QUALITY || options == 0) return;
        option = Math.max(0, Math.min(selected, options - 1));
        area = Area.QUALITY;
    }

    public void closeQuality() {
        if (area == Area.QUALITY) area = Area.ACTIONS;
    }
}
