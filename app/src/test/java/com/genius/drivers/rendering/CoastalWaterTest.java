package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CoastalWaterTest {
    private static void set(float[] v,int i,float y,int tint) {
        v[i*9+1]=y;
        v[i*9+8]=Float.intBitsToFloat(tint);
    }

    @Test public void mixedBatchKeepsRiverAndAllSolidTriangles() {
        float[] v=new float[9*12];
        for (int i=0;i<12;i++) set(v,i,9,0xff386f29);
        set(v,4,9,0xff363611);
        set(v,11,9.1f,0xff386f29);
        short[] indices={0,1,2, 3,4,5, 6,7,8, 9,10,11};
        assertEquals(6,CoastalWater.partition(v,indices));
        assertArrayEquals(new short[]{3,4,5, 9,10,11, 6,7,8, 0,1,2},indices);
    }

    @Test public void southernSeaTagDoesNotHideInlandWater() {
        float[] v=new float[6*9];
        for (int i=0;i<6;i++) {
            set(v,i,9,0xfea08028);
            v[i*9+2]=i<3 ? 9650:1400;
        }
        short[] faces={0,1,2,3,4,5};
        assertEquals(3,CoastalWater.partition(v,faces));
        assertArrayEquals(new short[]{3,4,5,0,1,2},faces);
    }

    @Test public void isolatedOceanAndUnrelatedGeometry() {
        float[] v=new float[9*65535];
        for (int i=65532;i<65535;i++) set(v,i,9,0xff386f29);
        short[] face={-4,-3,-2};
        assertEquals(0,CoastalWater.partition(v,face));
        assertArrayEquals(new short[]{-4,-3,-2},face);
        set(v,65534,9,0xff376f29);
        assertEquals(3,CoastalWater.partition(v,face));
    }

    @Test public void gridCoversViewWithUniformNearSpacing() {
        assertTrue(CoastalWater.coordinate(100)>DriveRenderer.ENHANCED_FAR+10);
        for (int i=-99;i<=99;i++) {
            float x=CoastalWater.coordinate(i);
            assertEquals(-x,CoastalWater.coordinate(-i),0);
            assertTrue(CoastalWater.coordinate(i+1)>x);
            if (Math.abs(i)<=52) assertEquals(2*i,x,0);
        }
    }
}
