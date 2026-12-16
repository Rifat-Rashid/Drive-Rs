package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.util.Random;

/** Waypoint driver for forward races with authored speed samples.
 * The caller runs the actual vehicle simulation and resolves front linecasts. */
public final class RaceOpponent {
    /** The first traffic segment beyond the last racing waypoint, in world metres. */
    public static final class Exit {
        private final float[] point, next;
        private final float[][] choices;

        public Exit(JsonValue course) {
            if (course.getInt("numLaps") != 1)
                throw new IllegalArgumentException("Expected a point-to-point race");
            point = vector(course.require("exitPoint"));
            next = course.has("exitNext") ? vector(course.get("exitNext")) : null;
            JsonValue alternatives = course.get("exitChoices");
            choices = new float[alternatives == null ? 0 : alternatives.size][];
            for (int i = 0; i < choices.length; i++) choices[i] = vector(alternatives.get(i));
            if (next == null && choices.length == 0 && course.getInt("finPoint") >= course.require("route").size - 1)
                throw new IllegalArgumentException("Missing steering segment at finish");
        }

        private static float[] vector(JsonValue data) {
            float[] v = data.asFloatArray();
            if (v.length != 3 || !Float.isFinite(v[0] + v[1] + v[2]))
                throw new IllegalArgumentException("Invalid exit waypoint");
            return v;
        }
    }

    private final CircuitRace race;
    private final int slot, sensorMask;
    private final Random random;
    private final float maxMph, maxSteer, targetAngle, angleScale, ease;
    private final float offsetLimit, offsetStep, offsetEase, avoidanceOffset, bufferTime;
    private final float rayLength, rayOffsetX, rayOffsetZ, brakeDistance, reverseDistance;
    private final Exit exit;
    private final float modelLimit, cornerLimit;
    private final boolean includeInclines;
    private float[] exitNext;
    private int current = -1, previous = -1, entered = -1, direction, hitFrames;
    private float offset, desiredOffset, avoidanceTime, hitDistance;
    private float speedLimit = 60, steering, throttle, brake, extraBrake = .15f;
    private boolean autoReverse, shiftToDrive, onExit;
    private float fx, fy, fz, rx, ry, rz;

    public RaceOpponent(CircuitRace race, int slot, String racerName) {
        this(race, slot, racerName, new Random());
    }

    public RaceOpponent(CircuitRace race, int slot, String racerName, Random random) {
        this(race, slot, racerName, random, null);
    }

    public RaceOpponent(CircuitRace race, int slot, String racerName, Random random, Exit exit) {
        if (slot <= 0 || slot >= race.fieldSize()) throw new IllegalArgumentException("Opponent slot");
        if (exit == null && race.world) throw new IllegalArgumentException("Missing open-route exit");
        this.race = race;
        this.slot = slot;
        this.random = random;
        this.exit = exit;
        JsonValue car = race.profile(racerName);
        maxMph = car.getFloat("maxSpeed");
        if (race.hasSpeedSamples()) {
            modelLimit = cornerLimit = 0;
            includeInclines = false;
        } else {
            modelLimit = maxMph + (2 * random.nextFloat() - 1);
            cornerLimit = car.getFloat("cornerSpeed") + (random.nextFloat() - .5f);
            includeInclines = car.getBoolean("includeInclinesInCornerAngle");
            if (!(cornerLimit > 0)) throw new IllegalArgumentException("Opponent corner speed");
        }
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
        onExit = false;
        exitNext = null;
        previous = entered = -1;
        steering = throttle = brake = avoidanceTime = 0;
        extraBrake = .15f;
        autoReverse = shiftToDrive = false;
        hitFrames = direction = 0;
    }

    /** Reuse the selected model, but discard the previous run's steering and speed history. */
    public void restart() {
        current = previous = entered = -1;
        onExit = autoReverse = shiftToDrive = false;
        hitFrames = direction = 0;
        speedLimit = 60;
        steering = throttle = brake = avoidanceTime = 0;
        extraBrake = .15f;
    }

    private void varyOffset() {
        float delta = (2 * random.nextFloat() - 1) * offsetLimit * offsetStep;
        desiredOffset = Math.max(-offsetLimit, Math.min(offsetLimit, desiredOffset + delta));
    }

    private void waypoint(int point) {
        previous = current;
        current = point;
        reconsiderOffset();
    }

    private void reconsiderOffset() {
        if (random.nextFloat() > .95f && race.elapsed() > 10 && race.rank(slot) >= .05f)
            varyOffset();
    }

    private void advanceTarget() {
        // A world route has no seam. Its driver can enter the first traffic
        // segment within the waypoint radius, before crossing the goal box.
        if (exit != null && current == race.pointCount() - 1) {
            onExit = true;
            exitNext = exit.choices.length > 0 ? exit.choices[random.nextInt(exit.choices.length)] : exit.next;
            reconsiderOffset();
        } else waypoint(race.next(current));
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
        float[] a = onExit ? exit.point : race.point(current);
        float[] b;
        if (onExit) b = exitNext != null ? exitNext : a;
        else if (exit != null && current == race.pointCount() - 1) b = exit.point;
        else b = race.point(race.next(current));
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float avoid = 0;
        if (avoidanceTime > 0) {
            float side = (a[0]-car.x)*rx + (a[1]-car.y)*ry + (a[2]-car.z)*rz;
            avoid = side > 0 ? avoidanceOffset : -avoidanceOffset;
        }
        offset += offsetEase * (desiredOffset + avoid - offset);
        float length = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        float lateral = length > 1e-5f ? offset / length : 0;
        float alpha = race.segmentAlpha(slot);
        float x = a[0] + dx*alpha - dz*lateral - car.x;
        float y = a[1] + dy*alpha - car.y;
        float z = a[2] + dz*alpha + dx*lateral - car.z;
        float angle = (float)Math.toDegrees(Math.atan2(x*rx + y*ry + z*rz, x*fx + y*fy + z*fz));
        steering = Math.max(-1, Math.min(1, angle * angleScale / targetAngle)) * ease;
        if (forward < 0) steering = -steering;
        float mph = (float)Math.sqrt(car.vx*car.vx + car.vy*car.vy + car.vz*car.vz) * 2.23694f;
        if (!race.hasSpeedSamples()) race.modelSpeed(slot, modelLimit, cornerLimit, bend(), mph);
        speedLimit = race.speedLimitMph(slot, speedLimit);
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
        if (!onExit) advance(car, x*x + y*y + z*z);
    }

    private float bend() {
        if (onExit || current + 2 >= race.pointCount()) return 0;
        float[] a = race.point(current), b = race.point(current+1), c = race.point(current+2);
        float first = turn(a, b, c);
        return current + 3 < race.pointCount() ? .5f * (first + turn(b, c, race.point(current+3))) : first;
    }

    private float turn(float[] a, float[] b, float[] c) {
        float x = b[0]-a[0], y = includeInclines ? b[1]-a[1] : 0, z = b[2]-a[2];
        float u = c[0]-b[0], v = includeInclines ? c[1]-b[1] : 0, w = c[2]-b[2];
        float length = (float)Math.sqrt((x*x + y*y + z*z)*(u*u + v*v + w*w));
        if (length < 1e-15f) return 0;
        float dot = Math.max(-1, Math.min(1, (x*u + y*v + z*w) / length));
        return (float)Math.toDegrees(Math.acos(dot));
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
        // Only a multi-lap event can reacquire an earlier waypoint across the seam.
        boolean canWrap = exit == null && race.laps() > 1;
        if (closest != current && closest != previous && (canWrap || closest > current)) {
            float nearestDistance = race.distanceSquared(car, closest);
            if (nearestDistance < distanceSquared) {
                waypoint(closest);
                advanceTarget();
                if (onExit) return;
                distanceSquared = nearestDistance;
            }
        }
        if (distanceSquared > race.waypointRadius * race.waypointRadius) entered = -1;
        else if (entered != current) {
            advanceTarget();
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
