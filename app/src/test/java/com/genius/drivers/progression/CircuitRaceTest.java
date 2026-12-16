package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import org.junit.Test;

import static org.junit.Assert.*;

/** Synthetic routes with no dependency on private course files. */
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

    @Test public void gridLateralUsesPathLookaheadAndPreservesLocalHeading() {
        float[] local = new float[4], forward = new float[4];
        float distance = race.gridDistance(1);
        race.sample(distance, 0, local);
        race.sample(distance + .1f * race.lengthMetres(), 0, forward);
        race.grid(1, .5f, pose);
        float dx = forward[0] - local[0], dz = forward[2] - local[2];
        assertEquals(0, dx * (pose[0] - local[0]) + dz * (pose[2] - local[2]), .002f);
        assertEquals(4, Math.hypot(pose[0] - local[0], pose[2] - local[2]), .0001);
        assertEquals(local[3], pose[3], 0);
        assertEquals(-4, race.initialOffset(1), 0);
    }

    @Test public void archOriginAndOrientationFollowTheFinalGate() {
        race.goalPose(pose);
        float angle=(float)(-Math.PI/48);
        assertEquals(240*Math.sin(angle),pose[0],.0001);
        assertEquals(-.5,pose[1],.0001);
        assertEquals(240*Math.cos(angle),pose[2],.0001);
        assertEquals(Math.cos(1.5*angle),pose[3],.0001);
        assertEquals(0,pose[4],.0001);
        assertEquals(-Math.sin(1.5*angle),pose[5],.0001);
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

    @Test public void opponentRecoveryAtGoalCountsOnlyAfterCheckedLap() {
        positionGrid();
        race.begin();
        float finish = race.lengthMetres() * 95 / 96;
        for (float d = race.gridDistance(1); d < finish - 3; d += 4) {
            place(1, d);
            race.step(.1f, cars);
        }
        place(1, finish - 3);
        for (int i = 0; i < 80; i++) race.step(.1f, cars);
        assertTrue(race.recover(1, pose));
        assertEquals(1, race.lap(1));
        cars[1].x = pose[0];
        cars[1].y = pose[1] + 2;
        cars[1].z = pose[2];
        race.step(.01f, cars);
        race.step(.01f, cars);
        assertEquals(2, race.lap(1));
        assertFalse(race.finished(1));
        assertFalse(race.finished());
        assertEquals(0, race.credits(2));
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

    private static PlayerProgress player(int tickets,int gold) {
        return new PlayerProgress(null,new JsonReader().parse(
                "{schemaVersion:1,credits:5000,gold:"+gold+",tickets:"+tickets+",thresholds:[423,872,1347],"
                + "gauges:{car:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4}},"
                + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1}"));
    }

    @Test public void abortingAndFinishingTheWrongRaceCannotSpendOrPay() {
        PlayerProgress p=player(1,1);
        assertTrue(p.enterRace(race));
        assertFalse(p.enterRace(new CircuitRaceTest().race));
        assertFalse(p.finishRace(race,1));
        assertEquals(1,p.tickets());
        p.leaveRace();
        driveToPlace(1);
        assertFalse(p.enterRace(race));
        assertTrue(p.enterRace(new CircuitRaceTest().race));
        assertFalse(p.finishRace(race,2));
        assertEquals(5000,p.credits());
        assertEquals(0,p.xp());
        assertEquals(1,p.tickets());
        assertEquals(1,p.gold());
    }

    @Test public void validRacePaysExactlyOnceAndUsesTicketsBeforeGold() {
        PlayerProgress p=player(1,1);
        assertTrue(p.enterRace(race));
        driveToPlace(2);
        assertFalse(p.finishRace(race,3));
        assertTrue(p.inRace());
        assertTrue(p.finishRace(race,1));
        assertFalse(p.inRace());
        assertFalse(p.finishRace(race,1));
        assertEquals(0,p.tickets());
        assertEquals(1,p.gold());
        assertEquals(7410,p.credits());
        assertEquals(300,p.xp());
        CircuitRaceTest second=new CircuitRaceTest();
        assertTrue(p.enterRace(second.race));
        second.driveToPlace(1);
        assertTrue(p.finishRace(second.race,2));
        assertEquals(0,p.gold());
        assertEquals(10130,p.credits());
        assertEquals(700,p.xp());
        assertFalse(p.enterRace(new CircuitRaceTest().race));
    }

    @Test public void fuelPromptIsDeferredUntilLeavingTheTrack() {
        PlayerProgress p=player(1,0);
        p.update(361);
        assertTrue(p.lowFuel());
        assertTrue(p.enterRace(race));
        assertFalse(p.lowFuel());
        p.leaveRace();
        assertTrue(p.lowFuel());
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

    private static CircuitRace sprint(int start, int finish, int count, int difficulty, JsonValue poses) {
        String settings = RACE.replace("level:1", "isTrack:false,raceIndex:3,sourceId:42,raceDifficulty:"+difficulty)
                .replace("startPoint:0,finPoint:95,numLaps:2,numOpponents:23,xpReward:400",
                        "startPoint:"+start+",finPoint:"+finish+",numLaps:1,numOpponents:5,xpReward:300")
                .replace("performanceClass:2", "performanceClass:5")
                .replace("raceRewardMultiplier:1.5", "raceRewardMultiplier:1")
                .replace("cpuSpacingOverride:16,cpuSpacing:20", "cpuSpacingOverride:0,cpuSpacing:7.5")
                .replace("maxMPHAdjustment2:-10", "maxMPHAdjustment2:0,speedCount:11");
        JsonValue route = new JsonValue(JsonValue.ValueType.array);
        for (int i=0; i<count; i++) {
            JsonValue row = new JsonValue(JsonValue.ValueType.array);
            for (int value : new int[]{Math.max(0,i-finish)*16,0,Math.min(i,finish)*16,100+i})
                row.addChild(new JsonValue(value));
            route.addChild(row);
        }
        return new CircuitRace(new JsonReader().parse(settings), route, poses);
    }

    private static VehicleState[] startSprint(CircuitRace race) {
        VehicleState[] field = new VehicleState[race.fieldSize()];
        float[] grid = new float[4];
        for (int i=0; i<field.length; i++) {
            race.grid(i, .5f, grid);
            VehicleState state = field[i] = new VehicleState(4);
            state.x = grid[0];
            state.y = grid[1] + .5f;
            state.z = grid[2];
        }
        race.begin();
        return field;
    }

    @Test public void openCourseKeepsItsPhysicalGoalAndFullRawArraySeparate() {
        CircuitRace sprint = sprint(3,27,31,0,null);
        assertTrue(sprint.world);
        assertEquals(0,sprint.levelRequired());
        assertEquals(42,sprint.sourceId());
        assertEquals(384,sprint.lengthMetres(),0);
        assertEquals(3,sprint.markerCount());
        sprint.markerPose(2,true,pose);
        assertEquals(26*16,pose[2],0);
        sprint.sample(-10,0,pose);
        assertEquals(48,pose[2],0);
        assertEquals(110,sprint.sample(800,0,pose),0);
        assertEquals(27*16,pose[2],0);
        assertEquals(28,sprint.next(27));
        assertEquals(-1,sprint.next(30));
        sprint.goalPose(pose);
        assertEquals(-.5f,pose[1],0);
        assertEquals(16/Math.hypot(16,.5),pose[3],.00001);
        assertTrue(pose[4]>0);
        assertEquals(0,pose[5],0);
        assertEquals(45.75f,sprint.gridDistance(5),0);
        assertEquals(94,sprint.targetMph(0),0);
        assertEquals(109,sprint(3,27,31,2,null).targetMph(0),0);
    }

    @Test public void matchingSplinePosesSelectEveryGridAndBothSidesOfSmoke() {
        String row = "[1,2,3,4]";
        JsonValue poses = new JsonReader().parse("{raceIndex:3,sourceId:42,grid:[" + row + ","
                + row+","+row+","+row+","+row+",[8,9,10,11]],markerPairs:[["+row+","+row+"],"
                + "[[5,6,7,8],[9,10,11,12]],["+row+","+row+"]]}");
        CircuitRace sprint = sprint(3,27,31,1,poses);
        float[] p = new float[4];
        sprint.grid(5,0,p);
        assertArrayEquals(new float[]{8,9,10,11},p,0);
        assertEquals(4,sprint.initialOffset(5),0);
        sprint.markerPose(1,false,p);
        assertArrayEquals(new float[]{5,6,7,8},p,0);
        sprint.markerPose(1,true,p);
        assertArrayEquals(new float[]{9,10,11,12},p,0);
        poses.get("sourceId").set(43,null);
        assertThrows(IllegalArgumentException.class,()->sprint(3,27,31,1,poses));
    }

    @Test public void openFinishRequiresTheCheckpointAndRestartsClearTheAttempt() {
        CircuitRace sprint = sprint(0,17,24,1,null);
        VehicleState[] field = startSprint(sprint);
        field[0].z = 17*16;
        sprint.step(.01f,field);
        assertFalse(sprint.finished());
        assertEquals(0,sprint.xp());
        assertTrue(sprint.recover(0,pose));
        assertEquals(8*16,pose[2],0);
        for (int i=8; i<=17; i++) {
            field[0].z = i*16;
            sprint.step(.01f,field);
        }
        assertTrue(sprint.finished());
        assertEquals(1,sprint.position());
        assertEquals(100,sprint.progressPercent());
        assertEquals(1200,sprint.credits(0));
        assertEquals(300,sprint.xp());
        float time = sprint.elapsed();
        sprint.step(.2f,field);
        assertEquals(time,sprint.elapsed(),0);
        assertEquals(0,sprint.attempt());
        sprint.reset();
        assertEquals(1,sprint.attempt());
        assertEquals(0,sprint.elapsed(),0);
        assertEquals(0,sprint.progressPercent());
        assertEquals(0,sprint.credits(2));
        assertEquals(6,sprint.position());
        assertTrue(sprint.introPose(pose));
    }

    @Test public void terminalRankHasNoFractionAndRecoveryUsesIncomingHeading() {
        CircuitRace sprint=sprint(3,27,28,1,null);
        VehicleState[] field=startSprint(sprint);
        field[0].x=22;
        for (int i=3;i<=27;i++) {
            field[0].z=i*16;
            sprint.step(.01f,field);
        }
        assertFalse(sprint.finished());
        assertEquals(27,sprint.waypoint(0));
        assertEquals(0,sprint.segmentAlpha(0),0);
        assertEquals(384,sprint.distance(0),0);
        field[0].y=-25;
        sprint.step(.01f,field);
        assertTrue(sprint.recover(0,pose));
        assertEquals(0,pose[3],0);
        assertEquals(432,pose[2],0);
    }

    @Test public void worldWrongWayWarnsThenRecoversAndForwardTravelCancels() {
        CircuitRace sprint=sprint(3,27,28,1,null);
        VehicleState[] field=startSprint(sprint);
        field[0].vz=-4;
        sprint.step(5,field);
        assertEquals(3,sprint.recoverySeconds(),0);
        field[0].vz=4;
        sprint.step(.1f,field);
        assertEquals(0,sprint.recoverySeconds(),0);
        field[0].vz=-4;
        sprint.step(1.1f,field);
        sprint.step(3.1f,field);
        assertTrue(sprint.recover(0,pose));
        assertEquals(48,pose[2],0);
        assertEquals(0,sprint.recoverySeconds(),0);
    }

    @Test public void lateGridOpponentAlreadyInsideMiddleCanLeaveAtItsUpperEdge() {
        CircuitRace sprint = sprint(13,23,24,1,null);
        VehicleState[] field = startSprint(sprint);
        // One tick normally elapses between target selection and initial movement.
        sprint.startOpponent(5,15);
        for (int i=15; i<=23; i++) {
            field[5].z=i*16;
            sprint.step(.01f,field);
        }
        assertTrue(sprint.finished(5));
        assertFalse(sprint.finished());
    }
}
