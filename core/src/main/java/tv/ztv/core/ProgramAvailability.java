package tv.ztv.core;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** A provider refusal is scoped to a time slot and mode, never an entire station. */
public final class ProgramAvailability {
    private final Map<String, Long> live = new HashMap<>();
    private final Map<String, Boolean> replay = new LinkedHashMap<String, Boolean>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 128;
        }
    };

    public void update(Tune tune, boolean restricted, long now) {
        String channel = tune.channel.code;
        if (tune.isReplay()) {
            String id = channel + "/" + tune.program.startTime;
            if (restricted) replay.put(id, true);
            else replay.remove(id);
        } else if (restricted) {
            live.put(channel, now);
        } else {
            live.remove(channel);
        }
    }

    public boolean restricted(Channel channel, ProgramGuide guide, int index, long now) {
        if (guide == null || index < 0 || index >= guide.programs.size()) return false;
        long start = guide.programs.get(index).startTime;
        if (start > now) return false;
        if (now >= guide.endTime(index)) {
            return !replay.isEmpty() && replay.containsKey(channel.code + "/" + start);
        }
        Long failure = live.get(channel.code);
        return failure != null && failure >= start && failure < guide.endTime(index);
    }

    /** Retry once when the broadcaster moves to the next programme, including after midnight. */
    public boolean liveSlotChanged(Channel channel, ProgramGuide guide, long now) {
        Long failure = live.get(channel.code);
        if (failure == null || now <= failure) return false;
        if (ProgramGuide.dayStart(now) != ProgramGuide.dayStart(failure)) return true;
        if (guide == null) return false;
        int current = guide.currentIndex(now);
        return current >= 0 && guide.programs.get(current).startTime > failure;
    }
}
