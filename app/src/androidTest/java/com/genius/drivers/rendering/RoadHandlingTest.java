package com.genius.drivers.rendering;

import android.content.Context;
import android.content.res.AssetManager;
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
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in, isolated 100 Hz replays. Uses the installed driving pack, no activity or player profile.
 * Supply files/road-fixtures.csv with the header in PLAN. Angles are degrees, XYZ are world metres,
 * intervals are zero-based ticks with exclusive ends. Cells are pipe-separated x_z names.
 * Output includes all four suspension samples after each solve. Times exclude CSV and cooking.
 */
@RunWith(AndroidJUnit4.class)
public final class RoadHandlingTest {
    private static final String PLAN = "run,vehicle,x,y,z,yaw,ticks,gasEnd,brakeStart,brakeEnd,"
            + "turnStart,turnEnd,steer,clock,advanceClock,cells";
    private static final float DT = VehiclePhysics.STEP;
    private final Map<String,RoadObjects.Mask> masks = new HashMap<>();
    private final Map<String,JsonValue> vehicles = new HashMap<>();
    private final Set<String> roads = new HashSet<>();
    private AssetManager assets;
    private float terrainGrip;

    private JsonValue json(String name) throws IOException {
        try (InputStream in = assets.open("local/" + name + ".json")) {
            return new JsonReader().parse(in);
        }
    }

    private byte[] read(String name) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = assets.open("local/" + name)) {
            byte[] block = new byte[16384];
            for (int n; (n = in.read(block)) != -1;) bytes.write(block, 0, n);
        }
        return bytes.toByteArray();
    }

    private float[] collision(String name) throws IOException {
        byte[] raw = PackedCell.inflate(read("chunks/" + name + ".drz"));
        ByteBuffer data = MeshPacking.terrain(ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN));
        assertEquals(0x43535244, data.getInt());
        int count = data.getInt();
        assertEquals(36L * count, data.remaining());
        float[] faces = new float[9 * count];
        data.asFloatBuffer().get(faces);
        return faces;
    }

    private void loadPack() throws IOException {
        for (String list : new String[]{"garage", "dealer/cars"})
            for (JsonValue car : json(list)) vehicles.put(car.getString("id"), car);
        terrainGrip = json("surfaces").require("rows").get(1).getFloat("grip");
        for (JsonValue tile : json("chunks/index")) if (tile.getInt(2) != 0)
            roads.add(tile.getInt(0) + "_" + tile.getInt(1));
        ByteBuffer b = ByteBuffer.wrap(read("road27/masks.bin")).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1, b.getInt());
        for (int i = b.getInt(); i > 0; --i)
            masks.put(b.getInt() + "_" + b.getInt(), new RoadObjects.Mask(b));
        assertFalse(b.hasRemaining());
    }

    private void attach(VehiclePhysics scene, String cells) throws IOException {
        Set<String> seen = new HashSet<>();
        for (String name : cells.split("[|]")) {
            assertTrue(name, name.matches("-?[0-9]+_-?[0-9]+") && seen.add(name));
            scene.addRoad(collision(name + ".ter"), 9);
            if (!roads.contains(name)) continue;
            float[] triangles = collision(name + ".col");
            RoadObjects.Mask mask = masks.get(name);
            if (mask != null) triangles = mask.pavement(triangles, false);
            if (triangles != null) scene.addRoad(triangles, 15);
        }
    }

    @Test public void replayPackagedRoads() throws IOException {
        assumeTrue("Set roadHandling to 1", "1".equals(
                InstrumentationRegistry.getArguments().getString("roadHandling")));
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assets = app.getAssets();
        assertTrue("Driving pack required", Arrays.asList(assets.list("")).contains("local"));
        loadPack();
        Set<String> names = new HashSet<>();
        try (BufferedReader plan = new BufferedReader(new InputStreamReader(
                    app.openFileInput("road-fixtures.csv"), StandardCharsets.UTF_8));
             BufferedWriter csv = new BufferedWriter(new OutputStreamWriter(
                    app.openFileOutput("road-telemetry.csv", Context.MODE_PRIVATE), StandardCharsets.UTF_8))) {
            assertEquals(PLAN, plan.readLine());
            csv.write("run,tick,steer,gas,brake,wet,x,y,z,qx,qy,qz,qw,vx,vy,vz,wx,wy,wz,gear,rpm,impacts");
            for (int w = 0; w < 4; w++)
                for (String name : new String[]{"layer","jounce","load","slipX","slipY",
                        "hitX","hitY","hitZ","nx","ny","nz"}) csv.write("," + name + w);
            csv.write(",physicsNs,stepNs\n");
            for (String row; (row = plan.readLine()) != null;) {
                String[] p = row.split(",");
                assertEquals(row, 16, p.length);
                assertTrue(row, p[0].matches("[a-z0-9_]+") && names.add(p[0]));
                replay(p, csv);
                csv.flush();
            }
        }
        assertFalse(names.isEmpty());
    }

    private void replay(String[] p, BufferedWriter csv) throws IOException {
        String run = p[0];
        JsonValue car = vehicles.get(p[1]);
        assertNotNull(p[1], car);
        VehicleConfig body = VehicleConfig.read(car);
        assertEquals(4, body.count);
        DriveCommand command = new DriveCommand(body);
        SuperDriftController driver = new SuperDriftController(HandlingConfig.read(car), body);
        driver.setMode(SuperDriftController.Mode.SIMCADE);
        ActiveAero aero = ActiveAero.create(p[1]);
        float x = Float.parseFloat(p[2]), y = Float.parseFloat(p[3]), z = Float.parseFloat(p[4]);
        float yaw = Float.parseFloat(p[5]), steer = Float.parseFloat(p[12]);
        int ticks = Integer.parseInt(p[6]), gasEnd = Integer.parseInt(p[7]);
        int brakeStart = Integer.parseInt(p[8]), brakeEnd = Integer.parseInt(p[9]);
        int turnStart = Integer.parseInt(p[10]), turnEnd = Integer.parseInt(p[11]);
        WeatherCycle weather = new WeatherCycle();
        weather.seek(Double.parseDouble(p[13]));
        boolean advanceClock = Integer.parseInt(p[14]) == 1;
        try (VehiclePhysics scene = new VehiclePhysics(body)) {
            attach(scene, p[15]);
            float ground = scene.roadHeight(x, y + 2, z);
            assertEquals(run + " spawn on pavement", y, ground, .5f);
            float clearance = 0;
            for (int i = 0; i < 4; i++)
                clearance = Math.max(clearance, body.radius[i] - body.wheelY[i] + body.suspensionDistance[i]);
            scene.reset(x, ground + clearance, z, yaw);
            VehicleState s = scene.state();
            StringBuilder row = new StringBuilder(800);
            boolean moving = false;
            for (int tick = -200; tick < ticks; ++tick) {
                float turn = tick >= turnStart && tick < turnEnd ? steer : 0;
                int gas = tick >= 0 && tick < gasEnd ? 1 : 0;
                int brake = tick >= brakeStart && tick < brakeEnd ? 1 : 0;
                long start = System.nanoTime();
                driver.setInput(turn, gas, brake, 0);
                for (int i = 0; i < 4; i++) {
                    boolean dirt = s.hitLayer[i] == 9;
                    driver.setSurface(i, dirt ? terrainGrip : 1, dirt, s.grounded[i] && !dirt, false);
                }
                driver.step(s, command);
                if (aero != null) aero.step(command, s, driver.forwardSpeed(), driver.brake(), DT);
                scene.setPlayerMph(driver.mph());
                long nativeStart = System.nanoTime();
                scene.step(command, weather.wet);
                long end = System.nanoTime();
                driver.update(DT);
                if (tick < 0) continue;
                assertTrue(run, Float.isFinite(s.x + s.y + s.z + s.vx + s.vy + s.vz + driver.rpm()));
                moving |= s.vx*s.vx + s.vz*s.vz > 25;
                row.setLength(0);
                row.append(run).append(',').append(tick).append(',').append(turn).append(',').append(gas)
                        .append(',').append(brake).append(',').append(weather.wet)
                        .append(',').append(s.x).append(',').append(s.y).append(',').append(s.z)
                        .append(',').append(s.qx).append(',').append(s.qy).append(',').append(s.qz).append(',').append(s.qw)
                        .append(',').append(s.vx).append(',').append(s.vy).append(',').append(s.vz)
                        .append(',').append(s.wx).append(',').append(s.wy).append(',').append(s.wz)
                        .append(',').append(driver.gear()).append(',').append(driver.rpm()).append(',').append(s.impactCount);
                for (int i = 0; i < 4; i++) {
                    row.append(',').append(s.hitLayer[i]).append(',').append(s.jounce[i]).append(',').append(s.load[i])
                            .append(',').append(s.forwardSlip[i]).append(',').append(s.sidewaysSlip[i])
                            .append(',').append(s.hitX[i]).append(',').append(s.hitY[i]).append(',').append(s.hitZ[i])
                            .append(',').append(s.normalX[i]).append(',').append(s.normalY[i]).append(',').append(s.normalZ[i]);
                }
                row.append(',').append(end - nativeStart).append(',').append(end - start).append('\n');
                csv.write(row.toString());
                if (advanceClock) weather.advance(DT);
            }
            assertTrue(run + " failed to launch", moving);
        }
    }
}
