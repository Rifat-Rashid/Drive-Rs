package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import java.util.Random;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public final class RaceOpponentTest {
    private static final String RACE = "{schemaVersion:1,name:Test,level:1,"
            + "startPoint:0,finPoint:95,numLaps:2,numOpponents:1,xpReward:400,"
            + "performanceClass:2,secondaryPerformanceClass:2,raceRewardMultiplier:1.5,"
            + "cpuSpacingOverride:16,cpuSpacing:20,cpuLateralOffset:4,maxSplineDist:32,"
            + "maxRubberBanding:10,maxMPHAdjustment2:-10,flyByTime:6,flyByLength:128,"
            + "flyByYOffset:4,totalMetres:1500,camSpeed:16,goalSize:[36,16,6],goalCenter:[0,8,1.5],"
            + "checkpointSpacingNew:128,checkpointOffset:9,splineAngleBrakeThreshold:24,waypointRadius:7,"
            + "opponentClasses:[[aa],[aa],[aa],[aa],[aa],[aa]],opponentProfiles:{aa:{"
            + "maxSpeed:120,maxSteerAngle:55,maxTargetAngle:30,ANGLE_SCALE:1,virtuaSteeringEase:0.5,"
            + "racerMaxOffset:5,offsetStep:0.1,dynamicOffsetEase:0.05,raycastLength:6,"
            + "rayOffsetX:0.1,rayOffsetZ:0.33,raycastLayerMask:27648,brakeDistance:4,"
            + "reverseDistance:2,avoidanceOffset:2,avoidanceBufferTime:3}}}";
    private final VehicleState state = new VehicleState(4);
    private CircuitRace race;
    private RaceOpponent ai;

    @Before public void grid() {
        JsonValue route = new JsonValue(JsonValue.ValueType.array);
        for (int i = 0; i < 96; i++) {
            JsonValue p = new JsonValue(JsonValue.ValueType.array);
            p.addChild(new JsonValue(0));
            p.addChild(new JsonValue(0));
            p.addChild(new JsonValue(i * 16));
            p.addChild(new JsonValue(100 + i));
            route.addChild(p);
        }
        race = new CircuitRace(new JsonReader().parse(RACE), route);
        ai = new RaceOpponent(race, 1, "aa", new Random(7));
        float[] pose = new float[4];
        race.grid(1, .5f, pose);
        state.x = pose[0];
        state.z = pose[2];
        ai.reset(state);
    }

    @Test public void gridOffsetAndFixedTickSpeedLimit() {
        assertEquals(3, ai.targetWaypoint());
        assertEquals(3, race.waypoint(1));
        assertEquals(120, ai.maxMph(), 0);
        assertEquals(55, ai.maxSteerDegrees(), 0);
        ai.step(state, .01f);
        assertEquals(0, ai.throttle(), 0);
        assertEquals(60, ai.speedLimitMph(), 0);
        race.begin();
        ai.step(state, .01f);
        assertEquals(0, ai.steering(), .00001f);
        assertEquals(66.5f, ai.speedLimitMph(), .0001f);
        assertEquals(1, ai.throttle(), 0);
        state.vz = 50;
        ai.step(state, .01f);
        assertEquals(0, ai.throttle(), 0);
        assertEquals(1, ai.brake(), 0);
    }

    @Test public void angleScaleSaturationReverseAndCornerBrake() {
        race.begin();
        state.x = 0;
        state.z = 40.5f;
        ai.step(state, .01f);
        float angle = (float)Math.toDegrees(Math.atan2(4, 48 - state.z));
        assertEquals(.5f * angle / 30, ai.steering(), .00001f);
        state.vz = -10;
        ai.step(state, .01f);
        assertEquals(-.5f * angle / 30, ai.steering(), .00001f);
        state.x = 20;
        state.vz = 28;
        ai.step(state, .01f);
        assertEquals(-.5f, ai.steering(), 0);
        assertEquals(.25f, ai.throttle(), 0);
        assertEquals(.25f, ai.brake(), 0);
    }

    @Test public void frontSensorAlternatesWidthAndHonoursBodyHeading() {
        race.begin();
        float[] out = new float[6];
        assertEquals(27648, ai.frontSensor(state, 2, 4, out));
        assertArrayEquals(new float[]{4, 0, 34.92f, 4, 0, 40.92f}, out, .0001f);
        ai.step(state, .01f);
        ai.frontSensor(state, 2, 4, out);
        assertArrayEquals(new float[]{4.2f, 0, 34.92f, 4.4f, 0, 40.92f}, out, .0001f);
        ai.step(state, .01f);
        state.qy = state.qw = (float)Math.sqrt(.5);
        ai.frontSensor(state, 2, 4, out);
        assertArrayEquals(new float[]{5.32f, 0, 33.8f, 11.32f, 0, 34}, out, .0001f);
    }

    @Test public void frontDetectionExpiresAndDoesNotGrantAcceleration() {
        race.begin();
        state.vz = 9;
        ai.frontHit(1);
        for (int n = 0; n < 5; n++) {
            ai.step(state, .01f);
            assertEquals(0, ai.throttle(), 0);
            assertEquals(1, ai.brake(), 0);
            assertEquals(.6f, ai.extraBrakePower(), 0);
            ai.frontHit(Float.NaN);
        }
        ai.step(state, .01f);
        assertEquals(1, ai.throttle(), 0);
        assertEquals(.15f, ai.extraBrakePower(), 0);
    }

    @Test public void obstacleReverseAndReturnToDrive() {
        race.begin();
        ai.frontHit(1);
        ai.step(state, .01f);
        assertTrue(ai.autoReverse());
        assertFalse(ai.shiftToDrive());
        assertEquals(.25f, ai.brake(), 0);
        state.vz = -2;
        ai.frontHit(3);
        ai.step(state, .01f);
        assertFalse(ai.autoReverse());
        assertTrue(ai.shiftToDrive());
        assertEquals(.9f, ai.brake(), 0);
        ai.reset(state);
        assertFalse(ai.shiftToDrive());
        ai.step(state, .01f);
        assertEquals(1, ai.throttle(), 0);
    }

    @Test public void radiusAdvancesToNextPointAndResetReacquiresAhead() {
        race.begin();
        state.z = 43;
        ai.step(state, .01f);
        assertEquals(4, ai.targetWaypoint());
        state.z = 202;
        ai.reset(state);
        assertEquals(13, ai.targetWaypoint());
        state.qy = 1;
        state.qw = 0;
        ai.reset(state);
        assertEquals(12, ai.targetWaypoint());
    }

    @Test(expected = IllegalArgumentException.class)
    public void noPlayerControl() { new RaceOpponent(race, 0, "aa"); }

    @Test(expected = IllegalArgumentException.class)
    public void unknownModelRejected() { new RaceOpponent(race, 1, "missing"); }

    private void world(float z, boolean drag) {
        String settings = RACE.replace("level:1", "isTrack:false,cornerAngleMultiplier:1.2")
                .replace("numLaps:2","numLaps:1")
                .replace("cpuSpacingOverride:16","cpuSpacingOverride:7.5")
                .replace("maxMPHAdjustment2:-10","maxMPHAdjustment2:0")
                .replace("maxSpeed:120","maxSpeed:120,cornerSpeed:35,includeInclinesInCornerAngle:false");
        JsonValue course = new JsonReader().parse(settings);
        if (drag) course.addChild("speedCount",new JsonValue(0));
        JsonValue route = new JsonValue(JsonValue.ValueType.array);
        for (int i=0;i<96;i++) {
            JsonValue p = new JsonValue(JsonValue.ValueType.array);
            for (int n : new int[]{0,0,16*i,drag?0:100}) p.addChild(new JsonValue(n));
            route.addChild(p);
        }
        course.addChild("route",route);
        course.addChild("exitPoint",new JsonReader().parse("[16,0,1520]"));
        course.addChild("exitChoices",new JsonReader().parse("[[16,0,1536],[16,0,1504]]"));
        race = new CircuitRace(course,route);
        ai = new RaceOpponent(race,1,"aa",new Random(7),new RaceOpponent.Exit(course));
        race.grid(1,.5f,new float[4]);
        state.x=0;
        state.z=z;
        ai.reset(state);
        race.begin();
    }

    @Test public void openTargetNeverWrapsAndRecoveryClearsTrafficExit() {
        world(127,false);
        assertEquals(8,ai.targetWaypoint());
        state.z=103.5f;
        ai.step(state,.01f);
        assertEquals(8,ai.targetWaypoint());
        state.z=1512;
        ai.reset(state);
        ai.step(state,.01f);
        assertEquals(0,ai.steering(),1e-5f);
        ai.step(state,.01f);
        assertEquals(.5f,ai.steering(),1e-5f);
        assertEquals(95,ai.targetWaypoint());
        state.z=127;
        state.x=4;
        ai.reset(state);
        ai.step(state,.01f);
        assertEquals(0,ai.steering(),1e-5f);
        assertEquals(9,ai.targetWaypoint());
        ai.restart();
        assertEquals(60,ai.speedLimitMph(),0);
        assertEquals(-1,ai.targetWaypoint());
    }

    @Test public void unsampledStraightUsesRandomizedModelAndCornerMinimum() {
        world(15,true);
        ai.step(state,.01f);
        float expected=120+(2*new Random(7).nextFloat()-1)-.5f;
        assertEquals(expected,race.targetMph(1),.0001f);
        assertEquals(60+.2f*(expected-60),ai.speedLimitMph(),.0001f);
        assertEquals(1,ai.throttle(),0);
        race.modelSpeed(1,120,35,90,70);
        assertEquals(35-.375f,race.speedLimitMph(1,40),.0001f);
    }

    @Test public void terminalExitMissingItsDirectionIsRejected() {
        JsonValue course=new JsonReader().parse("{numLaps:1,finPoint:1,route:[[],[]],exitPoint:[1,2,3]}");
        assertThrows(IllegalArgumentException.class,()->new RaceOpponent.Exit(course));
        course.require("route").addChild(new JsonValue(JsonValue.ValueType.array));
        assertNotNull(new RaceOpponent.Exit(course));
    }
}
