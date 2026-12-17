package com.genius.drivers.traffic;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.traffic.TrafficNetwork.Lane;
import com.genius.drivers.traffic.TrafficNetwork.Point;

import java.io.File;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineTrafficTest {
    private static byte[] bytes() {
        File path=new File("src/main/assets/alpine/lanes.bin");
        if (!path.isFile()) path=new File("app",path.getPath());
        return new FileHandle(path).readBytes();
    }

    private static TrafficNetwork network(byte[] data) {
        return new TrafficNetwork(data,new JsonReader().parse(
                "{minSpawnZone:150,actizeZone:200,spawnZone:300,waypointRadius:7,maxChecksPerFrame:30}"),
                new Random(176),true);
    }

    @Test public void bothCorridorsHaveTwoDirectionsWithBrakingSpace() {
        TrafficNetwork graph=network(bytes());
        assertEquals(4,graph.lanes.length);
        for (Lane lane:graph.lanes) {
            assertTrue(lane.points.length>1000);
            int max=0;
            for (Point point:lane.points) {
                assertTrue(point.x>5100);
                max=Math.max(max,point.profileMph);
                assertNull(point.branches);
                if (point.next==null) {
                    assertEquals(0,point.profileMph);
                    assertEquals(lane.points.length-1,point.index);
                    continue;
                }
                Point b=point.next;
                double spacing=Math.hypot(b.x-point.x,b.z-point.z);
                assertTrue(spacing>2.3 && spacing<2.6);
                assertTrue(Math.abs(point.y-b.y)<.6);
                assertTrue(point.profileMph-b.profileMph<=8);
            }
            assertTrue(max>=25 && max<45);
        }
        for (int i=0;i<4;i+=2) {
            Point a=graph.lanes[i].points[0];
            Point[] reverse=graph.lanes[i+1].points;
            Point b=reverse[reverse.length-1];
            double spacing=Math.hypot(a.x-b.x,a.z-b.z);
            assertTrue(spacing>2.5 && spacing<6);
        }
    }

    private static Set<Point> candidates(TrafficNetwork graph,VehicleState player,boolean enhanced) {
        PerspectiveCamera camera=new PerspectiveCamera();
        Set<Point> seen=new HashSet<>();
        for (int pass=0;pass<60;pass++) {
            graph.scan(player,camera,enhanced);
            for (Point p;(p=graph.draw())!=null;) {
                assertTrue(p.index>60 && p.index<p.lane.points.length-165);
                assertTrue(p.profileMph>18);
                assertTrue(p.distance2(player)>150*150 && p.distance2(player)<300*300);
                seen.add(p);
            }
        }
        return seen;
    }

    @Test public void bothModesHaveTrafficAndRespectTheTerminalExclusion() {
        TrafficNetwork graph=network(bytes());
        VehicleState player=new VehicleState(4);
        for (Lane lane:graph.lanes) {
            Point p=lane.points[lane.points.length/2];
            player.x=p.x;
            player.y=p.y;
            player.z=p.z;
            Set<Point> normal=candidates(graph,player,false);
            Set<Point> dense=candidates(graph,player,true);
            assertFalse(normal.isEmpty());
            assertTrue(dense.containsAll(normal));
            assertTrue(dense.size()>normal.size());
        }
        player.x=4900;
        player.z=335;
        assertTrue(candidates(graph,player,true).isEmpty());
    }

    @Test public void invalidEndSpeedCannotSendCarsOffTheLane() {
        byte[] data=bytes();
        data[data.length-1]=20;
        assertThrows(IllegalArgumentException.class,()->network(data));
    }
}
