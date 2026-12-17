package com.genius.drivers.traffic;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.traffic.TrafficNetwork.Lane;
import com.genius.drivers.traffic.TrafficNetwork.Point;
import org.junit.Test;

import java.io.File;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import static org.junit.Assert.*;

public final class RivieraTrafficTest {
    private static FileHandle asset(String name) {
        File path=new File("src/main/assets/riviera",name);
        return new FileHandle(path.isFile() ? path : new File("app",path.getPath()));
    }

    private static TrafficNetwork graph() {
        return new TrafficNetwork(asset("lanes.bin").readBytes(),new JsonReader().parse(
                "{minSpawnZone:150,actizeZone:200,spawnZone:300,waypointRadius:7,maxChecksPerFrame:30}"),
                new Random(945),true);
    }

    @Test public void pairedRightHandLanesBrakeBeforeEndingWithoutWrapping() {
        TrafficNetwork road=graph();
        assertEquals(0,road.lanes.length%2);
        int top=0;
        for (int i=0;i<road.lanes.length;i++) {
            Lane lane=road.lanes[i],reverse=road.lanes[i^1];
            assertSame(road,lane.owner);
            Point first=lane.points[0],opposite=reverse.points[reverse.points.length-1];
            double gap=Math.hypot(first.x-opposite.x,first.z-opposite.z);
            assertTrue(gap>=3.5 && gap<=12);
            float dx=first.next.x-first.x,dz=first.next.z-first.z;
            assertTrue(dz*(first.x-opposite.x)-dx*(first.z-opposite.z)>0);
            for (Point p:lane.points) {
                assertTrue(p.z< -3000 && p.y>9);
                assertNull(p.branches);
                top=Math.max(top,p.profileMph);
                if (p.next==null) {
                    assertEquals(0,p.profileMph);
                    assertEquals(lane.points.length-1,p.index);
                } else {
                    assertEquals(2.5,Math.hypot(p.next.x-p.x,p.next.z-p.z),.02);
                    assertTrue(Math.abs(p.y-p.next.y)<.28);
                    assertTrue(p.profileMph-p.next.profileMph<=8);
                }
            }
        }
        assertTrue(top>50 && top<=60);
    }

    private static Set<Point> candidates(TrafficNetwork graph,VehicleState car,boolean enhanced) {
        PerspectiveCamera camera=new PerspectiveCamera();
        Set<Point> result=new HashSet<>();
        graph.reset();
        for (int i=0;i<200;i++) {
            graph.scan(car,camera,enhanced);
            for (Point p;(p=graph.draw())!=null;) {
                assertTrue(p.index>25 && p.lane.points.length-p.index>125);
                assertTrue(p.distance2(car)>150*150 && p.distance2(car)<300*300);
                assertTrue(p.profileMph>=17);
                result.add(p);
            }
        }
        return result;
    }

    @Test public void bothModesHaveSafeTrafficCandidatesAtEveryFastTravelSite() {
        TrafficNetwork graph=graph();
        VehicleState car=new VehicleState(4);
        Point west=graph.points[0];
        for (Point point:graph.points) if (point.x<west.x) west=point;
        assertTrue(west.x< -7300);
        car.x=west.x;
        car.y=west.y;
        car.z=west.z;
        assertFalse(candidates(graph,car,false).isEmpty());
        assertFalse(candidates(graph,car,true).isEmpty());
        for (JsonValue row:new JsonReader().parse(asset("sites.json"))) {
            float[] pose=row.require("spawn").asFloatArray();
            car.x=pose[0];
            car.y=pose[1];
            car.z=pose[2];
            Set<Point> normal=candidates(graph,car,false),enhanced=candidates(graph,car,true);
            assertFalse(row.getString("id"),normal.isEmpty());
            assertTrue(enhanced.containsAll(normal));
            assertTrue(enhanced.size()>normal.size());
        }
        car.z=-2095;
        car.x=8420;
        assertTrue(candidates(graph,car,true).isEmpty());
    }
}
