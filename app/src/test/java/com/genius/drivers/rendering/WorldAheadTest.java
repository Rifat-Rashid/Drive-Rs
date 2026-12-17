package com.genius.drivers.rendering;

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
}
