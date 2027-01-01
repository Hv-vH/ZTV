package tv.ztv.core;

/**
 * Bridges CCTV's broadcast clock and the relative clock of the current media buffer.
 * The web controls can lag one or more seconds after a seek. Once anchored, follow
 * actual media time, including pauses. Fall back to the broadcaster after a reload.
 */
public final class ReplayCursor {
    private long media = -1;
    private long wall;
    private boolean local;

    public void reset() {
        media = -1;
        wall = 0;
        local = false;
    }

    public long update(Tune tune, PlaybackInfo info) {
        if (!tune.isReplay()) return 0;
        long reported = info.replayPosition(tune);
        if (media < 0 || info.time < media || local != info.localSeek) {
            local = info.localSeek;
            media = Math.max(0, info.time);
            wall = local ? tune.position : reported;
        }
        long projected = wall + Math.max(0, info.time - media);
        if (!local && Math.abs(projected - reported) > 4000 && reported != tune.position) {
            media = info.time;
            wall = projected = reported;
        }
        return Math.max(tune.program.startTime, Math.min(tune.end, projected));
    }
}
