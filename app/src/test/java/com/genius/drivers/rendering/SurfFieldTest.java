package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import java.nio.ByteBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SurfFieldTest {
    private static String wheel(float x) {
        return "{position:["+x+",0,0],travel:0.12,target:0.5,radius:0.30,mass:20,"
                +"spring:10000,damper:100,damping:1,appPoint:0,forward:[1,1,1,1,1],sideways:[1,1,1,1,1]}";
    }

    private final VehicleConfig car=VehicleConfig.read(new JsonReader().parse(
            "{physics:{mass:1000,com:[0,0,0],drag:0,angularDrag:0,wheels:["+wheel(-.8f)+","+wheel(.8f)
            +"],hull:[-1,-0.34,-2,1,-0.34,-2,1,-0.34,2,-1,-0.34,2,0,0.8,0]}}"));
    private final VehicleState s=new VehicleState(2);
    private final SurfField surf=new SurfField();

    public SurfFieldTest() {
        s.y=9;
        for (int i=0;i<2;i++) {
            s.grounded[i]=true;
            s.hitLayer[i]=9;
            s.normalY[i]=1;
            s.hitX[i]=car.wheelX[i];
            s.hitY[i]=8.2f;
        }
    }

    private static Shoreline travelling() {
        // Rightward crest, rising on the left face first.
        float[][] wave={{.4f,0,0,0},{-1,0,0,1},{0,1,1,0},{.34f,0,0,0},{1.5f,0,0,0},{0,0,0,0}};
        return new Shoreline(new float[]{0,9,0},new float[]{100,100},new float[]{1,1,1},wave);
    }

    private void step(Shoreline sea,int n) {
        for (int i=0;i<n;i++) {
            s.x+=s.vx*.01f;
            s.z+=s.vz*.01f;
            for (int k=0;k<2;k++) {
                s.hitX[k]+=s.vx*.01f;
                s.hitZ[k]+=s.vz*.01f;
            }
            sea.advance(null,.01f);
            surf.step(sea,s,car,.01f);
        }
    }

    private static int at(int dx,int dz) {
        return SurfField.SIZE*(SurfField.SIZE/2+dz)+SurfField.SIZE/2+dx;
    }

    private float peak() {
        float peak=0;
        for (float h:surf.elevation) peak=Math.max(peak,Math.abs(h));
        return peak;
    }

    @Test public void stationaryBodySplitsTheCrestWithQuieterLowerWaterInTheLee() {
        Shoreline sea=travelling();
        step(sea,32);
        assertTrue(surf.active);
        assertTrue(surf.elevation[at(-7,0)]>.08f);
        assertTrue(surf.elevation[at(7,0)]<-.08f);
        Vector3 jet=new Vector3();
        float front=surf.deflect(-1.12f,1.2f,new Vector3(-1,0,0),jet);
        assertTrue(jet.z>.6f);
        surf.deflect(-1.12f,-1.2f,new Vector3(-1,0,0),jet);
        assertTrue(jet.z<-.6f);
        float lee=surf.deflect(1.12f,1.2f,new Vector3(1,0,0),jet);
        assertTrue(front>lee+.5f);
        ByteBuffer map=ByteBuffer.allocate(SurfField.SIZE*SurfField.SIZE*4);
        surf.pack(map);
        assertTrue((map.get(4*at(-7,0))&255)>128);
        assertTrue((map.get(4*at(7,0))&255)<128);
        assertTrue((map.get(4*at(-7,0)+3)&255)>(map.get(4*at(7,0)+3)&255));
        // The public incident wave and vehicle snapshot are unaltered.
        Shoreline withoutCar=travelling();
        withoutCar.advance(null,.32f);
        assertEquals(withoutCar.height(-1,0),sea.height(-1,0),.00001f);
        assertEquals(0,s.vx,0);
    }

    @Test public void wetSillDeflectsEvenWhenTheOnlyGroundedWheelIsDry() {
        Shoreline sea=travelling();
        s.grounded[0]=false;
        s.hitY[1]=9.26f;
        s.normalX[1]=-.4f;
        step(sea,25);
        assertTrue(sea.height(s.hitX[1],0)<s.hitY[1]);
        assertTrue(surf.elevation[at(-7,0)]>.04f);
    }

    @Test public void rotationMovesTheObstructionToMatchTheBumpers() {
        s.qy=s.qw=(float)Math.sqrt(.5);
        for (int i=0;i<2;i++) {
            s.hitX[i]=0;
            s.hitZ[i]=-car.wheelX[i];
        }
        step(travelling(),35);
        assertTrue(surf.elevation[at(-12,0)]>.05f);
        assertTrue(surf.elevation[at(12,0)]<-.05f);
        assertTrue(surf.elevation[at(-12,0)]>surf.elevation[at(-6,0)]);
    }

    @Test public void sprayTracksIncomingFaceWithoutChangingSplashImpulses() {
        Shoreline sea=travelling();
        WaterSpray baseline=new WaterSpray(),directed=new WaterSpray(surf);
        boolean struck=false;
        for (int i=0;i<34;i++) {
            step(sea,1);
            baseline.step(sea,s,car,.01f);
            directed.step(sea,s,car,.01f);
            assertEquals(baseline.impact,directed.impact,0);
            struck|=directed.impact>0;
        }
        assertTrue(struck);
        int incoming=0,lee=0,towardFront=0,towardRear=0;
        for (int i=0;i<directed.live;i++) {
            WaterSpray.Drop d=directed.drops[i];
            if (d.x>1) lee++;
            if (d.x>=-1) continue;
            incoming++;
            if (d.z>0 && d.vz>0) towardFront++;
            if (d.z<0 && d.vz<0) towardRear++;
        }
        assertTrue(incoming>2*lee);
        assertTrue(towardFront>0 && towardRear>0);
    }

    @Test public void tiresAloneSeparateTheWaveBelowTheSill() {
        Shoreline sea=travelling();
        s.y=9.9f;
        s.hitY[0]=8.93f;
        s.hitY[1]=9.4f;
        step(sea,24);
        assertTrue(peak()>.02f);
        assertEquals(0,surf.elevation[at(4,0)],.001f);
        assertEquals(0,surf.elevation[at(-4,10)],.001f);
    }

    @Test public void movingBodyOnCalmWaterHasBowAndSternAndLeavesNoTeleportWake() {
        Shoreline sea=ShorelineTest.flat();
        step(sea,30);
        assertEquals(0,peak(),0);
        s.vz=2;
        step(sea,48);
        assertTrue(surf.elevation[at(12,0)]<.01f);
        assertTrue(surf.elevation[at(0,12)]>.04f);
        assertTrue(surf.elevation[at(0,-12)]<-.015f);
        float atPause=peak();
        surf.step(sea,s,car,0);
        assertEquals(atPause,peak(),0);
        s.vz=0;
        s.x+=30;
        for (int k=0;k<2;k++) s.hitX[k]+=30;
        step(sea,1);
        assertEquals(0,peak(),0);
    }

    @Test public void overtoppingLetsTheWakeRefillThenClearsAndTunnelsStayDry() {
        Shoreline sea=travelling();
        step(sea,35);
        s.y-=1.5f;
        s.hitY[0]-=1.5f;
        s.hitY[1]-=1.5f;
        step(sea,1);
        assertTrue(peak()>.025f);
        step(sea,90);
        assertFalse(surf.active);
        assertEquals(0,peak(),0);
        s.y=9;
        s.hitY[0]=s.hitY[1]=8.6f;
        s.hitLayer[0]=s.hitLayer[1]=15;
        step(sea,50);
        assertFalse(surf.active);
        s.hitLayer[0]=s.hitLayer[1]=9;
        step(sea,10);
        assertTrue(surf.active);
        surf.reset();
        assertFalse(surf.active);
        assertEquals(0,peak(),0);
    }

    @Test public void fastTravelAcrossCellsIsFiniteAndTheBoundaryAbsorbsTheWake() {
        Shoreline sea=ShorelineTest.flat();
        s.vx=-22;
        s.vz=18;
        for (int k=0;k<140;k++) {
            step(sea,1);
            assertTrue(peak()<=SurfField.RANGE);
            assertEquals(0,surf.elevation[at(-32,0)],.001f);
            assertEquals(0,surf.elevation[at(0,32)],.001f);
        }
    }
}
