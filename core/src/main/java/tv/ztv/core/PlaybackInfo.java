package tv.ztv.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tv.ztv.core.PlaybackWatchdog.Sample;

/** A bounded read-only snapshot of the website's native media and quality controls. */
public final class PlaybackInfo {
    public static final class Quality {
        public final String id;
        public final String label;

        Quality(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String size() {
            return id.equals("auto") ? "跟随网络" : id.matches("[0-9]+") ? id + "p" : id;
        }
    }

    public static final PlaybackInfo EMPTY = new PlaybackInfo();
    public final Sample sample;
    public final int width;
    public final int height;
    public final long time;
    public final List<Quality> choices;
    public final String selected;
    public final boolean shifted;
    public final boolean canSwitch;
    public final boolean localSeek;
    public final long bufferedBefore, bufferedAfter;
    private final boolean previousNotice;
    public final String clock;
    public final String date;
    public final String channel;

    private PlaybackInfo() {
        sample = Sample.PENDING;
        width = height = 0;
        time = 0;
        choices = Collections.emptyList();
        selected = date = clock = channel = "";
        shifted = previousNotice = localSeek = canSwitch = false;
        bufferedBefore = bufferedAfter = 0;
    }

    private static JSONObject parse(String raw) throws JSONException {
        if (raw == null || raw.length() > 8192) throw new JSONException("Invalid player response");
        return new JSONObject(raw);
    }

    /** A frame notification carries no commands. Ignore old sessions and incomplete media. */
    public static PlaybackInfo frame(String message, long token) throws JSONException {
        if (token <= 0 || message == null || message.length() > 8212) return null;
        String prefix = token + ":";
        if (!message.startsWith(prefix)) return null;
        JSONObject value = parse(message.substring(prefix.length()));
        if (!"playing".equals(value.opt("state")) || !(value.opt("channel") instanceof String)
                || !(value.opt("shift") instanceof Boolean) || !integer(value.opt("width"), 1, 16384)
                || !integer(value.opt("height"), 1, 16384) || !integer(value.opt("time"), 0, Long.MAX_VALUE)) {
            return null;
        }
        PlaybackInfo info = new PlaybackInfo(value);
        return info.channel.matches("cctv[a-z0-9]{1,12}") ? info : null;
    }

    private static boolean integer(Object value, long min, long max) {
        if (!(value instanceof Number)) return false;
        double n = ((Number) value).doubleValue();
        return n >= min && n <= max && n == Math.floor(n);
    }

    public PlaybackInfo(String raw) throws JSONException {
        this(parse(raw));
    }

    private PlaybackInfo(JSONObject value) {
        switch (value.optString("state")) {
            case "playing": sample = Sample.PLAYING; break;
            case "error": sample = Sample.ERROR; break;
            case "blocked": sample = Sample.BLOCKED; break;
            case "restricted": sample = Sample.RESTRICTED; break;
            default: sample = Sample.PENDING;
        }
        time = value.optLong("time");
        width = value.optInt("width");
        height = value.optInt("height");
        String selection = value.optString("selected", "").trim();
        selected = selection.length() > 8 ? "" : selection;
        shifted = value.optBoolean("shift");
        canSwitch = value.optBoolean("canSwitch");
        localSeek = shifted && value.optBoolean("localSeek");
        bufferedBefore = Math.max(0, Math.min(ProgramGuide.DAY, value.optLong("before")));
        bufferedAfter = Math.max(0, Math.min(ProgramGuide.DAY, value.optLong("after")));
        previousNotice = value.optBoolean("previousNotice");
        clock = value.optString("clock", "");
        date = value.optString("date", "");
        channel = value.optString("channel", "");
        JSONArray array = value.optJSONArray("choices");
        if (array == null || array.length() == 0) {
            choices = Collections.emptyList();
            return;
        }
        List<Quality> list = new ArrayList<>();
        for (int i = 0; i < Math.min(10, array.length()); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id", "");
            String label = item.optString("label", "");
            if (!validId(id) || label.isEmpty() || label.length() > 8) continue;
            boolean duplicate = false;
            for (Quality other : list) if (other.id.equals(id)) duplicate = true;
            if (!duplicate) list.add(new Quality(id, label));
        }
        choices = Collections.unmodifiableList(list);
    }

    public static boolean validId(String id) {
        return id != null && (id.equals("auto") || id.equalsIgnoreCase("4K") || id.matches("[0-9]{3,4}"));
    }

    public boolean isSelected(String id) {
        for (Quality q : choices) if (q.id.equals(id) && q.label.equals(selected)) return true;
        return false;
    }

    // A previous slot's notice can remain in the player through a second refusal.
    // Ask the new programme page to decide instead of treating stale text as a verdict.
    public boolean needsFreshPage(long elapsedMs) {
        return sample == Sample.PENDING && previousNotice && elapsedMs >= 1500;
    }

    public boolean matches(Tune tune, boolean switching, boolean first) {
        if (tune.channel.isCctv() && (switching || !channel.isEmpty()) && !tune.channel.code.equals(channel)) {
            return false;
        }
        if (tune.isReplay() != shifted) return false;
        return !shifted || !first || ReplayTime.matches(tune, date, clock);
    }

    public long replayPosition(Tune tune) {
        if (!shifted || !tune.isReplay()) return tune.position;
        long point = ReplayTime.instant(tune.position, date, clock);
        if (point < 0 && tune.end >= ProgramGuide.nextDayStart(tune.position)) {
            point = ReplayTime.instant(tune.end, date, clock);
        }
        return point >= tune.program.startTime ? Math.min(point, tune.end) : tune.position;
    }
}
