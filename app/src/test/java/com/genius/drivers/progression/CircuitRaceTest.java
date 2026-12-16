package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import org.junit.Test;

import static org.junit.Assert.*;

/** Synthetic closed route, with no dependency on the private circuit files. */
public final class CircuitRaceTest {
    private static final String RACE = "{schemaVersion:1,name:Test,level:1,"
            + "startPoint:0,finPoint:95,numLaps:2,numOpponents:23,xpReward:400,"
            + "performanceClass:2,secondaryPerformanceClass:2,raceRewardMultiplier:1.5,"
            + "cpuSpacingOverride:16,cpuSpacing:20,cpuLateralOffset:4,maxSplineDist:32,"
            + "maxRubberBanding:10,maxMPHAdjustment2:-10,flyByTime:6,flyByLength:128,"
            + "flyByYOffset:4,totalMetres:1500,camSpeed:16,goalSize:[36,16,6],goalCenter:[0,8,1.5],"
            + "checkpointSpacingNew:128,checkpointOffset:9,"
            + "opponentClasses:[[aa],[bb],[cc],[dd],[ee],[ff,ff,gg]]}";

    private static JsonValue circle() {
        JsonValue points = new JsonValue(JsonValue.ValueType.array);
        for (int i = 0; i < 96; i++) {
            double theta = i * Math.PI / 48;
            JsonValue p = new JsonValue(JsonValue.ValueType.array);
            p.addChild(new JsonValue(240 * Math.sin(theta)));
            p.addChild(new JsonValue(0));
            p.addChild(new JsonValue(240 * Math.cos(theta)));
            p.addChild(new JsonValue(100+i));
            points.addChild(p);
        }
        return points;
    }

    private final CircuitRace race = new CircuitRace(new JsonReader().parse(RACE), circle());
    private final VehicleState[] cars = new VehicleState[race.fieldSize()];
    private final float[] pose = new float[6];

    private void place(int slot, float metres) {
        if (cars[slot] == null) cars[slot] = new VehicleState(4);
        VehicleState car = cars[slot];
        race.sample(metres, 0, pose);
        car.x = pose[0];
        car.y = pose[1] + .5f;
        car.z = pose[2];
    }

    private void positionGrid() {
        for (int i = 0; i < cars.length; i++) place(i, race.gridDistance(i));
    }

    @Test public void orderedGridAndWeightedOpponentDraws() {
        assertEquals(24, race.fieldSize());
        assertEquals(24, race.position());
        assertEquals(1, race.gridDistance(0), 0);
        assertEquals(2, race.gridOffset(0, .5f), 0);
        assertEquals(33.6f, race.gridDistance(1), .0001f);
        assertEquals(385.6f, race.gridDistance(23), .0001f);
        for (int i = 1; i <= 5; i++) assertEquals(6 - 2*i, race.gridOffset(i, 0), 0);
        assertEquals(4, race.gridOffset(6, 0), 0);
        assertEquals(-4, race.gridOffset(6, 1), 0);
        assertEquals("ff", race.opponent(1, 5, .65f));
        assertEquals("gg", race.opponent(2, 5, .99f));
        assertEquals("cc", race.opponent(3, 5, .99f));
        assertThrows(IllegalArgumentException.class, () -> race.opponent(0, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> race.gridOffset(1, Float.NaN));
    }

    @Test public void smokePairsIncludeTheStartAndEndOfTheRace() {
        float[] expected = new float[6];
        assertEquals(12, race.markerCount());
        race.sample(12, -9, expected);
        race.markerPose(0, false, pose);
        assertArrayEquals(expected, pose, 1e-4f);
        race.sample(1500, 9, expected);
        race.markerPose(11, true, pose);
        assertArrayEquals(expected, pose, 1e-4f);
        race.sample(1500f/11, 9, expected);
        race.markerPose(1, true, pose);
        assertArrayEquals(expected, pose, 1e-4f);
    }

    @Test public void introDoesNotAdvanceTheRaceClock() {
        assertTrue(race.introPose(pose));
        assertEquals(4, pose[1], 0);
        assertEquals(1, pose[4], 0);
        assertFalse(race.advanceIntro(5));
        assertEquals(-1, race.countdown());
        assertFalse(race.advanceIntro(1));
        assertFalse(race.introPose(pose));
        assertEquals(3, race.countdown());
        assertFalse(race.advanceIntro(1.25f));
        assertEquals(2, race.countdown());
        assertFalse(race.advanceIntro(1.25f));
        assertEquals(1, race.countdown());
        assertFalse(race.advanceIntro(1.25f));
        assertEquals(0, race.elapsed(), 0);
        assertTrue(race.advanceIntro(.02f));
        assertEquals(0, race.countdown());
        positionGrid();
        race.step(1.5f, cars);
        assertEquals(-1, race.countdown());
        assertEquals(1.5f, race.elapsed(), 0);
    }

    @Test public void routeSamplingWrapsAndAiUsesMphWindow() {
        float mph = race.sample(0, 0, pose);
        assertEquals(101, mph, 0);
        float[] origin = pose.clone();
        race.sample(race.lengthMetres(), 0, pose);
        assertArrayEquals(origin, pose, .001f);
        int slot = 23;
        assertEquals(100 + race.waypoint(slot) + 1 - 10 - 10, race.targetMph(slot), .001f);
        assertEquals(.8f * 60 + .2f * race.targetMph(slot), race.speedLimitMph(slot, 60), .001f);
        assertEquals(1, CircuitRace.driveDemand(57, 60));
        assertEquals(0, CircuitRace.driveDemand(58, 60));
        assertEquals(0, CircuitRace.driveDemand(62, 60));
        assertEquals(-1, CircuitRace.driveDemand(63, 60));
    }

    @Test public void incompleteFieldsAndFinishWithoutMiddleCheckpointPayNothing() {
        race.begin();
        assertThrows(IllegalArgumentException.class, () -> race.step(.01f, new VehicleState[1]));
        assertThrows(IllegalArgumentException.class, () -> race.step(.01f, cars));
        positionGrid();
        place(0, race.lengthMetres() * 95 / 96);
        for (int i = 0; i < 5; i++) race.step(.01f, cars);
        assertEquals(1, race.lap());
        assertFalse(race.finished());
        assertEquals(0, race.credits(2));
        assertEquals(0, race.xp());
        assertThrows(IllegalArgumentException.class, () -> race.step(-1, cars));
    }

    @Test public void droppedPlayerAndStalledOpponentRequestReposition() {
        positionGrid();
        race.begin();
        cars[0].y -= 25;
        race.step(.1f, cars);
        assertTrue(race.needsRecovery(0));
        assertTrue(race.recover(0, pose));
        assertFalse(race.recover(0, pose));
        place(0, 1);
        for (int i = 0; i < 80; i++) race.step(.1f, cars);
        assertTrue(race.needsRecovery(2));
        assertTrue(race.recover(2, pose));
        assertEquals(1, race.lap(2));
        assertEquals(0, race.credits(0));
    }

    private void driveToPlace(int finishingPlace) {
        race.begin();
        for (int tick = 0; tick < 1200 && race.active(); tick++) {
            for (int slot = 0; slot < cars.length; slot++) {
                int speed = slot == 0 ? 30 : slot < finishingPlace ? 40 : 20;
                place(slot, race.gridDistance(slot) + .1f*tick*speed);
            }
            race.step(.1f, cars);
            if (race.lap() == 1) assertEquals(0, race.xp());
        }
        assertTrue(race.finished());
        assertEquals(2, race.lap());
        assertEquals(finishingPlace, race.position());
        assertEquals(1, race.progress(), 0);
        float time = race.elapsed();
        race.begin();
        race.step(1, cars);
        assertEquals(time, race.elapsed(), 0);
    }

    @Test public void twoLapsDetermineFinishRewardsAcrossAllPlaceBands() {
        int[] credits = {2520, 2310, 2100, 1470, 1260, 1050};
        int[] xp = {400, 300, 200, 132, 100, 40};
        for (int i = 0; i < credits.length; ++i) {
            CircuitRaceTest run = new CircuitRaceTest();
            run.driveToPlace(i+1);
            assertEquals(credits[i], run.race.credits(0));
            assertEquals(credits[i]+100, run.race.credits(1));
            assertEquals(credits[i]+200, run.race.credits(2));
            assertEquals(xp[i], run.race.xp());
        }
    }
}
