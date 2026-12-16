package com.genius.drivers.surfaces;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.DriveCommand;
import org.junit.Test;
import static org.junit.Assert.*;

public final class BeachContactTest {
    private static final Vector3 POINT=new Vector3(1,9,2);
    private static final Vector3 CENTER=new Vector3(0,10,0);
    private static final Vector3 MOTION=new Vector3(0,0,18);
    private static final float EPS=.00001f;
    private static BeachContact contact(float sand,float damp,float height) {
        BeachContact b=new BeachContact();
        b.sample(new SurfaceSystem.Coast() {
            public float sand(float x,float z) { return sand; }
            public float height(float x,float z) { return height; }
            public float wetness(float x,float y,float z) { return damp; }
        },POINT,.32f);
        return b;
    }
    private static DriveCommand resistance(BeachContact b,Vector3 velocity,float pressure) {
        DriveCommand c=new DriveCommand(4);
        b.resist(c,POINT,CENTER,velocity,pressure,4000,0);
        return c;
    }
    @Test public void firmWetSandAndFloodedSandAreDistinct() {
        BeachContact dry=contact(1,0,8), packed=contact(1,1,8), shallow=contact(1,1,9.16f), deep=contact(1,1,10);
        float loose=dry.grip(.82f,.77f,.5f);
        assertEquals(.77f,loose,EPS);
        assertTrue(packed.grip(.82f,.77f,.5f)>loose);
        assertEquals(.5f,deep.grip(.82f,.77f,.5f),EPS);
        assertEquals(.5f,shallow.flooded,EPS);
        assertEquals(1,dry.dust(),0);
        assertEquals(0,packed.dust(),0);
        assertTrue(dry.imprint(0)>0);
        assertTrue(packed.imprint(0)>dry.imprint(0));
        assertEquals(0,shallow.imprint(1),0);
        float drag=resistance(dry,MOTION,1).forceZ;
        assertTrue(drag<resistance(packed,MOTION,1).forceZ);
        assertTrue(resistance(shallow,MOTION,1).forceZ<drag);
        assertTrue(resistance(deep,MOTION,1).forceZ<resistance(shallow,MOTION,1).forceZ);
    }
    @Test public void onlyLoadedMovingContactsResistAndPullOnTheirOwnSide() {
        BeachContact b=contact(1,0,Float.NEGATIVE_INFINITY);
        DriveCommand c=resistance(b,MOTION,1);
        assertTrue(c.forceZ<0);
        assertTrue(c.torqueY>0);
        assertEquals(-c.forceZ,resistance(b,new Vector3(0,0,-18),1).forceZ,EPS);
        assertEquals(0,resistance(b,Vector3.Zero,1).forceZ,0);
        assertEquals(0,resistance(b,MOTION,-1).forceZ,0);
        b.clear();
        assertEquals(0,resistance(b,MOTION,1).forceZ,0);
        assertEquals(0,resistance(contact(0,1,8),MOTION,1).forceZ,0);
        assertEquals(.82f,contact(0,1,8).grip(.82f,.77f,.5f),EPS);
    }
}
