package com.genius.drivers.rendering;

import static org.junit.Assert.*;
import org.junit.Test;

public final class DriveLightingTest {
    @Test public void cacheFollowsPlayerAndSceneStreaming() {
        assertFalse(DriveLighting.refreshShadow(35.99f,false));
        assertTrue(DriveLighting.refreshShadow(36,false));
        assertTrue(DriveLighting.refreshShadow(0,true));
    }

    @Test public void reflectionsCanFinishASweepButMustResetAfterTravel() {
        assertFalse(DriveLighting.resetProbe(36,false));
        assertFalse(DriveLighting.resetProbe(32*32,false));
        assertTrue(DriveLighting.resetProbe(33*33,false));
        assertTrue(DriveLighting.resetProbe(0,true));
    }
}
