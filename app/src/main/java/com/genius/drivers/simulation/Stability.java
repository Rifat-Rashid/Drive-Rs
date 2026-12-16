package com.genius.drivers.simulation;

import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import static com.genius.drivers.simulation.DrivingMath.*;

final class Stability {
    private final VehicleConfig geometry;
    private final WheelControl wheels;
    private boolean directionsReady;
    private float velocityY, velocityW = 1f, lastYaw;

    Stability(VehicleConfig geometry, WheelControl wheels) {
        this.geometry = geometry;
        this.wheels = wheels;
    }

    void step(DriverState s, VehicleState state, DrivingBody body) {
        HandlingConfig.Controller c = s.car;
        float horizontal = s.collisionFrames > 0 ? 0.5f : 1;
        bar(state, body, wheels.fl, wheels.fr, c.antiRollFrontHorizontal * horizontal);
        bar(state, body, wheels.rl, wheels.rr, c.antiRollRearHorizontal * horizontal);
        if (c.antiRollVertical != 0) {
            float vertical = c.antiRollVertical * (s.collisionFrames > 0 ? 3f : 1f);
            bar(state, body, wheels.fl, wheels.rl, vertical);
            bar(state, body, wheels.fr, wheels.rr, vertical);
        }
        if (s.groundedCount > 0) steerHelper(s, body);
    }

    private float travel(VehicleState state, int i) {
        return state.grounded[i] ? (-state.localHitY[i] - geometry.radius[i]) / geometry.suspensionDistance[i] : 1f;
    }

    private void bar(VehicleState state, DrivingBody body, int left, int right, float stiffness) {
        float force = (travel(state, left) - travel(state, right)) * stiffness;
        if (state.grounded[left]) body.forceAt(left, body.up, -force);
        if (state.grounded[right]) body.forceAt(right, body.up, force);
    }

    /** Normalized quaternion lerp between two local rotations around the up axis. */
    private float steeringError(DriverState s, DrivingBody body) {
        float target = clamp(body.out.wy * clamp(s.forward, -1, 1) * DEG / 3f, -45, 45);
        float half = target * RAD * 0.5f;
        float y = mix(velocityY, (float) Math.sin(half), 20f * DT);
        float w = mix(velocityW, (float) Math.cos(half), 20f * DT);
        float length = (float) Math.sqrt(y*y + w*w);
        velocityY = y / length;
        velocityW = w / length;
        half = body.out.steerDegrees[wheels.fl] * RAD * 0.5f;
        float steerY = (float) Math.sin(half);
        float steerW = (float) Math.cos(half);
        float dot = Math.min(1, Math.abs(steerY * velocityY + steerW * velocityW));
        if (dot > 0.999999f) return 0;
        return (steerY > velocityY ? 2f : -2f) * (float) Math.acos(dot) * DEG;
    }

    private void steerHelper(DriverState s, DrivingBody body) {
        HandlingConfig.Controller c = s.car;
        boolean reverse = s.engine.gear < 0;
        float min = c.steerAssistMinMPH;
        if (min > 1 && s.mph < (reverse ? 0.25f * min : min)) return;
        if (!directionsReady) {
            directionsReady = true;
            return;
        }
        float yaw = body.yawDegrees();
        float error = steeringError(s, body);
        boolean custom = s.drift.active && c.useCustomDriftSteer;
        boolean traction = s.player() && !s.drift.active && s.tractionControl < 2;
        float fraction = min > 1 && s.mph < min ? s.mph / min : 1f;
        float angular = (custom ? c.driftSteerAngular : c.steerHelperAngularVelStrength) * fraction;
        if (s.player() && !s.drift.active && !s.easy()) angular *= bounded(1f, 1.133f, 100f, 0, s.mph);
        if (traction) angular *= bounded(1f, s.pro() ? 1.2f : s.easy() ? 1.5f : 1.4f, 40f, 70f, s.mph);
        if (s.buffered) angular = 1.2f * (c.handbrakeSteerAngular > 0 ? c.handbrakeSteerAngular : c.driftSteerAngular);
        if (s.player() && s.brake > 0.66f) angular *= 0.66f + 0.34f * (1f - s.brake);
        if (s.directionDot < 0 && !reverse && s.throttle > 0.5f) angular *= 0.15f;
        float demand = s.brake + s.absSteering;
        float multiplier = demand > 1 ? 200f * demand : 100f;
        body.yawTorque(angular * error * multiplier * clamp(s.forward, s.drift.active ? -1 : -10, 10));

        float delta = yaw - lastYaw;
        lastYaw = yaw;
        if (s.brakingByHand() || Math.abs(delta) >= 10 || s.directionDot <= 0) return;
        float linear = custom ? c.driftSteerLinear : c.steerHelperLinearVelStrength;
        if (traction) linear = s.pro() ? 0.05f : s.easy() ? 0.61f : 0.33f;
        if (s.drift.counterSteering >= 1) linear *= 0.33f;
        float angle = 0.5f * linear * fraction * delta * RAD;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float x = body.out.vx, z = body.out.vz;
        body.out.vx = cos * x + sin * z;
        body.out.vz = -sin * x + cos * z;
    }
}
