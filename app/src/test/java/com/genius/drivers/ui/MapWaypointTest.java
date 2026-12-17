package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.genius.drivers.ui.MapGesture.Result.*;

public final class MapWaypointTest {
    private static final long MS=1_000_000;
    private final MapGesture gesture=new MapGesture();
    private final MapWaypoint point=new MapWaypoint();

    @Test public void overviewAndPannedZoomUseTheSameWorldPoint() {
        for (float w:new float[]{620,940,1248,5712,8568,10710}) {
            float left=w>1248?-3200:24,bottom=w>1248?-1400:360-w/4;
            for (float x:new float[]{-4500,-1923.75f,0,3995}) {
                for (float z:new float[]{-2998,-822.56f,0,4000}) {
                    point.place(left+w*EventMap.u(x),bottom+w*.5f*(1-EventMap.v(z)),left,bottom,w);
                    assertTrue(point.active);
                    assertEquals(x,point.x,.003);
                    assertEquals(z,point.z,.003);
                }
            }
        }
    }

    @Test public void straightLineDistanceFollowsHudUnits() {
        assertEquals("0 m",point.distance(0,0,true).toString());
        assertEquals("500 m",point.distance(300,400,true).toString());
        assertEquals("5.0 km",point.distance(-3000,4000,true).toString());
        assertEquals("1.0 mi",point.distance(1609.344f,0,false).toString());
        assertEquals("100 ft",point.distance(0,30.48f,false).toString());
    }

    private MapGesture.Result tap(float x,long startMs) {
        gesture.press(0,x,240,true,startMs*MS);
        return gesture.release(0,x+1,240,(startMs+40)*MS);
    }

    @Test public void twoTapsBeforeRenderingPlaceOnceAndSuppressIconSelection() {
        assertEquals(NONE,tap(378,0));
        assertEquals(PLACE,tap(384,160));
        assertEquals(384,gesture.x,0);
        assertFalse(gesture.singleTap(800*MS,false));
        assertEquals(NONE,tap(384,900));
        assertFalse(gesture.singleTap(1100*MS,false));
        assertTrue(gesture.singleTap(1300*MS,false));
        assertFalse(gesture.singleTap(1400*MS,false));
    }

    @Test public void separateLocationsAndSlowTapsNeverPair() {
        assertEquals(NONE,tap(120,0));
        assertEquals(NONE,tap(340,140));
        assertEquals(NONE,tap(340,700));
        assertTrue(gesture.singleTap(750*MS,true)); // Quick sidebar press must see the new selection.
        gesture.press(0,1300,50,false,760*MS);
        assertEquals(CONTROL,gesture.release(0,1300,50,840*MS));
        assertFalse(gesture.singleTap(1600*MS,false));
    }

    @Test public void holdFiresOnceWithOrWithoutIntermediateFrames() {
        gesture.press(0,220,240,true,0);
        assertFalse(gesture.hold(490*MS));
        assertTrue(gesture.hold(560*MS));
        assertFalse(gesture.hold(700*MS));
        assertEquals(NONE,gesture.release(0,220,240,810*MS));
        assertEquals(NONE,tap(220,900));
        gesture.press(0,220,240,true,1000*MS);
        assertEquals(CLEAR,gesture.release(0,220,240,1700*MS));
        assertFalse(gesture.singleTap(2600*MS,false));
        gesture.press(0,50,670,false,3000*MS);
        assertFalse(gesture.hold(3800*MS));
        assertEquals(CONTROL,gesture.release(0,50,670,3900*MS));
    }

    @Test public void panCancelsTapAndHoldEvenAfterReturningToStart() {
        EventMap.MapViewport view=new EventMap.MapViewport();
        view.change(1);
        assertEquals(NONE,tap(220,0));
        gesture.press(0,220,240,true,100*MS);
        gesture.drag(0,320,300,view);
        assertTrue(view.u<.5f && view.v>.5f);
        gesture.drag(0,220,240,view);
        assertFalse(gesture.hold(1000*MS));
        assertEquals(NONE,gesture.release(0,220,240,1010*MS));
        assertFalse(gesture.singleTap(1600*MS,false));
    }

    @Test public void secondFingerAndLifecycleCancellationCannotCompleteAGesture() {
        gesture.press(3,300,240,true,0);
        gesture.press(0,1300,50,false,12*MS);
        assertEquals(NONE,gesture.release(0,1300,50,50*MS));
        assertEquals(NONE,gesture.release(3,300,240,70*MS));
        gesture.cancel();
        assertEquals(NONE,tap(300,100));
        gesture.press(0,300,240,true,170*MS);
        gesture.cancel();
        assertFalse(gesture.hold(1200*MS));
        assertEquals(NONE,gesture.release(0,300,240,1250*MS));
        assertFalse(gesture.singleTap(1700*MS,false));
    }
}
