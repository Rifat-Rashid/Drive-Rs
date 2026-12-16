package com.genius.drivers.rendering;

import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WaterSprayTest {
    private static String wheel(int x) {
        return "{position:["+x+",0.16,0],travel:0.12,target:0.5,radius:0.30,mass:20,"
                +"spring:10000,damper:100,damping:1,appPoint:0,forward:[1,1,1,1,1],sideways:[1,1,1,1,1]}";
    }

    private final VehicleConfig car=VehicleConfig.read(new JsonReader().parse(
            "{physics:{mass:1000,com:[0,0,0],drag:0,angularDrag:0,wheels:["+wheel(-1)+","+wheel(1)+"]}}"));
    private final VehicleState state=new VehicleState(2);
    private final Shoreline sea=ShorelineTest.flat();
    private final WaterSpray spray=new WaterSpray();

    public WaterSprayTest() {
        state.y=9.3f;
        for (int i=0;i<2;i++) {
            state.grounded[i]=true;
            state.hitLayer[i]=9;
            state.hitX[i]=car.wheelX[i];
            state.hitY[i]=9.1f;
        }
    }

    private void step() {
        sea.advance(null,.01f);
        spray.step(sea,state,car,.01f);
    }

    @Test public void theFirstWheelAloneThrowsAnOutwardFanAndTriggersOneHit() {
        state.vz=11.5f;
        step();
        assertEquals(0,spray.live);
        state.hitY[0]=8.9f;
        step();
        assertEquals(.5f,spray.impact,.00001f);
        assertTrue(spray.live>10);
        for (int i=0;i<spray.live;i++) {
            WaterSpray.Drop d=spray.drops[i];
            assertTrue(d.x<0 && d.vx<0 && d.vy>0);
            assertEquals(9,d.surface,0);
        }
        step();
        assertEquals(0,spray.impact,0);
        state.hitY[1]=8.85f;
        step();
        assertEquals(.5f,spray.impact,.00001f);
        boolean right=false;
        for (int i=0;i<spray.live;i++) if (spray.drops[i].vx>0) right=true;
        assertTrue(right);
    }

    @Test public void steadyMovementStaysBoundedAndStoppingLetsAllDropletsFall() {
        state.vz=38;
        step();
        state.hitY[0]=state.hitY[1]=8.54f;
        for (int i=0;i<360;i++) {
            step();
            assertTrue(spray.live>0 && spray.live<=WaterSpray.CAPACITY);
            if (i>0) assertEquals(0,spray.impact,0);
        }
        state.vz=0;
        for (int i=0;i<130;i++) step();
        assertEquals(0,spray.live);
        state.hitY[0]=9.2f;
        step();
        state.hitY[0]=8.6f;
        step();
        assertEquals(0,spray.live);
        assertEquals(0,spray.impact,0);
    }

    @Test public void fallingIntoOpenWaterWorksButBouncingInATunnelDoesNot() {
        state.vy=-5;
        state.grounded[0]=state.grounded[1]=false;
        step();
        state.y=9.1f;
        step();
        assertTrue(spray.live>0 && spray.impact>0);
        spray.reset();
        state.vz=18;
        state.grounded[0]=state.grounded[1]=true;
        state.hitLayer[0]=state.hitLayer[1]=15;
        state.hitY[0]=state.hitY[1]=8.8f;
        step();
        state.grounded[0]=state.grounded[1]=false;
        for (int i=0;i<100;i++) step();
        assertEquals(0,spray.live);
        assertEquals(0,spray.impact,0);
    }

    @Test public void pausingFreezesDropsAndTeleportsAndResetsClearThem() {
        state.vz=25;
        step();
        state.hitY[0]=8.8f;
        step();
        int count=spray.live;
        assertTrue(count>0);
        assertEquals(1,spray.impact,0);
        spray.step(sea,state,car,0);
        assertEquals(0,spray.impact,0);
        assertEquals(count,spray.live);
        assertEquals(0,spray.drops[0].age,0);
        state.x+=30;
        step();
        assertEquals(0,spray.live);
        assertEquals(0,spray.impact,0);
        state.hitY[1]=8.8f;
        step();
        assertTrue(spray.live>0);
        spray.reset();
        assertEquals(0,spray.live);
        assertEquals(0,spray.impact,0);
        state.hitY[0]=state.hitY[1]=6;
        for (int i=0;i<100;i++) step();
        assertEquals(0,spray.live);
    }
}
