package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.surfaces.SurfaceSystem;
import java.nio.IntBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TerrainTrailsTest {
    private static final int SIZE=TerrainTrails.SIZE;
    private final TerrainTrails field=new TerrainTrails(IntBuffer.allocate(SIZE*SIZE));
    private final VehicleState car=new VehicleState(2);
    private float sand,water=-1;
    private final SurfaceSystem.Coast coast=new SurfaceSystem.Coast() {
        @Override public float sand(float x,float z) { return sand; }
        @Override public float height(float x,float z) { return water; }
        @Override public float wetness(float x,float y,float z) { return 0; }
    };

    private void hit(int wheel,float x,float z,int layer,float load,float wet) {
        field.advance(.02f,x,z);
        car.hitLayer[wheel]=layer;
        car.grounded[wheel]=layer>=0;
        car.hitX[wheel]=x;
        car.hitZ[wheel]=z;
        car.normalY[wheel]=1;
        car.load[wheel]=load;
        field.contact(car,wheel,.34f,3500,wet,coast);
    }

    private int pixel(float x,float z) {
        int u=Math.floorMod((int)Math.floor(x*TerrainTrails.PPM),SIZE);
        int v=Math.floorMod((int)Math.floor(z*TerrainTrails.PPM),SIZE);
        return field.pixels.get(v*SIZE+u);
    }

    @Test public void rollingSandRetainsContactAcrossPageAndWorldAxes() {
        sand=1;
        hit(0,-.8f,-1,9,3500,0);
        hit(1,.8f,-1,9,3500,0);
        hit(0,-.8f,1,9,3500,0);
        hit(1,.8f,1,9,3500,0);
        for (float z:new float[]{-.94f,-.06f,.06f,.94f}) {
            assertNotEquals(0,pixel(-.8f,z));
            assertNotEquals(0,pixel(.8f,z));
            assertEquals(0,pixel(0,z));
        }
        assertTrue((pixel(-.94f,.1f)>>>24)>128);
        assertTrue((pixel(-.66f,.1f)>>>24)<128);
        assertEquals(0,pixel(1.1f,.1f));
        assertEquals(0,pixel(.8f,1.3f));
    }

    @Test public void dryMixedTerrainSharesSurfaceClassificationWithSkidStrips() {
        sand=.36f;
        hit(0,0,0,9,3500,0);
        hit(0,0,1,9,3500,0);
        assertFalse(field.visible());
        sand=.56f;
        hit(0,0,2,9,3500,0);
        hit(0,0,3,9,3500,0);
        assertTrue(field.visible());
        assertEquals(0,pixel(0,.5f));
        assertNotEquals(0,pixel(0,2.5f));
    }

    @Test public void stationaryAirborneUnloadedOrSubmergedWheelCannotPaint() {
        sand=1;
        hit(0,0,0,9,3500,0);
        hit(0,0,0,9,3500,0);
        hit(0,0,.3f,-1,3500,0);
        hit(0,0,.6f,9,3500,0);
        hit(0,0,.9f,9,0,0);
        hit(0,0,1.2f,9,3500,0);
        water=.1f;
        hit(0,0,1.5f,9,3500,0);
        water=-1;
        hit(0,0,1.8f,9,3500,0);
        hit(0,0,8,9,3500,0);
        assertFalse(field.visible());
        assertEquals(0,pixel(0,.4f));
        assertEquals(0,pixel(0,1.6f));
        assertEquals(0,pixel(0,5));
    }

    @Test public void mudAndMeshAreSeparateAndPressureRespondsToLoadAndSlip() {
        hit(0,0,0,9,3500,0);
        hit(0,0,1,9,3500,0);
        assertFalse(field.visible());
        hit(0,0,2,9,500,1);
        hit(0,0,3,9,500,1);
        int light=pixel(0,2.5f)>>>8&255;
        assertTrue(light>0 && light<128);
        car.sidewaysSlip[0]=1;
        hit(0,0,4,9,4200,1);
        assertTrue((pixel(0,3.5f)>>>8&255)>light);
        hit(0,0,5,15,4200,1);
        hit(0,0,6,15,4200,1);
        assertEquals(0,pixel(0,4.5f));
        assertTrue((pixel(0,5.5f)>>>8&255)>128);
        field.reset();
        assertFalse(field.visible());
        assertEquals(0,pixel(0,3));
    }

    @Test public void pageRecyclingNeverStepsTheVisibleFade() {
        hit(0,-10,0,9,3500,1);
        hit(0,-10,1,9,3500,1);
        int rut=pixel(-10,.5f);
        assertNotEquals(0,rut);
        for (float p:new float[]{1.99f,2.01f,3.99f,4.01f}) {
            field.advance(.01f,p,-p);
            assertEquals(p,field.centerX,0);
            assertEquals(-p,field.centerZ,0);
            assertEquals(rut,pixel(-10,.5f));
        }
    }

    @Test public void exitsPageWithoutReappearingAtWrappedCoordinates() {
        hit(0,-8,0,9,3500,1);
        hit(0,-8,1,9,3500,1);
        assertNotEquals(0,pixel(-8,.5f));
        field.advance(.02f,16,0);
        assertEquals(0,pixel(24,.5f));
        field.advance(.02f,-8,0);
        assertEquals(0,pixel(-8,.5f));
    }

    @Test public void retirementClearsUploadedAndPendingWinterTreadsWithoutUploadingAWholePage() {
        car.hitY[0]=360;
        hit(0,11033,109,15,3500,.92f);
        hit(0,11033,110,15,3500,.92f);
        for (TerrainTrails.Page p:field.pages) if (p.live) p.clean();
        hit(0,11033,111,15,3500,.92f);
        assertNotEquals(0,pixel(11033,109.5f));
        assertNotEquals(0,pixel(11033,110.5f));
        field.advance(.01f,11065,109);
        int pixels=0;
        for (TerrainTrails.Page p:field.pages)
            if (p.x1>p.x0) pixels+=(p.x1-p.x0)*(p.z1-p.z0);
        assertTrue(pixels>0 && pixels<TerrainTrails.PAGE*TerrainTrails.PAGE/3);
        assertEquals(0,pixel(11065,109.5f));
        assertEquals(0,pixel(11065,110.5f));
    }

    @Test public void overlappingAgesSurviveDifferentSweepsAcrossClockRollover() {
        field.advance(62,0,0);
        hit(0,1,1,15,3500,.8f);
        hit(0,1,2,15,3500,.8f);
        for (int i=0;i<1100;i++) field.advance(.01f,0,0);
        hit(1,2,1,15,3500,.8f);
        hit(1,2,2,15,3500,.8f);
        for (int i=0;i<900;i++) field.advance(.01f,0,0);
        assertEquals(0,pixel(1,1.5f));
        assertNotEquals(0,pixel(2,1.5f));
        for (int i=0;i<1000;i++) field.advance(.01f,0,0);
        assertEquals(0,pixel(2,1.5f));
    }

    @Test public void expiresOnSimulationTimeEvenAcrossClockRollover() {
        field.advance(TerrainTrails.PERIOD-.5f,0,0);
        hit(0,0,0,9,3500,1);
        hit(0,0,1,9,3500,1);
        int press=pixel(0,.5f);
        assertNotEquals(0,press);
        for (int i=0;i<700;i++) field.advance(.02f,0,0);
        assertEquals(press,pixel(0,.5f));
        assertTrue(field.visible());
        for (int i=0;i<350;i++) field.advance(.02f,0,0);
        assertFalse(field.visible());
        assertEquals(0,pixel(0,.5f));
    }

    @Test public void grainIsReproducibleWithSparseLeavesAndBothSlopeDirections() {
        byte[] texture=GroundGrain.generate();
        assertArrayEquals(texture,GroundGrain.generate());
        int leaf=0,right=0,left=0;
        for (int i=0;i<texture.length;i+=4) {
            if (texture[i+3]!=0) leaf++;
            int slope=texture[i]&255;
            if (slope>182) right++;
            if (slope<74) left++;
        }
        int pixels=texture.length/4;
        assertTrue(leaf>pixels*.005 && leaf<pixels*.06);
        assertTrue(right>pixels*.01 && left>pixels*.01);
    }
}
