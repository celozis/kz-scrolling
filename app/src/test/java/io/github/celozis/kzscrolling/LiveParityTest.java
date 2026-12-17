package io.github.celozis.kzscrolling;

import static io.github.celozis.kzscrolling.ControlSession.Action.NEXT_SHORT;
import static io.github.celozis.kzscrolling.ControlSession.Screen.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class LiveParityTest {
    private static ControlSession.Pose pose(float pitch, float yaw) {
        return new ControlSession.Pose(pitch, yaw);
    }

    @Test public void savedCustomNextUsesTheSamePreviewNeutralAndExactCrossingTimestamp() {
        String savedMap = GestureMap.defaults().encode();
        String savedLimits = GestureThresholds.defaults().with(0, 13f).encode();
        ControlPreset preset = ControlPreset.decode(savedMap, savedLimits);
        ControlSession preview = preset.newSession();
        for (int t = 0; t <= 1000; t += 100) preview.observe(t, FEED, pose(4f, 0f));
        NeutralHandoff handoff = new NeutralHandoff();
        handoff.remember(preview.neutralPose(), 0, 1000);
        ControlSession live = ControlPreset.decode(savedMap, savedLimits).newSession();
        live.useNeutral(handoff.take(0, 1100));
        assertEquals(4f, live.neutralPose().pitch(), 0f);

        // Starting live never arms a pose already held across the app change.
        assertNull(live.observe(1120, FEED, pose(17, 0)));
        preview.changeSource();
        for (ControlSession engine : new ControlSession[]{preview, live}) {
            assertNull(engine.observe(1200, FEED, pose(4, 0)));
            assertNull(engine.observe(1275, FEED, pose(16.8f, 1)));
            assertEquals(NEXT_SHORT, engine.observe(1350, FEED, pose(17, 1)));
            assertNull(engine.observe(1425, FEED, pose(20, 0)));
        }
    }

    @Test public void mildStableOffsetCanAdaptButDoesNotTurnReturnToOldPoseIntoLike() {
        ControlSession live = new ControlSession();
        live.useNeutral(pose(0, 0));
        for (long t = 1000; t <= 2300; t += 100) {
            assertNull(live.observe(t, FEED, pose(8, 0)));
            assertEquals(ControlSession.NeutralSource.PREVIEW_PENDING, live.neutralSource());
        }
        assertNull(live.observe(2400, FEED, pose(8, 0)));
        assertEquals(ControlSession.NeutralSource.ADJUSTED, live.neutralSource());
        assertEquals(8f, live.neutralPose().pitch(), 0f);
        assertNull(live.observe(2500, FEED, pose(8, 0)));
        assertNull(live.observe(2600, FEED, pose(0, 0)));
        assertNull(live.observe(2700, FEED, pose(0, 0)));
    }

    @Test public void heldTriggerNeverBecomesNewNeutralOrFiresAcrossHandoff() {
        ControlSession live = new ControlSession();
        live.useNeutral(pose(0, 0));
        for (long t = 1000; t <= 3100; t += 100) assertNull(live.observe(t, FEED, pose(20, 0)));
        assertEquals(0f, live.neutralPose().pitch(), 0f);
        assertEquals(ControlSession.NeutralSource.PREVIEW_PENDING, live.neutralSource());
        assertNull(live.observe(3200, FEED, pose(0, 0)));
        assertEquals(ControlSession.NeutralSource.PREVIEW, live.neutralSource());
        assertEquals(NEXT_SHORT, live.observe(3300, FEED, pose(17, 0)));
    }

    @Test public void handoffIsFiniteFreshSameRotationAndUsedAtMostOnce() {
        NeutralHandoff handoff = new NeutralHandoff();
        handoff.remember(pose(Float.NaN, 0), 0, 10);
        assertNull(handoff.take(0, 20));
        handoff.remember(new ControlSession.Pose(3, 2, .5f, .9f), 0, 1000);
        assertEquals(pose(3, 2), handoff.take(0, 1100));
        assertNull(handoff.take(0, 1200));
        handoff.remember(pose(4, 1), 0, 1400);
        assertNull(handoff.take(1, 1500));
        handoff.remember(pose(4, 1), 0, 1600);
        assertNull(handoff.take(0, 1600 + NeutralHandoff.MAX_AGE_MS + 1));
        handoff.remember(pose(4, 1), 0, 1900);
        handoff.clear();
        assertNull(handoff.take(0, 2000));
    }

    @Test public void sameReelsIdentityToleratesLayoutJitterButAnOverlayInvalidatesInFlightPose() {
        PresentationGate gate = new PresentationGate();
        PresentationGate.Key reels = new PresentationGate.Key(FEED, "com.instagram.android", 42);
        assertTrue(gate.update(reels));
        PresentationGate.Ticket captured = gate.snapshot();
        // Insets may move a few pixels without changing this recognized presentation.
        assertFalse(gate.update(new PresentationGate.Key(FEED, "com.instagram.android", 42)));
        assertTrue(gate.isCurrent(captured));
        assertTrue(gate.update(PresentationGate.Key.OTHER));
        assertTrue(gate.update(reels));
        assertFalse(gate.isCurrent(captured));
        assertFalse(gate.isCurrent(null));
    }

    @Test public void packageWindowAndSheetTransitionsInvalidateRecognitionEvenWithoutGeometryChanges() {
        PresentationGate gate = new PresentationGate();
        gate.update(new PresentationGate.Key(FEED, "com.instagram.android", 42));
        var fromFirstWindow = gate.snapshot();
        gate.update(new PresentationGate.Key(FEED, "com.instagram.android", 43));
        assertFalse(gate.isCurrent(fromFirstWindow));
        var fromNewWindow = gate.snapshot();
        gate.update(new PresentationGate.Key(COMMENTS, "com.instagram.android", 43));
        assertFalse(gate.isCurrent(fromNewWindow));
        var fromComments = gate.snapshot();
        gate.update(new PresentationGate.Key(COMMENTS, "com.google.android.youtube", 43));
        assertFalse(gate.isCurrent(fromComments));
        gate.update(PresentationGate.Key.OTHER);
        assertFalse(gate.isCurrent(gate.snapshot())); // Other is never an actionable endpoint.
    }

    @Test public void inputTimingAcceptsTheSameFreshSamplesInBothConsumersDespiteJitter() {
        FrameCadence a = new FrameCadence();
        FrameCadence b = new FrameCadence();
        long[] arrivals = {1000, 1035, 1075, 1149, 1158, 1218, 1235, 1370};
        boolean[] expected = {true, false, true, false, true, false, true, true};
        for (int i = 0; i < arrivals.length; i++) {
            assertEquals(expected[i], a.accept(arrivals[i]));
            assertEquals(expected[i], b.accept(arrivals[i]));
        }
        assertTrue(FrameCadence.fresh(1000, 1350));
        assertFalse(FrameCadence.fresh(1000, 1351));
        assertFalse(FrameCadence.fresh(1000, 999));
        a.reset();
        assertTrue(a.accept(1371));
    }
}
