package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WorldAheadTest {
    @Test public void legacyPreparesTheNextRowWithoutMovingTheSimulationWindow() {
        WorldAhead ahead=new WorldAhead();
        assertFalse(ahead.advance(-100,250));
        assertTrue(ahead.advance(-92,250));
        int now=WorldStream.cell(-92), next=WorldStream.cell(ahead.x);
        assertEquals(-1,now);
        assertEquals(0,next);
        assertFalse(WorldStream.near(1-now,0));
        assertTrue(WorldStream.near(1-next,0));
        assertEquals(0,WorldStream.edge(ahead.x,next,false));
        assertEquals(250,ahead.z,0);
        assertTrue(ahead.advance(-100,250));
        assertTrue(ahead.x<-100);
    }

    @Test public void enhancedAnticipatesHorizonChangeBeforeTheCoreMoves() {
        WorldAhead ahead=new WorldAhead();
        assertFalse(ahead.advance(300,-700));
        assertTrue(ahead.advance(300,-710));
        int cell=WorldStream.cell(-710);
        assertEquals(cell,WorldStream.cell(ahead.z));
        int now=WorldStream.edge(-710,cell,true),next=WorldStream.edge(ahead.z,cell,true);
        assertFalse(WorldStream.horizon(0,-2,0,now));
        assertTrue(WorldStream.horizon(0,-2,0,next));
        assertFalse(WorldStream.near(0,-2));
    }

    @Test public void ignoresStationaryJitterAndTeleportThenUsesTheNewHeading() {
        WorldAhead ahead=new WorldAhead();
        assertFalse(ahead.advance(10,10));
        for (int i=0;i<100;i++) assertFalse(ahead.advance(10+i%2,9));
        assertFalse(ahead.advance(2000,-3000));
        assertTrue(ahead.advance(1994,-2992));
        assertEquals(1994-96*.6f,ahead.x,.001);
        assertEquals(-2992+96*.8f,ahead.z,.001);
    }

    @Test public void enhancedUsesBoundedVelocityAndRejectsAnUnrelatedSpawnPose() {
        WorldAhead ahead=new WorldAhead();
        assertFalse(ahead.advance(-8,0));
        assertTrue(ahead.advance(0,0));
        VehicleState car=new VehicleState(4);
        car.vz=-40;
        assertFalse(ahead.forecast(0,0,car,null));
        assertEquals(5,ahead.count);
        assertEquals(-216,ahead.pathZ[4],0);
        car.vz=-200;
        ahead.forecast(0,0,car,null);
        assertEquals(8,ahead.count);
        assertEquals(-384,ahead.pathZ[7],0);
        car.x=200;
        ahead.forecast(0,0,car,null);
        assertEquals(2,ahead.count);
        assertEquals(96,ahead.pathX[1],0);
        assertEquals(0,ahead.pathZ[1],0);
        ahead.reset();
        assertFalse(ahead.advance(10,0));
        assertTrue(ahead.jumped);
    }

    @Test public void followsBendWithoutSwitchingToOverpassCrossingOrOncomingTraffic() {
        WorldAhead ahead=new WorldAhead();
        VehicleState car=new VehicleState(4);
        car.vx=32;
        WorldAhead.Roads roads=new WorldAhead.Roads(new float[][] {
                {-4,8,0, 80,8,0}, {0,0,-50, 0,0,100}, {80,0,0, -80,0,0},
                {-10,0,3, 48,0,3, 48,0,3, 48,0,99}
        });
        assertTrue(ahead.forecast(0,0,car,roads));
        assertEquals(4,ahead.count);
        assertEquals(48,ahead.pathX[0],0);
        assertEquals(0,ahead.pathZ[0],0);
        assertEquals(48,ahead.pathX[3],0);
        assertEquals(144,ahead.pathZ[3],0);
        car.z=200;
        assertFalse(ahead.forecast(0,200,car,roads));
        assertEquals(192,ahead.pathX[3],0);
        assertEquals(200,ahead.pathZ[3],0);
    }

    @Test public void seesAnEntireEnhancedLeadingRowBeforeItBecomesVisible() {
        WorldAhead ahead=new WorldAhead();
        assertFalse(ahead.advance(250,250));
        assertTrue(ahead.advance(258,250));
        assertFalse(ahead.forecast(258,250,null,null));
        int now=WorldStream.edge(258,0,true);
        int next=WorldStream.edge(ahead.pathX[0],0,true);
        int extra=0;
        for (int z=-2;z<=2;z++) {
            assertFalse(WorldStream.horizon(2,z,now,0));
            if (WorldStream.horizon(2,z,next,0)) extra++;
            assertFalse(WorldStream.near(2,z));
        }
        assertEquals(WorldStream.AHEAD_LIMIT,extra);
        assertTrue(ahead.advance(250,250));
        ahead.forecast(250,250,null,null);
        assertEquals(-1,WorldStream.edge(ahead.pathX[0],0,true));
    }
}
