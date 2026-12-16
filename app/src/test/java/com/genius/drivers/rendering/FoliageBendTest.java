package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class FoliageBendTest {
    private final FoliageBend bend=new FoliageBend();
    private final Vector3 front=new Vector3(0,0,-1);
    private final Vector2 size=new Vector2(1,2.25f);
    private final VehicleState state=new VehicleState(4);

    public FoliageBendTest() {
        state.grounded[0]=state.grounded[1]=true;
        state.normalY[0]=state.normalY[1]=1;
        state.y=13;
        state.hitY[0]=state.hitY[1]=12.5f;
    }

    private int move(float dt,float vx,float vz) {
        bend.advance(dt);
        state.x+=dt*vx;
        state.z+=dt*vz;
        state.vx=vx;
        state.vz=vz;
        state.hitX[0]=state.x-1;
        state.hitX[1]=state.x+1;
        state.hitZ[0]=state.hitZ[1]=state.z;
        return bend.update(state,size,front);
    }

    @Test public void fastMotionSweepsTheGapBetweenFramesInRenderCoordinates() {
        assertEquals(1,move(0,0,0));
        float parked=bend.force[2];
        assertEquals(2,move(.1f,0,90));
        assertEquals(0,bend.path[5],0);
        assertEquals(-9,bend.path[7],.0001f);
        assertEquals(-1,bend.force[5],.0001f);
        assertTrue(bend.force[7]>parked && bend.force[7]<=1);
        assertTrue(bend.force[6]<bend.force[7]);
        assertEquals(3,move(.05f,0,-30));
        assertEquals(1,bend.force[5],.0001f);
        assertEquals(-1,bend.force[9],.0001f);
    }

    @Test public void sideslipSweepsALargerFootprintAndReversalStartsANewSegment() {
        move(0,0,0);
        assertEquals(2,move(.02f,25,0));
        float width=1/bend.shape[2];
        assertEquals(width+size.y-size.x,1/bend.shape[6],.00001f);
        assertEquals(2,move(.02f,25,0));
        assertEquals(1,bend.path[6],.00001f);
        assertEquals(3,move(.02f,-25,0));
        assertEquals(-1,bend.force[4],.00001f);
        assertEquals(1,bend.force[8],.00001f);
    }

    @Test public void aJumpStopsContactAndLandingDoesNotBridgeTheAirborneSection() {
        move(0,0,0);
        move(.04f,0,30);
        state.grounded[0]=state.grounded[1]=false;
        assertEquals(1,move(.1f,0,30));
        assertEquals(-1.2f,bend.path[3],.0001f);
        state.grounded[0]=state.grounded[1]=true;
        assertEquals(2,move(.1f,0,30));
        assertEquals(-1.2f,bend.path[7],.0001f);
        assertEquals(3,move(.04f,0,30));
        assertEquals(-7.2f,bend.path[5],.0001f);
        state.x+=1000;
        assertEquals(1,move(.02f,0,30));
        bend.reset();
        assertEquals(1,move(.02f,0,30));
    }

    @Test public void wheelHeightsAndSlopePlaceTheBumperLineOnTheGround() {
        state.normalZ[0]=state.normalZ[1]=.25f;
        move(0,0,0);
        float rise=(size.y-size.x)*.25f;
        assertEquals(12.5f+rise,bend.shape[0],.00001f);
        assertEquals(-2*rise,bend.shape[1],.00001f);
        state.normalY[0]=state.normalY[1]=.2f;
        assertEquals(0,move(.04f,0,0));
    }

    @Test public void recoveryIsBoundedMonotonicAndIndependentOfRenderRate() {
        for (int fps:new int[]{20,30,60,120}) {
            bend.reset();
            move(0,0,0);
            int n=0;
            for (int i=0;i<fps;i++) n=move(1f/fps,0,32);
            assertTrue(n>=5 && n<=7);
            float peak=bend.force[7];
            move(0,0,32);
            assertEquals(peak,bend.force[7],0);
            for (int i=0;i<fps/5;i++) move(1f/fps,0,0);
            assertEquals(peak*FoliageBend.recovery(.2f),bend.force[7],.00001f);
            for (int i=0;i<fps/2;i++) n=move(1f/fps,0,0);
            assertEquals(1,n);
        }
        float last=1;
        for (int i=0;i<60;i++) {
            float next=FoliageBend.recovery(i*.01f);
            assertTrue(next>=0 && next<=last);
            last=next;
        }
        assertEquals(0,last,0);
    }

    @Test public void aRepeatedPhysicsPoseAt120HzDoesNotTruncateTheTrail() {
        // Six display frames contain five 100 Hz physics ticks.
        move(0,0,32);
        int n=0;
        for (int frame=1;frame<=120;frame++) {
            bend.advance(1f/120);
            if (frame%6!=0) state.z+=.32f;
            n=move(0,0,32);
        }
        float oldest=-bend.path[(n-1)*4+1];
        assertTrue("Lost the last 400 ms of contact",state.z-oldest>=32*.4f);
    }
}
