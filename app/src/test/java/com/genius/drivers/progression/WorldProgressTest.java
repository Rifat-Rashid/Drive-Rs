package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

/** Small independent world catalog, including two different courses with the same race index. */
public final class WorldProgressTest {
    private static final JsonValue PROFILE = new JsonReader().parse(
            "{schemaVersion:1,credits:5000,gold:10,tickets:15,thresholds:[423,872,1347,1851],"
            + "gauges:{a:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4,driftCar:true},"
            + "b:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4,driftCar:false}},"
            + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1}");
    private static final String COMMON = "schemaVersion:1,name:Course,isActive:true,"
            + "startPoint:0,finPoint:11,numLaps:1,goalCenter:[0,8,1.5],goalSize:[36,16,6],"
            + "totalMetres:220,loadRange:256,buttonRange:28,maxSplineDist:40,"
            + "raceTeleportOffset:3,raceTeleportOffsetY:2,checkpointOffset:9,";
    private static final String RACE = COMMON
            + "eventType:0,rewardType:0,tickets:1,goldFallback:1,raceDistance:200,"
            + "numOpponents:5,performanceClass:5,secondaryPerformanceClass:5,xpReward:300,"
            + "raceRewardMultiplier:1,cpuSpacingOverride:0,cpuSpacing:7.5,cpuLateralOffset:4,"
            + "maxRubberBanding:10,maxMPHAdjustment2:0,flyByTime:6,flyByLength:128,"
            + "flyByYOffset:4,camSpeed:16,checkpointSpacingNew:128,"
            + "opponentClasses:[[p],[q],[r],[s],[t],[u]],";
    private static final String A = "{" + RACE + "sourceId:21,raceIndex:2,unlockSourceId:22,"
            + "locked:false,mapPosition:[0,20,0],allClassesUnlocked:true}";
    private static final String B = "{" + RACE + "sourceId:22,raceIndex:5,unlockSourceId:25,"
            + "locked:false,mapPosition:[0,0,12],allClassesUnlocked:true,unlockRequirement:0}";
    private static final String C = "{" + RACE + "sourceId:25,raceIndex:6,unlockSourceId:27,"
            + "locked:true,mapPosition:[150,0,0],allClassesUnlocked:false,unlockRequirement:2}";
    private static final String D = "{" + RACE + "sourceId:27,raceIndex:6,unlockSourceId:-1,"
            + "locked:true,mapPosition:[200,0,0],allClassesUnlocked:false}";
    private static final String SOLO = COMMON + "mapPosition:[0,0,0],"
            + "route:[[0,0,0],[20,0,0],[40,0,0],[60,0,0],[80,0,0],[100,0,0],"
            + "[120,0,0],[140,0,0],[160,0,0],[180,0,0],[200,0,0],[220,0,0]],";
    private static final String DRIFT = SOLO + "eventType:1,rewardType:0,tickets:1,"
            + "driftFlagOffset:18,driftFlagSpacing:50,xp:200,points:[10000,5000,2500],"
            + "reward:[1500,1000,750],";
    private static final JsonValue ACTIVITIES = new JsonReader().parse("{schemaVersion:1,events:["
            + "{" + DRIFT + "sourceId:30,raceIndex:0,unlockSourceId:31,locked:false},"
            + "{" + DRIFT + "sourceId:31,raceIndex:1,unlockSourceId:-1,locked:true},"
            + "{" + SOLO + "sourceId:32,raceIndex:2,locked:false,allClassesUnlocked:true,eventType:4,"
            + "rewardType:3,tickets:0,xp:300,checkpointSpacing:128,time:[60,90,120],reward:[300,225,150]}]}");

    private final Preferences save = PlayerProgressTest.memory();
    private final AtomicLong utc = new AtomicLong(1_800_000_000_000L);
    private final VehicleState car = new VehicleState(4);

    private PlayerProgress load(String... rows) {
        JsonValue races = new JsonReader().parse("{schemaVersion:1,races:[" + String.join(",", rows) + "]}");
        return new PlayerProgress(save, PROFILE, true, utc::get, races, null, ACTIVITIES);
    }

    private CircuitRace race(PlayerProgress player, int index) {
        JsonValue points = new JsonValue(JsonValue.ValueType.array);
        for (int i = 0; i < 12; i++) {
            JsonValue point = new JsonValue(JsonValue.ValueType.array);
            for (int n : new int[]{20 * i, 0, 0, 80}) point.addChild(new JsonValue(n));
            points.addChild(point);
        }
        return new CircuitRace(player.world().course(index), points);
    }

    private void drive(CircuitRace race, int place, float stepSeconds) {
        VehicleState[] cars = new VehicleState[race.fieldSize()];
        for (int i = 0; i < cars.length; i++) cars[i] = new VehicleState(4);
        race.begin();
        for (int point = 0; point <= 11; point++) {
            cars[0].x = point * 20;
            for (int i = 1; i < place; i++) cars[i].x = cars[0].x;
            race.step(stepSeconds, cars);
        }
        assertTrue(race.finished());
        assertEquals(place, race.position());
    }

    private CircuitRace finish(PlayerProgress p, int i, int place, float stepSeconds) {
        CircuitRace race = race(p, i);
        assertTrue(p.enterWorldRace(race, i, "a", 5, false));
        drive(race, place, stepSeconds);
        assertTrue(p.finishRace(race, 0));
        return race;
    }

    @Test public void lockedWrongClassAndWrongSessionCannotSpendOrFinish() {
        PlayerProgress p = load(A, B, C, D);
        WorldProgress w = p.world();
        assertEquals(4, w.size());
        assertFalse(w.isRace(-1));
        assertFalse(w.unlocked(4));
        assertFalse(w.accepts(0, 6));
        assertTrue(w.eligible(1, 0));
        assertFalse(w.eligible(2, 5));
        assertFalse(p.enterWorldRace(race(p, 2), 2, "a", 5, false));
        CircuitRace run = race(p, 1);
        assertFalse(p.enterRace(run));
        assertFalse(p.enterWorldRace(run, 0, "a", 5, false));
        assertFalse(p.enterWorldRace(run, 1, "unknown", 5, false));
        assertTrue(p.enterWorldRace(run, 1, "a", 5, false));
        assertFalse(p.enterWorldRace(run, 1, "a", 5, false));
        assertFalse(p.selectEvent(0));
        assertFalse(p.finishRace(run, 0));
        p.leaveRace();
        drive(run, 1, .1f);
        assertFalse(p.finishRace(run, 0));
        assertFalse(p.enterWorldRace(run, 1, "a", 5, true));
        assertEquals(0, w.plays(1));
        assertEquals(15, p.tickets());
        assertEquals(5000, p.credits());
        assertEquals(0, p.xp());
    }

    @Test public void podiumOpensOnlyItsDirectLinkAndKeepsTimeAndPlaceIndependent() {
        PlayerProgress p = load(A, B, C, D);
        finish(p, 1, 4, .25f);
        assertEquals(5700, p.credits());
        assertEquals(99, p.xp());
        assertFalse(p.world().completed(1));
        assertEquals(4, p.world().bestPlace(1));
        assertFalse(p.world().unlocked(2));
        finish(p, 1, 3, .5f);
        assertFalse(p.world().completed(0));
        assertTrue(p.world().completed(1));
        assertTrue(p.world().unlocked(2));
        assertFalse(p.world().unlocked(3));
        assertFalse(p.world().eligible(2, 4));
        assertFalse(p.enterWorldRace(race(p, 2), 2, "a", 4, false));
        assertTrue(p.world().eligible(2, 5));
        finish(p, 1, 6, .125f);
        PlayerProgress reloaded = load(D, C, B, A);
        WorldProgress w = reloaded.world();
        assertEquals(3, w.plays(2));
        assertEquals(3, w.bestPlace(2));
        assertEquals(1.5f, w.bestTime(2), 0);
        assertTrue(w.completed(2));
        assertTrue(w.unlocked(1));
        assertFalse(w.unlocked(0));
        assertEquals(12, reloaded.tickets());
        assertEquals(7200, reloaded.credits());
        assertEquals(279, reloaded.xp());
        assertEquals(10, reloaded.gold());
    }

    @Test public void silverConditionAndDuplicateIndicesUseIdentityAndDoNotDoubleCount() {
        PlayerProgress p = load(A, B, C, D);
        finish(p, 1, 3, .25f);
        assertEquals(0, save.getInteger("tickets.raceUnlocks", -1));
        finish(p, 2, 3, .25f);
        assertTrue(p.world().completed(2));
        assertFalse(p.world().unlocked(3));
        finish(p, 2, 2, .25f);
        assertTrue(p.world().unlocked(3));
        assertEquals(1, save.getInteger("tickets.raceUnlocks", -1));
        assertEquals(0, p.world().plays(3));
        finish(p, 3, 1, .25f);
        assertEquals(2, save.getInteger("tickets.raceUnlocks", -1));
        utc.addAndGet(25 * 3_600_000L);
        PlayerProgress reload = load(D, C, B, A);
        assertEquals(15, reload.tickets());
        assertEquals(0, save.getInteger("tickets.raceUnlocks", -1));
        assertEquals(1, reload.world().bestPlace(0));
        assertEquals(2, reload.world().bestPlace(1));
        assertTrue(reload.world().completed(0));
    }

    @Test public void goldOnlyPaysForTheResultRetryAndCannotReclaimTheSameFinish() {
        save.putInteger("tickets", 1).putInteger("gold", 1);
        PlayerProgress p = load(A, B);
        CircuitRace run = finish(p, 0, 1, .25f);
        assertEquals(0, p.tickets());
        assertEquals(1, p.gold());
        assertEquals(-1, p.world().choose(0, 0, 0));
        assertFalse(p.world().eligible(0, 5));
        assertFalse(p.finishRace(run, 0));
        assertFalse(p.enterWorldRace(race(p, 0), 0, "a", 5, false));
        assertFalse(p.enterWorldRace(run, 0, "b", 5, true));
        assertFalse(p.enterWorldRace(run, 0, "a", 4, true));
        assertFalse(p.enterWorldRace(race(p, 0), 0, "a", 5, true));
        assertTrue(p.world().canRetry(0, 5));
        assertTrue(p.enterWorldRace(run, 0, "a", 5, true));
        assertFalse(p.finishRace(run, 0));
        assertEquals(1, p.gold());
        run.reset();
        drive(run, 2, .25f);
        assertFalse(p.finishRace(run, 3));
        assertTrue(p.finishRace(run, 2));
        assertFalse(p.world().canRetry(0, 5));
        assertFalse(p.enterWorldRace(run, 0, "a", 5, true));
        assertEquals(0, p.gold());
        assertEquals(7500, p.credits());
        assertEquals(525, p.xp());
        assertEquals(2, p.world().plays(0));
    }

    @Test public void promptPrefersLastIncompleteThenClosestCompletedInThreeDimensions() {
        PlayerProgress p = load(A, B);
        assertEquals(1, p.world().choose(0, 20, 0));
        CircuitRace run = finish(p, 1, 4, .25f);
        assertEquals(0, p.world().choose(0, 0, 12));
        p.world().mapOpened();
        assertEquals(1, p.world().choose(0, 20, 0));
        p.leaveRace();
        assertFalse(p.enterWorldRace(run, 1, "a", 5, true));
        finish(p, 1, 1, .25f);
        finish(p, 0, 1, .25f);
        WorldProgress restored = load(A, B).world();
        assertEquals(1, restored.choose(0, 0, 0));
        assertEquals(0, restored.choose(0, 10, 6));
    }

    @Test public void missingPlayCountAndInvalidPlaceNeverOpenLinks() {
        save.putInteger("world.22.place", 1);
        assertFalse(load(B, C).world().unlocked(1));
        save.putInteger("world.22.plays", 1).putInteger("world.22.place", 0);
        assertFalse(load(B, C).world().unlocked(1));
        assertThrows(IllegalArgumentException.class, () -> load(A, A));
    }

    private void score(PlayerProgress p, float score) {
        car.x = 0;
        assertTrue(p.event().start(car));
        assertFalse(p.enterWorldRace(race(p, 0), 0, "a", 5, false));
        car.x = 100;
        p.event().step(car, score, .1f);
        car.x = 220;
        p.event().step(car, 0, .1f);
        assertTrue(p.event().finished());
    }

    @Test public void driftBronzeNeedsAnActualFinishAndPersistsSeparateRecords() {
        PlayerProgress p = load(A);
        assertTrue(p.beginDrive("b", car));
        assertFalse(p.eventEligible(0, 2));
        assertTrue(p.beginDrive("a", car));
        assertTrue(p.eventEligible(0, 5));
        assertFalse(p.eventUnlocked(1));
        assertFalse(p.selectEvent(1));
        assertFalse(p.event(1).mapSpawn(new float[4]));
        score(p, 2499);
        assertFalse(p.eventUnlocked(1));
        assertThrows(IllegalStateException.class, () -> p.completeEvent(p.event()));
        p.event().dismiss();
        assertFalse(p.event().mapAvailable());
        p.world().mapOpened();
        score(p, 2500);
        assertTrue(p.eventUnlocked(1));
        assertTrue(p.event().completed());
        p.event().dismiss();
        assertTrue(p.selectEvent(1));
        score(p, 5000);
        PlayerProgress restored = load(A);
        assertEquals(2, restored.event(0).playCount());
        assertEquals(2500, restored.event(0).record(), 0);
        assertTrue(restored.eventUnlocked(1));
        assertEquals(1, restored.event(1).playCount());
        assertEquals(5000, restored.event(1).record(), 0);
        assertEquals(12, restored.tickets());
        assertEquals(7250, restored.credits());
        assertEquals(270, restored.xp());
        assertEquals(2, save.getInteger("tickets.driftUnlocks", -1));
    }

    @Test public void existingForestProgressTransfersOnceAndTimedEntryRemainsFree() {
        save.putInteger("driftEvent.plays", 2).putFloat("driftEvent.record", 2500)
                .putInteger("tickets", 0).putInteger("gold", 0);
        PlayerProgress p = load(A);
        assertTrue(p.beginDrive("b", car));
        assertTrue(p.eventUnlocked(1));
        assertEquals(0, p.event(1).playCount());
        assertFalse(p.eventEligible(1, 1));
        assertTrue(p.eventEligible(2, 1));
        assertTrue(p.selectEvent(2));
        score(p, 0);
        assertTrue(p.event().completed());
        assertEquals(0, p.tickets());
        assertEquals(0, p.gold());
        assertEquals(300, p.xp());
        assertEquals(5300, p.credits());
        assertEquals(1, save.getInteger("tickets.raceUnlocks", -1));
        assertEquals(0, save.getInteger("tickets.driftUnlocks", -1));
    }
}
