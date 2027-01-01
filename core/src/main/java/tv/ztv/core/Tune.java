package tv.ztv.core;

import java.net.URI;

/** A live channel or a programme opened through CCTV's public replay link. */
public final class Tune {
    public static final int MAX_DAYS_AGO = 6;
    public final Channel channel;
    public final ProgramGuide.Program program;
    public final long end;
    public final long position;
    public final String url;

    private Tune(Channel channel, ProgramGuide.Program program, long end, long position) {
        this.channel = channel;
        this.program = program;
        this.end = end;
        this.position = position;
        url = channel.page + (program == null ? "" :
                "?stime=" + position / 1000 + "&etime=" + end / 1000 + "&type=lbacks");
    }

    public static Tune live(Channel channel) { return new Tune(channel, null, 0, 0); }

    public static boolean canReplay(Channel channel, ProgramGuide guide, int index, long now) {
        if (!channel.isCctv() || guide == null || index < 0 || index >= guide.programs.size()) return false;
        long start = guide.programs.get(index).startTime;
        long end = guide.endTime(index);
        return start >= ProgramGuide.dayStart(now) - MAX_DAYS_AGO * ProgramGuide.DAY
                && end > start && end <= now;
    }

    public static Tune select(Channel channel, ProgramGuide guide, int index, long now) {
        if (!canReplay(channel, guide, index, now)) return live(channel);
        ProgramGuide.Program program = guide.programs.get(index);
        return new Tune(channel, program, guide.endTime(index), program.startTime);
    }

    /**
     * D-pad time travel is distinct from selecting a completed guide row. The left
     * edge is the programme start, the right edge is the earlier of its end and now.
     * Return this exact instance at a hard stop so the UI can bounce without tuning.
     */
    public Tune step(ProgramGuide today, int direction, long now) {
        if (!channel.isCctv() || direction == 0) return this;
        long delta = direction < 0 ? -30_000L : 30_000L;
        if (!isReplay()) {
            if (direction > 0 || today == null) return this;
            int index = today.currentIndex(now);
            if (index < 0) return this;
            ProgramGuide.Program current = today.programs.get(index);
            if (now - current.startTime < 1000) return this;
            return new Tune(channel, current, today.endTime(index), current.startTime).at(now + delta);
        }
        long time = position + delta;
        // Network and decoder latency should not leave a one-step return just behind live.
        if (direction > 0 && (time >= end || time >= now - 8000)) return live(channel);
        if (direction < 0 && position <= program.startTime) return this;
        return at(time);
    }

    public Tune at(long time) {
        if (!isReplay()) return this;
        long adjusted = Math.min(Math.max(program.startTime, end - 1000), Math.max(program.startTime, time));
        return new Tune(channel, program, end, adjusted / 1000 * 1000);
    }

    public boolean isReplay() { return program != null; }

    public boolean sameProgram(Tune other) {
        if (other == null || other.channel != channel || isReplay() != other.isReplay()) return false;
        return !isReplay() || program.startTime == other.program.startTime;
    }

    public boolean matchesPage(String address) {
        if (address == null) return false;
        try {
            URI expected = URI.create(url);
            URI actual = URI.create(address);
            if (!"https".equals(actual.getScheme()) || actual.getRawUserInfo() != null
                    || actual.getPort() != -1 || !expected.getHost().equals(actual.getHost())) return false;
            String path = actual.getRawPath();
            if (!expected.getRawPath().equals(path)
                    && !(channel.isCctv() ? ("/live/" + channel.code + "/").equals(path)
                    : (expected.getRawPath() + "/").equals(path))) return false;
            String query = actual.getRawQuery();
            return isReplay() ? expected.getRawQuery().equals(query) : query == null;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }
}
