package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class GlassRainTest {
    private final VehicleState state=new VehicleState(4);
    private final GlassRain rain=new GlassRain();

    private GlassRain.Bead seed(float x,float y,float r) {
        GlassRain.Bead b=rain.beads[rain.count++];
        b.x=x;
        b.y=y;
        b.radius=r;
        b.life=5;
        return b;
    }

    private void step(int frames,float amount) {
        for (int i=0;i<frames;i++) rain.advance(1f/120,amount,state,1);
    }

    @Test public void largeDropsDrainButSmallBeadsStickUntilAirflowReleasesThem() {
        GlassRain.Bead small=seed(0,300,1.2f), large=seed(100,300,5);
        step(40,.01f);
        assertEquals(300,small.y,0);
        assertTrue(large.y<280);
        state.vz=40;
        state.vx=10;
        step(40,.01f);
        assertTrue(large.y>310 && large.vx<0);
        assertTrue(small.y>300 && small.x<0);
    }

    @Test public void airflowUsesVehicleOrientationAndMirrorsWithTheDriversSeat() {
        state.qy=state.qw=(float)Math.sqrt(.5);
        state.vx=38;
        state.vz=-6;
        GlassRain.Bead a=seed(0,300,5);
        step(20,.01f);
        assertTrue(a.vx<0 && a.vy>0);
        float x=a.x,y=a.y;
        rain.clear();
        GlassRain.Bead b=seed(0,300,5);
        b.vx=b.vy=b.age=0;
        for (int i=0;i<20;i++) rain.advance(1f/120,.01f,state,-1);
        assertEquals(-x,b.x,.001f);
        assertEquals(y,b.y,.001f);
    }

    @Test public void sweptSectorsOverlapButLeaveTheHubAndCornersAlone() {
        assertTrue(rain.driver.crosses(80,240,1,0,0,1));
        assertTrue(rain.passenger.crosses(80,240,1,0,0,1));
        assertFalse(rain.driver.crosses(-320,4,1,0,0,1));
        assertFalse(rain.driver.crosses(520,680,1,0,0,1));
        assertFalse(rain.passenger.crosses(520,680,1,0,0,1));
        assertTrue(rain.driver.crosses(80,240,0,1,1,0));
    }

    @Test public void wipesARealBeadThenFinishesTheStrokeAsRainSubsides() {
        seed(-324,275,1.3f);
        step(50,1);
        assertFalse(rain.wiping);
        assertEquals(-324,rain.beads[0].x,0);
        step(50,1);
        assertTrue(rain.wiping && rain.angle>1.8f);
        for (int i=0;i<rain.count;i++) assertNotEquals(-324,rain.beads[i].x,0);
        step(60,.01f);
        assertFalse(rain.wiping);
        assertTrue(rain.angle<.1f);
    }

    @Test public void pausesWithoutAccumulatingTimeAndDoesNoDryDrawing() {
        Windshield screen=new Windshield();
        assertEquals(0,screen.build());
        for (int frame=0;frame<160;frame++) {
            screen.rain.advance(1f/30,1,state,1);
            int quads=screen.build();
            assertTrue(quads>0 && quads*32<=screen.vertices.length);
            for (int i=0;i<quads*32;i++) assertTrue(Float.isFinite(screen.vertices[i]));
        }
        float[] previous=screen.vertices.clone();
        screen.rain.advance(0,1,state,1);
        screen.build();
        assertArrayEquals(previous,screen.vertices,0);
        screen.rain.advance(1f/60,0,state,1);
        assertEquals(0,screen.build());
    }

    @Test public void frameRateDoesNotChangeTheWipeOrDropSequence() {
        GlassRain slow=new GlassRain();
        state.vz=21;
        step(480,.74f);
        for (int i=0;i<120;i++) slow.advance(1f/30,.74f,state,1);
        assertTrue(rain.count>0);
        assertEquals(rain.count,slow.count);
        assertEquals(rain.angle,slow.angle,0);
        for (int i=0;i<rain.count;i++) {
            assertEquals(rain.beads[i].x,slow.beads[i].x,0);
            assertEquals(rain.beads[i].y,slow.beads[i].y,0);
        }
    }

    @Test public void snowSticksThenThawsOnWarmGlass() {
        // Keep below the automatic wipe threshold so the same grain stays
        // on the pane throughout the transition to a liquid bead.
        for (int i=0;i<36;i++) rain.advance(1f/120,0,.07f,state,1);
        assertTrue(rain.count>0);
        GlassRain.Bead b=rain.beads[0];
        assertTrue(b.ice>.5f);
        float y=b.y;
        rain.advance(.025f,0,.07f,state,1);
        assertEquals(y,b.y,0);
        for (int i=0;i<145;i++) rain.advance(1f/120,0,.07f,state,1);
        assertEquals(0,b.ice,0);
        assertFalse(rain.wiping);
    }

    @Test public void denseSnowUsesOneWipedGlassMeshAndClearsInShelter() {
        Windshield screen=new Windshield();
        state.vz=36;
        boolean swept=false,ice=false;
        for (int i=0;i<190;i++) {
            screen.rain.advance(1f/60,0,1,state,-1);
            int quads=screen.build();
            assertTrue(quads*32<=screen.vertices.length);
            for (int j=0;j<quads;j++)
                ice|=screen.vertices[32*j+6]>0 && screen.vertices[32*j+7]<0;
            swept|=screen.rain.wiping;
        }
        assertTrue(ice && swept);
        screen.rain.advance(1f/60,0,0,state,-1);
        assertEquals(0,screen.build());
        screen.rain.advance(.05f,1,state,-1);
        for (int i=0;i<screen.rain.count;i++) assertEquals(0,screen.rain.beads[i].ice,0);
    }

    @Test public void liquidOnlyAdvanceKeepsDropAndWiperSequence() {
        GlassRain mixed=new GlassRain();
        state.vz=27;
        for (int i=0;i<240;i++) {
            rain.advance(1f/60,.84f,state,1);
            mixed.advance(1f/60,.84f,0,state,1);
            assertEquals(rain.count,mixed.count);
            assertEquals(rain.angle,mixed.angle,0);
            for (int j=0;j<rain.count;j++) {
                assertEquals(rain.beads[j].x,mixed.beads[j].x,0);
                assertEquals(rain.beads[j].y,mixed.beads[j].y,0);
                assertEquals(0,mixed.beads[j].ice,0);
            }
        }
    }
}
