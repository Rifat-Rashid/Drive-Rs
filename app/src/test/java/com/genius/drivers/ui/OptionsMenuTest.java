package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OptionsMenuTest {
    @Test public void scaledButtonsMatchTheirLabels() {
        for (int[] viewport:new int[][]{{1280,720},{2560,1440},{2424,1080},{1024,768}}) {
            float w=viewport[0],h=viewport[1],s=Math.min(w/1280,h/720);
            for (int i=0;i<5;i++) {
                float y=h/2+(-152+74*i)*s;
                assertEquals(i*2,OptionsMenu.hit(w/2+71*s,y,w,h));
                assertEquals(i*2+1,OptionsMenu.hit(w/2+221*s,y,w,h));
                assertEquals(-1,OptionsMenu.hit(w/2+146*s,y,w,h));
                assertEquals(-1,OptionsMenu.hit(w/2+71*s,y+36*s,w,h));
            }
            assertEquals(10,OptionsMenu.hit(w/2,h/2+232*s,w,h));
            assertEquals(10,OptionsMenu.hit(w/2+284*s,h/2-243*s,w,h));
            assertEquals(-1,OptionsMenu.hit(w/2-281*s,h/2-243*s,w,h));
        }
    }

    @Test public void menuHeaderIsIndependentOfTheDailyCardAndTrackPanel() {
        assertEquals(MenuLayout.OPTIONS,MenuLayout.hit(1790,52,1350,0,0));
        assertEquals(MenuLayout.DAILY,MenuLayout.hit(1790,187,1350,0,0));
        assertEquals(MenuLayout.NONE,MenuLayout.hit(1790,52,1350,0,3));
    }
}
