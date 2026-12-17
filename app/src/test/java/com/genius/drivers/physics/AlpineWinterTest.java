package com.genius.drivers.physics;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineWinterTest {
    private static final float EPS = .00001f;
    private final AlpineWinter winter = new AlpineWinter();

    @Test public void disabledAndOutsideFootprintAreUnchanged() {
        assertFalse(winter.enabled());
        assertEquals(0, winter.snow(11000, 360, 0), 0);
        winter.update(true, true, 1, 1, 0, 1);
        float[][] outside = {{4999,0}, {5000,0}, {12000,0}, {9000,2000}, {9000,-3000},
                {Float.NaN,0}, {9000,Float.POSITIVE_INFINITY}};
        for (float[] p:outside) {
            assertEquals(0, winter.snow(p[0], 500, p[1]), 0);
            assertEquals(0, winter.roadIce(p[0], 500, p[1]), 0);
            assertEquals(1, winter.wheelScale(15, p[0], 500, p[1], .93f), 0);
        }
        assertEquals(.5f, winter.snow(5040, 500, 0), EPS);
        assertEquals(1, winter.snow(5080, 500, 0), EPS);
        winter.update(false, true, 1, 1, 0, 1);
        assertEquals(0, winter.coverage(15, 11000, 360, 0), 0);
        assertEquals(1, winter.wheelScale(9, 11000, 360, 0, .93f), 0);
    }

    @Test public void valleyAndTunnelDecksStayBareInPeakStorm() {
        winter.update(true, true, 1, 1, 0, 1);
        float[][] valley = {{5130,55.52f,335}, {5160,143.36f,-2630},
                {7612,103,-1803}, {6746,72.324f,1220}, {8437,139,1379}};
        for (float[] p:valley) {
            assertEquals(0, winter.snow(p[0],p[1],p[2]), 0);
            assertEquals(0, winter.roadIce(p[0],p[1],p[2]), 0);
            assertEquals(1, winter.wheelScale(15,p[0],p[1],p[2],.93f), 0);
        }
    }

    @Test public void legacyIgnoresWeatherAndSmoothlyCrossesTheSnowline() {
        winter.update(true, false, 1, 1, 1, 1);
        assertTrue(winter.enabled());
        assertEquals(0, winter.storm()+winter.melt()+winter.ice(), 0);
        float prev=0;
        for (int i=0;i<=2000;i++) {
            float h=140+i*.1f;
            float snow=winter.snow(10553,h,696);
            assertTrue(snow>=prev && snow-prev<.00126f);
            assertEquals(snow, winter.coverage(9,10553,h,696), 0);
            assertEquals(.70f*snow, winter.coverage(15,10553,h,696), EPS);
            assertEquals(0, winter.coverage(0,10553,h,696), 0);
            prev=snow;
        }
        assertEquals(1,prev,0);
        assertEquals(.783f,winter.wheelScale(15,11000,360,0,1),EPS);
        assertEquals(.75f,winter.wheelScale(9,11000,360,0,1),EPS);
    }

    @Test public void accumulationIceAndSunShareTheVisualMask() {
        winter.update(true,true,1,1,0,1);
        float icy=0,clear=0;
        for (int x=10100;x<11300;x++) {
            double wave=Math.sin(.017*x+.011*114)+.5*Math.sin(.027*114-.031*x);
            double a=Math.min(1,Math.max(0,(wave+.5)/1.15));
            float ice=winter.roadIce(x,360,114);
            assertEquals(a*a*(3-2*a),ice,.0001);
            assertEquals(.92f,winter.roadSnow(x,360,114),EPS);
            if (ice>.99f) icy++;
            if (ice<.01f) clear++;
            float grip=winter.wheelScale(15,x,360,114,.93f)*.93f;
            assertEquals(1-.31f*.92f-.16f*ice,grip,EPS);
            assertTrue(grip>.55f && grip<.72f);
        }
        assertTrue(icy>0 && clear>0);
        winter.update(true,true,0,1,.45f,0);
        assertEquals(1,winter.melt(),EPS);
        assertEquals(0,winter.ice(),EPS);
        assertEquals(.38f,winter.roadSnow(11000,360,0),EPS);
    }

    @Test public void snowReplacesRainOnlyOnTheCoveredFraction() {
        winter.update(true,true,.8f,.92f,.22f,.1f);
        float wet=RoadGrip.scale(.92f);
        for (int y=140;y<360;y++) {
            float s=winter.snow(10738,y,876);
            float dry=winter.wheelScale(15,10738,y,876,1);
            float rain=wet*winter.wheelScale(15,10738,y,876,wet);
            assertEquals((1-wet)*(1-s),dry-rain,EPS);
            assertEquals(winter.wheelScale(9,10738,y,876,1),
                    winter.wheelScale(9,10738,y,876,wet),0);
        }
    }

    @Test public void packetAppliesPerWheelGripWithoutAccumulationOrWaterPenalty() {
        winter.update(true,false,0,0,0,0);
        DriveCommand command=new DriveCommand(6);
        VehicleState state=new VehicleState(6);
        Arrays.fill(state.grounded,true);
        Arrays.fill(state.hitLayer,15);
        Arrays.fill(state.hitX,11000);
        Arrays.fill(state.hitY,360);
        Arrays.fill(command.forwardStiffness,2);
        Arrays.fill(command.sidewaysStiffness,3);
        Arrays.fill(command.motorTorque,100);
        Arrays.fill(command.brakeTorque,200);
        state.hitLayer[1]=9;
        state.hitY[2]=70;
        state.hitLayer[3]=0;
        state.grounded[4]=false;
        state.hitLayer[5]=9;
        command.waterContact(5);
        float[] packet=new float[49];
        float[] scale={.783f,.75f,1,1,1,1};
        for (int tick=0;tick<10;tick++) {
            assertEquals(packet.length,command.encode(packet,0,state,winter,1));
            for (int i=0;i<6;i++) {
                int at=13+i*6;
                assertEquals(100,packet[at+1],0);
                assertEquals(200,packet[at+2],0);
                assertEquals(2*scale[i],packet[at+3],EPS);
                assertEquals(3*scale[i],packet[at+4],EPS);
                assertEquals(2,command.forwardStiffness[i],0);
                assertEquals(3,command.sidewaysStiffness[i],0);
            }
        }
        winter.update(false,false,0,0,0,0);
        command.encode(packet,0,state,winter,1);
        float[] original=new float[49];
        command.encode(original,0);
        assertArrayEquals(original,packet,0);
    }
}
