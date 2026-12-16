package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import static com.genius.drivers.simulation.DrivingMath.*;

final class WheelControl {
    private static final class Wheel {
        final Damper side = new Damper(), forward = new Damper();
        float savedBrake, speed, slipRatio;
        float grip = 1f, nextGrip = 1f;
        boolean front, offRoad, onRoad, water, grounded;
        boolean nextOffRoad, nextOnRoad, nextWater;

        void refresh(boolean hit, float rpm, float radius, float mph) {
            grounded = hit;
            water = hit && nextWater;
            if (hit) {
                grip = nextGrip;
                offRoad = nextOffRoad;
                onRoad = nextOnRoad;
            }
            speed = Math.abs(radius * 6.28318548f * rpm * 60f * 0.621371f) / 1000f;
            // At standstill the ratio is undefined. It is only used in greater-than comparisons.
            slipRatio = speed / mph;
        }
    }

    private final VehicleConfig geometry;
    private final HandlingConfig config;
    private final Wheel[] wheels;
    final int fl, fr, rl, rr;

    WheelControl(HandlingConfig config, VehicleConfig geometry) {
        this.config = config;
        this.geometry = geometry;
        if (config.wheels.length != geometry.count) throw new IllegalArgumentException("Inconsistent wheel count");
        wheels = new Wheel[geometry.count];
        int frontLeft = -1, frontRight = -1, rearLeft = -1, rearRight = -1;
        for (int i = 0; i < wheels.length; ++i) {
            Wheel w = wheels[i] = new Wheel();
            w.front = geometry.wheelZ[i] > 0;
            w.side.value = geometry.sidewaysStiffness[i];
            w.forward.value = geometry.forwardStiffness[i];
            w.slipRatio = config.wheels[i].slipRatio;
            boolean left = geometry.wheelX[i] < 0;
            if (w.front) {
                if (left && frontLeft < 0) frontLeft = i;
                if (!left && frontRight < 0) frontRight = i;
            } else {
                if (left && rearLeft < 0) rearLeft = i;
                if (!left && rearRight < 0) rearRight = i;
            }
        }
        if (frontLeft < 0 || frontRight < 0 || rearLeft < 0 || rearRight < 0) {
            throw new IllegalArgumentException("Missing primary wheel mount");
        }
        fl = frontLeft;
        fr = frontRight;
        rl = rearLeft;
        rr = rearRight;
    }

    void surface(int index, float grip, boolean offRoad, boolean onRoad, boolean water) {
        Wheel w = wheels[index];
        w.nextGrip = grip;
        w.nextOffRoad = offRoad;
        w.nextOnRoad = onRoad;
        w.nextWater = water;
    }

    void step(DriverState s, VehicleState state, DrivingBody body) {
        HandlingConfig.Controller c = s.car;
        DriveCommand out = body.out;
        out.steerDegrees[fl] = s.wheelAngle(true);
        out.steerDegrees[fr] = s.wheelAngle(false);
        float power = s.engine.power;
        if (s.mph > s.engine.topSpeed) power *= 0.01f;
        power *= s.simForce;
        float front, rear;
        if (c.driveTrain == AWD) {
            float axle = power / (wheels.length / 2);
            front = axle * (1f - c.awdTorqueSplitToRear);
            rear = axle * c.awdTorqueSplitToRear;
        } else if (c.driveTrain == RWD) {
            front = power * 0.5f * c.rwdTorqueSplitToFront;
            rear = power * 0.5f * (1f - c.rwdTorqueSplitToFront);
        } else {
            front = power * 0.5f * (1f - c.fwdTorqueSplitToRear);
            rear = power * 0.5f * c.fwdTorqueSplitToRear;
        }
        if (s.donuts > c.donutThreshold) {
            front *= 2f;
            rear *= 2f;
        }
        if (s.drift.active) {
            float multiplier = 1f + c.driftAbility * config.drift.extraDriftTorque;
            front *= multiplier;
            rear *= multiplier;
        }

        // Two-wheel drive samples its primary pair before refresh. AWD accumulates after refresh.
        int left = c.driveTrain == FWD ? fl : rl, right = c.driveTrain == FWD ? fr : rr;
        if (c.driveTrain == AWD) {
            s.wheelSpeed = s.slipRatio = 0;
        } else {
            s.wheelSpeed = (wheels[left].speed + wheels[right].speed) * 0.5f;
            s.slipRatio = (wheels[left].slipRatio + wheels[right].slipRatio) * 0.5f;
        }
        s.groundedCount = 0;
        s.forwardSlip = s.slip = s.rearSlip = 0;
        for (int i = 0; i < wheels.length; ++i) {
            Wheel w = wheels[i];
            command(i, s, body, state.rpm[i], w.front ? front : rear);
            grip(i, s, body);
            w.refresh(state.grounded[i], state.rpm[i], geometry.radius[i], s.mph);
            if (c.driveTrain == AWD) {
                s.wheelSpeed += w.speed;
                s.slipRatio += w.slipRatio;
            }
            if (!w.grounded) continue;
            ++s.groundedCount;
            float forward = Math.abs(state.forwardSlip[i]);
            float sideways = Math.abs(state.sidewaysSlip[i]);
            if (c.driveTrain == AWD || i == left || i == right) {
                s.slip += forward + sideways;
                s.forwardSlip += forward;
            }
            if (i == rl || i == rr) s.rearSlip += sideways;
        }
        if (c.driveTrain == AWD) {
            s.wheelSpeed /= wheels.length;
            s.slipRatio /= wheels.length;
        }
        int n = c.driveTrain == AWD ? wheels.length : 2;
        s.slip /= n;
        s.forwardSlip /= n;
        s.airFrames = s.groundedCount == 0 ? s.airFrames + 1 : 0;
    }

    private void command(int i, DriverState s, DrivingBody body, float rpm, float axleTorque) {
        Wheel w = wheels[i];
        HandlingConfig.Wheel wc = config.wheels[i];
        float threshold = s.tractionControl;
        if (s.player() && s.racing) threshold = Math.min(threshold, 2f);
        if (s.entryFactor < 0.4f) threshold = Math.min(threshold, 3f);
        float motor = axleTorque * s.throttle;
        if (rpm > 1000 && w.slipRatio > threshold) motor /= w.slipRatio;
        float brake = s.brake * s.simForce;
        boolean reverse = s.engine.gear < 0;
        if (brake > 0.05f && !reverse) w.savedBrake = s.car.brakeTorque * brake;
        if (brake >= 0.1f && reverse) {
            w.savedBrake = 0;
            motor = -axleTorque * brake * 1.05f;
            if (rpm < -1000 && w.slipRatio > threshold) motor /= w.slipRatio;
            if (brake > 0.1f && s.mph > config.engine.maxReverseSpeed) {
                w.savedBrake = 100;
                motor = 1e-7f;
                body.damp(0.993f, 1f);
            }
        }
        if (s.throttle > 0.1f && brake < 0.1f) w.savedBrake = 0;
        if (s.car.autoHandbrake && s.mph < 5f && s.engine.gear == 0) {
            w.savedBrake = s.car.handbrakeTorque;
        } else if (!w.front && s.handbrake > 0.1f) {
            w.savedBrake = s.handbrake * s.car.handbrakeTorque;
        }
        if (!w.front) {
            if (s.handbrakeOn) w.savedBrake = s.handbrake * s.car.handbrakeTorque;
            if (s.buffered) w.savedBrake = s.car.handbrakeTorque;
            if (s.brakingByHand()) motor = 1e-7f;
        }
        body.out.brakeTorque[i] = w.savedBrake;
        body.out.motorTorque[i] = motor;
        body.out.wheelDamping[i] = !reverse && s.engine.forwardSpeed < 0 && rpm < 0
                ? wc.changeDirectionWheelDamping : Math.abs(motor) < 1 ? wc.idleWheelDamping : wc.activeWheelDamping;
    }

    private void grip(int i, DriverState s, DrivingBody body) {
        Wheel w = wheels[i];
        HandlingConfig.Wheel wc = config.wheels[i];
        HandlingConfig.Controller c = s.car;
        float factor = 1f;
        if (w.grounded && w.offRoad && !w.water) {
            if (!wc.SPECIAL_OFFROAD_WHEEL) {
                factor *= w.grip;
                if (!w.onRoad && s.tiltAngle >= wc.steepHillAngle) {
                    factor *= wc.steepHillFrictionScale;
                    float drag = 1f - DT * (s.tiltAngle / wc.steepHillAngle) * wc.steepHillDrag;
                    body.damp(drag, drag);
                }
            }
        } else if (w.water) {
            factor *= wc.waterFrictionScale;
            if (s.mph > 30) body.damp(1f - DT * 0.01f, 1f - DT * 0.01f);
        }

        float weight = c.useInterpolatedDriftFriction ? (s.drift.gauge - 1.95f) / -1.95f
                : s.drift.active ? 0 : 1;
        float side = w.front ? mix(c.minFrontSideFriction, c.maxFrontSideFriction, weight)
                : mix(c.minRearSideFriction, c.maxRearSideFriction, weight);
        float forward = w.front ? mix(c.minFrontForwardFriction, c.maxFrontForwardFriction, weight)
                : mix(c.minRearForwardFriction, c.maxRearForwardFriction, weight);
        if (!w.front && s.donuts > c.donutThreshold) side = wc.donutFriction;
        boolean override = s.buffered && s.mph >= 30;
        if (override) side = forward = (w.front ? 1f : 0.5f) * wc.handbrakeFriction;
        float camber = (w.front ? c.frontCamberTuning : c.rearCamberTuning) * 0.0125f;
        float correction = Math.max(camber, -0.2f);
        float entry = w.front ? 1f : s.reverseEntry;
        side = factor * side * entry + Math.min(-camber, 0.2f);
        forward = w.front ? factor * forward + correction
                : factor * (forward + (override ? 0f : correction)) * entry;
        body.out.sidewaysStiffness[i] = stiffness(w.side, side, c);
        body.out.forwardStiffness[i] = c.useDynamicForwardFriction ? stiffness(w.forward, forward, c)
                : w.forward.value;
    }

    private static float stiffness(Damper channel, float target, HandlingConfig.Controller c) {
        target = Math.max(0.15f, target);
        return c.useSmoothDampTireFriction ? channel.follow(target, c.wheelFrictionInterpolationTime, DT)
                : target;
    }
}
