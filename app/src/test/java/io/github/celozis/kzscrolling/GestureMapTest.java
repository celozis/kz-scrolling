package io.github.celozis.kzscrolling;
import static org.junit.Assert.*;
import static io.github.celozis.kzscrolling.ControlSession.Action.*;
import static io.github.celozis.kzscrolling.GestureMap.Move.*;
import org.junit.Test;

public class GestureMapTest {
    @Test public void swapPersistsAndRoundTrips() {
        GestureMap map = GestureMap.defaults().swap(NEXT_SHORT, DOWN);
        assertEquals(NEXT_SHORT, map.action(DOWN));
        assertEquals(TOGGLE_LIKE, map.action(UP));
        assertEquals(OPEN_COMMENTS, map.action(RIGHT));
        assertEquals(map.encode(), GestureMap.decode(map.encode()).encode());
        assertEquals(NEXT_SHORT, GestureMap.defaults().action(UP));
    }
    @Test public void invalidSwapsNeverOccupyScrollAxes() {
        GestureMap map = GestureMap.defaults();
        assertFalse(map.allowed(CLOSE_COMMENTS, UP));
        assertFalse(map.allowed(NEXT_SHORT, LEFT));
        assertTrue(map.allowed(OPEN_COMMENTS, LEFT));
        assertEquals(CLOSE_COMMENTS, map.swap(OPEN_COMMENTS, LEFT).action(RIGHT));
        assertEquals(map.encode(), GestureMap.decode("UP,UP,UP,UP").encode());
        assertEquals(map.encode(), GestureMap.decode("garbage").encode());
    }
    @Test public void reassignedGestureDrivesActualController() {
        ControlSession session = new ControlSession(GestureMap.defaults().swap(NEXT_SHORT, DOWN));
        for (int t=0;t<=1000;t+=100) session.observe(t,ControlSession.Screen.FEED,new ControlSession.Pose(0,0));
        assertEquals(NEXT_SHORT, session.observe(1100, ControlSession.Screen.FEED,new ControlSession.Pose(-20,0)));
    }
}
