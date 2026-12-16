package com.genius.drivers.rendering;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.AndroidPreferences;
import com.badlogic.gdx.backends.android.DefaultAndroidFiles;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Native, headless road drives. Only map arrival and normal grid placement set the vehicle pose. */
@RunWith(AndroidJUnit4.class)
public final class SoloDriveTest {
    private enum Run { RESULT, SLIDE, ROAD }
    private final boolean extended = "true".equals(InstrumentationRegistry.getArguments().getString("allCourses"));
    private Files previous;

    @Before public void setup() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        previous = Gdx.files;
        Gdx.files = new DefaultAndroidFiles(context.getAssets(), new ContextWrapper(context), true);
        assumeTrue("Optional world pack absent", Gdx.files.internal("local/open/activities.json").exists());
    }

    @After public void restore() { Gdx.files = previous; }

    @Test public void timedLap() {
        exercise(50251, "MazdaMX5", Run.RESULT);
        if (extended) exercise(50191, "MazdaMX5", Run.RESULT);
    }

    @Test public void forestSlide() { exercise(50265, "S15", Run.SLIDE); }

    @Test public void forestDrift() {
        exercise(50265, "S15", Run.RESULT);
        if (extended) {
            PlayerProgress fresh = new PlayerProgress(null);
            ArrayList<Integer> failed = new ArrayList<>();
            int checked = 0;
            for (int i = 0; i < fresh.eventCount(); i++) {
                DriftEvent e = fresh.event(i);
                if (e.timed() || fresh.eventUnlocked(i)) continue;
                ++checked;
                try {
                    // Follow the pavement in free roam. No unlock, enrollment or reward.
                    exercise(e.sourceId(), "S15", Run.ROAD);
                } catch (AssertionError failure) {
                    failed.add(e.sourceId());
                    Log.e("SoloTest", "Road drive failed " + e.sourceId(), failure);
                }
            }
            assertEquals(37, checked);
            assertTrue("Incomplete road drives " + failed, failed.isEmpty());
        }
    }

    private static JsonValue asset(String name) {
        return new JsonReader().parse(Gdx.files.internal("local/" + name + ".json"));
    }

    private static JsonValue car(String id) {
        for (JsonValue row : asset("garage")) if (id.equals(row.getString("id"))) return row;
        throw new AssertionError("Missing starter " + id);
    }

    private static int index(PlayerProgress p, int id) {
        for (int i = 0; i < p.eventCount(); i++) if (p.event(i).sourceId() == id) return i;
        throw new AssertionError("Missing solo event " + id);
    }

    private static JsonValue corridor(DriftEvent event) {
        JsonValue route = new JsonValue(JsonValue.ValueType.array);
        for (int i = 0; i < event.waypointCount(); i++) {
            JsonValue point = new JsonValue(JsonValue.ValueType.array);
            point.addChild(new JsonValue(event.x(i)));
            point.addChild(new JsonValue(event.y(i)));
            point.addChild(new JsonValue(event.z(i)));
            route.addChild(point);
        }
        for (JsonValue row : asset("open/activities").require("events")) {
            if (row.getInt("sourceId") != event.sourceId()) continue;
            JsonValue data = new JsonValue(JsonValue.ValueType.object);
            data.addChild("route", route);
            data.addChild("maxSplineDist", new JsonValue(row.getFloat("maxSplineDist")));
            return data;
        }
        throw new AssertionError(event.name());
    }

    private static int barriers(VehiclePhysics scene, DriftEvent event) {
        JsonValue catalog = asset("open/barriers");
        for (JsonValue row : catalog.require("races")) {
            if (row.getInt("sourceId") != event.sourceId()) continue;
            float[] poses = CourseProps.read(row);
            int layer = catalog.getInt("layer");
            int handle = scene.addBarriers(CourseProps.box(catalog), poses, layer);
            float x = poses[0] + poses[3], z = poses[2] + poses[5];
            assertTrue(event.name(), Float.isFinite(scene.linecastDistance(
                    x, poses[1] + 14, z, x, poses[1] - 2, z, 1 << layer)));
            return handle;
        }
        assertTrue("Missing drift barriers for " + event.name(), event.timed());
        return 0;
    }

    private static void exercise(int id, String selected, Run run) {
        boolean enter = run != Run.ROAD;
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String key = "solo-drive-test-" + System.nanoTime();
        try {
            SharedPreferences temporary = context.getSharedPreferences(key, Context.MODE_PRIVATE);
            PlayerProgress p = new PlayerProgress(new AndroidPreferences(temporary));
            int i = index(p, id);
            DriftEvent event = p.event(i);
            assertEquals(enter, p.eventUnlocked(i));
            assertEquals(enter, p.selectEvent(i));
            assertTrue(p.owns(selected));
            int tickets = p.tickets(), gold = p.gold(), credits = p.credits(), xp = p.xp();
            JsonValue vehicle = car(selected);
            VehicleConfig config = VehicleConfig.read(vehicle);
            WorldStream stream = new WorldStream(null);
            try (VehiclePhysics scene = new VehiclePhysics(config)) {
                JsonValue trigger = asset("circuits/city/trigger");
                scene.setFlagTrigger(trigger.require("cars").require(selected).asFloatArray(),
                        trigger.require("bodyLayers").getInt(selected));
                int walls = 0;
                try {
                    stream.stageRace(corridor(event), scene);
                    // Select the live solo mask before any pavement is decoded. Drift keeps ramps.
                    stream.raceRoads(enter && event.timed());
                    while (stream.hasPendingRaceTiles()) stream.loadRaceTile();
                    float lift = 0;
                    for (int w = 0; w < config.count; w++)
                        lift = Math.max(lift, config.radius[w] - config.wheelY[w] + config.suspensionDistance[w]);
                    float[] pose = new float[4];
                    if (enter) {
                        assertTrue(event.mapSpawn(pose));
                        scene.reset(pose[0], pose[1] + lift, pose[2], pose[3]);
                        assertTrue(p.beginDrive(selected, scene.state()));
                        assertTrue(event.name(), event.start(scene.state()));
                        walls = barriers(scene, event);
                    } else {
                        assertFalse(event.mapSpawn(pose));
                        assertFalse(event.start(scene.state()));
                    }
                    event.spawn(pose);
                    scene.reset(pose[0], pose[1] + lift, pose[2], pose[3]);
                    assertTrue(p.beginDrive(selected, scene.state()));
                    assertEquals(enter, event.active());
                    drive(scene, config, vehicle, p, event, run);
                    if (run == Run.SLIDE) event.abort();
                } finally {
                    if (walls != 0) scene.removeRoad(walls);
                    stream.bind(null);
                }
            } finally {
                stream.dispose();
            }

            PlayerProgress reload = new PlayerProgress(new AndroidPreferences(temporary));
            DriftEvent saved = reload.event(index(reload, id));
            assertEquals(run == Run.RESULT ? 1 : 0, saved.playCount());
            assertEquals(run == Run.RESULT, event.finished());
            assertEquals(event.completed(), saved.completed());
            assertEquals(event.record(), saved.record(), 0);
            assertEquals(tickets - (run == Run.RESULT ? event.ticketCost() : 0), reload.tickets());
            assertEquals(gold, reload.gold());
            assertEquals(credits + event.creditsWon(), reload.credits());
            assertEquals(xp + event.xpWon(), reload.xp());
            if (run == Run.RESULT) {
                assertTrue(event.passedCheckpoint());
                assertEquals(event.timed() ? event.elapsed() : event.score(), saved.record(), .001f);
                assertTrue(event.xpWon() > 0);
            } else assertEquals(enter, reload.eventUnlocked(index(reload, id)));
        } finally {
            context.deleteSharedPreferences(key);
        }
    }

    /** A moving steering target from a local projection. This never writes race or physics state. */
    private static final class Pilot {
        final DriftEvent event;
        final float[] arc;
        int segment;
        float metres;

        Pilot(DriftEvent event) {
            this.event = event;
            segment = event.startIndex();
            arc = new float[event.finishIndex() + 1];
            for (int i = segment; i < event.finishIndex(); ++i)
                arc[i + 1] = arc[i] + (float)Math.hypot(event.x(i+1)-event.x(i), event.z(i+1)-event.z(i));
        }

        float error(VehicleState car) {
            float best = Float.POSITIVE_INFINITY;
            int limit = Math.min(segment + 3, event.finishIndex());
            for (int i = Math.max(event.startIndex(), segment - 1); i < limit; i++) {
                float dx = event.x(i+1)-event.x(i), dz = event.z(i+1)-event.z(i);
                float x = car.x-event.x(i), z = car.z-event.z(i);
                float length2 = dx*dx + dz*dz;
                if (length2 <= 0) continue;
                float t = Math.max(0, Math.min(1, (dx*x + dz*z)/length2));
                x -= t*dx;
                z -= t*dz;
                float distance = x*x + z*z;
                if (distance >= best) continue;
                best = distance;
                metres = arc[i] + t*(arc[i+1]-arc[i]);
                segment = i;
            }
            float target = metres + 12;
            int i = segment;
            while (i + 1 < event.finishIndex() && (target > arc[i+1] || arc[i+1] <= arc[i])) ++i;
            // Extrapolate the last heading to carry the car fully through the finish volume.
            float t = (target - arc[i]) / (arc[i+1] - arc[i]);
            float dx = event.x(i) + t*(event.x(i+1)-event.x(i)) - car.x;
            float dz = event.z(i) + t*(event.z(i+1)-event.z(i)) - car.z;
            float fx = 2*(car.qx*car.qz + car.qw*car.qy);
            float fz = 1-2*(car.qx*car.qx + car.qy*car.qy);
            return (float)Math.atan2(dx*fz - dz*fx, dx*fx + dz*fz);
        }
    }

    private static void drive(VehiclePhysics scene, VehicleConfig config, JsonValue vehicle,
                              PlayerProgress p, DriftEvent event, Run run) {
        boolean enter = run != Run.ROAD;
        Pilot pilot = new Pilot(event);
        VehicleState state = scene.state();
        SuperDriftController driver = new SuperDriftController(HandlingConfig.read(vehicle), config);
        DriveCommand command = new DriveCommand(config);
        driver.setEvent(enter && event.timed(), enter && !event.timed());
        float dirt = asset("surfaces").require("rows").get(1).getFloat("grip");
        float length = pilot.arc[event.finishIndex()];
        float lastMove = 0, maxMph = 0, closest = Float.POSITIVE_INFINITY;
        int lastTick = 0, ticks = 0, grounded = 0, slideTicks = 0;
        float points = 0;
        // A controlled steering and handbrake pulse on the straight approach to the first right bend.
        int pulse = -1;
        for (; ticks < 2000 + 16*length && !event.finished(); ticks++) {
            float error = pilot.error(state);
            float steer = Math.max(-1, Math.min(1, error*1.9f));
            float limit = Math.max(14, (event.timed() ? 42 : 33) - 25*Math.abs(error));
            float mph = driver.mph();
            if (run == Run.SLIDE && pulse < 0 && pilot.metres >= 240) pulse = ticks;
            int elapsed = ticks - pulse;
            if (pulse >= 0 && elapsed < 150) {
                driver.setInput(.65f, 1, 0, elapsed >= 30 && elapsed < 95 ? 1 : 0);
            } else driver.setInput(steer, mph < limit ? 1 : 0, mph > limit + 3 ? .5f : 0, 0);
            for (int w = 0; w < config.count; w++) {
                boolean terrain = state.grounded[w] && state.hitLayer[w] == 9;
                driver.setSurface(w, terrain ? dirt : 1, terrain, state.grounded[w] && !terrain, false);
            }
            driver.step(state, command);
            scene.setPlayerMph(driver.mph());
            scene.step(command);
            p.step(state, driver);
            if (driver.drifting()) ++slideTicks;
            points += driver.driftIncrement();
            if (ticks % 2 == 1) {
                driver.update(.02f);
                p.update(.02f);
            }
            if (driver.groundedWheels() > 0) grounded++;
            assertTrue(event.name(), Float.isFinite(state.x + state.y + state.z + driver.mph()));
            maxMph = Math.max(maxMph, driver.mph());
            float dx = state.x-event.finishX(), dy = state.y-event.finishY(), dz = state.z-event.finishZ();
            closest = Math.min(closest, (float)Math.sqrt(dx*dx + dy*dy + dz*dz));
            if (!enter && closest < 3) break;
            if (pulse >= 0 && (elapsed > 200 || slideTicks >= 20 && points > 0)) break;
            if (pilot.metres > lastMove + 10) { lastMove = pilot.metres; lastTick = ticks; }
            if (ticks - lastTick > 1800 || event.needsRecovery()) break;
        }
        int fallen = scene.readFences(new float[9 * 8192]);
        String report = event.sourceId() + " " + event.name() + " run=" + run + " ticks=" + ticks
                + " peakMph=" + maxMph + " metres=" + pilot.metres + "/" + length + " closest=" + closest
                + " at=" + state.x + "," + state.y + "," + state.z + " fallen=" + fallen
                + " waypoint=" + event.currentWaypoint() + " checkpoint=" + event.passedCheckpoint()
                + " recovery=" + event.needsRecovery() + " finished=" + event.finished()
                + " time=" + event.elapsed() + " slideTicks=" + slideTicks
                + " score=" + event.score() + " credits=" + event.creditsWon()
                + " xp=" + event.xpWon() + " tickets=" + p.tickets();
        Log.i("SoloTest", report);
        if (run == Run.SLIDE) {
            assertTrue(report, event.active() && !event.needsRecovery() && slideTicks > 0 && points > 0);
            assertEquals(report, points, event.score(), .001f);
            return;
        }
        assertTrue(report, grounded > 100 && maxMph > 10 && pilot.metres > length * .9f);
        if (enter) assertTrue(report, event.finished() && !event.needsRecovery());
        else {
            int third = event.waypointCount()/3;
            if (event.sourceId() == 50227 || event.sourceId() == 50267)
                assertTrue(report, event.startIndex() >= 2*third || event.finishIndex() <= third);
            assertTrue(report, closest < 3 && !event.active() && !event.finished());
        }
    }
}
