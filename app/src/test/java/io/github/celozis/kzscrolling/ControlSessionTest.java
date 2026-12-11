package io.github.celozis.kzscrolling;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ControlSessionTest {
    private final ControlSession session = new ControlSession();

    @Test
    public void shortChinRaisesAdvanceOncePerReturnToNeutral() {
        calibrateInShorts(7f);
        assertTrue(session.observe(1100, true, 28f));
        assertFalse(session.observe(1200, true, 32f));
        assertFalse(session.observe(1300, true, 7f));
        assertTrue(session.observe(1400, true, 28f));
    }

    @Test
    public void waitsForASecondOfStableObservationsInsideShorts() {
        for (long time = 0; time <= 1000; time += 100) {
            assertFalse(session.observe(time, false, 5f));
        }
        for (long time = 1100; time <= 2000; time += 100) {
            float pitch = time % 200 == 0 ? 5f : 24f;
            assertFalse(session.observe(time, true, pitch));
        }
        for (long time = 2100; time <= 3100; time += 100) {
            assertFalse(session.observe(time, true, 5f));
        }
        assertTrue(session.observe(3200, true, 27f));
    }

    @Test
    public void ignoresSmallMovementsAndChinLowering() {
        calibrateInShorts(7f);
        assertFalse(session.observe(1100, true, 12f));
        assertFalse(session.observe(1200, true, 1f));
        assertFalse(session.observe(1300, true, -22f));
        assertFalse(session.observe(1400, true, 7f));
        assertTrue(session.observe(1500, true, 28f));
    }

    @Test
    public void returningToShortsWithChinRaisedDoesNotAdvance() {
        calibrateInShorts(7f);
        assertFalse(session.observe(1100, false, 28f));
        assertFalse(session.observe(1200, true, 28f));
        assertFalse(session.observe(1300, true, 7f));
        assertTrue(session.observe(1400, true, 28f));
    }

    @Test
    public void faceLossRequiresAnotherReturnToNeutral() {
        calibrateInShorts(7f);
        assertTrue(session.observe(1100, true, 28f));
        assertFalse(session.observe(1200, true, null));
        assertFalse(session.observe(1300, true, 28f));
        assertFalse(session.observe(1400, true, 7f));
        assertTrue(session.observe(1500, true, 28f));
    }

    @Test
    public void longGapCannotCompleteCalibrationOrTriggerACommand() {
        assertFalse(session.observe(0, true, 7f));
        assertFalse(session.observe(1000, true, 7f));
        for (long time = 1100; time <= 2000; time += 100) {
            assertFalse(session.observe(time, true, 7f));
        }
        assertFalse(session.observe(3000, true, 28f));
    }

    private void calibrateInShorts(float pitch) {
        for (long time = 0; time <= 1000; time += 100) {
            assertFalse(session.observe(time, true, pitch));
        }
    }
}
