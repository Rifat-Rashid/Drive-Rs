package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class HeadlampsTest {
    private final Headlamps lamps=new Headlamps();
    private final Vector3 left=new Vector3(-.67f,-.04f,-1.81f),right=new Vector3(.67f,-.04f,-1.81f);

    @Test public void offAxisDepthMatchesReceiversOnBankedRoadsAcrossTheMap() {
        assertEquals(1024,DriveLighting.VEHICLE_TILE+Headlamps.HEIGHT);
        for (float x:new float[]{0,-4760,3810}) {
            Matrix4 pose=new Matrix4().setToTranslation(x,18,-2750)
                    .rotate(Vector3.Y,132).rotate(Vector3.X,6).rotate(Vector3.Z,-7);
            lamps.project(lamps.left,pose,left);
            lamps.project(lamps.right,pose,right);
            for (Camera lens:new Camera[]{lamps.left,lamps.right}) {
                boolean first=lens==lamps.left;
                Vector3 source=first ? left : right;
                assertEquals(0,source.cpy().mul(pose).dst(lens.position),.0001f);
                for (float d:new float[]{1,8,27,46}) for (float slope:new float[]{-.67f,.21f,.69f}) {
                    Vector3 q=source.cpy().add(d*slope,-.064f*d,-d).mul(pose);
                    Vector3 point=q.cpy();
                    q.prj(lens.combined);
                    assertTrue(q.cpy().prj(lens.invProjectionView).dst(point)<.12f);
                    float u=(first ? .25f : .75f)+.25f*q.x;
                    float v=.875f+.125f*q.y;
                    assertEquals((first ? .25f : .75f)+slope*Headlamps.SCALE_X,u,.0005f);
                    assertEquals(.9375f-.064f*Headlamps.SCALE_Y,v,.0005f);
                    assertEquals(Headlamps.Z_SCALE*(1-Headlamps.NEAR/d),.5f*q.z+.5f,.0005f);
                    assertTrue(v>.75f && v<1);
                    assertEquals(first,u<.5f);
                }
            }
        }
    }

    @Test public void aCloseObstacleCanCutOffJustOneLamp() {
        Matrix4 pose=new Matrix4();
        lamps.project(lamps.left,pose,left);
        lamps.project(lamps.right,pose,right);
        Vector3 point=left.cpy().add(0,-.04f,-1);
        assertTrue(Math.abs(point.cpy().prj(lamps.left.combined).x)<1);
        assertTrue(point.cpy().prj(lamps.right.combined).x<-1);
        assertFalse(lamps.aim(pose,left,right,0));
        assertFalse(lamps.active());
    }

    @Test public void roadMistNeedsWetMovingRoadContactsAndDoesNotTriggerCoastalAudio() {
        VehicleState car=new VehicleState(2);
        WaterSpray spray=new WaterSpray();
        car.grounded[0]=true;
        car.hitLayer[0]=15;
        car.normalY[0]=car.normalY[1]=1;
        car.hitX[0]=-.7f;
        car.hitX[1]=.7f;
        spray.stepRoad(null,car,null,null,1,.02f,false);
        assertEquals(0,spray.live);
        car.vz=25;
        spray.stepRoad(null,car,null,null,0,.02f,false);
        assertEquals(0,spray.live);
        car.hitLayer[0]=9;
        spray.stepRoad(null,car,null,null,1,.02f,false);
        assertEquals(0,spray.live);
        car.hitLayer[0]=0;
        spray.stepRoad(null,car,null,null,1,.02f,false);
        assertEquals(0,spray.live);
        car.hitLayer[0]=15;
        spray.stepRoad(null,car,null,null,1,.02f,true);
        assertEquals(0,spray.live);
        for (int i=0;i<100;i++) spray.stepRoad(null,car,null,null,1,.02f,false);
        assertTrue(spray.live>0 && spray.live<WaterSpray.CAPACITY);
        for (int i=0;i<spray.live;i++) {
            WaterSpray.Drop drop=spray.drops[i];
            assertTrue(drop.x<0 && drop.vx<0 && drop.vz>0 && drop.vz<car.vz);
        }
        assertEquals(0,spray.impact,0);
        int count=spray.live;
        spray.stepRoad(null,car,null,null,1,0,false);
        assertEquals(count,spray.live);
        car.grounded[0]=false;
        for (int i=0;i<40;i++) spray.stepRoad(null,car,null,null,1,.02f,false);
        assertEquals(0,spray.live);
        car.grounded[0]=true;
        spray.stepRoad(null,car,null,null,1,.02f,false);
        assertTrue(spray.live>0);
        car.x=200;
        spray.stepRoad(null,car,null,null,0,.02f,false);
        assertEquals(0,spray.live);
    }
}
