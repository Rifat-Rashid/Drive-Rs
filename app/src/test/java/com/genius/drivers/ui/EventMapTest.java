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

    @Test public void displaysTheFirstTickAfterEachMedalCutoff() {
        assertEquals("0:59.99",EventMap.time(5999*.01f));
        assertEquals("1:00.01",EventMap.time(6001*.01f));
        assertEquals("1:30.01",EventMap.time(9001*.01f));
        assertEquals("2:00.01",EventMap.time(12001*.01f));
    }
}
