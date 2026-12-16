package com.genius.drivers.surfaces;

import android.content.res.AssetManager;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Repeat the same native coast-down with a controlled waterline and terrain mask. */
@RunWith(AndroidJUnit4.class)
public final class BeachDriveTest {
    private static final float[] FLOOR={-400,0,-400, -400,0,400, 400,0,400, 400,0,400, 400,0,-400, -400,0,-400};
    private static final class Shore implements SurfaceSystem.Coast {
        float sand=1, moisture, level=-2;
        public float sand(float x,float z) { return sand; }
        public float height(float x,float z) { return level; }
        public float wetness(float x,float y,float z) { return moisture; }
    }

    private static JsonValue read(String name) throws Exception {
        AssetManager assets=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        assumeTrue(Arrays.asList(assets.list("")).contains("local"));
        try (InputStream in=assets.open("local/"+name)) { return new JsonReader().parse(in); }
    }

    private float run(int layer,Shore coast,int row) throws Exception {
        JsonValue car=read("garage.json").get(0);
        VehicleConfig model=VehicleConfig.read(car);
        JsonValue data=read("surfaces.json");
        data.remove("tire");
        data.addChild("tire",car.remove("tire"));
        DriveCommand cmd=new DriveCommand(model);
        SuperDriftController driver=new SuperDriftController(HandlingConfig.read(car),model);
        driver.setMode(SuperDriftController.Mode.SIMCADE);
        SurfaceSystem fx=new SurfaceSystem(model,data,new Random(1));
        try (VehiclePhysics world=new VehiclePhysics(model)) {
            world.addRoad(FLOOR,layer);
            world.reset(0,1,0,0);
            VehicleState s=world.state();
            driver.setInput(0,1,0,0);
            for (int j=0;j<1200 && s.vz<18;j++) {
                fx.sample(s,driver);
                driver.step(s,cmd);
                world.step(cmd);
                driver.update(VehiclePhysics.STEP);
            }
            assertTrue(s.vz>=18);
            driver.setInput(0,0,0,0);
            float entry=s.vz;
            for (int j=0;j<100;j++) {
                fx.sampleCoast(s,driver,coast);
                if (j==0) assertEquals(row,fx.contact(0).index);
                driver.step(s,cmd);
                fx.applyResistance(cmd);
                world.step(cmd);
                driver.update(VehiclePhysics.STEP);
                fx.update(VehiclePhysics.STEP,driver);
                assertFalse(fx.submerged());
            }
            if (row==2) {
                assertTrue(fx.contact(0).tracks.segments>0);
                assertEquals(coast.moisture==0,fx.contact(0).particles.live>0);
            }
            float result=s.vz;
            Log.i("BeachDrive","layer="+layer+" row="+row+" entry="+entry+" exit="+result);
            if (row==4) {
                coast.level=3;
                for (int j=0;j<75;j++) fx.sampleCoast(s,driver,coast);
                assertFalse(fx.submerged());
                coast.level=-2;
                fx.sampleCoast(s,driver,coast);
                coast.level=3;
                for (int j=0;j<75;j++) fx.sampleCoast(s,driver,coast);
                assertFalse(fx.submerged());
                for (int j=0;j<55;j++) fx.sampleCoast(s,driver,coast);
                assertTrue(fx.submerged());
            }
            fx.sampleCoast(s,driver,null);
            assertFalse(fx.submerged());
            assertEquals(layer==9?1:0,fx.contact(0).index);
            cmd.reset(model);
            fx.applyResistance(cmd);
            assertEquals(0,cmd.forceZ,0);
            return result;
        } finally { fx.dispose(); }
    }

    @Test public void shoreResistanceAndRecovery() throws Exception {
        Shore shore=new Shore();
        float loose=run(9,shore,2);
        shore.moisture=1;
        float packed=run(9,shore,2);
        shore.level=.28f;
        float surf=run(9,shore,4);
        assertTrue(packed>loose && loose>surf && surf>0);
        assertEquals(run(15,null,0),run(15,shore,0),.001f);
        shore.sand=0;
        shore.level=-2;
        assertEquals(run(9,null,1),run(9,shore,1),.001f);
    }
}
