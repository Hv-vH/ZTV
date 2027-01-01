package tv.ztv.core;

import org.junit.Test;
import java.util.Arrays;

import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;
import static tv.ztv.core.GuideCursor.Area.*;

public class GuideCursorTest {
    private final Channel cctv = Channel.byCode("cctv1");
    private final Channel zhejiang = Channel.byCode("106");
    private final long now = DAY + HOUR + 300_000;
    private final GuideCursor cursor = new GuideCursor();
    private final ProgramGuide guide = new ProgramGuide("20261022", Arrays.asList(
            new ProgramGuide.Program("晨报", DAY, HOUR),
            new ProgramGuide.Program("纪录片", DAY + HOUR, HOUR),
            new ProgramGuide.Program("夜间新闻", DAY + 2 * HOUR, HOUR)));

    @Test public void rightAndLeftStopAtEdgesAndPreserveSelectedProgramAcrossRefresh() {
        cursor.open(Tune.live(zhejiang), now);
        cursor.bind(guide, now);
        cursor.horizontal(-1);
        assertEquals(CHANNELS, cursor.area());
        cursor.horizontal(1);
        assertEquals(1, cursor.row());
        cursor.vertical(1);
        cursor.horizontal(1);
        cursor.horizontal(1);
        assertEquals(REFRESH, cursor.area());
        cursor.bind(new ProgramGuide("20261022", guide.programs.subList(1, 3)), now);
        cursor.horizontal(-1);
        assertEquals(PROGRAMS, cursor.area());
        assertEquals(1, cursor.row());
        assertEquals("夜间新闻", cursor.guide().programs.get(cursor.row()).title);
        assertTrue(cursor.selection(now).sameProgram(Tune.live(zhejiang)));
        cursor.horizontal(-1);
        assertEquals(CHANNELS, cursor.area());
        assertFalse(cursor.back());
    }

    @Test public void pastProgramsOnlyStartReplayOnCctv() {
        for (Channel channel : Arrays.asList(zhejiang, cctv)) {
            cursor.open(Tune.live(channel), now);
            cursor.bind(guide, now);
            cursor.horizontal(1);
            cursor.vertical(-1);
            assertEquals(channel == cctv, cursor.selection(now).isReplay());
            assertTrue(cursor.back());
            assertFalse(cursor.back());
        }
    }

    @Test public void datePickerIsBoundedAndDiscardsLateResponses() {
        cursor.open(Tune.live(cctv), now);
        cursor.bind(guide, now);
        cursor.horizontal(1);
        cursor.horizontal(1);
        cursor.vertical(-1);
        assertEquals(DATE, cursor.area());
        assertTrue(cursor.confirmControl());
        for (int i = 0; i < 8; i++) cursor.vertical(1);
        assertEquals(6, cursor.highlightedDay());
        assertTrue(cursor.confirmControl());
        assertEquals(PROGRAMS, cursor.area());
        assertEquals(6, cursor.daysAgo());
        cursor.bind(guide, now);
        assertNull(cursor.guide());
        cursor.rollover(now + ProgramGuide.DAY);
        assertEquals(0, cursor.daysAgo());
    }

    @Test public void changeGroupRemembersLastChannelOnlyAndNoOldProgramme() {
        cursor.open(Tune.live(cctv), now);
        cursor.bind(guide, now);
        cursor.vertical(-1);
        assertEquals(NETWORK, cursor.area());
        cursor.horizontal(-1);
        assertEquals(zhejiang, cursor.channel());
        assertNull(cursor.guide());
        cursor.horizontal(1);
        assertEquals(cctv, cursor.channel());
        cursor.confirmControl();
        assertEquals(CHANNELS, cursor.area());
    }

    @Test public void nowFollowsBoundaryUntilUserMovesSelection() {
        cursor.open(Tune.live(cctv), now);
        cursor.bind(guide, now);
        cursor.bind(guide, now + HOUR);
        assertEquals(2, cursor.row());
        cursor.horizontal(1);
        cursor.vertical(-1);
        cursor.bind(guide, now + HOUR + 1);
        assertEquals(1, cursor.row());
    }

    @Test public void emptyPreviousDayDoesNotJumpToLiveOrSelectAStaleRow() {
        cursor.open(Tune.live(cctv), now);
        cursor.bind(guide, now);
        cursor.showCalendar();
        cursor.vertical(1);
        cursor.confirmControl();
        assertTrue(cursor.emptyProgramSelection());
        assertNull(cursor.guide());
        cursor.bind(new ProgramGuide("20261021", java.util.Collections.emptyList()), now);
        assertTrue(cursor.emptyProgramSelection());
        assertThrows(IllegalStateException.class, () -> cursor.selection(now));
        cursor.horizontal(-1);
        assertFalse(cursor.emptyProgramSelection());
        assertTrue(cursor.selection(now).sameProgram(Tune.live(cctv)));
    }

    @Test public void groupShortcutLeavesCalendarAndSelectsTheSavedChannel() {
        cursor.open(Tune.live(zhejiang), now);
        cursor.jumpToNetwork(true);
        cursor.vertical(1);
        cursor.showCalendar();
        cursor.vertical(1);
        cursor.jumpToNetwork(false);
        assertEquals(CHANNELS, cursor.area());
        assertSame(zhejiang, cursor.channel());
        assertEquals(0, cursor.daysAgo());
        cursor.jumpToNetwork(true);
        assertEquals("cctv2", cursor.channel().code);
        assertNull(cursor.guide());
    }

    @Test public void replayReopensAtPlayingProgramme() {
        Tune replay = Tune.select(cctv, guide, 0, now);
        cursor.open(replay, now);
        cursor.bind(guide, now);
        cursor.horizontal(1);
        assertEquals(0, cursor.row());
        assertTrue(cursor.selection(now).sameProgram(replay));
    }

    @Test public void removedSelectionReturnsToCurrentProgrammeInsteadOfAnotherReplay() {
        cursor.open(Tune.live(cctv), now);
        cursor.bind(guide, now);
        cursor.horizontal(1);
        cursor.vertical(-1);
        cursor.horizontal(1);
        cursor.bind(new ProgramGuide("20261022", Arrays.asList(
                new ProgramGuide.Program("早间新闻", DAY, HOUR),
                new ProgramGuide.Program("纪录片", DAY + HOUR, HOUR))), now);
        cursor.horizontal(-1);
        assertEquals(1, cursor.row());
        assertFalse(cursor.selection(now).isReplay());
    }
}
