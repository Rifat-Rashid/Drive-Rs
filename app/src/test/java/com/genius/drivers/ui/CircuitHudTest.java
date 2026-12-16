package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CircuitHudTest {
    @Test public void eachModeOnlyRespondsWithinItsCard() {
        for (int width:new int[]{1280,2424}) {
            float scale=1920f/width;
            float h=(width==1280?720:1080)*scale;
            for (int i=0;i<3;i++) {
                float x=102+580*i;
                assertEquals(i,CircuitHud.choice(x,h/2-160,h));
                assertEquals(i,CircuitHud.choice(x+278,h/2,h));
                assertEquals(-1,CircuitHud.choice(x-1,h/2,h));
                assertEquals(-1,CircuitHud.choice(x+556,h/2,h));
                assertEquals(-1,CircuitHud.choice(x+278,h/2+178,h));
                assertEquals(-1,CircuitHud.choice(x+278,h/2-161,h));
            }
        }
    }

    @Test public void standingsClearTheHandbrakeAtBothAspectRatios() {
        for (int width:new int[]{1280,2424}) {
            int height=width==1280?720:1080;
            float k=CircuitHud.standingsScale(1920f*height/width);
            assertTrue(k>0 && k<=1);
            float bottom=367*k*width/1920f;
            assertFalse(com.genius.drivers.world.DriveView.Control.HANDBRAKE.hit(
                    width-100*width/1280f,bottom,width,height));
        }
    }

    @Test public void partPreviewAndPurchaseUseTheirRespectiveCanvasScales() {
        float scale=1920f/1280;
        assertEquals(0,GarageLayout.upgrade(149*scale,209*scale,1080,8));
        assertEquals(1,GarageLayout.swatch(246*scale,225*scale-96,1080,0,5));
        assertTrue(GarageLayout.buyHit(640*scale,616*scale,1920));
        assertTrue(GarageLayout.buyHit(1212,924,2424));
        assertFalse(GarageLayout.buyHit(1212,852,2424));
        assertFalse(GarageLayout.buyHit(1212,1016,2424));
    }
}
