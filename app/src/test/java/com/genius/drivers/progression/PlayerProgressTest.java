package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public final class PlayerProgressTest {
    private static final JsonValue RULES = new JsonReader().parse(
            "{schemaVersion:1,credits:5000,gold:10,tickets:15,thresholds:[423,872,1347,1851],"
            + "gauges:{car:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4}},"
            + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1}");

    @Test public void levelAdvancesOnlyAfterCrossingTheNextThreshold() {
        int[] thresholds = RULES.require("thresholds").asIntArray();
        assertEquals(1, PlayerProgress.levelFor(0, thresholds));
        assertEquals(1, PlayerProgress.levelFor(872, thresholds));
        assertEquals(2, PlayerProgress.levelFor(873, thresholds));
        assertEquals(3, PlayerProgress.levelFor(1851, thresholds));
        assertEquals(4, PlayerProgress.levelFor(1852, thresholds));
    }

    @Test public void mileageUsesWorldDistanceAndExcludesSpawns() {
        VehicleState state = new VehicleState(4);
        PlayerProgress p = new PlayerProgress(null, RULES);
        state.x = 2000;
        p.beginDrive("car", state);
        state.y = 300;
        state.z = 400;
        p.travel(state);
        assertEquals(.3106856f, p.totalMiles(), 1e-6f);
        assertEquals(1 - p.totalMiles()/4, p.gaugeFraction(), 1e-6f);
        state.x = -5000;
        p.beginDrive("car", state);
        assertEquals(0, p.driveMiles(), 0);
        assertEquals(.3106856f, p.totalMiles(), 1e-6f);
        state.z += 8000;
        p.travel(state);
        assertEquals(0, p.gaugeFraction(), 0);
        assertFalse(p.lowFuel());
    }

    @Test public void freeRoamDriftsRecordScoresWithoutGrantingCashOrXp() {
        PlayerProgress p = new PlayerProgress(null, RULES);
        p.finishDrift(2400, 30);
        assertNull(p.notification());
        p.finishDrift(500, 31);
        assertNull(p.notification());
        p.finishDrift(1000, 31);
        assertEquals("GREAT DRIFT!", p.notification());
        p.finishDrift(2000, 31);
        assertEquals("SUPER DRIFT!", p.notification());
        p.finishDrift(2001, 31);
        assertTrue(p.notification().startsWith("AMAZING DRIFT!"));
        p.update(1f);
        assertNull(p.notification());
        assertEquals(2400, p.bestDrift(), 0);
        assertEquals(0, p.xp());
        assertEquals(5000, p.credits());
    }

    @Test public void noAutomaticOrDuplicateSpending() {
        PlayerProgress p = new PlayerProgress(null, RULES);
        for (int i = 0; i < 5; i++) {
            assertFalse(p.refuelWithCredits());
            p.update(358.5f);
            assertFalse(p.lowFuel());
            p.update(.5f);
            assertTrue(p.lowFuel());
            assertEquals(5000 - 1000*i, p.credits());
            assertTrue(p.refuelWithCredits());
            assertEquals(360, p.fuelSeconds(), 0);
            assertEquals(4000 - 1000*i, p.credits());
        }
        p.update(400);
        assertFalse(p.refuelWithCredits());
        assertEquals(0, p.credits());
        assertTrue(p.lowFuel());
        p.beginDrive("car", new VehicleState(4));
        assertTrue(p.lowFuel());
    }

    static Preferences memory() {
        Map<String,Object> saved = new HashMap<>();
        return (Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[] {Preferences.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    if ("contains".equals(name)) return saved.containsKey(args[0]);
                    if (name.startsWith("get")) return saved.getOrDefault(args[0], args[1]);
                    if (name.startsWith("put")) saved.put((String) args[0], args[1]);
                    return proxy;
                });
    }

    @Test public void creditChargeRejectsInvalidPricesAndOverdrafts() {
        Preferences preferences = memory();
        PlayerProgress p = new PlayerProgress(preferences, RULES);
        assertFalse(p.spendCredits(0));
        assertFalse(p.spendCredits(-500));
        assertFalse(p.spendCredits(5001));
        assertEquals(5000, p.credits());
        assertTrue(p.spendCredits(500));
        assertEquals(4500, new PlayerProgress(preferences, RULES).credits());
        assertTrue(p.spendCredits(4500));
        assertFalse(p.spendCredits(1));
        assertEquals(0, new PlayerProgress(preferences, RULES).credits());
    }

    @Test public void paidBalanceAndPersonalRecordsSurviveReload() {
        Preferences preferences = memory();
        PlayerProgress p = new PlayerProgress(preferences, RULES);
        VehicleState state = new VehicleState(4);
        p.beginDrive("car", state);
        state.x = 1000;
        p.travel(state);
        p.finishDrift(1200, 32);
        p.update(360);
        assertTrue(p.refuelWithCredits());
        PlayerProgress restored = new PlayerProgress(preferences, RULES);
        assertEquals(4000, restored.credits());
        assertEquals(1200, restored.bestDrift(), 0);
        assertEquals(.6213712f, restored.totalMiles(), 1e-6f);
    }
}
