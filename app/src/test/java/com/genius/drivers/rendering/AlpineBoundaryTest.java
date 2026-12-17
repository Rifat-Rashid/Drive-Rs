package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineBoundaryTest {
    @Test public void onlyPortalsOpenAndOuterWallsAreContinuous() {
        float[] source={5004,192,-500,5,192,2500,0,0,0, 4004,192,3000,5,192,1000,0,0,0};
        float[] result=AlpineBoundary.adapt(source);
        assertEquals(18,source.length);
        assertEquals(5004,source[0],0);
        for (int z=-2998;z<1999;z++) {
            boolean pass=Math.abs(z+2630)<8 || Math.abs(z-335)<8;
            assertEquals(!pass,inside(result,5000,z));
            assertTrue(inside(result,12000,z));
        }
        assertTrue(inside(result,4004,3000));
        assertTrue(inside(result,10000,-3000));
        assertTrue(inside(result,5010,2000));
    }

    private static boolean inside(float[] boxes,float x,float z) {
        for (int k=0;k<boxes.length;k+=9)
            if (Math.abs(x-boxes[k])<=boxes[k+3] && Math.abs(z-boxes[k+2])<=boxes[k+5]) return true;
        return false;
    }

    @Test public void matchRenderAndCookedApproachesAndLeaveTheRidgeAlone() {
        float[] tri={4900,196,335, 4910,225,-2630, 4910,217,-2670};
        float[] verts=new float[27];
        for (int i=0;i<3;i++) System.arraycopy(tri,i*3,verts,i*9,3);
        AlpineBoundary.carve(tri,3,false);
        AlpineBoundary.carve(verts,9,false);
        assertEquals(55.4f,tri[1],.0001f);
        assertEquals(143.22f,tri[4],.0001f);
        assertEquals(217,tri[7],0);
        for (int i=0;i<3;i++) assertEquals(tri[i*3+1],verts[i*9+1],0);
    }
}
