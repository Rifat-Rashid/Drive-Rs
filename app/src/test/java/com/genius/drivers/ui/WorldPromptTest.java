package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.genius.drivers.ui.WorldPrompt.Choice.*;

public final class WorldPromptTest {
    @Test public void bothCardsAndGapFollowReferenceAcrossAspectRatios() {
        for (int[] size:new int[][]{{1280,720},{1920,1080},{2424,1080},{3120,1440}}) {
            int w=size[0], h=size[1];
            float k=WorldPrompt.scale(w,h), y=h*.5f+k*32;
            assertEquals(RACE,WorldPrompt.hit(w,h,w*.5f-304*k,y));
            assertEquals(ROAM,WorldPrompt.hit(w,h,w*.5f+304*k,y));
            assertEquals(NONE,WorldPrompt.hit(w,h,w*.5f,y));
            assertEquals(NONE,WorldPrompt.hit(w,h,w*.5f-304*k,y-161*k));
            assertEquals(NONE,WorldPrompt.hit(w,h,w*.5f+304*k,y+181*k));
        }
    }

    @Test public void driveUpNeedsLowSpeedAndKeepsActiveBannerAtEdge() {
        assertTrue(EventMap.canEnter(63,7,8,false));
        assertFalse(EventMap.canEnter(63,8,8,false));
        assertFalse(EventMap.canEnter(64,7,8,false));
        assertTrue(EventMap.canEnter(64,12,8,true));
        assertFalse(EventMap.canEnter(65,0,8,true));
    }

    @Test public void mapZoomClampsAtOverviewAndKeepsTouchFocus() {
        EventMap.MapViewport v=new EventMap.MapViewport();
        v.change(-1);
        v.move(40,-130);
        assertEquals(.5f,v.u,0);
        assertEquals(900,v.width(900),0);
        v.change(1);
        assertEquals(5712,v.width(900),.001f);
        v.move(571.2f,-285.6f);
        assertEquals(.4f,v.u,.0001f);
        assertEquals(.6f,v.v,.0001f);
        v.change(4);
        assertEquals(10710,v.width(900),0);
        v.move(12000,-12000);
        assertEquals(0,v.u,0);
        assertEquals(1,v.v,0);
    }

    @Test public void stopwatchCarriesAcrossMinutes() {
        assertEquals("0:00.00",EventMap.time(0));
        assertEquals("2:00.00",EventMap.time(119.999f));
        assertEquals("3:02.05",EventMap.time(182.05f));
    }
}
