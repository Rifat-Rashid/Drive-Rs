package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import static org.junit.Assert.*;

public final class MountainWeatherTest {
    private final WeatherCycle sky=new WeatherCycle();

    @Test public void oneFrontCanSpanSunRainSleetAndSnow() {
        sky.seek(70);
        sky.localize(true,7123,71,1461);
        assertEquals(0,sky.rain+sky.snowfall,0);
        sky.localize(true,8660,153,1065);
        assertTrue(sky.rain>.25f);
        assertEquals(0,sky.snowfall,0);
        sky.localize(true,9152,178,965);
        assertTrue(sky.snowfall>0 && sky.rain>0);
        sky.localize(true,11031,360,109);
        assertTrue(sky.snowfall>.9f && sky.whiteout>.9f);
        assertEquals(0,sky.rain,0);
        assertTrue(sky.headlights>.9f);
        assertTrue(sky.wet<.1f);
    }

    @Test public void repeatedCamerasDontCompoundTheWeatherOrCarryItOutside() {
        sky.seek(119);
        Vector3 original=new Vector3(sky.haze);
        float rain=sky.rain,wet=sky.wet;
        for (int i=0;i<30;i++) {
            sky.localize(true,11031,360,109);
            assertEquals(rain,sky.snowfall,0);
            assertEquals(0,sky.rain,0);
            assertEquals(wet*.08f,sky.wet,1e-6f);
        }
        WeatherCycle shadow=new WeatherCycle();
        sky.shadowSample(shadow,sky.time());
        assertEquals(sky.rain,shadow.rain,0);
        assertEquals(sky.storm,shadow.storm,0);
        for (float x:new float[]{2500,4999,5010,7190,11031}) {
            sky.localize(true,11031,360,109);
            sky.localize(x<11031,x,x>5000 ? 75 : 400,0);
            assertEquals(rain,sky.rain,0);
            assertEquals(wet,sky.wet,0);
            assertEquals(original,sky.haze);
            assertEquals(0,sky.whiteout+sky.snowfall,0);
        }
    }

    @Test public void passStormLiftsAndVisibilityRecoversWithoutSteps() {
        float prev=0;
        for (int tick=0;tick<=3000;tick++) {
            sky.seek(tick*.1);
            sky.localize(true,11031,360,109);
            assertTrue(Math.abs(sky.whiteout-prev)<.04);
            assertEquals(0,sky.rain,0);
            prev=sky.whiteout;
        }
        assertEquals(0,prev,0);
    }

    @Test public void powderNeedsMovingLoadedTiresAndFadesWhenTheCarStops() {
        VehicleState car=new VehicleState(1);
        AlpineWinter snow=new AlpineWinter();
        snow.update(true,true,1,1,.2f,0);
        WaterSpray spray=new WaterSpray();
        car.x=car.hitX[0]=11031;
        car.y=car.hitY[0]=360;
        car.z=car.hitZ[0]=109;
        car.normalY[0]=1;
        car.grounded[0]=true;
        car.hitLayer[0]=15;
        car.vx=25;
        spray.stepRoad(null,car,null,null,0,.02f,false,snow,null);
        assertEquals(0,spray.live);
        car.load[0]=2900;
        spray.stepRoad(null,car,null,null,0,.02f,true,snow,null);
        assertEquals(0,spray.live);
        for (int i=0;i<15;i++) spray.stepRoad(null,car,null,null,0,.02f,false,snow,null);
        assertTrue(spray.live>0);
        for (int i=0;i<spray.live;i++) assertTrue(Math.abs(spray.drops[i].seed)>2);
        car.vx=0;
        for (int i=0;i<60;i++) spray.stepRoad(null,car,null,null,0,.02f,false,snow,null);
        assertEquals(0,spray.live);
        car.vx=25;
        car.hitY[0]=71;
        spray.stepRoad(null,car,null,null,0,.02f,false,snow,null);
        assertEquals(0,spray.live);
    }
}
