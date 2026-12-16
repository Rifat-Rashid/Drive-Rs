package com.genius.drivers.ui;

import static org.junit.Assert.*;
import org.junit.Test;

public final class EventMapTest {
    @Test public void onlyTheDisplayedMapControlCanOpenTheMap() {
        MinimapProjection dial=new MinimapProjection();
        for (float width:new float[]{960,1280,1616,1680}) {
            dial.update(width,new com.genius.drivers.physics.VehicleState(4));
            float x=dial.x, y=dial.y, rim=MinimapProjection.RADIUS*dial.scale;
            assertTrue(EventMap.mapHit(true,dial,x,y,width));
            assertTrue(EventMap.mapHit(true,dial,x,y+rim,width));
            assertFalse(EventMap.mapHit(true,dial,x+rim,y+rim,width));
            assertFalse(EventMap.mapHit(true,dial,width-75,687,width));
            assertFalse(EventMap.mapHit(false,dial,x,y,width));
            assertTrue(EventMap.mapHit(false,dial,width-75,687,width));
        }
    }

    @Test public void startControlMovesClearOfMirrorAndMapButton() {
        EventMap.Banner banner=new EventMap.Banner();
        for (float w:new float[]{960,1280,1616}) {
            banner.set(w,true,true);
            assertFalse(banner.hit(w-75,687));
            assertTrue(banner.hit(w-170,600));
            banner.set(w,true,false);
            assertTrue(banner.x>=w/2+Math.min(w/1280,1)*160);
            assertFalse(banner.hit(w/2,670));
            assertTrue(banner.hit(w-170,670));
            banner.set(w,false,false);
            assertTrue(banner.hit(w/2,670));
            assertFalse(banner.hit(w-170,670));
        }
    }

    @Test public void displaysTheFirstTickAfterEachMedalCutoff() {
        assertEquals("0:59.99",EventMap.time(5999*.01f));
        assertEquals("1:00.01",EventMap.time(6001*.01f));
        assertEquals("1:30.01",EventMap.time(9001*.01f));
        assertEquals("2:00.01",EventMap.time(12001*.01f));
    }
}
