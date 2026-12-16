package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public class PickupEventTest {
    private static final JsonValue RULES = new JsonReader().parse(
            "{schemaVersion:1,credits:100,gold:2,tickets:0,thresholds:[423,872],"
            + "gauges:{car:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4}},"
            + "fuelSeconds:360,refuelCost:10,notificationSeconds:1}");
    private static final JsonValue TRIGGERS = new JsonReader().parse(
            "{schemaVersion:1,cars:{car:[0,0,0,1,4],other:[0,0,0,1,4]}}");
    private static final String COMMON =
            "name:course,locked:false,isActive:true,allClassesUnlocked:true,rewardType:3,tickets:0,"
            + "isGachaRace:false,unlockSourceId:-1,mapPosition:[0,0,0],teleportPose:[0,2,0,0],"
            + "buttonRange:32,timeLimit:60,collectableArrayRandomRange:96,itemRadius:0.75,xp:300,"
            + "numCollectables:3,reward:[300,225,150],startPoint:0,collectScore:[3,2,1]";
    private static final String PATH =
            ",collectArrangement:0,itemPoses:[[10,0,0,0],[20,0,0,0],[30,0,0,0]],"
            + "route:[[0,0,0],[10,0,0],[20,0,0],[30,0,0],[40,0,0],[50,0,0],[60,0,0],[70,0,0],[80,0,0]],"
            + "finPoint:8,grid:[1,0,-2,90],goalPose:[80,-0.5,0,1,0,0],goalSize:[36,16,6],goalCenter:[0,8,1.5]";
    private static final String CATALOG = "{schemaVersion:1,events:[],pickups:[{sourceId:1,eventType:9,"
            + COMMON + PATH + "},{sourceId:2,eventType:9," + COMMON + ",collectArrangement:1},"
            + "{sourceId:3,eventType:10," + COMMON + PATH
            + ",time:[45,55,60],itemHeight:2,itemCenter:[0,0,0],hitXp:5}]}";

    private final Preferences save = PlayerProgressTest.memory();
    private final VehicleState car = new VehicleState(4);
    private final PlayerProgress player = profile(CATALOG);

    private PlayerProgress profile(String catalog) {
        return new PlayerProgress(save, RULES, true, () -> 1800000000000L, null, null,
                new JsonReader().parse(catalog));
    }

    private PickupEvent begin(int index) {
        PickupEvent event = player.pickups()[index];
        car.x = car.y = car.z = 0;
        event.populate(TRIGGERS, (x, y, z) -> y);
        assertFalse(event.start(car, "other"));
        assertTrue(event.start(car, "car"));
        assertTrue(player.inRace());
        assertFalse(player.pickups()[(index+1) % 3].mapAvailable());
        return event;
    }

    @Test public void pickupOnlyCountsOnceAndFinishOnlyPaysOnce() {
        PickupEvent e = begin(0);
        car.x = 10;
        e.step(car, .1f);
        e.step(car, .1f);
        assertEquals(1, e.collected());
        assertFalse(e.visible(0));
        car.x = 40;
        e.step(car, 1);
        car.x = 80;
        e.step(car, 1);
        assertTrue(e.finished());
        assertFalse(player.inRace());
        assertFalse(player.finishPickup(e));
        e.step(car, 100);
        assertEquals(250, player.credits());
        assertEquals(150, player.xp());
        assertEquals(0, player.tickets());
        assertEquals(2, player.gold());
        PlayerProgress restored = profile(CATALOG);
        assertEquals(1, restored.pickups()[0].record(), 0);
        assertEquals(1, restored.pickups()[0].playCount());
        assertEquals(0, restored.pickups()[1].playCount());
    }

    @Test public void noGoalShortcutAndNoAwardForAbort() {
        PickupEvent e = begin(0);
        car.x = 80;
        e.step(car, .1f);
        assertTrue(e.active());
        e.abort();
        assertFalse(player.inRace());
        assertEquals(100, player.credits());
        assertEquals(0, e.playCount());
        assertFalse(e.start(car, "car"));
    }

    @Test public void areaScattersWithinRangeAndPaysAtTimeout() {
        PickupEvent e = begin(1);
        assertTrue(e.area());
        for (int i = 0; i < e.itemCount(); ++i) {
            assertTrue(Math.abs(e.x(i)) <= 96 && Math.abs(e.z(i)) <= 96);
            assertEquals(.75f, e.y(i), 0);
            car.x = e.x(i);
            car.z = e.z(i);
            e.step(car, 1);
        }
        assertTrue(e.active());
        assertEquals(3, e.collected());
        e.step(car, 57);
        assertEquals(0, e.medal());
        assertEquals(300, e.creditsWon());
        assertEquals(300, e.xpWon());
    }

    @Test public void obstacleCollisionAndTimeoutDoNotSetARecord() {
        PickupEvent e = begin(2);
        car.x = 10;
        e.step(car, .1f);
        assertTrue(e.failed());
        assertTrue(e.hitObstacle());
        assertTrue(e.active());
        assertEquals(.092f, e.frameSeconds(.125f), .00001f);
        for (int i = 0; i < 30; i++) e.frameSeconds(.1f);
        assertEquals(.02f, e.frameSeconds(.1f), .0001f);
        for (int i = 0; i < 38; i++) e.frameSeconds(.1f);
        assertEquals(.1f, e.frameSeconds(.1f), .0001f);
        e.step(car, 2f);
        assertTrue(e.finished());
        assertEquals(300, e.creditsWon());
        assertEquals(5, e.xpWon());
        assertEquals(0, e.record(), 0);
        e.abort();
        begin(2).step(car, 61);
        assertFalse(e.hitObstacle());
        assertTrue(e.failed());
        e.step(car, 2f);
        assertEquals(5, e.xpWon());
        assertEquals(0, e.creditsWon());
        assertEquals(2, e.playCount());
    }

    @Test public void avoidanceTimeThresholdIsInclusive() {
        PickupEvent e = begin(2);
        car.x = 40;
        e.step(car, 44);
        car.x = 80;
        e.step(car, 1);
        assertEquals(0, e.medal());
        assertEquals(45, e.record(), 0);
        assertEquals(300, e.xpWon());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsLockedEvents() {
        profile(CATALOG.replace("locked:false", "locked:true"));
    }
}
