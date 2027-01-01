package tv.ztv.core;

import org.json.JSONException;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;
import static tv.ztv.core.ProgramGuideTest.*;

public class PlaybackInfoTest {
    private static final String REPORT = "{\"state\":\"playing\",\"time\":579,\"channel\":\"cctv13\","
            + "\"width\":1280,\"height\":720,\"selected\":\"超清\",\"choices\":["
            + "{\"id\":\"720\",\"label\":\"超清\"},{\"id\":\"720\",\"label\":\"重复\"},"
            + "{\"id\":\"!\",\"label\":\"错误\"},{\"id\":\"360\",\"label\":\"流畅\"}]}";
    private static final String REPLAY = "{\"state\":\"playing\",\"channel\":\"cctv13\","
            + "\"shift\":true,\"date\":\"10月22日\",\"clock\":\"00:00:13\"}";

    private Tune replay() {
        ProgramGuide guide = new ProgramGuide("20261022", Collections.singletonList(
                new ProgramGuide.Program("新闻", DAY, HOUR)));
        return Tune.select(Channel.byCode("cctv13"), guide, 0, DAY + HOUR);
    }

    @Test public void qualityAndActualDimensionsRemainSeparate() throws Exception {
        PlaybackInfo data = new PlaybackInfo(REPORT);
        assertEquals(1280, data.width);
        assertEquals(720, data.height);
        assertEquals(579, data.time);
        assertEquals(2, data.choices.size());
        assertTrue(data.isSelected("720"));
        assertFalse(data.isSelected("360"));
        assertEquals("360p", data.choices.get(1).size());
        assertThrows(UnsupportedOperationException.class, () -> data.choices.clear());
    }

    @Test public void validatesQualityIdsBeforePassingThemBackToTheAdapter() {
        for (String id : new String[]{null, "", "12", "720p", "720'", "automatic", "00000", "720\n"}) {
            assertFalse(PlaybackInfo.validId(id));
        }
        for (String id : new String[]{"360", "480", "1080", "auto", "4K"}) {
            assertTrue(PlaybackInfo.validId(id));
        }
    }

    @Test public void rejectsFramesFromPreviousChannelOrWrongMode() throws Exception {
        PlaybackInfo data = new PlaybackInfo(REPORT);
        assertTrue(data.matches(Tune.live(Channel.byCode("cctv13")), true, true));
        assertFalse(data.matches(Tune.live(Channel.byCode("cctv1")), true, true));
        assertFalse(data.matches(replay(), false, true));
        PlaybackInfo missing = new PlaybackInfo("{\"state\":\"playing\"}");
        assertFalse(missing.matches(Tune.live(Channel.byCode("cctv1")), true, true));
        assertTrue(missing.matches(Tune.live(Channel.byCode("106")), false, true));
    }

    @Test public void replayRequiresProgrammeClockAtStartAndAdvancesAfterwards() throws Exception {
        PlaybackInfo info = new PlaybackInfo(REPLAY);
        assertTrue(info.matches(replay(), true, true));
        assertEquals(DAY + 13000, info.replayPosition(replay()));
        PlaybackInfo advanced = new PlaybackInfo(REPLAY.replace("00:00:13", "00:10:13"));
        assertFalse(advanced.matches(replay(), true, true));
        assertTrue(advanced.matches(replay(), false, false));
        assertEquals(DAY + 613000, advanced.replayPosition(replay()));
        assertEquals(replay().end, new PlaybackInfo(REPLAY.replace("00:00:13", "01:00:02"))
                .replayPosition(replay()));
    }

    @Test public void midnightCanEndTheLastReplay() throws Exception {
        ProgramGuide day = new ProgramGuide("20261022", Collections.singletonList(
                new ProgramGuide.Program("特别报道", DAY + 23 * HOUR, HOUR)));
        Tune last = Tune.select(Channel.byCode("cctv13"), day, 0, DAY + ProgramGuide.DAY);
        PlaybackInfo later = new PlaybackInfo(REPLAY.replace("10月22日", "10月23日"));
        assertEquals(last.end, later.replayPosition(last));
    }

    @Test public void previousRestrictionFallsBackEarlyWithoutDenyingTheNewProgramme() throws Exception {
        PlaybackInfo stale = new PlaybackInfo("{\"state\":\"pending\",\"previousNotice\":true}");
        assertEquals(PlaybackWatchdog.Sample.PENDING, stale.sample);
        assertFalse(stale.needsFreshPage(1499));
        assertTrue(stale.needsFreshPage(1500));
        assertFalse(new PlaybackInfo("{\"state\":\"pending\"}").needsFreshPage(6500));
        assertFalse(new PlaybackInfo(REPORT).needsFreshPage(6500));
        assertFalse(new PlaybackInfo("{\"state\":\"restricted\",\"previousNotice\":true}")
                .needsFreshPage(6500));
    }

    @Test public void inputSizeAndStateAreBounded() throws Exception {
        assertThrows(JSONException.class, () -> new PlaybackInfo(null));
        assertThrows(JSONException.class, () -> new PlaybackInfo(" ".repeat(8193)));
        assertThrows(JSONException.class, () -> new PlaybackInfo("null"));
        assertEquals(PlaybackWatchdog.Sample.PENDING, new PlaybackInfo("{}").sample);
        assertEquals(PlaybackWatchdog.Sample.RESTRICTED, new PlaybackInfo("{\"state\":\"restricted\"}").sample);
        assertEquals(PlaybackWatchdog.Sample.BLOCKED, new PlaybackInfo("{\"state\":\"blocked\"}").sample);
        assertEquals(PlaybackWatchdog.Sample.ERROR, new PlaybackInfo("{\"state\":\"error\"}").sample);
    }
}
