package com.genius.drivers.simulation;

import static com.genius.drivers.simulation.DrivingMath.*;

/** Drift entry, recovery, transition and the two eased forces at the rear contact assembly. */
final class DriftControl {
    private final HandlingConfig.Drift f;
    private final Damper yawFilter = new Damper();
    private int memory, switchFrames;
    private float timeClear;
    float increment, gauge, pressure, inertia, duration, score, currentScore, lastScore, bestScore;
    float lateral, longitudinal;
    int direction, counterSteering, recovery;
    boolean active;

    DriftControl(HandlingConfig config) {
        f = config.drift;
    }

    void step(DriverState s, DrivingBody body, int rightRear, float frameDelta) {
        increment = 0;
        boolean wasActive = active;
        float omega = body.out.wy;
        float ability = s.car.driftAbility;
        if (s.handbrake > 0.5f) memory = 100;
        float decay = 1f - DT * f.driftDamper;
        if (memory > 0) {
            --memory;
            decay = 1f;
        }
        boolean driftWheels = s.car.driftWheelsActive;
        if (s.car.isDriftCar || driftWheels || s.pro()) {
            updateGauges(s, omega, ability);
        }
        if (s.forwardSlip > (driftWheels ? 0.65f : 0.75f)) {
            if (driftWheels) ability *= f.driftWheelUpgradeScale >= 2f ? 1.2f : f.driftWheelUpgradeScale;
            if (s.throttle > 0.75f && s.mph >= 30 && s.absSteering > 0.25f) {
                gauge += DT * 2 * ability * s.throttle * s.forwardSlip;
            }
            if (s.brake > 0.9f) gauge += DT * 10 * ability * f.brakeScale * s.forwardSlip;
            if (s.handbrake > 0.75f) gauge += DT * 20 * ability * s.forwardSlip;
        }
        float gaugeDelta = DT * pressure + DT * inertia;
        gauge = Math.min(s.car.maxDriftGauge, gauge + gaugeDelta);
        if ((gaugeDelta > 0.01f || wasActive) && s.throttle > 0.5f && gauge >= 0.5f) {
            gauge += DT * s.throttle * ability;
        }
        if (gauge > DT * f.driftDamperTime) gauge -= DT * f.driftDamperTime;

        int sign = omega < 0 ? -1 : 1;
        if (wasActive) {
            duration += DT;
            timeClear = 0;
            decayDrift(s, omega, decay);
            if (sign == direction && direction * s.steering >= 0) counterSteering = 0;
            else ++counterSteering;
            if (sign != direction && switchFrames == 0) {
                if (s.handbrake > 0.9f || s.brake > 0.9f || (gauge >= 1f && f.autoTransition)) {
                    direction = -direction;
                    counterSteering = 0;
                    switchFrames = 100;
                } else exit(s);
            }
            float earned = ability * s.rearSlip;
            this.increment = earned;
            score += earned;
            currentScore += earned;
            if (s.brakingByHand() || s.brake > 0.5f) recovery = 0;
        } else {
            duration = 0;
            timeClear += frameDelta;
            if (s.absSteering < 0.25f) gauge *= decay;
            if (s.slip < 0.25f) gauge *= decay;
            if (Math.abs(s.side) < 0.975f) gauge *= decay;
            if (timeClear > 1f) score = 0;
        }
        // This gate reads the selected traction setting, before the race wheel torque cap.
        if (s.player() && s.racing && s.tractionControl <= 2) {
            gauge *= decay;
            gauge *= decay;
        }
        if (switchFrames > 0) --switchFrames;
        if (recovery > 0) --recovery;
        if (!wasActive) {
            if (s.role != DriverState.Role.RACER && Math.abs(omega) > 0.5f
                    && s.throttle > 0.5f && gauge >= 1 && recovery == 0) {
                active = true;
                direction = sign;
                counterSteering = 0;
            }
            return;
        }
        if (gauge < 0.5f) exit(s);
        // This force pair uses the entry snapshot, including the final tick of a drift.
        applyForces(s, body, rightRear, ability);
    }

    private void updateGauges(DriverState s, float omega, float ability) {
        float prevYaw = yawFilter.follow(omega, s.car.cachedGaugeTime, DT);
        if (s.mph > f.inertiaDriftMinMPH) {
            float scale = f.inertiaScale * s.mph / (1.33f * f.inertiaDriftMinMPH);
            if (s.side > 0.1f) inertia += DT * ability * scale * Math.abs(s.side - s.prevSide);
            if (Math.abs(omega) > 0.1f) inertia += DT * ability * scale * Math.abs(omega - prevYaw);
        }
        inertia = Math.min(f.maxInertia, inertia * (1f - DT * f.inertiaDamper));
        if (s.mph > f.pressureDriftMinMPH) {
            pressure += DT * ability * Math.abs(s.side) * f.pressureScale * f.inertiaDriftMinMPH
                    / (1.033f * s.mph);
        }
        pressure = Math.min(f.maxPressure, pressure * (1f - DT * f.pressureDamper));
    }

    private void decayDrift(DriverState s, float omega, float k) {
        if (s.mph < f.driftMinMPH) {
            gauge *= k;
            if (s.throttle < 0.5f) gauge *= k;
            if (s.absSteering < 0.25f) gauge *= k;
        }
        boolean lowSide = Math.abs(s.side) < 0.975f;
        boolean lowYaw = Math.abs(omega) < 0.5f;
        if (lowSide) gauge *= k;
        if (lowYaw) gauge *= k;
        if (lowSide && lowYaw) {
            gauge *= k;
            if (s.throttle < 0.5f) gauge *= k;
            if (s.mph < 30) gauge *= k;
            if (s.absSteering < 0.25f) gauge *= k;
            if (s.slip < 0.25f) gauge *= k;
        }
    }

    private void exit(DriverState s) {
        active = false;
        counterSteering = 0;
        gauge *= f.driftTransitionScale;
        pressure *= f.driftTransitionScale;
        inertia *= f.driftTransitionScale;
        yawFilter.value = inertia;
        recovery = s.car.driftRecoveryMax;
        bestScore = Math.max(bestScore, currentScore);
        lastScore = currentScore;
        currentScore = 0;
        if (!s.brakingByHand() && s.brake < 0.5f) gauge *= 0.5f;
    }

    private void applyForces(DriverState s, DrivingBody body, int wheel, float ability) {
        float scale = s.car.driftPowerScale;
        if (s.car.driveTrain == AWD) scale *= s.car.awdTorqueSplitToRear;
        if (s.car.driveTrain == FWD) scale *= 0.1f;
        float base = ability * scale * s.throttle * s.engine.driftHp(f);
        float side = -base * direction;
        if (s.handbrake > 0.5f) side *= 0.25f;
        if (s.mph < 30) side *= bounded(0.5f, 1f, 0, 30, s.mph);
        if (s.entryFactor < 0.6f) side *= bounded(0.5f, 1f, 0.2f, 0.6f, s.entryFactor);
        if (s.mph < f.slowDriftThreshold) {
            side *= Math.max(f.driftMinPower, s.mph / f.slowDriftThreshold * f.slowDriftPowerScale);
        }
        lateral = mix(lateral, side, f.driftForceEase);
        longitudinal = mix(longitudinal, base * s.car.forwardDriftPowerScale, f.driftForceEase);
        body.forceAt(wheel, body.right, lateral);
        body.forceAt(wheel, body.forward, longitudinal);
    }
}
