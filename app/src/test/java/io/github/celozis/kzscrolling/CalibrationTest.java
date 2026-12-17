package io.github.celozis.kzscrolling;

import static io.github.celozis.kzscrolling.ControlSession.Action.*;
import static io.github.celozis.kzscrolling.ControlSession.Screen.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class CalibrationTest {
    @Test public void savedThresholdsAreBoundedAndBadDataUsesDefaults() {
        GestureThresholds d = GestureThresholds.defaults();
        assertEquals(d, GestureThresholds.decode("NaN:Infinity:bad:17:4.5:24:24"));
        assertEquals(d, GestureThresholds.decode("20:20"));
        GestureThresholds custom = d.with(0, 15f).with(1, 9.5f).with(4, 5f);
        assertEquals(custom, GestureThresholds.decode(custom.encode()));
        assertEquals(d.next(), d.with(0, Float.POSITIVE_INFINITY).next(), 0f);
        assertTrue(d.with(1, -999f).like() >= 8f);
        assertTrue(d.with(4, 999f).commentStart() <= 14f);
    }

    @Test public void calibrationAndLiveExposeTheSameThresholdCrossing() {
        GestureThresholds saved = GestureThresholds.defaults().with(0, 13f);
        ControlSession live = new ControlSession(GestureMap.defaults(), GestureThresholds.decode(saved.encode()));
        ControlSession preview = new ControlSession(GestureMap.defaults(), saved);
        for(long t=0;t<=1000;t+=100) {
            ControlSession.Pose p = new ControlSession.Pose(4f, 0f);
            assertEquals(live.observe(t, FEED, p), preview.observe(t, FEED, p));
        }
        assertEquals(4f, preview.neutralPose().pitch(), 0f);
        assertNull(live.observe(1100, FEED, new ControlSession.Pose(16f, 0f)));
        assertNull(preview.observe(1100, FEED, new ControlSession.Pose(16f, 0f)));
        assertEquals(NEXT_SHORT, live.observe(1200, FEED, new ControlSession.Pose(17f, 0f)));
        assertEquals(NEXT_SHORT, preview.observe(1200, FEED, new ControlSession.Pose(17f, 0f)));
        assertEquals(ControlSession.Stage.TRIGGER, preview.stage());
        assertNull(preview.observe(1280, FEED, new ControlSession.Pose(17f, 0f)));
        assertEquals(ControlSession.Stage.RECENTER, preview.stage());
    }

    @Test public void resetNeutralIsNotAnActionAndRejectsPoseUntilStableAgain() {
        ControlSession c = new ControlSession();
        for(long t=0;t<=1000;t+=100) c.observe(t, FEED, new ControlSession.Pose(4f, 0f));
        c.resetNeutral();
        assertNull(c.neutralPose());
        assertNull(c.observe(1080, FEED, new ControlSession.Pose(-30f, 0f)));
        assertEquals(ControlSession.Stage.CALIBRATING, c.stage());
        assertNull(c.observe(1160, FEED, null));
        assertEquals(ControlSession.Stage.NO_POSE, c.stage());
        for(long t=1200;t<=2200;t+=100) assertNull(c.observe(t, FEED, new ControlSession.Pose(8f, 0f)));
        assertEquals(8f, c.neutralPose().pitch(), 0f);
        assertNull(c.observe(2280, OTHER, new ControlSession.Pose(-25f, 0f)));
        assertEquals(ControlSession.Stage.NO_SCREEN, c.stage());
    }

    @Test public void calibrationAndLiveLeasesNeverOverlapAndStaleReleaseIsHarmless() {
        CameraUse gate = new CameraUse();
        var live = gate.acquire(CameraUse.Mode.LIVE);
        assertNotNull(live);
        assertNull(gate.acquire(CameraUse.Mode.PREVIEW));
        gate.release(live);
        var preview = gate.acquire(CameraUse.Mode.PREVIEW);
        assertNotNull(preview);
        gate.release(live);
        assertNull(gate.acquire(CameraUse.Mode.LIVE));
        gate.release(preview);
        assertNotNull(gate.acquire(CameraUse.Mode.LIVE));
    }

    @Test public void changedCommentThresholdAppliesBeforeAnyScrollWouldBeDispatched() {
        GestureThresholds tuned = GestureThresholds.defaults().with(4, 5.5f);
        ControlSession c = new ControlSession(GestureMap.defaults(), tuned);
        for (long n = 0; n <= 1000; n += 100) c.observe(n, FEED, new ControlSession.Pose(0, 0));
        c.observe(1100, COMMENTS, new ControlSession.Pose(0, 0));
        assertNull(c.observe(1200, COMMENTS, new ControlSession.Pose(-5, 0)));
        assertEquals(0f, c.commentVelocity(), 0f);
        assertNull(c.observe(1300, COMMENTS, new ControlSession.Pose(-6, 0)));
        assertTrue(c.commentVelocity() > 0f);
        assertEquals(ControlSession.Stage.SCROLL, c.stage());
    }

    @Test public void eyeSettingAndReportedWinkUseTheObservedClosure() {
        GestureThresholds tuned = GestureThresholds.defaults().with(5, 15f);
        ControlSession c = new ControlSession(GestureMap.defaults(), tuned);
        for (long n = 0; n <= 1000; n += 100) c.observe(n, FEED, new ControlSession.Pose(0, 0));
        assertNull(c.observe(1100, FEED, new ControlSession.Pose(0, 0, .95f, .95f)));
        assertNull(c.observe(1160, FEED, new ControlSession.Pose(0, 0, .20f, .95f)));
        assertNull(c.observe(1300, FEED, new ControlSession.Pose(0, 0, .20f, .95f)));
        assertNull(c.observe(1400, FEED, new ControlSession.Pose(0, 0, .95f, .95f)));
        assertNull(c.observe(1460, FEED, new ControlSession.Pose(0, 0, .13f, .95f)));
        assertNull(c.observe(1600, FEED, new ControlSession.Pose(0, 0, .11f, .95f)));
        assertEquals(OPEN_SHARE, c.observe(1690, FEED, new ControlSession.Pose(0, 0, .95f, .95f)));
        assertEquals(.11f, c.winkClosureAtTrigger(), .001f);
    }

    @Test public void screenMappingRotatesBeforeMirroringAndFitsAspectRatio() {
        var p = PreviewCoordinates.map(20, 30, 100, 200, 90, 400, 400);
        assertEquals(60f, p.x(), .001f);
        assertEquals(140f, p.y(), .001f);
        var q = PreviewCoordinates.map(20, 30, 100, 200, 0, 400, 400);
        assertEquals(260f, q.x(), .001f);
        assertEquals(60f, q.y(), .001f);
        var half = PreviewCoordinates.map(20, 30, 100, 200, 180, 400, 400);
        assertEquals(140f, half.x(), .001f);
        assertEquals(340f, half.y(), .001f);
        var three = PreviewCoordinates.map(20, 30, 100, 200, 270, 400, 400);
        assertEquals(340f, three.x(), .001f);
        assertEquals(260f, three.y(), .001f);
    }
}
