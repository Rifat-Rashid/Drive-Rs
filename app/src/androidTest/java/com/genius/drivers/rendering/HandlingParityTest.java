package com.genius.drivers.rendering;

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
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Controller and PhysX replays. Uses simulation time and never opens a player profile. */
@RunWith(AndroidJUnit4.class)
public final class HandlingParityTest {
    private static final float DT = VehiclePhysics.STEP;
    private static final int SETTLE = 265;

    private static JsonValue json(AssetManager assets, String path) throws IOException {
        try (InputStream in = assets.open("local/" + path + ".json")) {
            return new JsonReader().parse(in);
        }
    }

    private static float[] cell(AssetManager assets, String path) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = new GZIPInputStream(assets.open("local/chunks/" + path + ".drz"))) {
            byte[] block = new byte[8192];
            for (int n; (n = in.read(block)) != -1;) bytes.write(block, 0, n);
        }
        ByteBuffer data = MeshPacking.terrain(ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN));
        assertEquals(0x43535244, data.getInt());
        int triangles = data.getInt();
        assertEquals(36L * triangles, data.remaining());
        float[] xyz = new float[9 * triangles];
        data.asFloatBuffer().get(xyz);
        return xyz;
    }

    @Test public void replayPedalsAndSteeringAtOneHundredHz() throws IOException {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AssetManager assets = context.getAssets();
        assumeTrue("Optional driving pack absent", Arrays.asList(assets.list("")).contains("local"));
        assertEquals(.01f, DT, 0);
        JsonValue starter = json(assets, "garage").get(0);
        float[] spawn = json(assets, "geometry/roundabout").asFloatArray();
        String cell = (int)Math.floor(spawn[0] / 500) + "_" + (int)Math.floor(spawn[2] / 500);
        float dirtGrip = json(assets, "surfaces").require("rows").get(1).getFloat("grip");
        try (BufferedWriter csv = new BufferedWriter(new OutputStreamWriter(
                context.openFileOutput("handling-parity.csv", Context.MODE_PRIVATE), StandardCharsets.UTF_8));
             VehiclePhysics.Road ground = VehiclePhysics.cookRoad(cell(assets, cell + ".ter"));
             VehiclePhysics.Road pavement = VehiclePhysics.cookRoad(cell(assets, cell + ".col"))) {
            csv.write("run,tick,steer,gas,brake,hand,x_m,y_m,z_m,vx_mps,vy_mps,vz_mps,"
                    + "gear,shifting,hud_mph,rpm,yaw_deg,slip_deg,forward_accel_mps2,right_accel_mps2,"
                    + "gauge,drifting,rr_motor_nm,rr_brake_nm,fl_steer_deg,"
                    + "fr_m,fl_m,rr_m,rl_m,fr_layer,fl_layer,rr_layer,rl_layer\n");
            // Hold gas 3.50 s. Vary only the release interval and the service-brake duration.
            for (String name : new String[]{"request", "repeat", "delivered", "race", "turn", "drift"}) {
                boolean flat = name.equals("turn") || name.equals("drift");
                VehicleConfig body = VehicleConfig.read(starter);
                assertEquals(4, body.count);
                try (VehiclePhysics scene = new VehiclePhysics(body)) {
                    if (flat) scene.addPlane(0);
                    else {
                        scene.addRoad(ground, 9);
                        scene.addRoad(pavement, 15);
                    }
                    float clearance = 0;
                    for (int i = 0; i < body.count; i++)
                        clearance = Math.max(clearance, body.radius[i] - body.wheelY[i] + body.suspensionDistance[i]);
                    float[] pose = flat ? new float[4] : spawn;
                    scene.reset(pose[0], pose[1] + clearance, pose[2], pose[3]);
                    drive(name, scene, new DriveCommand(body),
                            new SuperDriftController(HandlingConfig.read(starter), body), dirtGrip, csv);
                }
            }
        }
    }

    private static void drive(String name, VehiclePhysics scene, DriveCommand input, SuperDriftController driver,
                              float terrainGrip, BufferedWriter csv) throws IOException {
        boolean turn = name.equals("turn"), drift = name.equals("drift");
        boolean straight = !turn && !drift;
        int settle = straight ? SETTLE : 100;
        int brakeStart = straight ? (name.equals("delivered") ? 430 : 413) : 800;
        int brakeEnd = straight ? (name.equals("delivered") ? 634 : 618) : 1250;
        driver.setEvent(name.equals("race"), false);
        VehicleState s = scene.state();
        StringBuilder row = new StringBuilder(320);
        boolean powered = false, serviceBrake = false, reversed = false, parked = false;
        int driftTicks = 0, highGear = 0;
        float peak = 0;
        for (int tick = -settle; tick < 1450; ++tick) {
            float gas = tick >= 0 && tick < (straight ? 350 : 800) ? 1 : 0;
            float brake = tick >= brakeStart && tick < brakeEnd ? 1 : 0;
            float hand = drift && tick >= 540 && tick < 605 ? 1 : 0;
            float steer = turn && tick >= 220 && tick < 620 ? .55f
                    : drift && tick >= 510 && tick < 660 ? .65f : 0;
            driver.setInput(steer, gas, brake, hand);
            for (int i = 0; i < 4; i++) {
                boolean dirt = s.grounded[i] && s.hitLayer[i] == 9;
                driver.setSurface(i, dirt ? terrainGrip : 1f, dirt, s.grounded[i] && !dirt, false);
            }
            float vx = s.vx, vz = s.vz;
            driver.step(s, input);
            scene.step(input);
            driver.update(DT);
            if (tick < 0) continue;
            double yaw = Math.atan2(2 * (s.qx * s.qz + s.qw * s.qy),
                    1 - 2 * (s.qx * s.qx + s.qy * s.qy));
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            double forward = sin * s.vx + cos * s.vz, right = cos * s.vx - sin * s.vz;
            double slip = Math.atan2(right, Math.abs(forward));
            double ax = (s.vx - vx) / DT, az = (s.vz - vz) / DT;
            assertTrue(Double.isFinite(yaw + slip + ax + az + s.x + s.y + s.z + driver.rpm()));
            powered |= input.motorTorque[2] > 1 && s.grounded[2];
            serviceBrake |= brake > 0 && driver.gear() > 0 && input.brakeTorque[0] > 1;
            reversed |= driver.gear() == -1;
            parked |= reversed && driver.gear() == 0;
            if (driver.drifting()) ++driftTicks;
            highGear = Math.max(highGear, driver.gear());
            peak = Math.max(peak, driver.mph());
            // At tick t the HUD and wheel commands use the pre-step state. Pose and contacts are at t+1.
            row.setLength(0);
            row.append(name).append(',').append(tick).append(',').append(steer).append(',').append(gas)
                    .append(',').append(brake).append(',').append(hand)
                    .append(',').append(s.x).append(',').append(s.y).append(',').append(s.z)
                    .append(',').append(s.vx).append(',').append(s.vy).append(',').append(s.vz)
                    .append(',').append(driver.gear()).append(',').append(driver.shifting())
                    .append(',').append(driver.mph()).append(',').append(driver.rpm())
                    .append(',').append(Math.toDegrees(yaw)).append(',').append(Math.toDegrees(slip))
                    .append(',').append(ax * sin + az * cos).append(',').append(ax * cos - az * sin)
                    .append(',').append(driver.driftGauge()).append(',').append(driver.drifting())
                    .append(',').append(input.motorTorque[2]).append(',').append(input.brakeTorque[2])
                    .append(',').append(input.steerDegrees[1]);
            for (float jounce : s.jounce) row.append(',').append(jounce);
            for (int layer : s.hitLayer) row.append(',').append(layer);
            csv.write(row.toString());
            csv.newLine();
        }
        Log.i("Handling", name + " peak MPH " + peak + " high gear " + highGear + " drift ticks " + driftTicks);
        assertTrue(name, powered && highGear >= 1);
        if (straight) assertTrue(name, serviceBrake && reversed && parked);
        if (drift) assertTrue("No drift during handbrake trial", driftTicks > 0);
    }
}
