package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public final class PuddlePlaneTest {
    @Test public void wallHitsAndAirborneWheelsCannotAnchorTheWater() {
        PuddlePlane plane=new PuddlePlane();
        VehicleState state=new VehicleState(4);
        state.normalY[0]=1;
        state.grounded[1]=true;
        state.normalX[1]=1;
        assertFalse(plane.fit(state));
        state.grounded[0]=true;
        state.hitY[0]=8;
        state.hitY[1]=80;
        state.y=9;
        assertTrue(plane.fit(state));
        Vector3 eye=new Vector3(10,11,26), look=new Vector3(0,-.6f,-.8f), up=new Vector3(0,.8f,-.6f);
        plane.reflect(eye,look,up);
        assertEquals(new Vector3(10,5,26),eye);
        assertEquals(new Vector3(0,.6f,-.8f),look);
        assertEquals(new Vector3(0,-.8f,-.6f),up);
        state.grounded[0]=false;
        assertFalse(plane.fit(state));
    }

    @Test public void bankedRoadUsesTheRenderFrameAndReversesOnlyTheNormalComponent() {
        PuddlePlane plane=new PuddlePlane();
        VehicleState state=new VehicleState(6);
        for (int i=0;i<6;i++) {
            state.grounded[i]=true;
            state.hitX[i]=i-2.5f;
            state.hitY[i]=4;
            state.hitZ[i]=12;
            state.normalY[i]=.8f;
            state.normalZ[i]=.6f;
        }
        assertTrue(plane.fit(state));
        Vector3 point=new Vector3(0,4,-12);
        Vector3 normal=new Vector3(0,.8f,-.6f);
        assertTrue(plane.normal.epsilonEquals(normal,1e-6f));
        Vector3 eye=new Vector3(point).mulAdd(normal,3);
        Vector3 original=new Vector3(eye);
        Vector3 look=new Vector3(0,0,-1), up=new Vector3(0,1,0);
        plane.reflect(eye,look,up);
        assertEquals(-3,plane.height(eye),1e-5);
        assertTrue(eye.epsilonEquals(new Vector3(point).mulAdd(normal,-3),1e-5f));
        assertEquals(1,look.len2(),1e-5);
        assertEquals(0,look.dot(up),1e-5);
        assertEquals(-.6f,look.dot(normal),1e-5);
        plane.reflect(eye,look,up);
        assertTrue(eye.epsilonEquals(original,1e-5f));
        assertTrue(look.epsilonEquals(new Vector3(0,0,-1),1e-5f));
        assertTrue(up.epsilonEquals(Vector3.Y,1e-5f));
    }
}
