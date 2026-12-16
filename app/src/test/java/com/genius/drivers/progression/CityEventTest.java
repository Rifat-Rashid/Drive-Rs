package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public final class CityEventTest {
    private static JsonValue course(boolean stunt) {
        String shared = "{eventName:sample,title:Sample,level:1,xpReward:200,"
                + "startPosition:[0,1,0,0],goalCenter:[0,1,0],goalSize:[4,2,2],";
        return new JsonReader().parse(shared + (stunt
                ? "eventType:11,rewardType:3,tickets:0,goldFallback:0,numLaps:1,timeLimit:55,"
                + "threshold:[45,50,55],reward:[300,225,150],carOverride:loaner,goalPose:[50,0,0,1,0,0]}"
                : "eventType:1,rewardType:0,tickets:1,goldFallback:1,numLaps:2,timeLimit:0,"
                + "threshold:[30000,25000,20000],reward:[2500,1500,1000],carOverride:null,"
                + "goalPose:[0,0,0,-1,0,0],maxSplineDist:30,driftFlagSpacing:20,driftFlagOffset:32,"
                + "route:[[0,0,0],[0,0,10],[0,0,20],[10,0,20],[20,0,20],[30,0,20],"
                + "[30,0,10],[30,0,0],[20,0,0],[10,0,0],[0,0,0]]}"));
    }

    private static VehicleState at(float x, float z) {
        VehicleState state = new VehicleState(4);
        state.x = x;
        state.y = 1;
        state.z = z;
        return state;
    }

    @Test public void startAndMarkerTransformsUseWorldCoordinates() {
        CityEvent city = new CityEvent(course(false));
        assertNull(city.carOverride());
        assertEquals(1, city.tickets());
        assertEquals(1, city.goldFallback());
        assertEquals(5, city.markerCount());
        float[] pose = new float[4];
        city.spawn(pose);
        assertArrayEquals(new float[]{0,1,0,0}, pose, 0);
        city.markerPose(0, false, pose);
        assertArrayEquals(new float[]{-16,-.5f,0,0}, pose, 0);
        city.markerPose(0, true, pose);
        assertArrayEquals(new float[]{16,-.5f,0,0}, pose, 0);
        float[] goal = new float[6];
        city.goalPose(goal);
        assertArrayEquals(new float[]{0,0,0,-1,0,0}, goal, 0);
    }

    @Test public void onlyCrashSlowsSimulationAndReturnsToNormalAfterHalfASecond() {
        CityEvent city = new CityEvent(course(true));
        assertEquals(.1f, city.frameSeconds(.1f), 0);
        city.begin();
        city.obstacleHit();
        assertEquals(.09175f, city.frameSeconds(.1f), .000001f);
        assertEquals(0, city.frameSeconds(0), 0);
        city.frameSeconds(.1f);
        city.frameSeconds(.1f);
        float low = city.frameSeconds(.1f);
        assertTrue(low > .075f && low < .09175f);
        assertTrue(city.frameSeconds(.1f) > low);
        city.step(2, at(0, 0), 0);
        assertTrue(city.finished());
        assertEquals(.1f, city.frameSeconds(.1f), 0);
        CityEvent drift = new CityEvent(course(false));
        drift.begin();
        drift.obstacleHit();
        assertEquals(.1f, drift.frameSeconds(.1f), 0);
    }

    @Test public void countdownAndLoanerHaveNoEffectOnElapsedTime() {
        CityEvent city = new CityEvent(course(true));
        assertEquals("loaner", city.carOverride());
        assertEquals(0, city.tickets());
        assertEquals(0, city.goldFallback());
        assertEquals(0, city.markerCount());
        assertFalse(city.advanceIntro(1));
        assertEquals(-1, city.countdown());
        assertFalse(city.advanceIntro(1));
        assertEquals(3, city.countdown());
        assertFalse(city.advanceIntro(1.25f));
        assertEquals(2, city.countdown());
        assertFalse(city.advanceIntro(1.25f));
        assertEquals(1, city.countdown());
        city.step(11, at(50, 0), 0);
        assertEquals(55, city.remaining(), 0);
        assertTrue(city.advanceIntro(1.3f));
        assertEquals(0, city.countdown());
        assertEquals(0, city.elapsed(), 0);
    }

    @Test public void driftNeedsMiddleThirdOnEachLapAndPaysOnlyAtFinalCrossing() {
        int[] scores = {19999, 20000, 25000, 30000};
        int[] cash = {500, 1000, 1500, 2500};
        int[] xp = {20, 100, 150, 200};
        for (int tier = 0; tier < scores.length; tier++) {
            JsonValue data = course(false);
            CityEvent city = new CityEvent(data);
            assertTrue(city.advanceIntro(0));
            city.step(.02f, at(0,0), scores[tier]);
            assertEquals(1, city.lap());
            for (int lap = 1; lap <= 2; lap++) {
                assertFalse(city.passedCheckpoint());
                assertEquals(0, city.credits(0));
                assertEquals(0, city.xp());
                for (int i = 1; i <= 10; i++) {
                    JsonValue point = data.require("route").get(i);
                    city.step(.02f, at(point.getFloat(0), point.getFloat(2)), 0);
                    if (i == 4) assertTrue(city.passedCheckpoint());
                }
                assertEquals(2, city.lap());
                assertEquals(.5f * lap, city.progress(), 0);
            }
            assertTrue(city.finished());
            assertEquals(tier, city.medal());
            assertEquals(cash[tier], city.credits(0));
            assertEquals(xp[tier], city.xp());
            assertEquals(tier == 0, city.canRetry(1, 0));
            assertFalse(city.canRetry(0, 0));
            city.begin();
            city.step(.02f, at(0,0), 50000);
            assertEquals(scores[tier], city.score(), 0);
            assertFalse(city.active());
        }
    }

    @Test public void recoveryRequiresOneSecondOutsideOrImmediateVerticalDrop() {
        CityEvent city = new CityEvent(course(false));
        city.begin();
        city.step(1, at(100, 20), 15);
        assertFalse(city.needsRecovery());
        city.step(.02f, at(100, 20), 0);
        assertTrue(city.needsRecovery());
        float[] pose = new float[4];
        assertTrue(city.recover(pose));
        assertArrayEquals(new float[]{30, 2, 20, 180}, pose, .001f);
        assertFalse(city.recover(pose));
        VehicleState car = at(30, 20);
        car.y = -25;
        city.step(.02f, car, 0);
        assertTrue(city.needsRecovery());
        assertEquals(15, city.score(), 0);
    }

    @Test public void timedGoalsUseLocalAxesAndInclusiveMedalTargets() {
        float[] times = {54, 50, 45};
        int[] cash = {150, 225, 300};
        int[] xp = {100, 150, 200};
        for (int i = 0; i < times.length; i++) {
            CityEvent city = new CityEvent(course(true));
            city.begin();
            city.step(times[i]-1, at(51.25f, 0), 5000);
            assertFalse(city.finished());
            city.step(1, at(50, 1.5f), 5000);
            assertTrue(city.finished());
            assertFalse(city.failed());
            assertEquals(0, city.score(), 0);
            assertEquals(i+1, city.medal());
            assertEquals(cash[i], city.credits(1));
            assertEquals(xp[i], city.xp());
            assertTrue(city.canRetry(0, 1));
        }
    }

    @Test public void originalEarlyFailureGivesTimedCashAndFiveXpWithoutMedal() {
        CityEvent city = new CityEvent(course(true));
        VehicleState state = at(10,0);
        city.begin();
        state.grounded[0] = true;
        state.hitLayer[0] = 15;
        state.impactCount = 1;
        state.impactLayer[0] = 19;
        city.step(20, state, 0);
        assertFalse(city.failed());
        state.grounded[1] = true;
        state.hitLayer[1] = 15;
        city.step(.866f, state, 0);
        assertTrue(city.exploding());
        assertEquals(0, city.credits(1));
        city.step(2, state, 0);
        assertTrue(city.finished());
        assertEquals(1, city.hits());
        assertEquals(22.866f, city.elapsed(), .0001f);
        assertEquals(0, city.medal());
        assertEquals(5, city.xp());
        assertEquals(300, city.credits(1));
        assertTrue(city.canRetry(1, 0));
        assertFalse(city.canRetry(0, 0));
    }

    private final com.badlogic.gdx.Preferences save=PlayerProgressTest.memory();

    private PlayerProgress player() {
        return new PlayerProgress(save,new JsonReader().parse(
                "{schemaVersion:1,credits:5000,gold:1,tickets:1,thresholds:[423,872,1347,1851],"
                + "gauges:{car:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4},"
                + "loaner:{currency:CREDITS,cost:90000,powerToWeightRatio:1,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4}},"
                + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1}"));
    }

    @Test public void loanerExistsOnlyWhileTheMatchingAttemptIsOpen() {
        CityEvent city=new CityEvent(course(true));
        PlayerProgress player=player();
        VehicleState state=at(0,0);
        assertFalse(player.enterCity(city,"loaner"));
        assertFalse(player.beginDrive("loaner",state));
        assertTrue(player.enterCity(city,"car"));
        assertFalse(player.enterCity(new CityEvent(course(false)),"car"));
        assertFalse(player.beginDrive("car",state));
        assertTrue(player.beginDrive("loaner",state));
        assertFalse(player.owns("loaner"));
        player.leaveCity();
        assertFalse(player.beginDrive("loaner",state));
        assertTrue(player.beginDrive("car",state));
        assertEquals(5000,player.credits());
        assertEquals(1,player.tickets());
    }

    @Test public void failureIsSettledOnceAndDoesNotBecomeABestTime() {
        PlayerProgress p=player();
        CityEvent attempt=new CityEvent(course(true));
        assertTrue(p.enterCity(attempt,"car"));
        attempt.begin();
        attempt.step(20.866f,at(10,0),0);
        attempt.obstacleHit();
        assertFalse(p.finishCity(attempt,1));
        attempt.step(2,at(10,0),0);
        assertFalse(p.finishCity(new CityEvent(course(true)),1));
        assertTrue(p.finishCity(attempt,1));
        assertFalse(p.finishCity(attempt,1));
        assertFalse(p.enterCity(attempt,"car"));
        p=player();
        assertEquals(5300,p.credits());
        assertEquals(5,p.xp());
        assertEquals(1,p.tickets());
        assertEquals(1,p.gold());
        assertEquals(1,save.getInteger("city.sample.plays",0));
        assertEquals(-1,save.getFloat("city.sample.time",-1),0);
        assertFalse(p.owns("loaner"));
        CityEvent retry=new CityEvent(course(true));
        assertTrue(p.enterCity(retry,"car"));
        retry.begin();
        retry.step(40,at(50,1),0);
        assertTrue(p.finishCity(retry,2));
        assertEquals(40,save.getFloat("city.sample.time",-1),0);
        assertEquals(3,save.getInteger("city.sample.medal",0));
        assertEquals(2,save.getInteger("city.sample.plays",0));
    }

    @Test public void driftChargesAtFinishUsingTicketsBeforeGoldAndKeepsBestScore() {
        PlayerProgress p=player();
        JsonValue rules=course(false);
        CityEvent cancel=new CityEvent(rules);
        assertTrue(p.enterCity(cancel,"car"));
        p.leaveCity();
        for (int points:new int[]{31000,22000}) {
            CityEvent drift=new CityEvent(rules);
            assertTrue(p.enterCity(drift,"car"));
            assertFalse(p.beginDrive("loaner",at(0,0)));
            assertTrue(p.beginDrive("car",at(0,0)));
            assertEquals(points==31000?1:0,p.tickets());
            assertEquals(1,p.gold());
            drift.begin();
            drift.step(.01f,at(0,0),points);
            for (int lap=0;lap<2;lap++) for (int i=1;i<=10;i++) {
                JsonValue point=rules.require("route").get(i);
                drift.step(.01f,at(point.getFloat(0),point.getFloat(2)),0);
            }
            assertTrue(p.finishCity(drift,1));
            p=player();
            assertEquals(31000,p.cityScore(drift),0);
        }
        assertEquals(0,p.tickets());
        assertEquals(0,p.gold());
        assertFalse(p.enterCity(new CityEvent(rules),"car"));
        assertTrue(p.enterCity(new CityEvent(course(true)),"car"));
    }

    @Test public void chassisAndTimeoutAlsoFail() {
        CityEvent city = new CityEvent(course(true));
        VehicleState state = at(10,0);
        city.begin();
        state.impactCount = 1;
        state.impactLayer[0] = 15;
        city.step(.1f, state, 0);
        assertTrue(city.failed());
        city = new CityEvent(course(true));
        city.begin();
        city.step(55.02f, at(0,0), 0);
        assertTrue(city.exploding());
        city.step(2, at(50,0), 0);
        assertTrue(city.finished());
        assertEquals(0, city.remaining(), 0);
        assertEquals(0, city.credits(0));
        assertEquals(5, city.xp());
        assertEquals(0, city.medal());
    }
}
