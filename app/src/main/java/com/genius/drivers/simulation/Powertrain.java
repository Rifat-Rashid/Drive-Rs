package com.genius.drivers.simulation;

import static com.genius.drivers.simulation.DrivingMath.*;

/** Automatic transmission, rev gauge, stock compressor and the two distinct drive outputs. */
final class Powertrain {
    private enum Action { NEUTRAL, REVERSING, BRAKING, ACCELERATING }

    private final HandlingConfig.Engine engine;
    private final HandlingConfig.Upgrade upgrade;
    private final HandlingConfig.Turbo turbo;
    private final float massFactor, shiftMillis, shiftUpRpm;
    final float topSpeed, horsepower;
    private final float[] speeds;
    private boolean stoppedReversing;
    private boolean holdNeutral;
    private Action action = Action.NEUTRAL;
    private float horsepowerOutput;
    private int cooldown;
    private float turboRpm, turboPressure, turboRatio, turboHorsepower, turboTorque, timeAtMaxPressure;
    int gear;
    float rpm, rpmScale, engineRpm, changingMillis, bounce;
    float power, torque, forwardSpeed;

    Powertrain(HandlingConfig config) {
        engine = config.engine;
        upgrade = config.upgrade;
        turbo = config.turbo;
        HandlingConfig.Controller car = config.controller;
        massFactor = car.useCustomMassIncrease ? car.massIncrease : 1.4f;
        topSpeed = car.maxMPH + (upgrade == null ? 0f : upgrade.totalMPH);
        horsepower = engine.horsepower == 0 ? car.horsePower : engine.horsepower;
        horsepowerOutput = horsepower;
        shiftMillis = engine.gearChangeTimeMilliseconds == 0 ? 200 : engine.gearChangeTimeMilliseconds;
        shiftUpRpm = engine.shiftUpRPM == 1f ? 0.77f * engine.maxRPM : engine.shiftUpRPM;
        speeds = new float[engine.numGears + 1];
        float range = (topSpeed + 0.1f) / engine.numGears;
        for (int i = 0; i < speeds.length; ++i) {
            speeds[i] = engine.useCustomGearSpeeds ? engine.gearSpeeds[i] : range * i;
        }
        rpm = engine.rpm;
        rpmScale = engine.rpmScale;
        engineRpm = engine.engineRPM;
        bounce = engine.bounceBack;
        if (turbo != null) {
            turboRpm = turbo.rpm;
            turboPressure = turbo.pressure;
            turboRatio = turbo.rpmScale;
        }
    }

    float currentHp() {
        if (upgrade == null) return horsepower;
        return turbo == null ? horsepower + upgrade.totalHorsepower : horsepowerOutput;
    }

    float driftHp(HandlingConfig.Drift f) {
        if (upgrade == null) return horsepower;
        float extra = upgrade.totalHorsepower + turboHorsepower;
        return horsepower + extra * map(f.extraHorsepowerMax, f.extraHorsepowerMin, 0, 1000, extra);
    }

    float boostPressure() {
        return turboPressure;
    }

    float turboRpmScale() { return turboRatio; }
    float turboTimeAtMaxPressure() { return timeAtMaxPressure; }
    float currentHorsepowerOutput() { return horsepowerOutput; }

    private void updateTurbo(float throttle, float hp, float nm) {
        turboRpm = Math.min(turbo.maxRPM, (turboRpm + rpm * turbo.speed * throttle)
                * (1f - DT * turbo.friction));
        float loss = 1f - DT * turbo.pressureDamper;
        float pressure = turboPressure + turbo.speed * DT * turbo.pressureCoefficient * 1.2f * turboRatio;
        pressure *= loss;
        if (throttle < 0.5f) pressure *= loss;
        turboPressure = Math.min(pressure, turbo.maxPressure);
        timeAtMaxPressure = turboPressure > 0.9f ? timeAtMaxPressure + DT : 0f;
        turboRatio = turboRpm / turbo.maxRPM;
        float k = 1f;
        if (upgrade != null) {
            k = map(upgrade.maxHorsepowerScale, upgrade.minHorsepowerScale,
                    upgrade.horsepowerScaleThreshold, upgrade.horsepowerScaleMaxHP,
                    Math.min(hp, upgrade.horsepowerScaleMaxHP));
        }
        float load = k * turboRatio;
        if (turbo.usePSI || turbo.usePercentage) {
            turboHorsepower = load * turbo.powerIncreasePercentage / 100f * hp;
            turboTorque = load * turbo.torqueIncreasePercentage / 100f * nm;
        } else {
            turboHorsepower = load * turbo.maxHorsepower;
            turboTorque = load * turbo.maxTorque;
        }
    }

    /** The racer control system blocks pedal-triggered reverse, including during obstacle avoidance. */
    void raceTransmission(DriverState state, boolean holdNeutral, boolean requestDrive) {
        state.role = DriverState.Role.RACER;
        this.holdNeutral = holdNeutral;
        if (requestDrive && gear < 0) shift(0, state);
    }

    /** The engine reads the last filtered pedals and motion sample, before this tick's filtering. */
    void step(DriverState s) {
        float t = s.throttle;
        float b = s.brake;
        float hp = horsepower + (upgrade == null ? 0 : upgrade.totalHorsepower);
        float nm = engine.engineTorque + (upgrade == null ? 0 : upgrade.totalTorque);
        if (turbo != null) updateTurbo(t, hp, nm);
        forwardSpeed = s.forward;
        if (t > 0.001f && t > b) action = Action.ACCELERATING;
        else if (b > 0.001f && b > t && gear != -1) action = Action.BRAKING;
        else if (t < 0.001f && b < 0.001f) action = Action.NEUTRAL;

        if (holdNeutral) gear = 0;
        if (s.role != DriverState.Role.RACER && action == Action.BRAKING && b > 0.1f && forwardSpeed < 5 && gear != -1) {
            stoppedReversing = false;
            shift(-1, s);
        } else if (action == Action.REVERSING) {
            if (b < 0.1f) stoppedReversing = true;
            if (stoppedReversing && b > 0.5f) shift(0, s);
        } else if (action == Action.NEUTRAL && gear == -1 && s.mph < 5) {
            shift(0, s);
        }

        float limit = gear < 0 ? engine.maxReverseSpeed : speeds[gear] * engine.shiftUpSpeedScale;
        if (changingMillis > 0) changingMillis -= 1000f * DT;
        if (cooldown > 0) --cooldown;
        if (gear == 0) {
            // An optional launch clutch couples a low-speed, high-output engine
            // before the usual neutral rev threshold. Stock profiles omit it.
            float engage = engine.launchRPM > 0 ? engine.launchRPM : 0.72f * engine.maxRPM;
            pump(s, engine.launchRPM > 0 ? 0.014f * engage : 40f + 0.12f * currentHp());
            updateRpm(engineRpm);
            power = torque = 0;
            if (rpm > engage && s.handbrake < 0.5f
                    && (action != Action.NEUTRAL || forwardSpeed != 0)) {
                shift(1, s);
            }
            return;
        }
        if (gear == -1 && action == Action.ACCELERATING) shift(1, s);
        pump(s, 10f + 0.05f * currentHp());
        float gearSpeed = gear < 0 ? engine.maxReverseSpeed : speeds[gear];
        float speedRpm = s.mph / gearSpeed * engine.maxRPM;
        float wheelRpm = s.wheelSpeed / gearSpeed * engine.maxRPM;
        if (s.slipRatio > 2) wheelRpm /= 0.5f * s.slipRatio;
        boolean atLimit = s.mph > gearSpeed;
        float target = weightedRpm(s, speedRpm, wheelRpm);
        if (engine.launchRPM > 0 && gear == 1 && action == Action.ACCELERATING) {
            // Slip under load until the rolling driveline catches up, then
            // leave the measured road/wheel blend in sole control.
            target = Math.max(target, engine.minRPM + t * (engine.launchRPM - engine.minRPM));
        }
        updateRpm(target);

        // Shifts can change the ratio immediately, while the old speed cut remains for this step.
        if (gear >= 0) {
            if (rpm >= shiftUpRpm && s.mph > limit && s.handbrake < 0.5f) {
                if (gear < engine.numGears && (action != Action.NEUTRAL || forwardSpeed != 0)) {
                    shift(forwardSpeed <= 0 ? 1 : gear + 1, s);
                }
            } else if (s.mph < 0.5f * limit && cooldown == 0) {
                boolean keepFirst = gear == 1 && (rpm > 500 || (engine.numGears == 1 && s.accelerate > 0.25f));
                if (!keepFirst) shift(gear - 1, s);
            }
        }
        if (turbo != null) {
            hp += turbo.usePSI ? turboHorsepower : turbo.currentHorsepowerOutput2;
            nm += turbo.usePSI ? turboTorque : turbo.currentTorqueOutput2;
        }
        horsepowerOutput = hp;
        float ratio = (3.2f / engine.finalDriveRatio) * (gear < 0 ? 2.5f : engine.gearRatios[gear]);
        power = engine.powerCurve.at(rpmScale) * (engine.horsePowerScale * MPH_SCALE * massFactor * hp * ratio);
        torque = engine.torqueCurve.at(rpmScale) * (MPH_SCALE * engine.torqueScale * massFactor * nm * ratio);
        if (changingMillis > 0 && gear > 0) {
            power *= 0.1f;
            torque *= 0.1f;
        }
        if ((gear == -1 ? forwardSpeed <= 0 : forwardSpeed >= 0) && atLimit) {
            power *= 0.01f;
            torque *= 0.01f;
        }
    }

    private float weightedRpm(DriverState s, float speedRpm, float wheelRpm) {
        if (s.entryFactor < 0.75f) {
            return engineRpm * 0.2f + speedRpm * 0.1f + wheelRpm * 0.9f;
        }
        if (engine.numGears != 1 && (s.drift.active || s.donut || s.directionDot < 0)) {
            return engineRpm * 0.4f + speedRpm * 0.2f + wheelRpm * 0.4f;
        }
        float engineWeight = engine.rpmGaugeEnginePercent;
        if (upgrade != null && rpm < 0.69f * engine.maxRPM) engineWeight += upgrade.rpmPercentBoost;
        return engineRpm * engineWeight + speedRpm * engine.rpmGaugeMPHPercent
                + wheelRpm * engine.rpmGaugeWheelPercent;
    }

    private void shift(int target, DriverState s) {
        if (holdNeutral || changingMillis > 0 || ((gear == 1 || gear == 2) && s.donuts > s.car.donutThreshold)) return;
        gear = target;
        if (gear == -1) {
            action = Action.REVERSING;
            stoppedReversing = false;
        }
        if (gear != 1) changingMillis = shiftMillis;
        cooldown = engine.gearWaitTime;
        engineRpm *= engine.engineRPMGearChangeScale;
    }

    private void pump(DriverState s, float force) {
        if (upgrade != null && rpm < 0.69f * engine.maxRPM) force += upgrade.rpmBoost;
        if (action == Action.ACCELERATING) engineRpm += force * s.throttle;
        else if (gear == -1) engineRpm += force * s.brake;
        if (engineRpm > engine.maxRPM + 500f) engineRpm = engine.maxRPM;
        engineRpm *= 0.995f;
    }

    void updateRpm(float target) {
        if (target >= engine.maxRPM) {
            target = engine.maxRPM;
            if (bounce < 1f) bounce = engine.bounceBackRPM;
        }
        rpm = mix(rpm, Math.max(target, engine.minRPM) - bounce, engine.rpmEaseSpeed * DT);
        rpmScale = rpm / engine.maxRPM;
        bounce *= engine.bounceBackDamping;
    }
}
