package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineAtlasTest {
    @Test public void destinationReturnsToItsWorldCoordinatesAfterZoom() {
        MapWaypoint pin=new MapWaypoint();
        for (float x:new float[]{4864,5000,7772.8f,11999})
            for (float z:new float[]{-2999.75f,335,1999}) {
                RegionalAtlas.Sheet.ALPS.pin(pin,RegionalAtlas.Sheet.ALPS.u(x),RegionalAtlas.Sheet.ALPS.v(z));
                assertEquals(x,pin.x,.001f);
                assertEquals(z,pin.z,.001f);
                assertTrue(pin.active);
            }
        EventMap.MapViewport view=new EventMap.MapViewport();
        view.sheet=RegionalAtlas.Sheet.ALPS;
        view.zoom=1;
        view.move(80,80);
        assertEquals(.5f-80f/(8480*.4f),view.u,.0001f);
        assertEquals(.5f-80f/(5300*.4f),view.v,.0001f);
        view.sheet=RegionalAtlas.Sheet.WORLD;
        assertEquals(MapWaypoint.WIDTH*.4f,view.width(0),.0001f);
    }
}
