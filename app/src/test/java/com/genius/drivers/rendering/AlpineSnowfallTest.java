package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineSnowfallTest {
    private final AlpineSnowfall snow=new AlpineSnowfall();

    private void step(int ticks,float intensity,float cold,float speed,boolean covered) {
        for (int i=0;i<ticks;i++) snow.advance(.01f,intensity,cold,speed,covered);
    }

    @Test public void dryViewAndCoveredApproachNeedNoParticleDraw() {
        step(400,0,1,0,false);
        assertFalse(snow.visible());
        assertEquals(0,snow.particles());
        step(400,1,1,0,true);
        assertEquals(0,snow.particles());
        assertEquals(0,snow.powder(),0);
        assertEquals(0,snow.crust(),0);
        // No OpenGL context or vehicle instance is needed for dry views.
        snow.draw(null,null,null,0,true);
    }

    @Test public void flurriesScaleToABoundedBlizzardAndPauseDoesNotAdvanceIt() {
        step(20,.16f,1,10,false);
        int flurry=snow.particles();
        step(20,1,1,10,false);
        assertTrue(flurry>0 && snow.particles()>flurry*3);
        int full=snow.particles();
        assertTrue(full<=11520);
        float powder=snow.powder();
        snow.advance(0,0,0,0,true);
        snow.advance(Float.NaN,0,0,0,true);
        assertEquals(full,snow.particles());
        assertEquals(powder,snow.powder(),0);
        step(20,2,1,10,false);
        assertEquals(full,snow.particles());
    }

    @Test public void freshLayerSettlesAndOutlastsTheFirstCoveredFrame() {
        step(100,1,1,0,false);
        assertTrue(snow.powder()>.12f && snow.powder()<.23f);
        assertTrue(snow.powder()>snow.crust());
        step(700,1,1,0,false);
        assertTrue(snow.crust()>.14f && snow.crust()<.28f);
        step(2900,1,1,0,false);
        float packed=snow.crust();
        assertTrue(packed>.65f);
        step(1,1,1,12,true);
        assertFalse(snow.visible());
        assertEquals(packed,snow.crust(),.004f);
        assertEquals(0,snow.melt(),0);
    }

    @Test public void airflowStripsPowderAndWarmValleyThawsRemainingCrust() {
        step(3700,1,1,0,false);
        step(240,0,1,47,false);
        assertTrue(snow.powder()<.08f && snow.crust()>.53f);
        step(220,0,0,5,false);
        assertTrue(snow.melt()>.16f);
        step(6000,0,0,5,false);
        assertEquals(0,snow.crust(),0);
        assertEquals(0,snow.melt(),0);
    }

    @Test public void carChangeClearsAllLayersWithoutAllocatingGraphics() {
        step(26000,1,1,0,false);
        assertTrue(snow.visible());
        assertTrue(snow.powder()<=1 && snow.crust()<=1);
        snow.clear();
        assertEquals(0,snow.particles());
        assertEquals(0,snow.powder()+snow.crust()+snow.melt(),0);
        snow.dispose();
    }
}
