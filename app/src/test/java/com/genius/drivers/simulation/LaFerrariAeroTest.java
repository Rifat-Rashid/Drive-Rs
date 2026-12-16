package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class LaFerrariAeroTest {
    private final LaFerrariAero aero=(LaFerrariAero)ActiveAero.create("LaFerrari");
    private final VehicleState state=new VehicleState(4);

    private DriveCommand settle(float speed, float brake, float yaw) {
        state.wy=yaw;
        DriveCommand cmd=null;
        for (int i=0;i<100;i++) {
            cmd=new DriveCommand(4);
            aero.step(cmd,state,speed,brake,.01f);
        }
        return cmd;
    }

    @Test public void bothTurnsAndBrakingIncreaseLoadAtTheReferenceSpeed() {
        Arrays.fill(state.grounded,true);
        float v=200/3.6f;
        DriveCommand cruise=settle(v,0,0);
        assertEquals(90,-cruise.forceY/9.80665f,.01f);
        for (float yaw : new float[]{.2f,-.2f}) {
            DriveCommand corner=settle(v,0,yaw);
            assertEquals(360,-corner.forceY/9.80665f,.01f);
        }
        assertTrue(settle(v,1,0).forceZ < cruise.forceZ);
        assertEquals(1,aero.extension(),0);
        Arrays.fill(state.grounded,false);
        assertEquals(-22.5f*9.80665f,settle(v/2,0,.4f).forceY,.01f);
        assertEquals(0,aero.extension(),0);
    }

    @Test public void previewRestAndReverse() {
        aero.preview(1,1);
        assertEquals(.5f,aero.extension(),0);
        aero.preview(2,.03f);
        assertTrue(aero.extension()>.5f && aero.extension()<1);
        aero.preview(2,1);
        assertEquals(1,aero.extension(),0);
        aero.reset();
        assertEquals(0,aero.extension(),0);
        assertEquals(0,settle(-20,1,0).forceY,0);
        assertTrue(settle(-20,1,0).forceZ>0);
        assertEquals(0,aero.extension(),0);
    }
}
