package tv.ztv.core;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SpringTest {
    @Test public void refreshRateAndMissedFramesDoNotChangeTravel() {
        for (double damping : new double[]{.65, .90, 1}) {
            Spring single = new Spring(26, damping, .001);
            Spring frames = new Spring(26, damping, .001);
            single.to(51);
            frames.to(51);
            single.step(.1);
            for (int i = 0; i < 12; i++) frames.step(1.0 / 120);
            assertEquals(single.value(), frames.value(), .0001);
            assertEquals(single.speed(), frames.speed(), .0001);
        }
    }

    @Test public void reversalRetainsVelocityThenBrakes() {
        Spring menu = new Spring(26, 1, .001);
        menu.to(1);
        menu.step(.045);
        float halfway = menu.value(), speed = menu.speed();
        menu.to(0);
        assertEquals(halfway, menu.value(), 0);
        assertEquals(speed, menu.speed(), 0);
        assertTrue(menu.step(.004));
        assertTrue(menu.value() > halfway);
        assertTrue(menu.step(.045));
        assertTrue(menu.speed() < 0);
        assertFalse(menu.step(2));
        assertEquals(0, menu.value(), 0);
    }

    @Test public void sameTargetDataRefreshDoesNotRestartMotion() {
        Spring s = new Spring(33, .86, .05);
        s.snap(255);
        s.to(306);
        for (int i = 0; i < 30; i++) {
            s.to(306);
            s.step(1.0 / 60);
        }
        assertFalse(s.moving());
        assertEquals(306, s.value(), 0);
        assertEquals(0, s.speed(), 0);
    }

    @Test public void collisionsMoveBothWaysWithoutChangingTheDestination() {
        for (int direction : new int[]{-1, 1}) {
            Spring edge = new Spring(24, .54, .02);
            for (int i = 0; i < 25; i++) edge.kick(490 * direction, 520);
            assertEquals(520 * direction, edge.speed(), 0);
            edge.step(.05);
            assertTrue(edge.value() * direction > 10 && edge.value() * direction < 14);
            edge.step(.15);
            assertTrue(edge.value() * direction < 0);
            assertEquals(0, edge.target(), 0);
            assertFalse(edge.step(.6));
        }
    }

    @Test public void snapCancelsAllStoredEnergy() {
        Spring s = new Spring(21, .94, .001);
        s.to(1);
        s.step(.09);
        s.snap(0);
        assertFalse(s.step(.016));
        assertEquals(0, s.speed(), 0);
        assertEquals(0, s.value(), 0);
        assertEquals(0, s.target(), 0);
    }

    @Test public void criticallyDampedTravelStaysInsideBothBoundsOnRepeatedReversal() {
        Spring s = new Spring(26, 1, .0005);
        for (int i = 0; i < 64; i++) {
            s.to(1 - s.target());
            s.step((i % 4 + 1) / 60.0);
            assertTrue(s.value() >= 0 && s.value() <= 1);
        }
        assertFalse(s.step(1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidDampingIsRejected() {
        new Spring(24, 1.1, .01);
    }
}
