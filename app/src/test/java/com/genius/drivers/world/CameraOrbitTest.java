package com.genius.drivers.world;

import com.badlogic.gdx.Input;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraOrbitTest {
    private final CameraOrbit orbit=new CameraOrbit();
    private void advance(float speed) {
        for (int i=0;i<180;i++) orbit.update(1/60f,speed);
    }

    @Test public void keepsPedalsFreeAndRetainsTheChosenHeight() {
        orbit.enable(true);
        assertFalse(orbit.begin(0,.91f,.60f,10));
        assertFalse(orbit.begin(1,.13f,.57f,10));
        assertFalse(orbit.begin(1,.50f,.05f,10));
        assertTrue(orbit.begin(2,.5f,.5f,20));
        assertFalse(orbit.begin(3,.45f,.45f,25));
        assertTrue(orbit.drag(2,.91f,.78f));
        assertTrue(orbit.controls(2));
        advance(45);
        assertEquals(-161.95f,orbit.yaw,.01f);
        assertEquals(1.4f,orbit.lift,.01f);
        assertFalse(orbit.end(1,30,false));
        assertTrue(orbit.end(2,35,false));
        advance(45);
        assertEquals(0,orbit.yaw,.01f);
        assertEquals(1.4f,orbit.lift,.01f);
        assertFalse(orbit.controls(2));
    }

    @Test public void leftAndDownDragRotatePositiveAndRaiseTheCamera() {
        orbit.enable(true);
        assertTrue(orbit.begin(0,.55f,.40f,100));
        assertTrue(orbit.drag(0,.35f,.65f));
        advance(0);
        assertEquals(79,orbit.yaw,.02f);
        assertEquals(1.25f,orbit.lift,.01f);
    }

    @Test public void keyboardLooksAroundAndCentersOnRequest() {
        assertFalse(orbit.key(Input.Keys.UP,true));
        orbit.enable(true);
        orbit.key(Input.Keys.UP,true);
        orbit.key(Input.Keys.LEFT,true);
        for (int i=0;i<30;i++) orbit.update(1/60f,0);
        orbit.key(Input.Keys.UP,false);
        orbit.key(Input.Keys.LEFT,false);
        advance(0);
        assertEquals(-72.5f,orbit.yaw,.02f);
        assertEquals(-.46f,orbit.lift,.01f);
        assertTrue(orbit.key(Input.Keys.C,true));
        advance(0);
        assertEquals(0,orbit.yaw,.01f);
        assertEquals(0,orbit.lift,.01f);
    }

    @Test public void doubleTapResetsAndDisabledModeCannotTakePointers() {
        orbit.enable(true);
        orbit.begin(0,.42f,.50f,1);
        orbit.drag(0,.71f,.31f);
        orbit.end(0,10,false);
        advance(0);
        assertTrue(orbit.yaw< -100);
        assertEquals(-.46f,orbit.lift,.01f);
        for (int i=1;i<=2;i++) {
            orbit.begin(0,.45f,.42f,100000000L*i);
            orbit.end(0,100000000L*i+20000000L,false);
        }
        advance(0);
        assertEquals(0,orbit.lift,.01f);
        assertEquals(0,orbit.yaw,.01f);
        orbit.enable(false);
        assertFalse(orbit.begin(0,.44f,.53f,900000000));
    }
}
