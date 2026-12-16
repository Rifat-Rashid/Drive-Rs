package com.genius.drivers.world;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.Gdx;
import org.junit.Before;
import org.junit.After;
import java.lang.reflect.Proxy;
import org.junit.Test;
import static org.junit.Assert.*;

public final class KeyboardDriveTest {
    private final DriveView view=new DriveView();
    private boolean touchBrake;
    private long time;
    private Input previous;
    @Before public void installKeyboard() { previous=Gdx.input; Gdx.input=input; }
    @After public void restoreKeyboard() { Gdx.input=previous; }
    private final Input input=(Input)Proxy.newProxyInstance(Input.class.getClassLoader(),
            new Class<?>[]{Input.class},(proxy,method,args)->{
                switch (method.getName()) {
                    case "getCurrentEventTime": return time+=30_000_000L;
                    case "getMaxPointers": return 1;
                    case "isTouched": return touchBrake;
                    case "getX": return 1045;
                    case "getY": return 435;
                    case "getAccelerometerY": return 4.903325f;
                    case "getRotation": return 90;
                    default: throw new AssertionError(method);
                }
            });

    private void check(float gas,float brake,float turn) {
        view.sample(input,1280,720);
        assertEquals(gas,view.throttle,0);
        assertEquals(brake,view.brake,0);
        assertEquals(turn,view.steer,1e-5);
    }

    @Test public void holdThrottleAndSteerIndependently() {
        assertTrue(view.keyDown(Input.Keys.W));
        view.keyDown(Input.Keys.A);
        check(1,0,-1);
        check(1,0,-1);
        view.keyDown(Input.Keys.D);
        check(1,0,0);
        view.keyUp(Input.Keys.A);
        check(1,0,1);
        view.keyUp(Input.Keys.W);
        view.keyDown(Input.Keys.S);
        check(0,1,1);
        view.keyUp(Input.Keys.D);
        check(0,1,0);
        view.keyUp(Input.Keys.S);
        check(0,0,0);
        assertFalse(view.keyDown(Input.Keys.BACK));
    }

    @Test public void digitalSteeringOverridesTiltUntilBothKeysAreReleased() {
        view.tilt=true;
        view.keyDown(Input.Keys.W);
        assertTrue(view.usingTilt());
        check(1,0,.5f);
        view.keyDown(Input.Keys.A);
        check(1,0,-1);
        assertFalse(view.usingTilt());
        view.keyDown(Input.Keys.D);
        check(1,0,0);
        view.releaseKeys();
        check(0,0,.5f);
        assertTrue(view.tilt);
    }

    @Test public void repeatedPairedEventsHoldAcrossDisplayFramesAndThenStop() {
        DriveView.Button key=new DriveView.Button();
        for (long i=0;i<1500;i+=33) {
            key.event(true,i*1_000_000);
            key.event(false,i*1_000_000+80_000);
            for (int frame=1;frame<=33;frame+=4) assertTrue(key.held((i+frame)*1_000_000));
        }
        assertFalse(key.held(1_570_000_000));
        key.event(true,2_000_000_000L);
        key.event(true,2_400_000_000L);
        assertTrue(key.held(4_000_000_000L));
        key.event(false,4_000_000_000L);
        assertFalse(key.held(4_000_000_000L));
    }

    @Test public void touchAndKeyboardMixAndResetWithoutSticking() {
        touchBrake=true;
        view.keyDown(Input.Keys.D);
        check(0,1,1);
        touchBrake=false;
        view.keyDown(Input.Keys.W);
        check(1,0,1);
        view.reset();
        check(0,0,0);
    }
}
