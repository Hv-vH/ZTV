package tv.ztv.core;

import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;

public class ReplayTimeTest {
    private Tune replay(long day) {
        ProgramGuide guide = new ProgramGuide(ProgramGuide.dateAt(day), Collections.singletonList(
                new ProgramGuide.Program("新闻", day, HOUR)));
        return Tune.select(Channel.byCode("cctv13"), guide, 0, day + 2 * HOUR);
    }

    @Test public void acceptsOnlyTheRequestedLocalDateAndPlausibleStart() {
        Tune tune = replay(DAY).at(DAY + 120_000);
        assertTrue(ReplayTime.matches(tune, "10月22日", "00:02:02"));
        assertTrue(ReplayTime.matches(tune, "10月22日", "00:01:40"));
        assertFalse(ReplayTime.matches(tune, "10月22日", "00:01:39"));
        assertFalse(ReplayTime.matches(tune, "10月21日", "00:02:00"));
        assertFalse(ReplayTime.matches(tune, "10月22日", "01:02:00"));
    }

    @Test public void yearBoundaryChecksTheBroadcastDayInsteadOfTheSystemDate() {
        long january = 1798732800000L;
        assertEquals("20270101", ProgramGuide.dateAt(january));
        assertTrue(ReplayTime.matches(replay(january - ProgramGuide.DAY), "12月31日", "00:00:01"));
        assertFalse(ReplayTime.matches(replay(january), "12月31日", "00:00:01"));
        assertEquals(january + 86399000, ReplayTime.instant(january, "01月01日", "23:59:59"));
    }

    @Test public void rejectsMissingOrMalformedClockAndDate() {
        for (String clock : new String[]{null, "", "24:00:00", "00:60:00", "00:00:60", "01.00.00",
                "0X:10:08", "01:00", "01:10:0!"}) {
            assertEquals(-1, ReplayTime.instant(DAY, "10月22日", clock));
        }
        for (String date : new String[]{null, "", "1022", "10X22X", "1X月22日", "10月2日"}) {
            assertEquals(-1, ReplayTime.instant(DAY, date, "00:00:00"));
        }
    }

    @Test public void displaysSeekPositionToTheSecondAndDistinguishesMidnight() {
        assertEquals("00:00:03", ProgramGuide.displayClock(DAY + 3999));
        assertEquals("01:12:10", ProgramGuide.displayClock(DAY + HOUR + 730000));
        assertEquals("24:00", ProgramGuide.displayEnd(DAY + 23 * HOUR, DAY + ProgramGuide.DAY));
        assertEquals("00:01", ProgramGuide.displayEnd(DAY, DAY + 60_000));
        assertEquals("23:59", ProgramGuide.displayTime(-8 * HOUR - 1));
        assertEquals(5, ProgramGuide.displayTime(Long.MAX_VALUE).length());
    }
}
