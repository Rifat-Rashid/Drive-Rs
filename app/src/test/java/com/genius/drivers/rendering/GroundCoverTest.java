package com.genius.drivers.rendering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GroundCoverTest {
    @Test public void workerMatchesFilteredSoilAlphaAcrossTheWorld() {
        // Bilinear samples of the authored lattice at the two ground scales.
        assertEquals(.1602191f,GroundCover.dry(-5000,-3000),.00001f);
        assertEquals(.0173787f,GroundCover.dry(4998,3998),.00001f);
        assertEquals(.0423031f,GroundCover.dry(1000,1000),.00001f);
        assertEquals(.3352279f,GroundCover.dry(-1000,-1000),.00001f);
        assertEquals(.1366973f,GroundCover.dry(117.5f,-43.875f),.00001f);
        assertEquals(0,GroundCover.dry(-2499.25f,3498.625f),0);
        assertEquals(1,GroundCover.dry(0,0),0);
    }

    @Test public void returningToChunkKeepsTheSamePatchesWithNoJumpAcrossTheSeam() {
        int lush=0,dry=0;
        for (int x=-4500;x<5000;x+=500) {
            for (int z=-3000;z<4000;z+=37) {
                float a=GroundCover.dry(x,z);
                if (a<.1f) lush++;
                if (a>.8f) dry++;
                assertTrue(a>=0 && a<=1);
                assertEquals(a,GroundCover.dry(x-.001f,z),.002f);
                assertEquals(a,GroundCover.dry(x+.001f,z),.002f);
                assertEquals(a,GroundCover.dry(x,z),0);
            }
        }
        assertTrue(lush>200 && dry>100);
    }

    @Test public void bladePaletteRangesFromGreenToStraw() {
        assertEquals(0x536c29,GroundCover.tint(0,0));
        assertEquals(0x869745,GroundCover.tint(0,1));
        assertEquals(0x927f43,GroundCover.tint(1,0));
        assertEquals(0xb79e59,GroundCover.tint(1,1));
    }

    @Test public void stackedRoadMaskOnlyChangesTheTerrainAlphaByte() {
        float[] vertex=new float[18];
        for (int k=0;k<vertex.length;k++) vertex[k]=k*.5f;
        vertex[17]=Float.intBitsToFloat(0xff94a692);
        GroundCover.verge(vertex,9,false);
        assertEquals(0x0094a692,Float.floatToRawIntBits(vertex[17]));
        GroundCover.verge(vertex,9,true);
        assertEquals(0xfe94a692,Float.floatToRawIntBits(vertex[17]));
        for (int k=0;k<17;k++) assertEquals(k*.5f,vertex[k],0);
    }
}
