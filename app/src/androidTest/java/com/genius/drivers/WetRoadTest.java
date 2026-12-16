package com.genius.drivers;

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
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Recreate the same rolling entry for each tire-force trial, then change only road wetness. */
@RunWith(AndroidJUnit4.class)
public final class WetRoadTest {
    private static final float[] PLANE = {
            -400,0,-400, -400,0,400, 400,0,400, 400,0,400, 400,0,-400, -400,0,-400
    };
    private float entry;

    private float maneuver(JsonValue car, int layer, float wetness, boolean turn) {
        VehicleConfig model = VehicleConfig.read(car);
        DriveCommand command = new DriveCommand(model);
        SuperDriftController driver = new SuperDriftController(HandlingConfig.read(car), model);
        driver.setMode(SuperDriftController.Mode.SIMCADE);
        try (VehiclePhysics scene = new VehiclePhysics(model)) {
            scene.addRoad(PLANE, layer);
            scene.reset(0, 1, 0, 0);
            VehicleState s = scene.state();
            driver.setInput(0, 1, 0, 0);
            for (int i = 0; i < 1000 && s.vz < 20; ++i) {
                for (int j = 0; j < model.count; ++j)
                    driver.setSurface(j, 1, false, s.grounded[j], false);
                driver.step(s, command);
                scene.step(command);
                driver.update(VehiclePhysics.STEP);
            }
            assertTrue(s.vz >= 20);
            if (entry == 0) entry = s.vz;
            assertEquals(entry, s.vz, .001f);
            for (int hit : s.hitLayer) assertEquals(layer, hit);

            // Isolate tire response from driver assists with a fixed wheel angle or brake torque.
            command.reset(model);
            if (turn) {
                for (int j = 0; j < model.count; ++j)
                    if (model.wheelZ[j] > 0) command.steerDegrees[j] = 9;
            } else Arrays.fill(command.brakeTorque, 3200);
            float startZ = s.z;
            for (int i = 0; i < (turn ? 80 : 800); ++i) {
                scene.step(command, wetness);
                if (!turn && s.vz <= .5f) break;
            }
            if (!turn) assertTrue(s.vz <= .5f);
            assertArrayEquals(model.forwardStiffness, command.forwardStiffness, 0);
            assertArrayEquals(model.sidewaysStiffness, command.sidewaysStiffness, 0);
            return turn ? s.x : s.z - startZ;
        }
    }

    @Test public void surfaceAndWetnessAffectTheSameFrame() throws Exception {
        AssetManager assets = InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        assumeTrue(Arrays.asList(assets.list("")).contains("local"));
        JsonValue car;
        try (InputStream input = assets.open("local/garage.json")) {
            car = new JsonReader().parse(input).get(0);
        }
        for (boolean turn : new boolean[]{false,true}) {
            float dry = maneuver(car, 15, 0, turn);
            float damp = maneuver(car, 15, .15f, turn);
            float wet = maneuver(car, 15, 1, turn);
            float dirt = maneuver(car, 9, 1, turn);
            Log.i("WetGrip", car.getString("id")+" entryMps="+entry+" turn="+turn+" dry="+dry
                    +" damp="+damp+" wet="+wet+" terrain="+dirt);
            assertEquals(dry, dirt, .001f);
            assertTrue(dry > 0);
            assertTrue(turn ? dry > damp && damp > wet : dry < damp && damp < wet);
        }
    }
}
