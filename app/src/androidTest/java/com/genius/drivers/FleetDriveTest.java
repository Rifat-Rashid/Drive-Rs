package com.genius.drivers;

import android.content.Context;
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
import com.genius.drivers.simulation.ActiveAero;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Stock, dry-plane regression checks. Runs without a profile, rendering or wall-clock timing. */
@RunWith(AndroidJUnit4.class)
public final class FleetDriveTest {
    private static final String TAG = "FleetDrive";
    private static final float DT = VehiclePhysics.STEP;
    private static final int STRAIGHT = 700;

    private static JsonValue read(AssetManager assets, String path) throws IOException {
        try (InputStream stream = assets.open("local/" + path + ".json")) {
            return new JsonReader().parse(stream);
        }
    }

    @Test public void everyCarAcceleratesSteersAndStops() throws IOException {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AssetManager assets = app.getAssets();
        assumeTrue("Optional driving pack absent", Arrays.asList(assets.list("")).contains("local"));
        JsonValue starters = read(assets, "garage");
        JsonValue dealer = read(assets, "dealer/cars");
        JsonValue roster = read(assets, "progression/rules").require("gauges");
        assertEquals(3, starters.size);
        assertEquals(30, dealer.size);
        assertEquals(33, roster.size);
        assertEquals(.01f, DT, 0f);
        assertEquals(DT, SuperDriftController.FIXED_SECONDS, 0f);

        Set<String> tested = new HashSet<>();
        StringBuilder errors = new StringBuilder();
        int activeAero = 0;
        float slowest = Float.POSITIVE_INFINITY, fastest = 0;
        try (BufferedWriter csv = new BufferedWriter(new OutputStreamWriter(
                app.openFileOutput("fleet-drive.csv", Context.MODE_PRIVATE), StandardCharsets.UTF_8))) {
            csv.write("id,wheels,mass_kg,active_aero,straight_m,speed_7s_mps,mean_accel_mps2,max_gear,"
                    + "peak_steer_deg,turn_yaw_deg,turn_right_m,brake_entry_mps,stop_s,stop_path_m,"
                    + "mean_decel_mps2,held_mps\n");
            for (JsonValue catalog : new JsonValue[]{starters, dealer}) for (JsonValue car : catalog) {
                String id = car.getString("id");
                assertTrue("Duplicate vehicle " + id, tested.add(id));
                assertEquals(id, roster.require(id).name);
                assertEquals(id, 1, car.getInt("schemaVersion"));
                try {
                    VehicleConfig body = VehicleConfig.read(car);
                    try (VehiclePhysics scene = new VehiclePhysics(body)) {
                        Trial trial = new Trial(car, body, scene);
                        String row = trial.drive(id);
                        csv.write(row);
                        csv.newLine();
                        csv.flush();
                        Log.i(TAG, row);
                        if (trial.aero != null) activeAero++;
                        slowest = Math.min(slowest, trial.straightSpeed);
                        fastest = Math.max(fastest, trial.straightSpeed);
                    }
                } catch (RuntimeException | AssertionError failure) {
                    Log.e(TAG, id, failure);
                    errors.append(id).append(" ").append(failure).append('\n');
                }
            }
        }
        if (errors.length() != 0) fail(errors.toString());
        assertEquals(roster.size, tested.size());
        assertEquals("Cars with active aerodynamics", 2, activeAero);
        assertTrue("Indistinguishable launches across fleet", fastest - slowest > 1);
    }

    private static final class Trial {
        final VehicleConfig body;
        final VehiclePhysics scene;
        final VehicleState state;
        final DriveCommand command;
        final SuperDriftController driver;
        final ActiveAero aero;
        float straightSpeed;
        int step;

        Trial(JsonValue car, VehicleConfig body, VehiclePhysics scene) {
            this.body = body;
            this.scene = scene;
            command = new DriveCommand(body);
            driver = new SuperDriftController(HandlingConfig.read(car), body);
            driver.setMode(SuperDriftController.Mode.SIMCADE);
            aero = ActiveAero.create(car.getString("id"));
            float clearance = 0;
            for (int i = 0; i < body.count; i++)
                clearance = Math.max(clearance, body.radius[i] - body.wheelY[i] + body.suspensionDistance[i]);
            scene.addPlane(0);
            scene.reset(0, clearance, 0, 0);
            state = scene.state();
        }

        void tick(float steer, float gas, float brake, float hand) {
            driver.setInput(steer, gas, brake, hand);
            for (int i = 0; i < body.count; i++)
                driver.setSurface(i, 1, false, state.grounded[i], false);
            driver.step(state, command);
            if (aero != null) aero.step(command, state, driver.forwardSpeed(), driver.brake(), DT);
            scene.step(command);
            driver.update(DT);
            step++;
            if (!Float.isFinite(state.x + state.y + state.z + state.vx + state.vy + state.vz
                    + state.qx + state.qy + state.qz + state.qw + state.wx + state.wy + state.wz + driver.rpm()))
                fail("Nonfinite chassis or engine at step " + step);
            if (1 - 2 * (state.qx * state.qx + state.qz * state.qz) <= 0)
                fail("Rollover at step " + step);
            for (int i = 0; i < body.count; i++) {
                if (!Float.isFinite(state.load[i] + state.jounce[i] + state.rpm[i]))
                    fail("Nonfinite wheel " + i + " at step " + step);
            }
        }

        double speed() { return Math.hypot(state.vx, state.vz); }

        // Heading of the chassis +Z axis projected onto the ground, positive to the right.
        double heading() {
            return Math.atan2(2 * (state.qx * state.qz + state.qw * state.qy),
                    1 - 2 * (state.qx * state.qx + state.qy * state.qy));
        }

        String drive(String id) {
            for (int t = 0; t < 200; t++) tick(0, 0, 0, 0);
            assertTrue("Did not settle at rest", speed() < .25);
            float startZ = state.z, startSpeed = state.vz;
            int maxGear = 0;
            boolean driveTorque = false;
            boolean[] loaded = new boolean[body.count];
            for (int t = 0; t < STRAIGHT; t++) {
                tick(0, 1, 0, 0);
                maxGear = Math.max(maxGear, driver.gear());
                for (int i = 0; i < body.count; i++) {
                    boolean contact = state.grounded[i] && state.load[i] > 0;
                    loaded[i] |= contact;
                    driveTorque |= contact && command.motorTorque[i] > 1;
                }
            }
            straightSpeed = state.vz;
            float straight = state.z - startZ;
            assertTrue("No driven wheel in forward gear", driveTorque && maxGear > 0);
            for (int i = 0; i < loaded.length; i++) assertTrue("Unloaded wheel " + i, loaded[i]);
            assertTrue("Failed launch at " + straightSpeed + " m/s", straightSpeed > 5 && straight > 5);

            double initial = heading();
            float x = state.x, z = state.z, peakSteer = 0;
            for (int t = 0; t < 120; t++) {
                tick(.1f, .25f, 0, 0);
                for (float angle : command.steerDegrees) peakSteer = Math.max(peakSteer, angle);
            }
            double yaw = Math.toDegrees(Math.IEEEremainder(heading() - initial, 2 * Math.PI));
            double right = (state.x - x) * Math.cos(initial) - (state.z - z) * Math.sin(initial);
            assertTrue("Right turn failed at " + yaw + " deg, " + right + " m",
                    peakSteer > 0 && yaw > 1 && right > .05);
            for (int t = 0; t < 80; t++) tick(0, .25f, 0, 0);

            // The brake pedal also selects reverse. Latch the handbrake at low speed and
            // measure to the first tick of a sustained half-second stop, including lateral motion.
            double entry = speed(), path = 0, stopPath = 0, stopSpeed = 0;
            assertTrue("Too slow to exercise the foot brake at " + entry + " m/s", entry > 5);
            boolean hold = false, serviceBrake = false;
            int still = 0, stopTick = 0;
            for (int t = 1; t <= 1200 && still < 50; t++) {
                x = state.x;
                z = state.z;
                hold |= speed() <= .7;
                tick(0, 0, hold ? 0 : 1, hold ? 1 : 0);
                if (!hold && driver.gear() > 0)
                    for (float torque : command.brakeTorque) serviceBrake |= torque > 1;
                path += Math.hypot(state.x - x, state.z - z);
                if (speed() < .25) {
                    if (still++ == 0) {
                        stopTick = t;
                        stopPath = path;
                        stopSpeed = speed();
                    }
                } else still = 0;
            }
            assertTrue("No service brake torque", serviceBrake);
            assertTrue("No sustained stop, final speed " + speed() + " m/s", still == 50 && stopPath > 0);
            double seconds = stopTick * DT;
            return String.format(Locale.US, "\"%s\",%d,%.2f,%b,%.3f,%.3f,%.3f,%d,%.3f,%.3f,"
                            + "%.3f,%.3f,%.2f,%.3f,%.3f,%.4f",
                    id.replace("\"", "\"\""), body.count, body.mass, aero != null, straight, straightSpeed,
                    (straightSpeed - startSpeed) / (STRAIGHT * DT), maxGear, peakSteer, yaw, right,
                    entry, seconds, stopPath, (entry - stopSpeed) / seconds, speed());
        }
    }
}
