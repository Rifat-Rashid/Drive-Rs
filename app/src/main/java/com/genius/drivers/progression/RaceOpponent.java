package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.util.Random;

/** Circuit AI for the forward, multi-lap courses with authored speed samples.
 * The caller runs the actual vehicle simulation and resolves front linecasts. */
public final class RaceOpponent {
    private final CircuitRace race;
    private final int slot, sensorMask;
    private final Random random;
    private final float maxMph, maxSteer, targetAngle, angleScale, ease;
    private final float offsetLimit, offsetStep, offsetEase, avoidanceOffset, bufferTime;
    private final float rayLength, rayOffsetX, rayOffsetZ, brakeDistance, reverseDistance;
    private int current = -1, previous = -1, entered = -1, direction, hitFrames;
    private float offset, desiredOffset, avoidanceTime, hitDistance;
    private float speedLimit = 60, steering, throttle, brake, extraBrake = .15f;
    private boolean autoReverse, shiftToDrive;
    private float fx, fy, fz, rx, ry, rz;

    public RaceOpponent(CircuitRace race, int slot, String racerName) {
        this(race, slot, racerName, new Random());
    }

    public RaceOpponent(CircuitRace race, int slot, String racerName, Random random) {
        if (slot <= 0 || slot >= race.fieldSize()) throw new IllegalArgumentException("Opponent slot");
        this.race = race;
        this.slot = slot;
        this.random = random;
        JsonValue car = race.profile(racerName);
        maxMph = car.getFloat("maxSpeed");
        maxSteer = car.getFloat("maxSteerAngle");
        targetAngle = car.getFloat("maxTargetAngle");
        angleScale = car.getFloat("ANGLE_SCALE");
        ease = car.getFloat("virtuaSteeringEase");
        offsetLimit = .5f * car.getFloat("racerMaxOffset");
        offsetStep = car.getFloat("offsetStep");
        offsetEase = car.getFloat("dynamicOffsetEase");
        avoidanceOffset = car.getFloat("avoidanceOffset");
        bufferTime = car.getFloat("avoidanceBufferTime");
        rayLength = car.getFloat("raycastLength");
        rayOffsetX = car.getFloat("rayOffsetX");
        rayOffsetZ = car.getFloat("rayOffsetZ");
        sensorMask = car.getInt("raycastLayerMask");
        brakeDistance = car.getFloat("brakeDistance");
        reverseDistance = car.getFloat("reverseDistance");
        if (!(maxMph > 0 && maxSteer > 0 && targetAngle > 0 && ease > 0 && ease <= 1
                && offsetEase > 0 && offsetEase <= 1 && rayLength > 0 && brakeDistance > 0))
            throw new IllegalArgumentException("Opponent profile");
    }

    private void axes(VehicleState car) {
        float x = car.qx, y = car.qy, z = car.qz, w = car.qw;
        fx = 2 * (x*z + w*y);
        fy = 2 * (y*z - w*x);
        fz = 1 - 2 * (x*x + y*y);
        rx = 1 - 2 * (y*y + z*z);
        ry = 2 * (x*y + w*z);
        rz = 2 * (x*z - w*y);
    }

    /** Run after placing the body on the grid or recovering it on the course.
     * Pick the nearest point in front of the vehicle, independently of its race rank. */
    public void reset(VehicleState car) {
        axes(car);
        float best = Float.MAX_VALUE;
        int found = -1;
        for (int i = 0; i < race.pointCount(); i++) {
            float[] p = race.point(i);
            if ((p[0]-car.x)*fx + (p[1]-car.y)*fy + (p[2]-car.z)*fz < 0) continue;
            float distance = race.distanceSquared(car, i);
            if (distance < best) {
                best = distance;
                found = i;
            }
        }
        if (current < 0) {
            offset = desiredOffset = race.initialOffset(slot);
            if (offset == 0) varyOffset();
            if (found >= 0) race.startOpponent(slot, found);
        }
        current = found;
        previous = entered = -1;
        steering = throttle = brake = avoidanceTime = 0;
        extraBrake = .15f;
        autoReverse = shiftToDrive = false;
        hitFrames = direction = 0;
    }

    private void varyOffset() {
        float delta = (2 * random.nextFloat() - 1) * offsetLimit * offsetStep;
        desiredOffset = Math.max(-offsetLimit, Math.min(offsetLimit, desiredOffset + delta));
    }

    private void waypoint(int point) {
        previous = current;
        current = point;
        if (random.nextFloat() > .95f && race.elapsed() > 10 && race.rank(slot) >= .05f)
            varyOffset();
    }

    /** World line segment [start X,Y,Z,end X,Y,Z]. Returns the original layer mask.
     * Use the body bounds measured at spawn and exclude the casting car. */
    public int frontSensor(VehicleState car, float boundsWidth, float boundsLength, float[] out) {
        axes(car);
        float side = direction * boundsWidth * rayOffsetX;
        float front = boundsLength * rayOffsetZ;
        out[0] = car.x + fx * front + rx * side;
        out[1] = car.y + fy * front + ry * side;
        out[2] = car.z + fz * front + rz * side;
        out[3] = out[0] + fx * rayLength + rx * side;
        out[4] = out[1] + fy * rayLength + ry * side;
        out[5] = out[2] + fz * rayLength + rz * side;
        return sensorMask;
    }

    /** Pass the distance from the most recent frontSensor start before step.
     * An absent hit or NaN lets the previous detection expire. */
    public void frontHit(float metres) {
        if (metres >= 0 && Float.isFinite(metres)) {
            hitDistance = metres;
            hitFrames = 6;
        }
    }

    /** One control update per AI tick. The smoothing constants are per update. */
    public void step(VehicleState car, float dt) {
        if (!(dt >= 0 && Float.isFinite(dt))) throw new IllegalArgumentException("Time step");
        if (dt == 0) return;
        if (current < 0) reset(car);
        axes(car);
        float forward = car.vx*fx + car.vy*fy + car.vz*fz;
        shiftToDrive = false;
        if (!race.active() || race.finished(slot) || current < 0) {
            throttle = steering = 0;
            brake = forward > 4 ? 1 : 0;
            return;
        }

        direction = direction == 1 ? -1 : direction + 1;
        if (hitFrames > 0) hitFrames--;
        float[] a = race.point(current), b = race.point(race.next(current));
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float avoid = 0;
        if (avoidanceTime > 0) {
            float side = (a[0]-car.x)*rx + (a[1]-car.y)*ry + (a[2]-car.z)*rz;
            avoid = side > 0 ? avoidanceOffset : -avoidanceOffset;
        }
        offset += offsetEase * (desiredOffset + avoid - offset);
        float lateral = offset / (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        float alpha = race.segmentAlpha(slot);
        float x = a[0] + dx*alpha - dz*lateral - car.x;
        float y = a[1] + dy*alpha - car.y;
        float z = a[2] + dz*alpha + dx*lateral - car.z;
        float angle = (float)Math.toDegrees(Math.atan2(x*rx + y*ry + z*rz, x*fx + y*fy + z*fz));
        steering = Math.max(-1, Math.min(1, angle * angleScale / targetAngle)) * ease;
        if (forward < 0) steering = -steering;
        speedLimit = race.speedLimitMph(slot, speedLimit);
        float mph = (float)Math.sqrt(car.vx*car.vx + car.vy*car.vy + car.vz*car.vz) * 2.23694f;
        int demand = CircuitRace.driveDemand(mph, speedLimit);
        throttle = demand > 0 ? 1 : 0;
        brake = demand < 0 ? 1 : 0;
        if (Math.abs(angle) > race.angleBrakeThreshold && mph > .5f * speedLimit)
            throttle = brake = .25f;
        if (hitFrames > 0) obstacle(mph, forward);
        else {
            if (avoidanceTime > 0) avoidanceTime -= dt;
            extraBrake = .15f;
        }
        advance(car, x*x + y*y + z*z);
    }

    private void obstacle(float mph, float forward) {
        avoidanceTime = bufferTime;
        throttle = .1f;
        float level = Math.max(0, Math.min(1, (mph - 30) / 60));
        if (hitDistance > brakeDistance * (1 + 1.5f * level)) return;
        throttle = 0;
        extraBrake = mph > .5f * speedLimit || hitDistance < .5f * brakeDistance ? .6f : .15f;
        if (forward > 5) {
            brake = hitDistance > .55f * brakeDistance ? .5f : 1;
            autoReverse = false;
        } else if (hitDistance < reverseDistance) {
            brake = .25f;
            autoReverse = true;
        } else {
            shiftToDrive = true;
            brake = forward < -1 ? .9f : .15f;
            autoReverse = false;
        }
    }

    private void advance(VehicleState car, float distanceSquared) {
        int closest = race.nearest(car, current, false);
        if (closest != current && closest != previous) {
            float nearestDistance = race.distanceSquared(car, closest);
            if (nearestDistance < distanceSquared) {
                waypoint(closest);
                waypoint(race.next(current));
                distanceSquared = nearestDistance;
            }
        }
        if (distanceSquared > race.waypointRadius * race.waypointRadius) entered = -1;
        else if (entered != current) {
            waypoint(race.next(current));
            entered = current;
        }
    }

    public float steering() { return steering; }
    public float throttle() { return throttle; }
    public float brake() { return brake; }
    public float extraBrakePower() { return extraBrake; }
    public boolean autoReverse() { return autoReverse; }
    /** Request first gear only if the engine is reversing. */
    public boolean shiftToDrive() { return shiftToDrive; }
    public int targetWaypoint() { return current; }
    public float maxSteerDegrees() { return maxSteer; }
    /** Nominal prefab rating. The authored speed spline sets the actual target. */
    public float maxMph() { return maxMph; }
    public float speedLimitMph() { return speedLimit; }
}
