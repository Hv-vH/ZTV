package tv.ztv.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelNumberTest {
    private final ChannelNumber number = new ChannelNumber();

    @Test public void allThirtyTwoDigitShortcutsMatchTheDisplayedOrder() {
        for (int i = 1; i <= Channel.ALL.size(); i++) {
            assertNull(number.enter(i / 10, 500));
            assertEquals(i / 10, number.digit());
            assertSame(Channel.ALL.get(i - 1), number.enter(i % 10, 600));
            assertFalse(number.active());
        }
    }

    @Test public void waitOnlyIfThereMayBeASecondDigit() {
        assertSame(Channel.byCode("106"), number.enter(5, 600));
        assertNull(number.enter(1, 900));
        assertSame(Channel.byCode("101"), number.finish());
        assertFalse(number.active());
        assertNull(number.enter(0, 1500));
        assertNull(number.finish());
    }

    @Test public void cancelOrTimeoutNeverCarriesAStalePrefix() {
        number.enter(1, 10);
        number.cancel();
        assertSame(Channel.byCode("106"), number.enter(5, 30));
        number.enter(2, 50);
        assertSame(Channel.byCode("106"), number.enter(5, 50 + ChannelNumber.WAIT_MS));
        number.enter(3, 1200);
        assertSame(Channel.byCode("107"), number.enter(6, 1300));
    }

    @Test public void timerCannotRetuneAfterImmediateConfirmation() {
        number.enter(2, 10);
        assertSame(Channel.byCode("cctv13"), number.enter(4, 600));
        assertNull(number.finish());
    }
}
