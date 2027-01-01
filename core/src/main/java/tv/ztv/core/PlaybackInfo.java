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
        shifted = previousNotice = false;
    }

    public PlaybackInfo(String raw) throws JSONException {
        if (raw == null || raw.length() > 8192) throw new JSONException("Invalid player response");
        JSONObject value = new JSONObject(raw);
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
