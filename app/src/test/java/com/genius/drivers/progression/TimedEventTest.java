package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public final class TimedEventTest {
    private static final String COURSE =
            "route:[[0,0,0],[20,0,0],[40,0,0],[60,0,0],[80,0,0],[100,0,0],[120,0,0],"
            + "[140,0,0],[160,0,0],[180,0,0],[200,0,0],[220,0,0]],startPoint:0,finPoint:11,"
            + "mapPosition:[0,0,-4],goalCenter:[0,8,1.5],goalSize:[36,16,6],totalMetres:220,"
            + "loadRange:256,buttonRange:39.9,maxSplineDist:40,raceTeleportOffset:3,"
            + "raceTeleportOffsetY:2,checkpointSpacing:128,checkpointOffset:9,"
            + "xp:300,time:[60,90,120],reward:[300,225,150]";
    private static final JsonValue DATA = new JsonReader().parse(
            "{schemaVersion:1,credits:5000,gold:10,tickets:15,thresholds:[423,872,1347,1851],"
            + "gauges:{starter:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4,"
            + "driftCar:false}},fuelSeconds:360,refuelCost:1000,notificationSeconds:1,"
            + "timedEvents:[{name:A," + COURSE + "},{name:B," + COURSE + "}]}");

    private final VehicleState car = new VehicleState(4);
    private final float[] spawn = new float[4];
    private final Preferences save = PlayerProgressTest.memory();
    private final AtomicLong utc = new AtomicLong(1_800_000_000_000L);
    private final PlayerProgress player = new PlayerProgress(save, DATA, true, utc::get);

    private void start() {
        DriftEvent event = player.event();
        assertTrue(event.mapSpawn(spawn));
        assertEquals(-3, spawn[0], .02f);
        car.x = spawn[0];
        car.y = spawn[1];
        car.z = spawn[2];
        assertTrue(player.beginDrive("starter", car));
        assertTrue(event.start(car));
        event.spawn(spawn);
        assertArrayEquals(new float[]{1, 0, -2, 90}, spawn, 1e-5f);
        car.x = spawn[0];
        car.y = spawn[1];
        car.z = spawn[2];
        assertTrue(player.beginDrive("starter", car));
        assertTrue(event.active());
        assertEquals(1, event.lap());
        assertEquals(1, event.laps());
    }

    private void finish(float seconds) {
        start();
        DriftEvent event = player.event();
        for (int i = 1; i <= event.finishIndex(); ++i) {
            car.x = event.x(i);
            event.step(car, 5000, i == 1 ? seconds - 10 : 1);
            assertFalse(event.needsRecovery());
        }
        assertTrue(event.finished());
        assertTrue(event.passedCheckpoint());
        assertEquals(seconds, event.elapsed(), .0001f);
        assertEquals(0, event.score(), 0);
        assertEquals(1, event.lap());
    }

    @Test public void allClassesCanEnterWithoutTickets() {
        save.putInteger("tickets", 0);
        PlayerProgress noTickets = new PlayerProgress(save, DATA, true, utc::get);
        DriftEvent event = noTickets.event();
        assertTrue(event.timed());
        assertEquals(0, event.ticketCost());
        assertEquals(60, event.targetSeconds(0));
        assertEquals(90, event.targetSeconds(1));
        assertEquals(120, event.targetSeconds(2));
        assertFalse(event.start(car));
        assertTrue(noTickets.beginDrive("starter", car));
        car.z = 36;
        assertFalse(event.nearby(car));
        car.z = -4;
        assertTrue(event.nearby(car));
        assertTrue(event.start(car));
        car.x = 100;
        event.step(car, 0, 30);
        car.x = 220;
        event.step(car, 0, 30);
        assertTrue(event.finished());
        assertEquals(0, noTickets.tickets());
        assertEquals(5300, noTickets.credits());
        assertEquals(300, noTickets.xp());
    }

    @Test public void exactTimeBoundariesAndConsolationXp() {
        float[] times = {60, 60.01f, 90, 90.01f, 120, 120.01f, 121};
        int[] medals = {0, 1, 1, 2, 2, 3, 3};
        int[] rewards = {300, 225, 150, 0};
        for (int i = 0; i < times.length; ++i) {
            TimedEventTest run = new TimedEventTest();
            run.finish(times[i]);
            DriftEvent event = run.player.event();
            assertEquals(medals[i], event.medal());
            assertEquals(rewards[medals[i]], event.creditsWon());
            assertEquals(medals[i] == 3 ? 30 : rewards[medals[i]], event.xpWon());
            assertEquals(5000 + event.creditsWon(), run.player.credits());
            assertEquals(15, run.player.tickets());
            assertEquals(10, run.player.gold());
            event.step(run.car, 0, 1);
            assertEquals(1, event.playCount());
        }
    }

    @Test public void perCourseRecordsAndCooldownSurviveSelectionAndRestart() {
        assertEquals(2, player.eventCount());
        assertFalse(player.selectEvent(-1));
        assertFalse(player.selectEvent(2));
        assertEquals(600f, player.event().record(), 0);
        finish(90);
        assertFalse(player.selectEvent(1));
        player.event().dismiss();
        assertFalse(player.event().mapAvailable());
        assertTrue(player.selectEvent(1));
        assertEquals("B", player.event().name());
        finish(60);
        PlayerProgress restarted = new PlayerProgress(save, DATA, true, utc::get);
        assertEquals(90f, restarted.event(0).record(), 0);
        assertEquals(60f, restarted.event(1).record(), 0);
        assertFalse(restarted.event(0).mapAvailable());
        assertFalse(restarted.event(1).mapAvailable());
        player.event().dismiss();
        utc.addAndGet(1000_000);
        assertTrue(player.selectEvent(0));
        finish(120);
        assertEquals(90f, player.event().record(), 0);
        assertEquals(2, player.event().playCount());
        assertEquals(1, player.event(1).playCount());
    }

    @Test public void idleOrUnselectedCourseCannotGrantAnything() {
        assertTrue(player.beginDrive("starter", car));
        assertFalse(player.event(1).start(car));
        start();
        assertFalse(player.selectEvent(1));
        assertFalse(player.event(1).mapAvailable());
        car.x = 220;
        player.event().step(car, 0, 1);
        assertFalse(player.event().finished());
        player.event().abort();
        assertEquals(0, player.event().playCount());
        assertEquals(0, player.event().lap());
        assertEquals(5000, player.credits());
        assertEquals(0, player.xp());
    }

    @Test public void wrongWayWarningResolvesOrRequestsRecovery() {
        start();
        DriftEvent event = player.event();
        event.step(car, 0, 5);
        car.vx = -10;
        event.step(car, 0, 1);
        assertEquals(0, event.recoverySeconds(), 0);
        event.step(car, 0, .01f);
        assertEquals(3, event.recoverySeconds(), 0);
        car.vx = 10;
        event.step(car, 0, .01f);
        assertEquals(0, event.recoverySeconds(), 0);
        car.z = 50;
        event.step(car, 0, 1.01f);
        assertFalse(event.needsRecovery());
        event.step(car, 0, 3);
        assertTrue(event.needsRecovery());
        assertTrue(event.recover(spawn));
        assertFalse(event.needsRecovery());
        assertTrue(event.active());
        assertTrue(event.elapsed() > 10);
    }
}
