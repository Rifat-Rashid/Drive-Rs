package com.genius.drivers;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

/** Exercise the native overlap, contact and lifetime paths without requiring a driving pack. */
@RunWith(AndroidJUnit4.class)
public final class FencePhysicsTest {
    private static final float[] CAPSULE = {0, 0, 0, 1, 6};
    private static final float[] BOX = {0, 3, 0, 0, .70710677f, 0, .70710677f,
            .125f, .5f, 1.5f, .25f, 0, 0, 32};

    private static String wheel(float x, float z) {
        return "{position:[" + x + ",-0.3," + z + "],radius:0.31,travel:0.25,target:0.5,spring:50000,"
                + "damper:2200,appPoint:0,mass:20,damping:0.25,forward:[0.4,1,0.8,0.5,1],sideways:[0.2,1,0.5,0.75,1]}";
    }

    private static VehicleConfig model() {
        String wheels = wheel(.75f,1.2f) + "," + wheel(-.75f,1.2f) + ","
                + wheel(.75f,-1.2f) + "," + wheel(-.75f,-1.2f);
        return VehicleConfig.read(new JsonReader().parse("{physics:{mass:1400,com:[0,-0.38,0],drag:0,"
                + "angularDrag:0,wheels:[" + wheels + "],boxes:[{center:[0,0,0],size:[1.6,0.7,3.8],layer:12}]}}"));
    }

    @Test public void capsuleReentryPreservesMomentumAndRestartsRemoval() {
        VehicleConfig model = model();
        DriveCommand input = new DriveCommand(model);
        try (VehiclePhysics scene = new VehiclePhysics(model)) {
            scene.setFlagTrigger(CAPSULE, 10);
            // One nearby segment in a dense set. No scan of unchanged poses is needed by the renderer.
            int count = 7127;
            float[] rows = new float[14 * count];
            for (int i = 0; i < count; ++i) {
                System.arraycopy(BOX, 0, rows, i * 14, 14);
                rows[14 * i] = 30 + (i % 100) * 5;
                rows[14 * i + 2] = (i / 100) * 5;
            }
            System.arraycopy(BOX, 0, rows, (count - 1) * 14, 14);
            scene.addFences(rows);
            float[] out = new float[9];
            assertEquals(0, scene.readFences(out));
            assertEquals(4.625f, scene.linecastDistance(0,3,-5,0,3,5,1<<19), .001f);
            scene.reset(0, 3, -2.75f, 0);
            scene.setPlayerMph(15);
            scene.step(input);
            scene.setPlayerMph(16);
            scene.step(input);
            assertEquals(0, scene.readFences(out));
            scene.reset(10, 3, -2.75f, 0);
            scene.step(input);
            scene.reset(0, 3, -2.75f, 0);
            scene.setPlayerMph(15.01f);
            scene.step(input);
            assertEquals(0, scene.state().impactCount);
            assertEquals(1, scene.readFences(out));
            assertEquals(count - 1, out[0], 0);
            assertEquals(3, out[2], .00001f);
            assertEquals(.70710677f, out[5], .00001f);
            assertEquals(1, out[8], 0);
            scene.reset(10, 3, -2.75f, 0);
            for (int i = 0; i < 10; ++i) scene.step(input);
            assertEquals(1, scene.readFences(out));
            float y = out[2];
            assertTrue(y < 2.96f);
            scene.reset(0, 3, -2.75f, 0);
            scene.step(input);
            assertEquals(1, scene.readFences(out));
            assertTrue(out[2] < y - .009f);
            scene.reset(10, 3, -2.75f, 0);
            scene.setPlayerMph(0);
            for (int i = 0; i < 639; ++i) scene.step(input);
            assertEquals(1, scene.readFences(out));
            assertEquals(1, out[8], 0);
            scene.step(input);
            for (int i = 0; i < 2; ++i) {
                assertEquals(1, scene.readFences(out));
                assertEquals(count - 1, out[0], 0);
                assertEquals(0, out[8], 0);
                scene.step(input);
            }
        }
    }

    @Test public void solidHitUsesBodyLayerForBothPlayerAndOpponent() {
        VehicleConfig model = model();
        DriveCommand input = new DriveCommand(model);
        for (int layer : new int[]{0, 10}) {
            try (VehiclePhysics scene = new VehiclePhysics(model)) {
                scene.setFlagTrigger(CAPSULE, layer);
                scene.addFences(BOX);
                float[] out = new float[9];
                scene.reset(0, 3, -2.25f, 0);
                scene.step(input);
                assertTrue(scene.state().impactCount > 0);
                assertEquals(19, scene.state().impactLayer[0]);
                assertEquals(layer == 10 ? 1 : 0, scene.readFences(out));
                if (layer == 0) {
                    scene.reset(10, 3, -2.25f, 0);
                    try (VehiclePhysics ai = scene.addVehicle(model, new DriveCommand(model))) {
                        ai.reset(0, 3, -2.25f, 0);
                        scene.step(input);
                        assertEquals(1, scene.readFences(out));
                        assertEquals(1, out[8], 0);
                    }
                }
            }
        }
    }

    @Test public void changingDriftZonesKeepsMovingAndExpiredFenceSlots() {
        VehicleConfig model = model();
        DriveCommand input = new DriveCommand(model);
        float[] rows = new float[28];
        System.arraycopy(BOX, 0, rows, 0, 14);
        System.arraycopy(BOX, 0, rows, 14, 14);
        rows[14] = 20;
        float[] out = new float[18];
        for (boolean roadFirst : new boolean[]{true, false}) {
            try (VehiclePhysics scene = new VehiclePhysics(model)) {
                scene.setFlagTrigger(CAPSULE, 10);
                if (roadFirst) scene.addFences(rows);
                try (VehiclePhysics.Flags flags = scene.addFlags(new float[][]{{0,0,0,0}})) {
                    if (!roadFirst) scene.addFences(rows);
                    scene.reset(0, 3, -2.5f, 0);
                    scene.setPlayerMph(16);
                    scene.step(input);
                    scene.reset(-10, 3, -2.5f, 0);
                    for (int i = 0; i < 10; ++i) scene.step(input);
                    assertTrue(flags.interpolate(1)[1] < -.04f);
                    assertEquals(1, scene.readFences(out));
                    assertEquals(0, out[0], 0);
                    assertTrue(out[2] < 2.96f);
                }
                float y = out[2];
                scene.step(input);
                assertEquals(1, scene.readFences(out));
                assertTrue(out[2] < y - .009f);
                // The second sensor entry occurs with no course attached.
                scene.reset(20, 3, -2.5f, 0);
                scene.step(input);
                assertEquals(2, scene.readFences(out));
                assertEquals(1, out[9], 0);
                scene.reset(-10, 3, -2.5f, 0);
                scene.setPlayerMph(0);
                scene.setFlagTrigger(CAPSULE.clone(), 10);
                try (VehiclePhysics.Flags next = scene.addFlags(new float[][]{{30, 0, 0, 90}})) {
                    for (int i = 0; i < 640; ++i) scene.step(input);
                    assertEquals(30, next.interpolate(1)[0], 0);
                    assertEquals(1, next.poses[7], 0);
                }
                assertEquals(2, scene.readFences(out));
                assertEquals(0, out[0], 0);
                assertEquals(0, out[8], 0);
                assertEquals(1, out[9], 0);
                assertEquals(0, out[17], 0);
            }
        }
    }
}
