package tv.ztv.core;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;

public class ProgramAvailabilityTest {
    private final Channel channel = Channel.byCode("cctv8");
    private final ProgramGuide day = new ProgramGuide("20261022", Arrays.asList(
            new ProgramGuide.Program("剧集", DAY, HOUR),
            new ProgramGuide.Program("新闻", DAY + HOUR, HOUR)));
    private final ProgramAvailability availability = new ProgramAvailability();

    @Test public void lateGuideIdentifiesRestrictedSlotAndExpiresAtBoundary() {
        availability.update(Tune.live(channel), true, DAY + 10);
        assertFalse(availability.restricted(channel, null, 0, DAY + 10));
        assertTrue(availability.restricted(channel, day, 0, DAY + 20));
        assertFalse(availability.restricted(Channel.byCode("cctv1"), day, 0, DAY + 20));
        assertFalse(availability.liveSlotChanged(channel, day, DAY + HOUR - 1));
        assertTrue(availability.liveSlotChanged(channel, day, DAY + HOUR));
        assertFalse(availability.restricted(channel, day, 0, DAY + HOUR));
        assertFalse(availability.restricted(channel, day, 1, DAY + HOUR));
        availability.update(Tune.live(channel), false, DAY + HOUR);
        assertFalse(availability.liveSlotChanged(channel, day, DAY + HOUR + 100));
    }

    @Test public void replayAndLiveRefusalsAreIndependent() {
        Tune replay = Tune.select(channel, day, 0, DAY + HOUR);
        availability.update(replay, true, DAY + HOUR);
        availability.update(Tune.live(channel), false, DAY + HOUR + 10);
        assertTrue(availability.restricted(channel, day, 0, DAY + HOUR + 10));
        assertFalse(availability.restricted(channel, day, 1, DAY + HOUR + 10));
        availability.update(replay, false, DAY + HOUR + 20);
        assertFalse(availability.restricted(channel, day, 0, DAY + HOUR + 20));
    }

    @Test public void midnightReopensARestrictedChannelEvenWithoutASchedule() {
        availability.update(Tune.live(channel), true, DAY + HOUR);
        assertFalse(availability.liveSlotChanged(channel, null, DAY + 2 * HOUR));
        assertTrue(availability.liveSlotChanged(channel, null, DAY + ProgramGuide.DAY));
    }
}
