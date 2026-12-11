package io.github.celozis.kzscrolling;

import static io.github.celozis.kzscrolling.ControlSession.Action.CLOSE_COMMENTS;
import static io.github.celozis.kzscrolling.ControlSession.Action.NEXT_SHORT;
import static io.github.celozis.kzscrolling.ControlSession.Action.OPEN_COMMENTS;
import static io.github.celozis.kzscrolling.ControlSession.Action.TOGGLE_LIKE;
import static io.github.celozis.kzscrolling.ControlSession.Screen.COMMENTS;
import static io.github.celozis.kzscrolling.ControlSession.Screen.FEED;
import static io.github.celozis.kzscrolling.ControlSession.Screen.OTHER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ControlSessionTest {
    private final ControlSession session = new ControlSession();

    @Test
    public void likeGestureFiresOnceUntilTheHeadReturnsToNeutral() {
        calibrateInShorts(7f);
        assertEquals(TOGGLE_LIKE, observe(1100, FEED, -15f, 0f));
        assertNull(observe(1200, FEED, -19f, 0f));
        assertNull(observe(1300, FEED, 7f, 0f));
        assertEquals(TOGGLE_LIKE, observe(1400, FEED, -15f, 0f));
    }

    @Test
    public void turnsOpenAndCloseOnlyOnTheirRespectiveScreens() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, 7f, -23f));
        assertNull(observe(1200, FEED, 7f, 0f));
        assertEquals(OPEN_COMMENTS, observe(1300, FEED, 7f, 23f));
        assertNull(observe(1400, COMMENTS, 7f, 28f));
        assertNull(observe(1500, COMMENTS, 7f, -23f));
        assertNull(observe(1600, COMMENTS, 7f, 0f));
        assertEquals(CLOSE_COMMENTS, observe(1700, COMMENTS, 7f, -23f));
        assertNull(observe(1800, COMMENTS, 7f, -29f));
        assertNull(observe(1900, FEED, 29f, 0f));
        assertNull(observe(2000, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(2100, FEED, 29f, 0f));
    }

    @Test
    public void manualScreenChangesStillGateTheLikeGesture() {
        calibrateInShorts(7f);
        assertNull(observe(1100, COMMENTS, 7f, 0f));
        assertNull(observe(1200, COMMENTS, -18f, 0f));
        assertNull(observe(1300, OTHER, 7f, 0f));
        assertNull(observe(1400, OTHER, -18f, 0f));
        assertNull(observe(1500, FEED, -18f, 0f));
        assertNull(observe(1600, FEED, 7f, 0f));
        assertEquals(TOGGLE_LIKE, observe(1700, FEED, -18f, 0f));
    }

    @Test
    public void shortChinRaisesAdvanceOncePerReturnToNeutral() {
        calibrateInShorts(7f);
        assertEquals(NEXT_SHORT, observe(1100, FEED, 28f, 0f));
        assertNull(observe(1200, FEED, 32f, 0f));
        assertNull(observe(1300, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1400, FEED, 28f, 0f));
    }

    @Test
    public void waitsForASecondOfStableObservationsInsideShorts() {
        for (long time = 0; time <= 1000; time += 100) {
            assertNull(observe(time, OTHER, 5f, 0f));
        }
        for (long time = 1100; time <= 2000; time += 100) {
            float pitch = time % 200 == 0 ? 5f : 24f;
            assertNull(observe(time, FEED, pitch, 0f));
        }
        for (long time = 2100; time <= 3100; time += 100) {
            assertNull(observe(time, FEED, 5f, 0f));
        }
        assertEquals(NEXT_SHORT, observe(3200, FEED, 27f, 0f));
    }

    @Test
    public void ignoresSmallMovements() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, 12f, 0f));
        assertNull(observe(1200, FEED, 1f, 0f));
        assertNull(observe(1400, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1500, FEED, 28f, 0f));
    }

    @Test
    public void returningToShortsWithChinRaisedDoesNotAdvance() {
        calibrateInShorts(7f);
        assertNull(observe(1100, OTHER, 28f, 0f));
        assertNull(observe(1200, FEED, 28f, 0f));
        assertNull(observe(1300, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1400, FEED, 28f, 0f));
    }

    @Test
    public void faceLossRequiresAnotherReturnToNeutral() {
        calibrateInShorts(7f);
        assertEquals(NEXT_SHORT, observe(1100, FEED, 28f, 0f));
        assertNull(session.observe(1200, FEED, null));
        assertNull(observe(1300, FEED, 28f, 0f));
        assertNull(observe(1400, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1500, FEED, 28f, 0f));
    }

    @Test
    public void longGapCannotCompleteCalibrationOrTriggerACommand() {
        assertNull(observe(0, FEED, 7f, 0f));
        assertNull(observe(1000, FEED, 7f, 0f));
        for (long time = 1100; time <= 2000; time += 100) {
            assertNull(observe(time, FEED, 7f, 0f));
        }
        assertNull(observe(3000, FEED, 28f, 0f));
    }

    private ControlSession.Action observe(long time, ControlSession.Screen screen, float pitch, float yaw) {
        return session.observe(time, screen, new ControlSession.Pose(pitch, yaw));
    }

    private void calibrateInShorts(float pitch) {
        for (long time = 0; time <= 1000; time += 100) {
            assertNull(observe(time, FEED, pitch, 0f));
        }
    }
}
