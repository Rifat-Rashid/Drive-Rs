package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class RivieraBoundaryTest {
    private static boolean wall(float[] boxes,float x,float z) {
        for (int i=0;i<boxes.length;i+=9)
            if (Math.abs(x-boxes[i])<=boxes[i+3] && Math.abs(z-boxes[i+2])<=boxes[i+5]) return true;
        return false;
    }

    @Test public void exactlyFourGatesAcrossOldAndAlpineBorders() {
        float[] old=AlpineBoundary.adapt(new float[]{
                0,192,-3004.1f,5000,192,5,0,0,0,
                5004,192,-500,5,192,2500,0,0,0});
        float[] before=old.clone();
        float[] boxes=RivieraBoundary.adapt(old);
        assertArrayEquals(before,old,0);
        for (int x=-8000;x<=12000;x++) {
            boolean open=Math.abs(x+3456)<7 || Math.abs(x-843)<7
                    || Math.abs(x-3653)<7 || Math.abs(x-8420)<7;
            assertEquals(!open,wall(boxes,x,-3000));
            assertTrue(wall(boxes,x,-12000));
            assertFalse(wall(boxes,x,0) && Math.abs(x-5000)>9 && Math.abs(x-12000)>9);
        }
        for (int z=-12000;z<=-3000;z++) {
            assertTrue(wall(boxes,-8000,z));
            assertTrue(wall(boxes,12000,z));
        }
        assertFalse(wall(boxes,5000,335));
        assertFalse(wall(boxes,5000,-2630));
    }

    @Test public void decksCutOnlyTerrainUnderThePortals() {
        float[] points={-3456,400,-3000,843,400,-3000,3653,400,-3000,8420,400,-3000,
                8420,91,-2380,8420,100,-2095,3800,400,-2999};
        float[] vertices=new float[points.length*3];
        for (int i=0;i<points.length;i+=3) System.arraycopy(points,i,vertices,i*3,3);
        RivieraBoundary.carve(points,3);
        RivieraBoundary.carve(vertices,9);
        float[] heights={81.213f,112.532f,158.906f,107.545f,91,100,400};
        for (int i=0;i<heights.length;i++) {
            assertEquals(points[i*3+1],vertices[i*9+1],0);
            assertEquals(heights[i],points[i*3+1],.002f);
        }
    }

    @Test public void bridgeRemovesMatchingTrunksAndCardsWithReflectedZ() {
        float[] trunk={8418,103,-2993,0,1,0,.2f,2.8f,0,
                8408,103,-2990,0,1,0,.2f,2.8f,0};
        float[] kept=RivieraBoundary.clearTrunks(trunk);
        assertEquals(9,kept.length);
        assertEquals(8408,kept[0],0);
        float[] vertices=new float[72];
        for (int i=0;i<8;i++) {
            vertices[9*i]=(i<4?8418:8408)+(i%4==0?-4:4);
            vertices[9*i+2]=2993;
        }
        short[] indices={2,1,0,0,3,2,6,5,4,4,7,6};
        assertEquals(6,RivieraBoundary.clearCards(vertices,indices));
        assertEquals(6,indices[0]);
        assertEquals(4,indices[2]);
    }
}
