package tv.ztv.core;

import org.json.JSONException;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;

public class CctvTest {
    private static final String DATA = "{\"data\":{\"cctv1\":{\"list\":["
            + "{\"title\":\" 早间新闻 \",\"startTime\":1792598400,\"endTime\":1792602000},"
            + "{\"title\":null,\"startTime\":1792602300,\"endTime\":1792602400}]},"
            + "\"cctv5plus\":{\"list\":[{\"title\":\"赛事\",\"startTime\":\"1792602000\","
            + "\"endTime\":1792605600}]},\"cctv2\":{\"list\":[]},"
            + "\"cctv3\":{\"list\":[{\"title\":\"错误\",\"startTime\":1792602000,\"endTime\":1}]}}}";

    @Test public void batchUsesSecondsAndIgnoresDamagedChannels() throws Exception {
        Map<String, ProgramGuide> schedules = CctvSchedule.parse("20261022", DATA);
        assertEquals(3, schedules.size());
        ProgramGuide guide = schedules.get("cctv1");
        assertEquals(1, guide.programs.size());
        assertEquals("早间新闻", guide.programs.get(0).title);
        assertEquals(DAY, guide.programs.get(0).startTime);
        assertEquals(DAY + HOUR, guide.endTime(0));
        assertEquals("赛事", schedules.get("cctv5plus").programs.get(0).title);
        assertTrue(schedules.get("cctv2").programs.isEmpty());
        assertFalse(schedules.containsKey("cctv3"));
    }

    @Test(expected = JSONException.class)
    public void wrongDayIsNotCached() throws Exception {
        CctvSchedule.parse("20261023", DATA.replace("\"list\":[]", "\"list\":null"));
    }

    @Test public void catalogKeepsAllOfficialIds() {
        assertEquals(30, Channel.ALL.size());
        assertEquals(20, new HashSet<>(Arrays.asList(Channel.CCTV_QUERY.split(","))).size());
        assertEquals(10, Channel.FIRST_CCTV);
        assertEquals("9", Channel.byCode("cctvjilu").number);
        assertEquals("14", Channel.byCode("cctvchild").number);
        assertEquals("https://www.cztv.com/liveTV/106", Channel.ALL.get(Channel.DEFAULT_INDEX).page);
        for (Channel c : Channel.ALL) assertTrue(Tune.live(c).matchesPage(c.page));
    }

    @Test public void onlyCompletedCctvEventsInTheLastSevenBroadcastDaysGetReplayLinks() throws Exception {
        ProgramGuide g = CctvSchedule.parse("20261022", DATA).get("cctv1");
        Channel c = Channel.byCode("cctv1");
        assertFalse(Tune.select(Channel.byCode("106"), g, 0, DAY + HOUR).isReplay());
        assertFalse(Tune.select(c, g, 0, DAY + HOUR - 1).isReplay());
        Tune playback = Tune.select(c, g, 0, DAY + HOUR);
        assertEquals("https://tv.cctv.com/live/cctv1/index.shtml?stime=1792598400&etime=1792602000&type=lbacks",
                playback.url);
        assertTrue(playback.matchesPage(playback.url));
        assertFalse(playback.matchesPage(c.page));
        assertFalse(playback.matchesPage(playback.at(DAY + 50_000).url));
        assertEquals(DAY, playback.at(DAY - 10_000).position);
        assertEquals(DAY + HOUR - 1000, playback.at(DAY + HOUR).position);
        assertTrue(Tune.canReplay(c, g, 0, DAY + 7 * ProgramGuide.DAY - 1));
        assertFalse(Tune.canReplay(c, g, 0, DAY + 7 * ProgramGuide.DAY));
    }

    @Test public void onlySelectedHttpsPageCanControlPlayback() {
        Tune tune = Tune.live(Channel.byCode("cctv1"));
        assertFalse(tune.matchesPage("http://tv.cctv.com/live/cctv1/index.shtml"));
        assertFalse(tune.matchesPage("https://tv.cctv.com.example.com/live/cctv1/index.shtml"));
        assertFalse(tune.matchesPage("https://tv.cctv.com/live/cctv1/index.shtml?stime=1"));
        assertFalse(tune.matchesPage("https://tv.cctv.com/live/cctv13/index.shtml"));
        assertFalse(tune.matchesPage("not a page"));
        assertTrue(tune.matchesPage("https://tv.cctv.com/live/cctv1/"));
    }
}
