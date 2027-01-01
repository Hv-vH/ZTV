package tv.ztv.core;

/**
 * Playback decisions use elapsed time, never a callback count. The host also calls tick
 * independently of the page so that a missing navigation or JavaScript callback times out.
 */
public final class PlaybackWatchdog {
    public enum Decision { WAIT, READY, BUFFERING, RECOVER, FAILURE, BLOCKED, RESTRICTED }
    public enum Sample { PENDING, PLAYING, ERROR, BLOCKED, RESTRICTED }
    private static final long START_MS = 24_000;
    private static final long BUFFER_MS = 5_000;
    private static final long STALL_MS = 14_000;
    private static final long HEALTHY_MS = 60_000;

    private boolean active;
    private boolean ready;
    private boolean paused;
    private boolean retried;
    private long began;
    private long advanced;
    private long healthy;
    private long position = -1;
    private long generation;

    public long start(long now, boolean recovery) {
        generation++;
        active = true;
        ready = false;
        paused = false;
        retried = recovery;
        began = advanced = healthy = now;
        position = -1;
        return generation;
    }

    public void stop() {
        generation++;
        active = false;
    }

    public boolean accepts(long token) { return active && generation == token; }

    public void pause(boolean value, long now) {
        paused = value;
        advanced = healthy = now;
    }

    public Decision sample(Sample status, long positionMs, long now) {
        if (!active || paused) return Decision.WAIT;
        switch (status) {
            case RESTRICTED: return finish(Decision.RESTRICTED);
            case BLOCKED: return finish(Decision.BLOCKED);
            case ERROR: return fail();
            case PLAYING:
                if (!ready || positionMs != position) {
                    if (!ready || now - advanced >= BUFFER_MS) healthy = now;
                    ready = true;
                    position = positionMs;
                    advanced = now;
                    if (now - healthy >= HEALTHY_MS) retried = false;
                    return Decision.READY;
                }
                break;
            default:
                break;
        }
        return tick(now);
    }

    public Decision tick(long now) {
        if (!active || paused) return Decision.WAIT;
        if (!ready) return now - began >= START_MS ? fail() : Decision.WAIT;
        long stalled = now - advanced;
        if (stalled >= STALL_MS) return fail();
        return stalled >= BUFFER_MS ? Decision.BUFFERING : Decision.WAIT;
    }

    private Decision fail() {
        return finish(retried || !ready ? Decision.FAILURE : Decision.RECOVER);
    }

    private Decision finish(Decision result) {
        stop();
        return result;
    }
}
