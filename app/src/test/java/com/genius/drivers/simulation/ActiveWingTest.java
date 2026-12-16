package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;

import org.junit.Test;

import static org.junit.Assert.*;

public final class ActiveWingTest {
    private static final float EPS = .0001f;
    private static final float HALF_SQRT_TWO = (float) Math.sqrt(.5);
    private final ActiveWing wing = new ActiveWing();
    private final VehicleState car = new VehicleState(4);

    private DriveCommand step(float kmh, float brake, float seconds) {
        DriveCommand out = new DriveCommand(4);
        wing.step(out, car, kmh / 3.6f, brake, seconds);
        return out;
    }

    private void pose(float lift, float upper, float lower, float drag) {
        assertEquals(lift, wing.rise(), EPS);
        assertEquals(upper, wing.wingDegrees(), EPS);
        assertEquals(lower, wing.spoilerDegrees(), EPS);
        assertEquals(drag, wing.cd(), EPS);
    }

    @Test public void onlyCustomCarUsesTheWingAndResetClearsHistory() {
        assertTrue(ActiveWing.supports("VeyronSS"));
        assertFalse(ActiveWing.supports(null));
        assertFalse(ActiveWing.supports("MazdaMX5"));
        assertFalse(ActiveWing.supports("VeyronSS.drz"));
        pose(0, 0, 0, .388f);
        step(300, 1, 1);
        wing.reset();
        pose(0, 0, 0, .388f);
        step(160, 0, 1);
        pose(0, 0, 0, .388f);
    }

    @Test public void deploymentAndReturnHaveDistinctThresholds() {
        step(179.9f, 1, 1);
        pose(0, 0, 0, .388f);
        step(180, 0, 1);
        pose(.27f, 18, 27, .471f);
        step(415, 0, 1);
        pose(.27f, 18, 27, .471f);
        step(140, 0, 1);
        pose(.27f, 18, 27, .471f);
        step(139, 0, 1);
        pose(0, 0, 0, .388f);
    }

    @Test public void brakeNeedsBothSpeedAndPressureAndLeavesLowerSpoilerDeployed() {
        step(200, 1, 1);
        pose(.27f, 18, 27, .471f);
        step(201, .49f, 1);
        pose(.27f, 18, 27, .471f);
        for (int i = 0; i < 20; ++i) step(201, .5f, .01f);
        pose(.27f, 36.5f, 27, .583f);
        for (int i = 0; i < 19; ++i) step(201, 1, .01f);
        assertTrue(wing.wingDegrees() < 55);
        step(201, 1, .01f);
        pose(.27f, 55, 27, .695f);
        step(201, 0, .4f);
        pose(.27f, 18, 27, .471f);
    }

    @Test public void previewMatchesDriveAndDoesNotLatchHandling() {
        wing.preview(1, .325f);
        pose(.135f, 9, 13.5f, .4295f);
        wing.preview(1, .325f);
        pose(.27f, 18, 27, .471f);
        wing.preview(2, .4f);
        pose(.27f, 55, 27, .695f);
        wing.preview(0, .8f);
        pose(0, 0, 0, .388f);
        wing.preview(1, 1);
        step(160, 0, 1);
        pose(0, 0, 0, .388f);
        step(240, 1, .4f);
        pose(.27f, 55, 27, .695f);
    }

    @Test public void stowedDragOpposesMotionAndScalesWithSpeedSquared() {
        float drag = .5f * 1.225f * 2.07f * .388f * 20 * 20;
        assertEquals(0, step(0, 1, 1).forceZ, 0);
        assertEquals(-drag, step(72, 0, 1).forceZ, .001f);
        assertEquals(-4 * drag, step(144, 0, 1).forceZ, .001f);
        DriveCommand reverse = step(-216, 1, 1);
        assertEquals(9 * drag, reverse.forceZ, .001f);
        assertEquals(0, reverse.forceY, 0);
        pose(0, 0, 0, .388f);
    }

    @Test public void rearLoadAddsToExistingCommandAndAirbrakeIncreasesIt() {
        DriveCommand handling = step(375, 0, 1);
        DriveCommand braking = step(375, 1, .4f);
        assertTrue(handling.forceY < 0 && braking.forceY < handling.forceY);
        assertTrue(handling.forceZ < 0 && braking.forceZ < handling.forceZ);
        assertEquals(1.1382f * braking.forceY, braking.torqueX, .001f);
        float baseRear = .58f * 1.12f * 14 * (375 / 1.609344f);
        assertEquals(300 * 9.81f, baseRear - braking.forceY, 5f);

        DriveCommand out = new DriveCommand(4);
        out.forceY = -1200;
        out.forceZ = 3400;
        out.torqueX = 100;
        out.motorTorque[0] = 600;
        wing.step(out, car, 375 / 3.6f, 1, .01f);
        assertEquals(-1200 + braking.forceY, out.forceY, .001f);
        assertEquals(3400 + braking.forceZ, out.forceZ, .001f);
        assertEquals(100 + braking.torqueX, out.torqueX, .001f);
        assertEquals(600, out.motorTorque[0], 0);
    }

    @Test public void yawAndBankRotateForcesAndRearPitchMoment() {
        DriveCommand flat = step(270, 1, 1);
        car.qw = car.qy = HALF_SQRT_TWO;
        DriveCommand yaw = step(270, 1, 1);
        assertEquals(flat.forceZ, yaw.forceX, .001f);
        assertEquals(flat.forceY, yaw.forceY, .001f);
        assertEquals(0, yaw.forceZ, .001f);
        assertEquals(-flat.torqueX, yaw.torqueZ, .001f);
        car.qy = 0;
        car.qz = HALF_SQRT_TWO;
        DriveCommand bank = step(270, 1, 1);
        assertEquals(-flat.forceY, bank.forceX, .001f);
        assertEquals(0, bank.forceY, .001f);
        assertEquals(flat.forceZ, bank.forceZ, .001f);
        assertEquals(flat.torqueX, bank.torqueY, .001f);
    }

    @Test public void pausedOrInvalidSampleCannotMoveTheWingOrAddForce() {
        step(250, 0, 1);
        assertEquals(0, step(250, 1, 0).forceZ, 0);
        assertEquals(0, step(Float.NaN, 1, .4f).forceY, 0);
        wing.preview(0, -.8f);
        pose(.27f, 18, 27, .471f);
    }
}
