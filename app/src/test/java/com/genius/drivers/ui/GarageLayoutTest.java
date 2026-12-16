package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class GarageLayoutTest {
    @Test public void accessoryScrollIncludesEveryCellAndRejectsGaps() {
        assertEquals(140,GarageLayout.styleLimit(8));
        assertEquals(340,GarageLayout.styleLimit(9));
        float h=1080;
        for (int i=0;i<9;i++) {
            float scroll=i<5?0:340;
            float x=80+i%2*208;
            float y=GarageLayout.styleY(i/2,h,scroll);
            assertEquals(i,GarageLayout.styleCell(x+92,y+96,h,scroll,9));
            assertEquals(-1,GarageLayout.styleCell(x+195,y+96,h,scroll,9));
            assertEquals(-1,GarageLayout.styleCell(x+92,y+194,h,scroll,9));
        }
        assertEquals(-1,GarageLayout.styleCell(172,146,h,340,9));
        assertEquals(-1,GarageLayout.styleCell(379,778,h,340,9));
    }

    @Test public void wrapsAtBothEndsOfCatalog() {
        assertEquals(30,GarageLayout.neighbour(0,-1,31));
        assertEquals(0,GarageLayout.neighbour(30,1,31));
        assertEquals(15,GarageLayout.neighbour(14,1,31));
    }

    @Test public void upgradeGridUsesTheViewportCenter() {
        for (float h:new float[]{855.45f,1080f}) {
            for (int i=0;i<8;i++) {
                float x=94+288*(i%6),y=h/2-296+288*(i/6);
                assertEquals(i,GarageLayout.upgrade(x+120,y+160,h,8));
                assertEquals(-1,GarageLayout.upgrade(x+260,y+160,h,8));
                assertEquals(-1,GarageLayout.upgrade(x+120,y+268,h,8));
            }
            assertEquals(-1,GarageLayout.upgrade(850,h/2+45,h,8));
        }
    }

    @Test public void paintVisibleIndexIncludesScrollAndClipping() {
        for (int n:new int[]{85,56}) {
            int end=GarageLayout.limit(n);
            assertEquals(0,GarageLayout.swatch(175,205,1080,0,n));
            assertEquals(n-1,GarageLayout.swatch(n%2==1?175:375,850,1080,end,n));
            assertEquals(-1,GarageLayout.swatch(175,900,1080,end,n));
            assertEquals(-1,GarageLayout.swatch(175,126,1080,end,n));
        }
        assertEquals(43,GarageLayout.swatch(375,516,1080,GarageLayout.limit(85)*.5f,85));
    }
}
