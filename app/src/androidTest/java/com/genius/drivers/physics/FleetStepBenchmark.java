package com.genius.drivers.physics;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Opt in with -e fleetBenchmark 1. Measure the public step, including Java packet work.
 * Add -e fleetBatch 1 to time intervals of constant inputs together, amortizing clock overhead.
 * Source commands, reset, checksums, and disk I/O are all outside the timed interval. */
@RunWith(AndroidJUnit4.class)
public final class FleetStepBenchmark {
    private static final int TICKS = 512, WARMUP = 4, SAMPLES = 8;

    private static JsonValue read(Context context, String file) throws Exception {
        try (InputStream stream = context.getAssets().open("local/" + file + ".json")) {
            return new JsonReader().parse(stream);
        }
    }

    @Test public void driveFleets() throws Exception {
        assumeTrue("1".equals(InstrumentationRegistry.getArguments().getString("fleetBenchmark")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        VehicleConfig player = VehicleConfig.read(read(context, "garage").get(0));
        JsonValue models = read(context, "traffic/models").require("models");
        VehicleConfig[] traffic = new VehicleConfig[models.size];
        for (int i = 0; i < traffic.length; i++) traffic[i] = VehicleConfig.read(models.get(i));
        boolean batch = "1".equals(InstrumentationRegistry.getArguments().getString("fleetBatch"));
        try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                context.openFileOutput("fleet-step.csv", Context.MODE_PRIVATE), StandardCharsets.UTF_8))) {
            out.write("cars,block,tick,stepNs,stateHash,steps\n");
            for (int count : new int[]{1, 5, 17, 33}) run(out, count, player, traffic, batch);
        }
    }

    private static void run(BufferedWriter out, int count, VehicleConfig player,
                            VehicleConfig[] models, boolean batch) throws Exception {
        VehiclePhysics[] cars = new VehiclePhysics[count];
        DriveCommand[] commands = new DriveCommand[count];
        long[] durations = new long[TICKS], hashes = new long[TICKS];
        int[] boundaries = {170, 240, 290, 340, 400, TICKS};
        try (VehiclePhysics scene = new VehiclePhysics(player)) {
            cars[0] = scene;
            commands[0] = new DriveCommand(player);
            scene.addPlane(0);
            for (int i = 1; i < count; ++i) {
                VehicleConfig config = models[(i - 1) % models.length];
                commands[i] = new DriveCommand(config);
                cars[i] = scene.addVehicle(config, commands[i]);
            }
            for (int block = -WARMUP; block < SAMPLES; ++block) {
                for (int i = 0; i < count; i++) cars[i].reset(15 * (i - count / 2), 1, 0, 0);
                for (int tick = 0, phase = 0; tick < TICKS;) {
                    for (int i = 0; i < count; ++i) {
                        DriveCommand c = commands[i];
                        Arrays.fill(c.motorTorque, tick < 340 ? 265 + 3 * i : 0);
                        Arrays.fill(c.brakeTorque, tick >= 400 ? 540 : 0);
                        c.steerDegrees[0] = c.steerDegrees[1] = tick >= 170 && tick < 290 ? 2 : 0;
                    }
                    float wet = tick >= 240 ? .75f : 0;
                    int end = batch ? boundaries[phase++] : tick + 1;
                    long start = System.nanoTime();
                    do {
                        scene.step(commands[0], wet);
                    } while (++tick < end);
                    durations[tick - 1] = System.nanoTime() - start;
                    long hash = 1;
                    for (VehiclePhysics car : cars) hash = snapshot(hash, car.state());
                    hashes[tick - 1] = hash;
                }
                assertTrue("Player must move on the test surface", scene.state().z > 1);
                for (int begin = 0, phase = 0; begin < TICKS;) {
                    int end = batch ? boundaries[phase++] : begin + 1;
                    int tick = end - 1;
                    out.write(count + "," + block + "," + tick + "," + durations[tick] + ","
                            + hashes[tick] + "," + (end - begin) + "\n");
                    begin = end;
                }
            }
        }
    }

    // Compare the raw bits of every live field, including variable-length contact data.
    private static long add(long h, float v) {
        return 31 * h + Float.floatToRawIntBits(v);
    }

    private static long snapshot(long h, VehicleState s) {
        h = add(add(add(h, s.x), s.y), s.z);
        h = add(add(add(add(h, s.qx), s.qy), s.qz), s.qw);
        h = add(add(add(h, s.vx), s.vy), s.vz);
        h = add(add(add(h, s.wx), s.wy), s.wz);
        for (int w = 0; w < s.rpm.length; ++w) {
            h = add(add(add(h, s.rpm[w]), s.forwardSlip[w]), s.sidewaysSlip[w]);
            h = add(add(add(add(h, s.load[w]), s.jounce[w]), s.spinRadians[w]), s.localHitY[w]);
            h = 31 * h + s.hitLayer[w];
            h = 31 * h + (s.grounded[w] ? 1 : 0);
            h = add(add(add(h, s.hitX[w]), s.hitY[w]), s.hitZ[w]);
            h = add(add(add(h, s.normalX[w]), s.normalY[w]), s.normalZ[w]);
            h = add(add(add(h, s.forwardX[w]), s.forwardY[w]), s.forwardZ[w]);
            h = add(add(add(h, s.sidewaysX[w]), s.sidewaysY[w]), s.sidewaysZ[w]);
        }
        h = 31 * h + s.impactCount;
        h = 31 * h + (s.impactOverflow ? 1 : 0);
        for (int i = 0; i < s.impactCount; ++i) {
            h = 31 * h + s.impactLayer[i];
            h = add(add(h, s.impactImpulse[i]), s.impactSpeed[i]);
        }
        return h;
    }
}
