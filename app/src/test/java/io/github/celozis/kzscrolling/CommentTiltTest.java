package io.github.celozis.kzscrolling;

import static org.junit.Assert.*;
import org.junit.Test;

public class CommentTiltTest {
    private final ControlSession c = new ControlSession();
    private void sample(long t, ControlSession.Screen s, float pitch, float yaw) {
        c.observe(t, s, new ControlSession.Pose(pitch, yaw));
    }
    private void enterComments() {
        for (long t = 0; t <= 1000; t += 100) sample(t, ControlSession.Screen.FEED, 5f, 0f);
        sample(1100, ControlSession.Screen.COMMENTS, 5f, 0f);
    }
    @Test public void scalesBothDirectionsRelativeToNeutral() {
        enterComments();
        sample(1200, ControlSession.Screen.COMMENTS, -5f, 0f);
        float slow = c.commentVelocity();
        sample(1300, ControlSession.Screen.COMMENTS, -19f, 0f);
        assertTrue(slow > 0 && c.commentVelocity() > slow);
        sample(1400, ControlSession.Screen.COMMENTS, 15f, 0f);
        assertEquals(-slow, c.commentVelocity(), 0.001f);
        sample(1500, ControlSession.Screen.COMMENTS, 29f, 0f);
        assertTrue(c.commentVelocity() < -slow);
    }
    @Test public void lightTiltStartsInEitherDirectionAndCanReturnSmoothlyToRest() {
        enterComments();
        sample(1200, ControlSession.Screen.COMMENTS, 1f, 0f); // 4°, not enough to start
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1300, ControlSession.Screen.COMMENTS, 0f, 0f); // 5°, starts
        float down = c.commentVelocity();
        assertTrue(down > 0f && down < .25f);
        sample(1400, ControlSession.Screen.COMMENTS, 1f, 0f); // 4°, stays on at lower speed
        assertTrue(c.commentVelocity() > 0f && c.commentVelocity() < down);
        sample(1500, ControlSession.Screen.COMMENTS, 2.5f, 0f); // 2.5°, stops
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1600, ControlSession.Screen.COMMENTS, 10f, 0f);
        assertEquals(-down, c.commentVelocity(), .001f);
    }

    @Test public void moderateTiltsDoMostOfTheWorkButTurnsDoNotScroll() {
        enterComments();
        sample(1200, ControlSession.Screen.COMMENTS, -12f, 0f); // 17°, near fast end
        assertTrue(c.commentVelocity() >= .8f);
        sample(1300, ControlSession.Screen.COMMENTS, 22f, 0f);
        assertTrue(c.commentVelocity() <= -.8f);
        sample(1400, ControlSession.Screen.COMMENTS, 14f, 13f);
        assertEquals(0f, c.commentVelocity(), 0f);
    }

    @Test public void slightSideOffsetStillArmsScrollWhenPitchReturnsToCenter() {
        for (long t = 0; t <= 1000; t += 100) sample(t, ControlSession.Screen.FEED, 5f, 0f);
        sample(1100, ControlSession.Screen.COMMENTS, 5f, 5f);
        sample(1200, ControlSession.Screen.COMMENTS, -2f, 5f);
        assertTrue(c.commentVelocity() > 0f);
        c.observe(1300, ControlSession.Screen.COMMENTS, null);
        sample(1400, ControlSession.Screen.COMMENTS, -2f, 5f);
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1500, ControlSession.Screen.COMMENTS, 5f, 5f);
        sample(1600, ControlSession.Screen.COMMENTS, -2f, 5f);
        assertTrue(c.commentVelocity() > 0f);
    }

    @Test public void stopsAndRequiresNeutralAfterInterruption() {
        enterComments();
        sample(1200, ControlSession.Screen.COMMENTS, -20f, 0f);
        c.observe(1300, ControlSession.Screen.COMMENTS, null);
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1400, ControlSession.Screen.COMMENTS, -20f, 0f);
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1500, ControlSession.Screen.COMMENTS, 5f, 0f);
        sample(1600, ControlSession.Screen.COMMENTS, -20f, 0f);
        assertTrue(c.commentVelocity() > 0);
        sample(1700, ControlSession.Screen.COMMENTS, 6f, 0f);
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1800, ControlSession.Screen.FEED, -20f, 0f);
        assertEquals(0f, c.commentVelocity(), 0f);
    }
    @Test public void neverScrollsDuringCloseTurnOrAfterGap() {
        enterComments();
        assertEquals(ControlSession.Action.CLOSE_COMMENTS,
            c.observe(1200, ControlSession.Screen.COMMENTS, new ControlSession.Pose(-8f, -22f)));
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1250, ControlSession.Screen.COMMENTS, -20f, 0f);
        assertEquals(0f, c.commentVelocity(), 0f);
        sample(1800, ControlSession.Screen.COMMENTS, -20f, 0f);
        assertEquals(0f, c.commentVelocity(), 0f);
    }
}