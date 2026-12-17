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
import java.nio.ByteBuffer;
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
        return graph(asset("lanes.bin").readBytes());
    }

    private static TrafficNetwork graph(byte[] data) {
        return new TrafficNetwork(data,new JsonReader().parse(
                "{minSpawnZone:150,actizeZone:200,spawnZone:300,waypointRadius:7,maxChecksPerFrame:30}"),
                new Random(945),true);
    }

    private static Point straightLane() {
        int count=201;
        ByteBuffer data=ByteBuffer.allocate(20+13*count);
        data.putInt(0x44525441).putInt(1).putInt(count).putInt(4).putInt(count);
        for (int i=0;i<count;i++)
            data.putFloat(0).putFloat(20).putFloat(-4000+2.5f*i).put((byte)(i==count-1 ? 0 : 55));
        return graph(data.array()).points[16];
    }

    @Test public void followerStopsForClosePlayerAndLimitsApproachSpeed() {
        Point p=straightLane();
        VehicleState player=new VehicleState(4);
        player.y=p.y;
        for (float gap:new float[]{5,7.5f,10}) {
            player.z=p.z+gap;
            assertEquals(0,TrafficSystem.playerSpeedLimit(p,player),0);
        }
        player.z=p.z+30;
        float stopped=TrafficSystem.playerSpeedLimit(p,player);
        assertTrue(stopped>=0 && stopped<30);
        player.vz=10;
        float moving=TrafficSystem.playerSpeedLimit(p,player);
        assertTrue(Float.isFinite(moving) && moving>stopped);
    }

    @Test public void followerIgnoresOtherLanesLevelsAndPositionsOutsideLookahead() {
        Point p=straightLane();
        VehicleState player=new VehicleState(4);
        player.y=p.y;
        player.z=p.z-1;
        assertEquals(Float.POSITIVE_INFINITY,TrafficSystem.playerSpeedLimit(p,player),0);
        player.z=p.z+400;
        assertEquals(Float.POSITIVE_INFINITY,TrafficSystem.playerSpeedLimit(p,player),0);
        player.z=p.z+10;
        player.x=p.x-3.5f;
        assertEquals(Float.POSITIVE_INFINITY,TrafficSystem.playerSpeedLimit(p,player),0);
        player.x=p.x;
        player.y=p.y+8;
        assertEquals(Float.POSITIVE_INFINITY,TrafficSystem.playerSpeedLimit(p,player),0);
    }

    @Test public void followerStopsBehindActualViaCostieraSpawn() {
        VehicleState player=new VehicleState(4);
        JsonValue site=null;
        for (JsonValue row:new JsonReader().parse(asset("sites.json")))
            if ("cliffs".equals(row.getString("id"))) site=row;
        assertNotNull(site);
        float[] pose=site.require("spawn").asFloatArray();
        player.x=pose[0];
        player.y=pose[1];
        player.z=pose[2];
        TrafficNetwork road=graph();
        Point nearest=road.points[0];
        for (Point p:road.points) if (p.distance2(player)<nearest.distance2(player)) nearest=p;
        assertTrue(nearest.distance2(player)<1);
        assertEquals(pose[3],nearest.heading(),1);
        // Three 2.5 m waypoint intervals behind the parked player on the viaduct.
        Point follower=nearest.lane.points[nearest.index-3];
        assertEquals(0,TrafficSystem.playerSpeedLimit(follower,player),0);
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
