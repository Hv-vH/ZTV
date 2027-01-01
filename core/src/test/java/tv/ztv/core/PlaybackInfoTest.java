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

    @Test public void compositorMessagesAreBoundToASessionAndARealFrame() throws Exception {
        String live = REPORT.replace("\"time\":579", "\"time\":579,\"shift\":false");
        String frame = "15:" + live;
        assertTrue(PlaybackInfo.frame(frame, 15).matches(Tune.live(Channel.byCode("cctv13")), true, true));
        assertNull(PlaybackInfo.frame(frame, 1));
        assertNull(PlaybackInfo.frame(frame, 16));
        assertNull(PlaybackInfo.frame("0:" + live, 0));
        assertNull(PlaybackInfo.frame(null, 15));
        assertNull(PlaybackInfo.frame("15:" + REPORT, 15));
        assertNull(PlaybackInfo.frame("15:" + "a".repeat(8213), 15));
        for (String invalid : new String[]{
                frame.replace("1280", "0"), frame.replace("1280", "16385"),
                frame.replace("720,", "0,"), frame.replace("579", "-1"), frame.replace("579", "2.5"),
                frame.replace("579", "\"579\""), frame.replace("cctv13", "106"),
                frame.replace("playing", "pending"), frame.replace("playing", "restricted")
        }) assertNull(invalid, PlaybackInfo.frame(invalid, 15));
        assertThrows(JSONException.class, () -> PlaybackInfo.frame("15:invalid", 15));
    }

    @Test public void bufferIsBoundedAndAppliesOnlyToReplay() throws Exception {
        PlaybackInfo live = new PlaybackInfo("{\"before\":-9,\"after\":999999999,\"localSeek\":true}");
        assertFalse(live.localSeek);
        assertEquals(0, live.bufferedBefore);
        assertEquals(ProgramGuide.DAY, live.bufferedAfter);
        assertTrue(new PlaybackInfo("{\"shift\":true,\"localSeek\":true}").localSeek);
    }

    @Test public void replayClockUsesMediaProgressAfterABufferedJump() throws Exception {
        ReplayCursor cursor = new ReplayCursor();
        Tune selected = replay().at(DAY + 60_000);
        String local = REPLAY.replace("\"shift\":true", "\"shift\":true,\"localSeek\":true,\"time\":1000");
        assertEquals(selected.position, cursor.update(selected, new PlaybackInfo(local)));
        PlaybackInfo later = new PlaybackInfo(local.replace("1000", "4500"));
        assertEquals(selected.position + 3500, cursor.update(selected, later));
        assertEquals(selected.position + 3500, cursor.update(selected, later));
        assertEquals(selected.end, cursor.update(selected, new PlaybackInfo(local.replace("1000", "4000000"))));
        cursor.reset();
        assertEquals(DAY + 13000, cursor.update(replay(), new PlaybackInfo(REPLAY)));
        assertEquals(0, cursor.update(Tune.live(selected.channel), later));
    }

    @Test public void freshMediaAndQualityChangesReanchorTheBroadcastClock() throws Exception {
        ReplayCursor cursor = new ReplayCursor();
        String initial = REPLAY.replace("\"shift\":true", "\"shift\":true,\"time\":4400");
        assertEquals(DAY + 13000, cursor.update(replay(), new PlaybackInfo(initial)));
        assertEquals(DAY + 14000, cursor.update(replay(), new PlaybackInfo(initial.replace("4400", "5400"))));
        assertEquals(DAY + 33000, cursor.update(replay(), new PlaybackInfo(initial.replace("00:00:13", "00:00:33"))));
        String renewed = initial.replace("4400", "500").replace("00:00:13", "00:00:35");
        assertEquals(DAY + 35000, cursor.update(replay(), new PlaybackInfo(renewed)));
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
