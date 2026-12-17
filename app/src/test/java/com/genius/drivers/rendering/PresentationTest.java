package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PresentationTest {
    @Test public void requiresOptInAndKeepsDepthForCabinSprayAndExposedRain() {
        assertFalse(DriveRenderer.colorOnly(false,false,false,false,0));
        assertTrue(DriveRenderer.colorOnly(true,false,false,false,0));
        assertFalse(DriveRenderer.colorOnly(true,true,false,false,0));
        assertFalse(DriveRenderer.colorOnly(true,false,true,false,0));
        assertFalse(DriveRenderer.colorOnly(true,false,false,false,Float.MIN_VALUE));
        assertFalse(DriveRenderer.colorOnly(true,false,false,false,Float.NaN));
    }

    @Test public void enteringShelterSuppressesRainButLeavesLiveSpray() {
        assertFalse(DriveRenderer.colorOnly(true,false,false,false,1));
        assertTrue(DriveRenderer.colorOnly(true,false,false,true,1));
        assertFalse(DriveRenderer.colorOnly(true,false,true,true,1));
        assertFalse(DriveRenderer.colorOnly(true,false,false,false,1));
    }
}
