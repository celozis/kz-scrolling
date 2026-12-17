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

    @Test public void aModestDownwardTiltCanLikeOnceWithoutADeepNod() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, -5f, 0f));  // 12° below calibrated neutral
        assertEquals(TOGGLE_LIKE, observe(1175, FEED, -5f, 0f));
        assertNull(observe(1250, FEED, -5f, 0f));
        assertNull(observe(1325, FEED, -1f, 0f));  // not neutral enough to rearm
        assertNull(observe(1400, FEED, -5f, 0f));
        assertNull(observe(1475, FEED, 7f, 0f));
        assertNull(observe(1550, FEED, -5f, 0f));
        assertEquals(TOGGLE_LIKE, observe(1625, FEED, -5f, 0f));
    }

    @Test public void mildLikesIgnoreBriefDipsAndNeverCarryAcrossScreens() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, -3f, 0f)); // 10° is below the softer threshold
        assertNull(observe(1175, FEED, -3f, 0f));
        assertNull(observe(1250, FEED, -5f, 0f));
        assertNull(observe(1325, FEED, 7f, 0f));
        assertNull(observe(1400, FEED, -5f, 0f)); // isolated dip: no action
        assertNull(observe(1475, COMMENTS, -5f, 0f));
        assertNull(observe(1550, FEED, -5f, 0f));
        assertNull(observe(1625, FEED, -5f, 0f));
    }

    @Test public void aDiagonalDipDoesNotPassForASoftLike() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, -5f, 10f));
        assertNull(observe(1175, FEED, -5f, 10f));
        assertNull(observe(1250, FEED, -5f, 0f));
        assertEquals(TOGGLE_LIKE, observe(1325, FEED, -5f, 0f));
    }

    @Test public void softerVerticalThresholdFollowsTheLikeWhenRemapped() {
        ControlSession mapped = new ControlSession(GestureMap.defaults().swap(NEXT_SHORT, GestureMap.Move.DOWN));
        for (long t = 0; t <= 1000; t += 100) mapped.observe(t, FEED, new ControlSession.Pose(0f, 0f));
        assertNull(mapped.observe(1100, FEED, new ControlSession.Pose(-12f, 0f)));
        assertNull(mapped.observe(1175, FEED, new ControlSession.Pose(-12f, 0f)));
        assertNull(mapped.observe(1250, FEED, new ControlSession.Pose(0f, 0f)));
        assertNull(mapped.observe(1325, FEED, new ControlSession.Pose(12f, 0f)));
        assertEquals(TOGGLE_LIKE, mapped.observe(1400, FEED, new ControlSession.Pose(12f, 0f)));
    }

    @Test public void softThresholdDoesNotMakeOtherCommandsMoreSensitive() {
        calibrateInShorts(7f);
        assertNull(observe(1100, FEED, 19f, 0f));
        assertNull(observe(1175, FEED, 19f, 0f)); // 12° upward is still not next
        assertNull(observe(1250, FEED, 7f, 12f));
        assertNull(observe(1325, FEED, 7f, 12f)); // 12° sideways is still not comments
        assertEquals(NEXT_SHORT, observe(1400, FEED, 26f, 0f));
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

    @Test
    public void switchingFeedProfileCannotCarryAHeldGestureToTheNextApp() {
        calibrateInShorts(7f);
        session.changeSource();
        assertNull(observe(1100, FEED, 28f, 0f));
        assertNull(observe(1200, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1300, FEED, 28f, 0f));
    }

    @Test public void newWindowInSameFeedAlsoRequiresNeutral() {
        PresentationGate gate = new PresentationGate();
        gate.update(new PresentationGate.Key(FEED, "com.google.android.youtube", 25), session);
        calibrateInShorts(7f);
        gate.update(new PresentationGate.Key(FEED, "com.google.android.youtube", 26), session);
        assertNull(observe(1100, FEED, 28f, 0f));
        assertNull(observe(1200, FEED, 7f, 0f));
        assertEquals(NEXT_SHORT, observe(1300, FEED, 28f, 0f));
    }

    private ControlSession.Action eyes(long t, ControlSession.Screen screen, float left, float right) {
        return session.observe(t, screen, new ControlSession.Pose(7f, 0, left, right));
    }

    @Test public void completedSingleEyeGesturesAreDistinctAndNeverRepeatOnHold() {
        calibrateInShorts(7f);
        assertNull(eyes(1100, FEED, .95f, .95f));
        assertNull(eyes(1200, FEED, .08f, .95f));
        assertNull(eyes(1370, FEED, .08f, .95f));
        assertEquals(ControlSession.Action.OPEN_SHARE, eyes(1450, FEED, .95f, .95f));
        assertNull(eyes(1530, FEED, .95f, .95f));
        assertNull(eyes(1600, FEED, .95f, .08f));
        assertNull(eyes(1790, FEED, .95f, .08f));
        assertEquals(ControlSession.Action.REPOST, eyes(1860, FEED, .95f, .95f));
    }

    @Test public void bilateralBlinkAndFaceLossCannotTurnIntoReposts() {
        calibrateInShorts(7f);
        assertNull(eyes(1100, FEED, .95f, .95f));
        assertNull(eyes(1200, FEED, .95f, .04f));
        assertNull(eyes(1310, FEED, .03f, .04f));
        assertNull(eyes(1450, FEED, .95f, .04f));
        assertNull(eyes(1530, FEED, .95f, .93f));
        assertNull(eyes(1600, FEED, .95f, .04f));
        assertNull(session.observe(1750, FEED, null));
        assertNull(eyes(1850, FEED, .95f, .04f));
        assertNull(eyes(1950, FEED, .95f, .94f));
    }

    @Test public void unknownEyeReadingRejectsTheEntireCandidateWink() {
        calibrateInShorts(7f);
        assertNull(eyes(1100, FEED, .95f, .95f));
        assertNull(eyes(1200, FEED, .95f, .09f));
        assertNull(eyes(1300, FEED, Float.NaN, .08f));
        assertNull(eyes(1430, FEED, .95f, .09f));
        assertNull(eyes(1520, FEED, .95f, .95f));
    }

    @Test public void shareSheetOnlyAllowsTheCloseTurn() {
        calibrateInShorts(7f);
        ControlSession.Screen share = ControlSession.Screen.SHARE;
        assertNull(observe(1100, share, 7f, 0));
        assertNull(observe(1200, share, 28f, 0));
        assertNull(observe(1300, share, 7f, 0));
        assertEquals(CLOSE_COMMENTS, observe(1400, share, 7f, -22));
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
