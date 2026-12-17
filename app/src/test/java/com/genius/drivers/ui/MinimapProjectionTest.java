package com.genius.drivers.ui;

import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.world.DriveView;
import org.junit.Test;
import static org.junit.Assert.*;

public final class MinimapProjectionTest {
    private final VehicleState car=new VehicleState(4);
    private final MinimapProjection map=new MinimapProjection();

    @Test public void northUpAndEastUpRespectTheWorldHandedness() {
        car.y=5;
        map.update(1280,car);
        assertEquals(415.6922f,map.range,.001f);
        assertEquals(88,map.ahead(0,map.range),.001);
        assertEquals(88,map.right(map.range,0),.001);
        assertEquals(0,map.right(0,map.range),.001);
        car.qw=car.qy=(float)Math.sqrt(.5);
        map.update(1280,car);
        assertEquals(-88,map.right(0,map.range),.001);
        assertEquals(88,map.ahead(map.range,0),.001);
        assertEquals(0,map.ahead(0,map.range),.001);
    }

    @Test public void headingIgnoresPitchAndSurvivesVerticalAttitudes() {
        // 90 degrees of yaw, then 60 degrees of local pitch.
        car.qx=(float)Math.sqrt(.125);
        car.qz=-car.qx;
        car.qw=car.qy=(float)Math.sqrt(.375);
        map.update(1280,car);
        assertEquals(1,map.east,.001);
        car.qx=car.qw=(float)Math.sqrt(.5);
        car.qz=car.qy=0;
        map.update(1280,car);
        assertEquals(1,map.east,.001);
        assertEquals(0,map.north,.001);
    }

    @Test public void waypointTracksTheRoadAndStaysFiniteAtTheCar() {
        map.update(1280,car);
        assertFalse(map.projectWaypoint(80,-120));
        assertEquals(map.right(80,-120),map.waypointX,.001);
        assertEquals(map.ahead(80,-120),map.waypointY,.001);
        assertFalse(map.projectWaypoint(0,0));
        assertEquals(0,map.waypointX,0);
        assertEquals(0,map.waypointY,0);
    }

    @Test public void distantWaypointKeepsItsBearingAsTheCarTurns() {
        map.update(1280,car);
        assertFalse(map.projectWaypoint(0,.70f*map.range));
        assertTrue(map.projectWaypoint(0,.99f*map.range));
        assertTrue(map.projectWaypoint(3000,4000));
        assertEquals(64,Math.hypot(map.waypointX,map.waypointY),.001);
        assertEquals(3f/4,map.waypointX/map.waypointY,.001);
        float x=map.waypointX,y=map.waypointY;
        car.qw=car.qy=(float)Math.sqrt(.5);
        map.update(1280,car);
        assertTrue(map.projectWaypoint(3000,4000));
        assertEquals(-y,map.waypointX,.001);
        assertEquals(x,map.waypointY,.001);
    }

    @Test public void roadTextureUsesUpperLeftOriginAndSquareTexels() {
        assertEquals(0,MinimapProjection.u(-4736),0);
        assertEquals(1,MinimapProjection.u(4992),0);
        assertEquals(0,MinimapProjection.v(4160),0);
        assertEquals(1,MinimapProjection.v(-3136),0);
        assertEquals(1,4096*MinimapProjection.u(-4736+2.375f),.001);
        assertEquals(1,3072*MinimapProjection.v(4160-2.375f),.001);
    }

    @Test public void entireDiscClearsTheSteeringTouchTargets() {
        for (int[] dimensions:new int[][]{{1280,720},{2560,1440},{2424,1080},{1024,768},{2520,1080}}) {
            float width=720f*dimensions[0]/dimensions[1];
            map.update(width,car);
            float half=map.scale*MinimapProjection.EXTENT;
            assertTrue(half>70 && map.x-half>0 && map.y-half>0);
            for (DriveView.Control key:new DriveView.Control[]{DriveView.Control.LEFT,DriveView.Control.RIGHT}) {
                float s=key.canvas().scale(width,720);
                float base=720-s*(key.centerY(720/s)+key.height*360);
                assertTrue(map.y+half<base);
            }
        }
    }
}
