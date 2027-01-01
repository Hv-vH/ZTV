package tv.ztv.core;

import org.junit.Test;
import static org.junit.Assert.*;
import static tv.ztv.core.PlaybackWatchdog.Decision.*;
import static tv.ztv.core.PlaybackWatchdog.Sample;

public class PlaybackWatchdogTest {
    private final PlaybackWatchdog guard = new PlaybackWatchdog();

    @Test public void navigationWithoutAnyCallbackStillTimesOutOnce() {
        long token = guard.start(100, false);
        assertEquals(WAIT, guard.tick(24_099));
        assertEquals(FAILURE, guard.tick(24_100));
        assertFalse(guard.accepts(token));
        assertEquals(WAIT, guard.tick(99_000));
    }

    @Test public void newTuneAndBackgroundInvalidateEveryOldCallback() {
        long first = guard.start(0, false);
        long second = guard.start(23_000, false);
        assertFalse(guard.accepts(first));
        assertTrue(guard.accepts(second));
        assertEquals(WAIT, guard.tick(24_001));
        guard.stop();
        assertFalse(guard.accepts(second));
        assertEquals(WAIT, guard.tick(100_000));
    }

    @Test public void staleReadyStateCannotHideStuckPlaybackAndRetriesAreBounded() {
        guard.start(0, false);
        assertEquals(READY, guard.sample(Sample.PLAYING, 42000, 1000));
        assertEquals(BUFFERING, guard.sample(Sample.PLAYING, 42000, 6000));
        assertEquals(RECOVER, guard.sample(Sample.PLAYING, 42000, 15000));
        guard.start(16_000, true);
        guard.sample(Sample.PLAYING, 0, 17_000);
        assertEquals(FAILURE, guard.sample(Sample.ERROR, 0, 18_000));
    }

    @Test public void genuineProgressClearsShortBufferAndRearmsRecoveryAfterOneMinute() {
        guard.start(0, true);
        guard.sample(Sample.PLAYING, 100, 100);
        assertEquals(BUFFERING, guard.tick(5400));
        assertEquals(READY, guard.sample(Sample.PLAYING, 200, 5500));
        for (int t = 6500; t <= 65_500; t += 1000) {
            assertEquals(READY, guard.sample(Sample.PLAYING, t, t));
        }
        assertEquals(RECOVER, guard.tick(81_000));
    }

    @Test public void userPauseDoesNotTriggerWatchdog() {
        guard.start(0, false);
        guard.sample(Sample.PLAYING, 45, 1500);
        guard.pause(true, 2000);
        assertEquals(WAIT, guard.tick(1_000_000));
        guard.pause(false, 1_000_000);
        assertEquals(WAIT, guard.tick(1_000_010));
        assertEquals(READY, guard.sample(Sample.PLAYING, 426, 1_001_000));
    }

    @Test public void publisherRestrictionsAndUserGestureAreNeverAutoRetried() {
        guard.start(0, false);
        assertEquals(RESTRICTED, guard.sample(Sample.RESTRICTED, 0, 1000));
        guard.start(0, false);
        assertEquals(BLOCKED, guard.sample(Sample.BLOCKED, 0, 1000));
    }
}
