package com.genius.drivers.traffic;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleState;
import java.nio.ByteBuffer;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TrafficNetworkTest {
    private static TrafficNetwork graph(int checks) {
        ByteBuffer bytes=ByteBuffer.allocate(12+3*8+15*13);
        bytes.putInt(0x44525431).putInt(3).putInt(15);
        for (int i=0;i<3;i++) bytes.putInt(1).putInt(5);
        for (int i=0;i<3;i++) for (int k=0;k<5;k++)
            bytes.putFloat(i==0 ? -300-k : i==1 ? 210+k : 300+k).putFloat(0).putFloat(0).put((byte)0);
        return new TrafficNetwork(bytes.array(),new JsonReader().parse(
                "{minSpawnZone:150,actizeZone:200,spawnZone:300,waypointRadius:7,maxChecksPerFrame:"+checks+"}"),
                new Random(1) {
                    @Override public int nextInt(int bound) { return bound==3 ? 1 : 0; }
                });
    }

    @Test public void distantRunsSpendTheirExactBudgetIncludingTheSharedBoundary() {
        TrafficNetwork network=graph(3);
        VehicleState car=new VehicleState(4);
        PerspectiveCamera camera=new PerspectiveCamera();
        network.scan(car,camera,false); // 0,1,2
        assertNull(network.draw());
        network.scan(car,camera,false); // 2,3,4
        assertSame(network.points[5],network.draw());
        assertNull(network.draw());
        network.scan(car,camera,true); // 4..9
        for (int i=0;i<4;i++) assertSame(network.lanes[1],network.draw().lane);
        assertNull(network.draw());
        network.scan(car,camera,true); // 9..11,0..2
        assertNull(network.draw());
    }

    @Test public void cooldownStillCountsVisitsWhileDistantAndAfterRetriggering() {
        TrafficNetwork network=graph(20);
        TrafficNetwork.Point point=network.points[0];
        VehicleState player=new VehicleState(4);
        PerspectiveCamera camera=new PerspectiveCamera();
        point.cool();
        network.scan(player,camera);
        assertEquals(4,point.cooling);
        point.cool();
        for (int i=0;i<4;i++) network.scan(player,camera,i%2==0);
        assertEquals(1,point.cooling);
        player.x=-80;
        network.scan(player,camera);
        assertEquals(0,point.cooling);
        boolean seen=false;
        for (TrafficNetwork.Point p;(p=network.draw())!=null;) seen|=p==point;
        assertTrue(seen);
    }

    @Test public void repeatedOccupancyClearsOncePerLaneIncludingOnReset() {
        TrafficNetwork network=graph(4);
        for (int tick=0;tick<10;tick++) {
            for (int i=0;i<32;i++) network.occupy(network.lanes[0]);
            network.occupy(network.lanes[2]);
            assertEquals(32,network.lanes[0].density);
            assertEquals(1,network.lanes[2].density);
            if (tick%2==0) network.clearDensity();
            else network.reset();
            for (TrafficNetwork.Lane lane:network.lanes) assertEquals(0,lane.density);
        }
    }
}
