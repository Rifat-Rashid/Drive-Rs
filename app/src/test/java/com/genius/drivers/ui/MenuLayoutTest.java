package com.genius.drivers.ui;

import org.junit.Test;

import static com.genius.drivers.ui.MenuLayout.*;
import static org.junit.Assert.*;

public final class MenuLayoutTest {
    @Test public void allCardsAndGapsOnWideScreen() {
        float h=720*2400f/1280;
        assertEquals(0,scrollLimit(h),0);
        for (int i=0;i<6;i++) {
            float top=96+204*i;
            assertEquals(i,hit(0,top,h,0,0));
            assertEquals(i,hit(687,top+191,h,0,0));
            assertEquals(NONE,hit(19,top+197,h,0,0));
        }
        assertEquals(NONE,hit(34,74,h,0,0));
        assertEquals(NONE,hit(688,104,h,0,0));
        assertEquals(DAILY,hit(1820,175,h,0,0));
    }

    @Test public void ultraWideScrollKeepsHeaderAndReachesCredits() {
        float h=1080*2400f/2424;
        assertTrue(scrollLimit(h)>0);
        assertEquals(4,hit(82,h-1,h,0,0));
        assertEquals(5,hit(82,h-1,h,scrollLimit(h),0));
        assertEquals(NONE,hit(82,52,h,scrollLimit(h),0));
        assertEquals(DAILY,hit(1710,139,h,scrollLimit(h),0));
    }

    @Test public void selectorInterceptsCardsOnlyInsidePanel() {
        for(float h:new float[]{1350,1080,1069}) {
            float top=panelY(h);
            for(int i=0;i<8;i++) {
                int x=769+i%4*352;
                float y=top+33+i/4*288;
                assertEquals(i,item(x,y,h,8));
                assertEquals(i,item(x+319,y+255,h,8));
                assertEquals(i<3 ? i : NONE,item(x+100,y+145,h,3));
                assertEquals(NONE,item(x+321,y,h,8));
                assertEquals(NONE,item(x,y+260,h,8));
            }
            assertEquals(NONE,hit(1800,top+60,h,0,8));
            assertEquals(CLOSE,hit(2260,top+83,h,0,8));
            assertEquals(1,hit(80,348,h,0,8));
        }
    }

    @Test public void levelGatePrecedesTicketAndGoldChecks() {
        assertEquals("LEVEL REQUIRED: 4",denial(3,4,0,1,0,1));
        assertNotNull(denial(4,4,0,1,0,1));
        assertNotNull(denial(4,4,0,1,99,0));
        assertNull(denial(4,4,0,1,1,1));
        assertNull(denial(4,4,1,1,0,1));
        assertNull(denial(4,4,0,0,0,0));
    }
}
