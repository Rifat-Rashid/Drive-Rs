package com.genius.drivers.rendering;

import static org.junit.Assert.*;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

public final class RearViewTest {
    private final VehicleState car=new VehicleState(4);
    private final Vector3 eye=new Vector3(),back=new Vector3(),up=new Vector3();

    @Test public void mirrorLooksBehindAndSlightlyDownFromRearOfCabin() {
        car.x=36;
        car.y=2;
        car.z=88;
        RearView.pose(car,1.4f,2,new Quaternion(),eye,back,up);
        assertEquals(36,eye.x,1e-5f);
        assertTrue(eye.y>2 && eye.y<3);
        assertTrue(eye.z>-88 && eye.z<-86);
        assertTrue(back.z>.99f && back.y<0);
        assertEquals(0,up.dot(back),1e-5f);
        assertEquals(1,up.len(),1e-5f);
        assertEquals(1,back.len(),1e-5f);
    }

    @Test public void yawRotatesLensWithCarEvenWhenReversing() {
        car.qy=car.qw=(float)Math.sqrt(.5);
        car.vx=-10;
        RearView.pose(car,1.4f,2,new Quaternion(),eye,back,up);
        assertTrue(eye.x<-1);
        assertTrue(back.x<-.99f);
        assertEquals(0,back.z,1e-5f);
        assertTrue(up.y>.99f);
    }

    @Test public void mirrorFitsTheTopOfTheHud() {
        assertEquals(1,RearView.scale(1280,720),0);
        assertEquals(2,RearView.scale(2560,1440),0);
        assertEquals(1,RearView.scale(1600,720),0);
        assertEquals(.75,RearView.scale(960,720),0);
        assertEquals(4,RearView.WIDTH/RearView.HEIGHT,0);
        assertTrue(RearView.HEIGHT+RearView.TOP<=90);
    }
}
