package com.genius.drivers.simulation;

import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import static com.genius.drivers.simulation.DrivingMath.*;

/** Applies center thrust, ordered velocity changes, aerodynamic load and low-speed spin assist. */
final class BodyControl {
    private final VehicleConfig geometry;
    private final HandlingConfig.Upgrade upgrade;
    private float yawFactor = 0.95f, sideOutput, donutSteer, donutForce;
    private int stuck;

    BodyControl(HandlingConfig config, VehicleConfig geometry) {
        this.geometry = geometry;
        this.upgrade = config.upgrade;
    }

    void step(DriverState s, VehicleState state, DrivingBody body, int rightRear) {
        thrust(s, body);
        resistance(s, body);
        float weight = s.car.alwaysSideFriction ? 1 : s.arcadeForce;
        if (s.brakingByHand()) weight *= 0.5f;
        if (weight > 0 && s.groundedCount > 0) {
            if (s.car.useWheelVectorDriftFriction) {
                lateralGrip(s, body, weight, 0.5f, body.frictionRight);
            }
            DrivingBody.Axis axis = s.drift.active || s.car.applyArcadeForceToCustomVector
                    ? body.frictionRight : body.right;
            lateralGrip(s, body, weight, s.car.useWheelVectorDriftFriction ? 0.5f : 1f, axis);
        } else if (s.role == DriverState.Role.RACER && s.airFrames <= 29) {
            lateralGrip(s, body, weight, 1f,
                    s.car.applyArcadeForceToCustomVector ? body.frictionRight : body.right);
        }
        float down = 1.12f * s.car.downForce;
        body.force(body.up, -(down * (1.12f * s.car.minDownForce) + down * s.mph));
        if (s.groundedCount == 0) {
            float horizontal = (float) Math.sqrt(state.vx * state.vx + state.vz * state.vz);
            body.out.forceY -= geometry.mass * (horizontal > Math.abs(state.vy) ? 5.81f : 10.81f);
        }
        if (s.collisionFrames > 0) body.out.forceY -= geometry.mass * 2.81f;
        donuts(s, body, rightRear);
    }

    private void thrust(DriverState s, DrivingBody body) {
        HandlingConfig.Controller c = s.car;
        boolean ground = s.groundedCount > 0;
        float forward = s.engine.torque * s.throttle;
        float reverse = Math.min(40000f, s.engine.torque * s.brake * (s.mph <= 5f ? 3.4f : 1.6f));
        if (s.forward < 0 && s.engine.gear == 1 && !s.drift.active) forward *= 4;
        if (s.brakingByHand()) {
            reverse *= c.driveTrain == FWD ? 0.2f : c.driveTrain == RWD ? 1e-7f : 0.1f;
        }
        if (s.drift.active) forward *= 0.1f;
        else if (s.mph > 10 && s.entryFactor < 0.5f) {
            float scale = s.forward < 0 ? 0.5f : 0.1f;
            forward *= scale;
            reverse *= scale;
        }
        if (ground && !s.brakingByHand()) {
            boolean custom = s.drift.active ? c.applyArcadeForceToCustomVector : c.useWheelVectorDriftFriction;
            body.force(custom ? body.frictionForward : body.forward, forward);
        }
        if (ground && s.brake > 0.05f && !s.drift.active) {
            if (s.forward <= 5 && s.groundedCount >= 2 && s.engine.gear < 0) {
                body.force(body.forward, -reverse);
            } else body.damp(1f - DT * s.brake * (c.extraBrakePower + c.extraBrakePowerUpgrade), 1f);
        }
        boolean pushing = (s.throttle > 0.75f || s.brake > 0.75f) && s.engine.rpm > 5000;
        if (s.engine.gear != 0 && pushing && s.mph <= 2) ++stuck;
        else if (stuck > 0) --stuck;
        if (stuck >= 101 || (s.mph < 5 && s.groundedCount <= 3 && pushing)) {
            float amount = c.escapeFromNookForce * (c.driveTrain == AWD ? 2f : 1f) * s.engine.power;
            if (s.throttle > 0) body.force(body.forward, amount * s.throttle);
            if (ground && s.brake > 0) body.force(body.forward, -amount * s.brake);
        }
    }

    private static float resistanceFactor(float rate, float mph) {
        return 1f - DT * map(rate * 0.1f, rate, 0, 100f, mph);
    }

    private void resistance(DriverState s, DrivingBody body) {
        HandlingConfig.Controller c = s.car;
        float rate = c.angularFrictionY;
        if (s.drift.duration < 2 && (s.handbrakeStart || s.buffered)) rate = c.handbrakeAngularFriction;
        else if (s.drift.active) rate = c.driftAngularFriction;
        float factor = resistanceFactor(rate, s.mph);
        if (s.player() && s.directionDot < 0.55f && !s.brakingByHand() && !s.donut) {
            rate = map(s.drift.active ? c.driftAngularFriction : c.angularFrictionY,
                    2.5f, 0.55f, 0, s.directionDot);
            if (rate < 0) rate = 1;
            if (s.entryFactor < 0.5f && s.drift.counterSteering >= 1 && s.throttle > 0.5f) rate *= 2.5f;
            factor = 1f - DT * rate;
        }
        yawFactor = mix(yawFactor, factor, 0.1f);
        float pitchRoll = resistanceFactor(c.angularFrictionXZ, s.mph);
        body.out.wx *= pitchRoll;
        body.out.wy *= yawFactor;
        body.out.wz *= pitchRoll;
        float linear = resistanceFactor(s.groundedCount == 0 ? c.airDrag * 0.5f : c.airDrag, s.mph);
        body.damp(linear, linear);
    }

    private void lateralGrip(DriverState s, DrivingBody body, float weight, float scale, DrivingBody.Axis axis) {
        HandlingConfig.Controller c = s.car;
        if (s.drift.active) {
            float delta = Math.abs(s.frictionDelta);
            if (delta > 5f) scale = 0.2f;
            if (delta > 0.1f && !s.easy()) scale = bounded(0.05f, 1f, 5f, 0.1f, delta);
        }
        if (s.brakingByHand() && s.throttle < 0.5f) scale = 0.1f;
        float lo = Math.max(1e-6f, c.sideFrictionMin * weight);
        float hi = Math.max(1e-5f, c.sideFrictionMax * weight);
        float strength = clamp(mix(lo, hi, 1f - s.mph / s.almostMax), lo, hi);
        if (s.drift.active) strength = c.driftSideFriction;
        else if (s.donut && c.donutSideFriction > 0) strength = c.donutSideFriction;
        sideOutput = mix(sideOutput, scale * strength, c.sideFrictionInterpolation);
        axis.scaleVelocity(body.out, sideOutput);
    }

    private void donuts(DriverState s, DrivingBody body, int rightRear) {
        HandlingConfig.Controller c = s.car;
        boolean eligible = ((c.isDriftCar || (upgrade != null && upgrade.driftWheels))
                && s.engine.horsepower >= 120) || (s.pro() && s.role != DriverState.Role.TRAFFIC);
        if (eligible && c.driveTrain != FWD && s.absSteering > 0.5f && s.throttle > 0.9f
                && s.mph <= (c.driveTrain == AWD ? 25 : 19) && s.engine.gear >= 0
                && s.handbrake < 0.5f && !s.drift.active) {
            s.donuts = Math.min(s.donuts + 1, c.maxDonuts);
        } else if (s.donuts > 0) --s.donuts;
        s.donut = eligible && s.role != DriverState.Role.RACER && s.donuts > c.donutThreshold;
        if (!s.donut) return;
        donutSteer = mix(donutSteer, s.steering, STEER_EASE);
        float target = -s.throttle * donutSteer * c.donutPower * (2000f + 5f * s.engine.currentHp())
                * (c.driveTrain == RWD ? 1.667f : 0.69f);
        donutForce = mix(donutForce, target, 0.075f);
        body.forceAt(rightRear, body.right, donutForce);
    }
}
