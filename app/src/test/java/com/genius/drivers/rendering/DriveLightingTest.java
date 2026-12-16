package com.genius.drivers.rendering;

import static org.junit.Assert.*;
import org.junit.Test;

public final class DriveLightingTest {
    @Test public void cacheFollowsPlayerAndSceneStreaming() {
        assertFalse(DriveLighting.refreshShadow(35.99f,false));
        assertTrue(DriveLighting.refreshShadow(36,false));
        assertTrue(DriveLighting.refreshShadow(0,true));
    }

    @Test public void cascadesAreStabilizedAndFarMapCanRemainCached() {
        assertTrue(DriveLighting.NEAR_SPAN<DriveLighting.FAR_SPAN);
        assertTrue(DriveLighting.FAR_SPAN>=200);
        for (float span:new float[]{DriveLighting.NEAR_SPAN,DriveLighting.FAR_SPAN}) {
            float texel=span/DriveLighting.CASCADE_SIZE;
            for (float p:new float[]{-4682.2f,-19.8f,-.04f,0,.06f,13,3900.126f}) {
                float offset=DriveLighting.snapOffset(p,span);
                assertTrue(Math.abs(offset)<=texel*.5f+.0005f);
                float index=(p+offset)/texel;
                assertEquals(Math.round(index),index,.001f);
                assertEquals(0,DriveLighting.snapOffset(p+offset,span),.0001f);
            }
        }
        assertTrue(DriveLighting.refreshShadow(64,false));
        assertFalse(DriveLighting.refreshFar(64,.000001f,false));
        assertTrue(DriveLighting.refreshFar(16*16,0,false));
        assertTrue(DriveLighting.refreshFar(0,.000009f,false));
        assertTrue(DriveLighting.refreshFar(0,0,true));
    }

    @Test public void reflectionsCanFinishASweepButMustResetAfterTravel() {
        assertFalse(DriveLighting.resetProbe(36,false));
        assertFalse(DriveLighting.resetProbe(32*32,false));
        assertTrue(DriveLighting.resetProbe(33*33,false));
        assertTrue(DriveLighting.resetProbe(0,true));
    }
}
