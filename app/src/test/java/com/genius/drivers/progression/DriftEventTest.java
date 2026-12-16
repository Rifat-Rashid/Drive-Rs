package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public final class DriftEventTest {
    // A straight synthetic route with a lowered, rotated finish box and a mid-course gate.
    private static final JsonValue RULES = new JsonReader().parse(
            "{schemaVersion:1,credits:5000,gold:10,tickets:15,thresholds:[423,872,1347,1851],"
            + "gauges:{a:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4,driftCar:true},"
            + "b:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4,driftCar:false}},"
            + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1,driftEvents:[{name:TEST,"
            + "route:[[0,0,0],[20,0,0],[40,0,0],[60,0,0],[80,0,0],[100,0,0],[120,0,0],"
            + "[140,0,0],[160,0,0],[180,0,0],[200,0,0],[220,0,0]],startPoint:1,finPoint:10,"
            + "goalCenter:[0,8,1.5],goalSize:[36,16,6],totalMetres:180,loadRange:256,buttonRange:39.5,"
            + "maxSplineDist:40,raceTeleportOffset:3,raceTeleportOffsetY:2,driftFlagSpacing:50,"
            + "driftFlagOffset:18,xp:200,points:[10000,5000,2500],reward:[1500,1000,750]}]}");

    private final VehicleState car = new VehicleState(4);
    private final float[] spawn = new float[4];
    private final Preferences preferences = PlayerProgressTest.memory();
    private final PlayerProgress player = new PlayerProgress(preferences, RULES);
    private final DriftEvent event = player.event();

    private void start() {
        car.x = 20;
        player.beginDrive("a", car);
        assertTrue(event.start(car));
        assertFalse(event.start(car));
        assertFalse(event.mapSpawn(spawn));
        event.spawn(spawn);
        assertArrayEquals(new float[] {21,0,-2,90}, spawn, 1e-5f);
        car.x = spawn[0];
        player.beginDrive("a", car);
        assertTrue(event.active());
    }

    private void drive(float score) {
        for (int i = 2; i <= event.finishIndex(); ++i) {
            car.x = event.x(i);
            event.step(car, i == 5 ? score : 0, .01f);
            assertEquals(i > 4, event.passedCheckpoint());
        }
    }

    @Test public void fastTravelLeavesStartGatesAndBalancesInPlace() {
        player.beginDrive("b", car);
        assertTrue(event.mapSpawn(spawn));
        assertEquals(-3, spawn[0], .02f);
        assertEquals(90, spawn[3], 0);
        car.x = spawn[0];
        assertTrue(event.nearby(car));
        assertFalse(event.start(car));
        player.beginDrive("a", car);
        car.vx = 20;
        assertFalse(event.start(car));
        car.vx = 0;
        car.x = 59.5f;
        assertFalse(event.start(car));
        car.x = 59.49f;
        assertTrue(event.start(car));
        event.abort();
        assertEquals(0, event.playCount());
        assertEquals(5000, player.credits());
        assertEquals(15, player.tickets());
        assertTrue(event.mapAvailable());
    }

    @Test public void noTicketsOrNoFuelCannotStart() {
        preferences.putInteger("tickets", 0);
        PlayerProgress empty = new PlayerProgress(preferences, RULES);
        empty.beginDrive("a", car);
        assertFalse(empty.event().start(car));
        player.beginDrive("a", car);
        player.update(360);
        assertFalse(event.start(car));
        assertFalse(event.mapSpawn(spawn));
    }

    @Test public void finishRequiresBothCheckpointAndGoalVolume() {
        start();
        car.x = 200;
        event.step(car, 500, .01f);
        assertFalse(event.finished());
        assertEquals(0, event.creditsWon());
        assertEquals(5000, player.credits());
        event.abort();
        start();
        car.x = 120;
        event.step(car, 500, .01f);
        assertTrue(event.passedCheckpoint());
        car.x = 200;
        car.z = 19;
        event.step(car, 500, .01f);
        assertFalse(event.finished());
        car.z = 0;
        event.step(car, 500, .01f);
        assertTrue(event.finished());
    }

    @Test public void departureAndReverseRequireRecoveryBeforeScoringAgain() {
        start();
        car.z = 45;
        event.step(car, 50, 1);
        assertFalse(event.needsRecovery());
        event.step(car, 20, .01f);
        assertTrue(event.needsRecovery());
        event.step(car, 1000, .01f);
        assertEquals(70, event.score(), 0);
        assertTrue(event.recover(spawn));
        assertFalse(event.recover(spawn));
        assertEquals(20, spawn[0], 0);
        car.z = 0;
        car.x = 0;
        event.step(car, 0, 1.01f);
        assertTrue(event.needsRecovery());
        assertTrue(event.recover(spawn));
        car.y = -25;
        event.step(car, 0, .01f);
        assertTrue(event.needsRecovery());
        player.beginDrive("b", car);
        assertFalse(event.active());
        assertEquals(15, player.tickets());
    }

    @Test public void finishPersistsOneRewardAndStartsCooldown() {
        preferences.putInteger("xp", 800);
        PlayerProgress profile = new PlayerProgress(preferences, RULES);
        profile.beginDrive("a", car);
        DriftEvent e = profile.event();
        assertTrue(e.start(car));
        car.x = 100;
        e.step(car, 10000, .01f);
        car.x = 200;
        e.step(car, 0, .01f);
        assertTrue(e.finished());
        assertFalse(e.active());
        e.step(car, 10000, .01f);
        assertEquals(6500, profile.credits());
        assertEquals(1000, profile.xp());
        assertEquals(2, profile.level());
        assertEquals(14, profile.tickets());
        assertEquals(1, e.playCount());
        e.dismiss();
        assertFalse(e.mapAvailable());
        PlayerProgress restored = new PlayerProgress(preferences, RULES);
        assertEquals(14, restored.tickets());
        assertEquals(6500, restored.credits());
        assertEquals(1000, restored.xp());
        assertEquals(10000, restored.event().record(), 0);
        assertEquals(1, restored.event().playCount());
        assertTrue(restored.event().cooldownSeconds() > 0);
        assertFalse(restored.event().mapSpawn(spawn));
    }

    @Test public void rewardTiersUseInclusiveThresholds() {
        int[][] tiers = {{2499,500,20}, {2500,750,100}, {5000,1000,150}, {10000,1500,200}};
        for (int[] tier : tiers) {
            DriftEventTest run = new DriftEventTest();
            run.start();
            run.drive(tier[0]);
            assertEquals(tier[1], run.event.creditsWon());
            assertEquals(tier[2], run.event.xpWon());
        }
    }

    @Test public void refuelPromptWaitsForFinishDismissal() {
        start();
        player.update(361);
        assertEquals(0, player.fuelSeconds(), 0);
        assertFalse(player.lowFuel());
        assertFalse(player.refuelWithCredits());
        drive(0);
        assertTrue(event.finished());
        assertFalse(player.lowFuel());
        event.dismiss();
        assertTrue(player.lowFuel());
        assertTrue(player.refuelWithCredits());
        assertEquals(4500, player.credits());
    }

    private void driveOnce(PlayerProgress profile) {
        car.x = 20;
        profile.beginDrive("a", car);
        DriftEvent e = profile.event();
        assertTrue(e.start(car));
        car.x = 100;
        e.step(car, 2500, .01f);
        car.x = 200;
        e.step(car, 0, .01f);
        assertTrue(e.finished());
        e.dismiss();
    }

    @Test public void dailyTicketsResetOnceAcrossRestartAndElapsedDays() {
        Preferences save = PlayerProgressTest.memory();
        AtomicLong utc = new AtomicLong(1_800_000_000_000L);
        PlayerProgress profile = new PlayerProgress(save, RULES, true, utc::get);
        driveOnce(profile);
        assertEquals(14, profile.tickets());
        utc.addAndGet(23L * 3600_000);
        PlayerProgress sameDay = new PlayerProgress(save, RULES, true, utc::get);
        assertEquals(14, sameDay.tickets());
        utc.addAndGet(3600_000L);
        PlayerProgress nextDay = new PlayerProgress(save, RULES, true, utc::get);
        assertEquals(15, nextDay.tickets());
        assertEquals(5750, nextDay.credits());
        assertEquals(100, nextDay.xp());
        assertEquals(10, nextDay.gold());
        driveOnce(nextDay);
        assertEquals(14, nextDay.tickets());
        utc.addAndGet(3L * 86_400_000);
        nextDay.update(.02f);
        assertEquals(15, nextDay.tickets());
        assertEquals(15, new PlayerProgress(save, RULES, true, utc::get).tickets());
    }

    @Test public void refreshDoesNotDuplicateAConsumedTicketAtTheSameTimeOrAfterClockRollback() {
        Preferences save = PlayerProgressTest.memory();
        AtomicLong utc = new AtomicLong(1_800_000_000_000L);
        PlayerProgress profile = new PlayerProgress(save, RULES, true, utc::get);
        utc.addAndGet(86_400_000L);
        profile.update(.01f);
        driveOnce(profile);
        assertEquals(14, profile.tickets());
        assertEquals(14, new PlayerProgress(save, RULES, true, utc::get).tickets());
        utc.addAndGet(-3600_000L);
        profile.update(.02f);
        assertEquals(14, profile.tickets());
    }

    @Test public void cooldownUsesSinglePrecisionUtcSeconds() {
        Preferences save = PlayerProgressTest.memory();
        AtomicLong utc = new AtomicLong(1_800_000_000_000L);
        PlayerProgress profile = new PlayerProgress(save, RULES, true, utc::get);
        driveOnce(profile);
        assertEquals(896, profile.event().cooldownSeconds(), 0);
        utc.addAndGet(832_000L);
        assertEquals(128, profile.event().cooldownSeconds(), 0);
        assertFalse(profile.event().mapAvailable());
        utc.addAndGet(1_000L);
        assertTrue(profile.event().mapAvailable());
        assertEquals(14, profile.tickets());
    }
}
