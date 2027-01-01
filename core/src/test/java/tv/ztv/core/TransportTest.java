package tv.ztv.core;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;
import static tv.ztv.core.TransportCursor.Action.*;
import static tv.ztv.core.TransportCursor.Area.*;

public class TransportTest {
    private final Tune news = Tune.live(Channel.byCode("cctv13"));
    private final ProgramGuide guide = new ProgramGuide(ProgramGuide.dateAt(DAY), Arrays.asList(
            new ProgramGuide.Program("新闻", DAY, HOUR),
            new ProgramGuide.Program("访谈", DAY + HOUR, HOUR)));
    private final long now = DAY + HOUR + 525_984;

    @Test public void bothLocalDirectionsBounceAndNeverCreateAReplay() {
        for (Channel channel : Channel.ALL) {
            if (channel.isCctv()) continue;
            Tune local = Tune.live(channel);
            assertSame(local, local.step(guide, -1, now));
            assertSame(local, local.step(guide, 1, now));
        }
    }

    @Test public void rewindCurrentSlotLeavesGuideSelectionLive() {
        assertFalse(Tune.select(news.channel, guide, 1, now).isReplay());
        assertSame(news, news.step(guide, 1, now));
        Tune behind = news.step(guide, -1, now);
        assertTrue(behind.isReplay());
        assertEquals("访谈", behind.program.title);
        assertEquals(DAY + HOUR + 495_000, behind.position);
        assertEquals(DAY + 2 * HOUR, behind.end);
        assertEquals(DAY + HOUR + 465_000, behind.step(null, -1, now).position);
        assertFalse(behind.step(null, 1, now - 984).isReplay());
    }

    @Test public void aNewProgrammeNeverSeeksIntoThePreviousOne() {
        long start = DAY + HOUR;
        assertSame(news, news.step(guide, -1, start));
        assertSame(news, news.step(guide, -1, start + 999));
        Tune beginning = news.step(guide, -1, start + 12_500);
        assertEquals(start, beginning.position);
        assertSame(beginning, beginning.step(null, -1, start + 13_000));
        assertFalse(beginning.step(null, 1, start + 13_000).isReplay());
    }

    @Test public void aSingleStepReturnsToLiveDespiteDecoderDelay() {
        Tune behind = news.step(guide, -1, now);
        assertFalse(behind.step(guide, 1, now + 5_000).isReplay());
        assertTrue(behind.step(guide, 1, now + 10_000).isReplay());
        assertTrue(behind.step(guide, -1, now).step(guide, 1, now).isReplay());
    }

    @Test public void staleOrMissingGuideCannotGuessAnEarlierSlot() {
        assertSame(news, news.step(null, -1, now));
        assertSame(news, news.step(guide, -1, DAY + 2 * HOUR));
        assertSame(news, news.step(guide, -1, now + ProgramGuide.DAY));
    }

    @Test public void completedProgrammeAcceptsBothDirectionsAndStopsAtItsOwnStart() {
        Tune first = Tune.select(news.channel, guide, 0, now);
        assertSame(first, first.step(guide, -1, now));
        Tune next = first.step(guide, 1, now);
        assertEquals(DAY + 30_000, next.position);
        assertEquals(DAY, next.step(guide, -1, now).position);
        assertFalse(first.at(DAY + HOUR - 25_000).step(guide, 1, now).isReplay());
    }

    @Test public void openingAndReturningFromButtonsAlwaysFocusesTheThumb() {
        TransportCursor c = new TransportCursor();
        for (boolean replay : new boolean[]{true, false}) {
            c.reset();
            c.update(replay, 4);
            assertEquals(TIMELINE, c.area());
            assertTrue(c.horizontal(-1));
            assertTrue(c.horizontal(1));
            c.vertical(1);
            assertEquals(ACTIONS, c.area());
            assertEquals(replay ? TOGGLE : GUIDE, c.selected());
            assertFalse(c.horizontal(-1));
            assertEquals(0, c.index());
            assertFalse(c.horizontal(1));
            assertEquals(replay ? LIVE : TransportCursor.Action.QUALITY, c.selected());
            c.vertical(-1);
            assertTrue(c.horizontal(-1));
            assertEquals(TIMELINE, c.area());
        }
    }

    @Test public void qualityIsIsolatedFromTheTimelineEvenWhenOptionsChange() {
        TransportCursor c = new TransportCursor();
        c.update(false, 4);
        c.vertical(1);
        c.horizontal(1);
        c.openQuality(2);
        c.vertical(1);
        c.vertical(1);
        assertEquals(3, c.option());
        c.update(true, 2);
        assertEquals(1, c.option());
        assertEquals(TransportCursor.Area.QUALITY, c.area());
        assertFalse(c.horizontal(1));
        assertFalse(c.horizontal(-1));
        assertEquals(ACTIONS, c.area());
        assertEquals(TransportCursor.Action.QUALITY, c.selected());
        c.openQuality(0);
        c.update(true, 0);
        assertEquals(ACTIONS, c.area());
        assertEquals(3, c.count());
        c.reset();
        assertEquals(TIMELINE, c.area());
    }
}
