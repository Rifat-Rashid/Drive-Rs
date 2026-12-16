package com.genius.drivers.simulation;

import org.junit.Test;

import static org.junit.Assert.*;

/** Exercise the transmission without loading native libraries or vehicle assets. */
public final class RaceFieldTest {
    private static DriverState car() {
        HandlingConfig config = new HandlingConfig();
        config.controller.maxMPH = 120;
        config.controller.horsePower = 180;
        HandlingConfig.Engine engine = config.engine;
        engine.numGears = 2;
        engine.gearRatios = new float[]{0, 3, 2};
        engine.maxReverseSpeed = 18;
        engine.finalDriveRatio = 3;
        engine.minRPM = 900;
        engine.maxRPM = 6000;
        engine.shiftUpRPM = 5000;
        engine.rpm = engine.engineRPM = 1200;
        engine.rpmGaugeEnginePercent = 1;
        engine.rpmEaseSpeed = 10;
        engine.gearChangeTimeMilliseconds = 200;
        engine.powerCurve = engine.torqueCurve = new Curve(new float[]{0}, new float[]{1},
                new float[]{0}, new float[]{0});
        return new DriverState(config);
    }

    @Test public void brakingAtRestOnlyEngagesReverseForPlayer() {
        DriverState player = car(), cpu = car();
        player.brake = cpu.brake = .25f;
        cpu.engine.raceTransmission(cpu, false, false);
        for (int i = 0; i < 50; i++) {
            player.engine.step(player);
            cpu.engine.step(cpu);
        }
        assertEquals(-1, player.engine.gear);
        assertEquals(0, cpu.engine.gear);
        assertFalse(player.engine.power > 0);
        assertEquals(0, cpu.engine.torque, 0);
    }

    @Test public void neutralHoldInhibitsLaunchAndStopsAfterFinishing() {
        DriverState cpu = car();
        cpu.throttle = 1;
        cpu.engine.rpm = cpu.engine.engineRpm = 5500;
        cpu.engine.raceTransmission(cpu, true, false);
        cpu.engine.step(cpu);
        assertEquals(0, cpu.engine.gear);
        cpu.engine.raceTransmission(cpu, false, false);
        cpu.engine.step(cpu);
        assertEquals(1, cpu.engine.gear);
        cpu.engine.raceTransmission(cpu, true, false);
        cpu.engine.step(cpu);
        assertEquals(0, cpu.engine.gear);
        assertEquals(0, cpu.engine.power, 0);
    }

    @Test public void returnToDriveRequestsNeutralOnlyFromReverse() {
        DriverState cpu = car();
        cpu.engine.gear = 1;
        cpu.engine.raceTransmission(cpu, false, true);
        assertEquals(1, cpu.engine.gear);
        cpu.engine.gear = -1;
        cpu.engine.raceTransmission(cpu, false, false);
        assertEquals(-1, cpu.engine.gear);
        cpu.engine.raceTransmission(cpu, false, true);
        assertEquals(0, cpu.engine.gear);
    }
}
