package com.genius.drivers.simulation;

import com.genius.drivers.physics.VehicleState;
import static com.genius.drivers.simulation.DrivingMath.*;

/** State shared between stages of a single player's fixed update. */
final class DriverState {
    enum Role { PLAYER, TRAFFIC, RACER }
    final HandlingConfig.Controller car;
    final Powertrain engine;
    final DriftControl drift;
    private final Damper throttleFilter = new Damper(), brakeFilter = new Damper();
    private final Damper steerFilter = new Damper(), assistFilter = new Damper();
    private final Damper frictionFilter = new Damper(), sideFilter = new Damper();

    SuperDriftController.Mode mode = SuperDriftController.Mode.SIMCADE;
    Role role = Role.PLAYER;
    boolean racing, driftZone;
    boolean tilt;
    float rawSteering, rawBrake, rawHandbrake, accelerate;
    float steering, absSteering, throttle, brake, handbrake, handbrakeTime;
    boolean handbrakeOn, handbrakeStart, buffered;
    int brakeFrames;
    float mph, forward, side, prevSide, directionDot, tiltAngle;
    float reverseEntry = 1f, entryFactor = 1f, entryTime;
    float frictionAngle, frictionDelta, steerAngle, steerLimit, steerScale;
    float simForce, arcadeForce;
    float wheelSpeed, slipRatio, slip, forwardSlip, rearSlip;
    int groundedCount, airFrames, donuts, collisionFrames;
    boolean donut;
    float almostMax, tractionControl;

    DriverState(HandlingConfig config) {
        car = config.controller;
        engine = new Powertrain(config);
        drift = new DriftControl(config);
        almostMax = engine.topSpeed * 0.9f;
    }

    boolean easy() {
        return mode == SuperDriftController.Mode.ARCADE;
    }

    boolean player() {
        return role == Role.PLAYER;
    }

    boolean pro() {
        return mode == SuperDriftController.Mode.SIM;
    }

    boolean brakingByHand() {
        return handbrakeOn || buffered;
    }

    /** Frame-driven target refresh. This step has a different clock from the wheel solver. */
    void vectors(float frameSeconds) {
        float target = drift.active ? -drift.direction * car.driftAngle : 0;
        float time = drift.active ? car.driftAngleInterpolation : car.driftAngleInterpolationWhenDriving;
        frictionAngle = frictionFilter.follow(target, time, frameSeconds);
        if (car.useWheelVectorDriftFriction) frictionAngle = frictionFilter.value = steerAngle;
        frictionDelta = target - frictionAngle;
    }

    void controls() {
        handbrakeOn = handbrake >= 0.5f;
        buffered = handbrake < 0.23f && brakeFrames > 0;
        handbrakeStart = handbrakeOn && handbrakeTime < 1.5f;
        handbrake = rawHandbrake;
        steering = rawSteering;
        tractionControl = car.tractionControl;
        if (player() && easy()) tractionControl = driftZone ? car.stockTractionControl : 1.2f;
        if (easy()) {
            float eased = assistFilter.follow(player() && drift.active ? rawSteering : 0, car.steerSpeed, DT);
            if (drift.active && directionDot < 0.9f) {
                steering = 0.33f * eased + (drift.direction == 1 ? -0.7f : 0.7f);
            }
        }
        absSteering = Math.abs(steering);
        engine.step(this);
        boolean returning = absSteering < 0.05f;
        float time = returning ? car.wheelReturnSpeed : car.steerSpeed;
        if (!player()) time = returning ? 0.01f : 0.02f;
        if (drift.recovery > 0) time *= 1.2f;
        if (steerLimit > car.maxSteerAngle && !easy()) time *= 2f;
        steerFilter.follow(steering, tilt ? 0.05f : time, DT);
        throttle = throttleFilter.follow(accelerate, car.throttleSpeed, DT);
        brake = brakeFilter.follow(rawBrake, car.throttleSpeed, DT);
    }

    void sample(VehicleState state, DrivingBody body, float smoothedDelta) {
        float vx = state.vx, vy = state.vy, vz = state.vz;
        float speed = (float) Math.sqrt(vx*vx + vy*vy + vz*vz);
        mph = speed * 2.23694f;
        forward = body.forward.component(vx, vy, vz);
        side = body.right.component(vx, vy, vz);
        prevSide = sideFilter.follow(side, car.cachedGaugeTime, DT);
        float x = body.forward.x, y = body.forward.y, z = body.forward.z;
        tiltAngle = (float) Math.atan2(y, Math.sqrt(x*x + z*z)) * DEG;
        if (player()) {
            directionDot = engine.gear < 0 ? 1f
                    : speed > 1e-5f ? body.forward.dot(vx / speed, vy / speed, vz / speed) : 0f;
            reverseEntry(smoothedDelta);
        }
        simForce = map(car.simulationForceMin, car.simulationForceMax,
                car.arcadeEndMPH, car.arcadeStartMPH, mph);
        arcadeForce = map(car.arcadeForceMin, car.arcadeForceMax,
                car.arcadeStartMPH, car.arcadeEndMPH, mph);
        steeringLimit(smoothedDelta);
    }

    private void reverseEntry(float smoothedDelta) {
        entryFactor = bounded(0.2f, car.reverseEntryMaxFriction, 0f, 0.55f, directionDot);
        reverseEntry = 1f;
        if (directionDot <= 0.55f && mph >= 10f && !donut) {
            reverseEntry = Math.max(0.5f, entryFactor);
            if (entryFactor < 0.6f) {
                entryTime += smoothedDelta;
                if (entryTime > 3) entryFactor = reverseEntry = 1f;
            } else entryTime = 0;
        } else entryTime = 0;
    }

    private void steeringLimit(float smoothedDelta) {
        float base = car.maxSteerAngle;
        float high = car.steerScaleAtHighSpeed;
        steerScale = engine.gear < 0 ? 1f : clamp(mix(high, 1f, 1f - mph / almostMax), high, 1f);
        float driftScale = car.steerScaleWhileDrifting;
        if (drift.active) {
            if (car.driveTrain == AWD) driftScale *= 0.65f;
            if (drift.counterSteering == 0) {
                steerScale *= 0.75f;
                driftScale *= 0.75f;
            }
            if (car.steerScaleWhileDrifting > 0.01f) steerScale = Math.max(steerScale, driftScale);
        }
        steerScale = Math.max(0.5f, steerScale);
        float target = base;
        if (handbrakeOn) {
            target += 20;
            handbrakeTime += smoothedDelta;
            if (handbrakeTime > 0.5f) brakeFrames = car.handbrakeBufferFrames;
        } else handbrakeTime = 0;
        if (entryFactor > 0.5f && brakeFrames > 0) --brakeFrames;
        if (brakeFrames > 0 && (throttle > 0.5f || brake > 0.5f)) brakeFrames = 0;
        if (buffered) target += 20;
        if (drift.active) {
            if (drift.counterSteering > 0 && entryFactor < 0.9f) {
                target = bounded(base, 100f, 0.9f, 0.5f, entryFactor);
            } else if (drift.counterSteering == 0 && !brakingByHand()) {
                if (pro()) target = 0.9f * base;
                else if (!easy()) target = 0.75f * base;
            }
        }
        steerLimit = mix(steerLimit, target, STEER_EASE);
        steerAngle = steerFilter.value * (player() ? steerLimit : base);
    }

    float wheelAngle(boolean left) {
        float u = steerFilter.value;
        if (drift.active && drift.counterSteering >= 1) u *= car.driftCounterSteerScale;
        if (u == 0) return 0f;
        float denominator = car.ackermanAngle + ((u > 0) == left ? 0.75f : -0.75f);
        float angle = (float) Math.atan(2.55f / denominator) * DEG;
        return (steerLimit * steerScale * RAD * 2.55f) * (u * angle);
    }
}
