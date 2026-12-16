package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ShorelineTest {
    private static final float EPS=.00001f;
    private static Shoreline water(float amplitude) {
        float[][] wave={
                {amplitude,0,0,0},{1,0,0,1},{0,1,1,0},
                {(float)Math.PI/4,0,0,0},{(float)Math.PI/2,0,0,0},{.5f,0,0,0}
        };
        return new Shoreline(new float[]{0,9,0},new float[]{100,100},new float[]{1,1,1},wave);
    }

    static Shoreline flat() { return water(0); }

    @Test public void contactInterpolatesTheDisplacedTrianglesAndFollowsTheClock() {
        Shoreline s=water(1);
        // The x=0 vertex slides by +.5 m. The x=2 vertex rises 1 m.
        assertEquals(9,s.height(.5f,-2),EPS);
        assertEquals(9.5f,s.height(1.25f,-2),EPS);
        assertEquals(10,s.height(2,0),EPS);
        assertEquals(8,s.height(-2,3),EPS);
        s.advance(null,0);
        assertEquals(9.5f,s.height(1.25f,-2),EPS);
        s.advance(null,1);
        assertEquals(10,s.height(0,-2),EPS);
        // A distant cell can reuse a vertex cache slot without changing the answer.
        s.height(64,-2);
        assertEquals(10,s.height(0,-2),EPS);
    }

    @Test public void twoAxesUseBothHalvesOfTheDrawnGridAndPreserveSimulationZ() {
        // One diagonal wave in CD. Vertices (0,0), (2,0), (0,2), (2,2) rise
        // by 0, 1, 1, 0 m. The shared diagonal connects the two high vertices.
        float[][] wave={{0,0,1,0},{0,0,0,0},{1,1,0,0},{0,0,(float)Math.PI/4,0},{0,0,0,0},{0,0,0,0}};
        Shoreline s=new Shoreline(new float[]{0,9,0},new float[]{100,100},new float[]{1,1,1},wave);
        assertEquals(10,s.height(1,1),EPS);
        assertEquals(9.5f,s.height(.5f,.5f),EPS);
        assertEquals(9.5f,s.height(1.5f,1.5f),EPS);
        assertEquals(8,s.height(-1,-1),EPS);
    }

    @Test public void packedSandTransitionsToDryWithoutExtendingBeyondTheOcean() {
        Shoreline s=flat();
        assertEquals(1,s.wetness(0,8.9f,0),0);
        assertEquals(.78f,s.wetness(0,9.3f,0),EPS);
        assertTrue(s.wetness(0,10,0)>0 && s.wetness(0,10,0)<.78f);
        assertEquals(0,s.wetness(0,11,0),0);
        assertFalse(s.nearWater(11));
        assertEquals(Float.NEGATIVE_INFINITY,s.height(0,101),0);
        assertEquals(0,s.wetness(-101,8,0),0);
        assertEquals(0,s.wetness(101,8,0),0);
        assertEquals(0,s.wetness(0,8,-101),0);
    }

    @Test public void highWaterRecedesAtTheSameRateAtAllFrameRates() {
        for (float rate:new float[]{.18f/3,.032f/3,.9f}) {
            float expected=CoastalWater.decay(0,1,rate);
            assertTrue(expected>0);
            assertEquals(rate,expected,1/255f);
            for (int fps:new int[]{20,30,60,120}) {
                float sum=0;
                for (int i=0;i<fps;i++) sum+=CoastalWater.decay(i/(float)fps,(i+1)/(float)fps,rate);
                assertEquals(expected,sum,EPS);
            }
        }
        assertEquals(0,CoastalWater.decay(8,8,.18f),0);
    }

    @Test public void onlyTheSubmergedExteriorViewOnTerrainNeedsAHeightFloor() {
        Shoreline s=water(1);
        VehicleState car=new VehicleState(2);
        car.x=0;
        car.y=8;
        car.grounded[0]=true;
        car.hitLayer[0]=15;
        assertEquals(8.7f,s.chaseHeight(car,2,8.7f,0),0);
        car.hitLayer[0]=9;
        assertEquals(10.48f,s.chaseHeight(car,2,8.7f,0),EPS);
        assertEquals(10.8f,s.chaseHeight(car,2,10.8f,0),0);
        assertEquals(8.7f,s.chaseHeight(car,102,8.7f,0),0);
        car.y=10.5f;
        assertEquals(8.7f,s.chaseHeight(car,2,8.7f,0),0);
    }
}
