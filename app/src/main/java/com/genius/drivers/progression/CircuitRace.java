package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.util.Arrays;

/**
 * Forward circuits and point-to-point races. Slot zero is the player. The remaining
 * slots stay in spawn order even when their race positions change.
 * Positions use Unity world coordinates and headings in degrees.
 */
public final class CircuitRace {
    private static final float[] CLASS_REWARD = {2000, 1600, 1400, 1200, 1100, 1000};
    private static final float[] PLACE_REWARD = {1.2f, 1.1f, 1, .7f, .6f};
    private static final float[] PLACE_XP = {1, .75f, .5f, .33f, .25f};
    private static final double NUMBER_SECONDS = 1.25;
    private static final double START_SECONDS = 3 * NUMBER_SECONDS + .01;

    private static final class Racer {
        int index, lap = 1, recovery = -1, place;
        float cachedDistance, segmentAlpha, gridOffset, rank, metres, stalled, outside, reversing, warning;
        float modelTargetMph, cornerFloorMph;
        boolean checkpoint, inGoal, finished;
    }

    public final boolean world;
    private final String name;
    private final int sourceId, level, start, finish, laps, raceClass, secondaryClass, baseXp, speedCount;
    private final float spacing, lateral, adjustment, rubberBand, multiplier, maxDistance;
    private final float cornerAngleMultiplier, cornerSpeedAdjustment;
    private final float length, flyDistance, flySpeed, flyHeight, flySeconds;
    private final float raceDistance, checkpointOffset;
    private final int divisions;
    private final float[][] path, gridPoses, markerPoses;
    private final float[] arc, goalCenter, goalSize;
    private final float forwardX, forwardY, forwardZ, rightX, rightZ;
    private final String[][] classes;
    private final JsonValue opponentProfiles;
    final float waypointRadius, angleBrakeThreshold;
    private final Racer[] field;
    private double elapsed, intro;
    private int attempt = -1;
    private boolean started;

    public CircuitRace(JsonValue race, JsonValue route) {
        this(race, route, null);
    }

    /** Supply the matching spline poses for a precomputed world grid and smoke sites. */
    public CircuitRace(JsonValue race, JsonValue route, JsonValue poses) {
        if (race.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Race data version");
        name = race.getString("name");
        sourceId = race.getInt("sourceId", 0);
        start = race.getInt("startPoint");
        finish = race.getInt("finPoint");
        laps = race.getInt("numLaps");
        // A single-lap world route can also cross a track.
        world = laps == 1 && (race.has("raceDistance") || !race.getBoolean("isTrack", true));
        level = world ? 0 : race.getInt("level");
        speedCount = Math.min(route.size, race.getInt("speedCount", route.size));
        raceClass = race.getInt("performanceClass");
        secondaryClass = race.getInt("secondaryPerformanceClass");
        baseXp = race.getInt("xpReward");
        multiplier = race.getFloat("raceRewardMultiplier");
        float override = race.getFloat("cpuSpacingOverride");
        spacing = override < 6 ? race.getFloat("cpuSpacing") : override;
        lateral = race.getFloat("cpuLateralOffset");
        maxDistance = race.getFloat("maxSplineDist");
        rubberBand = race.getFloat("maxRubberBanding");
        int difficulty = race.getInt("raceDifficulty", 1);
        adjustment = race.getFloat("maxMPHAdjustment2")
                + (difficulty == 0 ? -10 : difficulty == 2 ? 5 : difficulty == 3 ? 20 : 0);
        cornerSpeedAdjustment = difficulty == 0 ? -5 : difficulty == 2 ? 5 : difficulty == 3 ? 7.5f : 0;
        cornerAngleMultiplier = speedCount > 0 ? 0 : race.getFloat("cornerAngleMultiplier");
        if (start < 0 || start + 2 >= finish || finish >= route.size || route.size < 8
                || speedCount < 0 || (!world && (finish != route.size - 1 || laps < 2 || level < 1)))
            throw new IllegalArgumentException("Invalid race endpoints");
        path = new float[route.size][];
        int index = 0;
        for (JsonValue point : route) {
            float[] row = point.asFloatArray();
            if (row.length != 4 || !Float.isFinite(row[3])) throw new IllegalArgumentException("Waypoint data");
            path[index++] = row;
        }
        // World routes retain all the raw waypoints for ranking and recovery. Arc zero
        // is at the event start. Only circuits include the closing chord.
        arc = new float[path.length + (world ? 0 : 1)];
        int origin = world ? start : 0;
        for (int i = origin; i < arc.length - 1; i++) arc[i+1] = arc[i] + chord(i);
        for (int i = origin - 1; i >= 0; i--) arc[i] = arc[i+1] - chord(i);
        length = world ? arc[finish] : arc[path.length];
        // The open marker spline ends one point before the actual goal.
        raceDistance = world ? race.getFloat("raceDistance", arc[finish-1]) : race.getFloat("totalMetres");
        checkpointOffset = race.getFloat("checkpointOffset");
        divisions = (int)(raceDistance / race.getFloat("checkpointSpacingNew"));
        flyDistance = Math.min(race.getFloat("flyByLength"), raceDistance);
        flySpeed = race.getFloat("camSpeed");
        flyHeight = race.getFloat("flyByYOffset");
        flySeconds = race.getFloat("flyByTime");
        goalCenter = race.require("goalCenter").asFloatArray();
        goalSize = race.require("goalSize").asFloatArray();
        int count = race.getInt("numOpponents");
        JsonValue groups = race.require("opponentClasses");
        opponentProfiles = race.get("opponentProfiles");
        waypointRadius = race.getFloat("waypointRadius", Float.NaN);
        angleBrakeThreshold = race.getFloat("splineAngleBrakeThreshold", Float.NaN);
        if (!(length > 0) || count < 1 || baseXp < 0 || divisions < 1
                || !(checkpointOffset > 0 && raceDistance / divisions >= 32)
                || goalCenter.length != 3 || goalSize.length != 3 || groups.size != CLASS_REWARD.length
                || raceClass < 0 || raceClass >= groups.size || secondaryClass < 0 || secondaryClass >= groups.size
                || !(spacing > 0 && maxDistance > 0 && flySeconds > 0 && flySpeed > 0 && multiplier > 0)) {
            throw new IllegalArgumentException("Invalid circuit");
        }
        classes = new String[groups.size][];
        for (int i = 0; i < groups.size; i++) {
            classes[i] = groups.get(i).asStringArray();
            if (classes[i].length == 0) throw new IllegalArgumentException("Empty opponent class");
        }
        if (poses == null) {
            gridPoses = markerPoses = null;
        } else {
            JsonValue grid = poses.require("grid"), pairs = poses.require("markerPairs");
            if (!world || poses.getInt("sourceId", sourceId) != sourceId
                    || poses.getInt("raceIndex") != race.getInt("raceIndex")
                    || grid.size != count + 1 || pairs.size != markerCount())
                throw new IllegalArgumentException("Race poses mismatch");
            gridPoses = new float[grid.size][];
            markerPoses = new float[2 * pairs.size][];
            int slot = 0, marker = 0;
            for (JsonValue p : grid) gridPoses[slot++] = readPose(p);
            for (JsonValue pair : pairs) {
                if (pair.size != 2) throw new IllegalArgumentException("Marker pair");
                for (JsonValue p : pair) markerPoses[marker++] = readPose(p);
            }
        }
        // With an outgoing waypoint the arch looks from its lowered origin
        // toward that waypoint. At the end it follows the incoming chord.
        boolean outgoing = finish + 1 < path.length;
        float[] a = path[outgoing ? finish : finish-1], b = path[outgoing ? finish+1 : finish];
        float dx = b[0] - a[0], dy = b[1] - (a[1] - (outgoing ? .5f : 0)), dz = b[2] - a[2];
        float horizontal = (float)Math.sqrt(dx*dx + dz*dz);
        float norm = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (!(horizontal > 0)) throw new IllegalArgumentException("Goal orientation");
        forwardX = dx / norm;
        forwardY = dy / norm;
        forwardZ = dz / norm;
        rightX = dz / horizontal;
        rightZ = -dx / horizontal;
        field = new Racer[count+1];
        reset();
    }

    private static float[] readPose(JsonValue p) {
        float[] pose = p.asFloatArray();
        if (pose.length != 4 || !Float.isFinite(pose[0]+pose[1]+pose[2]+pose[3]))
            throw new IllegalArgumentException("Invalid race pose");
        return pose;
    }

    private float chord(int i) {
        float[] a = path[i], b = path[next(i)];
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float squared = dx*dx + dy*dy + dz*dz;
        if (!Float.isFinite(squared) || (dx == 0 && dz == 0 && !world))
            throw new IllegalArgumentException("Invalid segment");
        return (float)Math.sqrt(squared);
    }

    /** Clear one attempt. All grid placements must be applied again before GO. */
    public void reset() {
        attempt++;
        elapsed = intro = 0;
        started = false;
        for (int slot = 0; slot < field.length; slot++) {
            Racer racer = field[slot] = new Racer();
            racer.metres = gridDistance(slot);
            racer.index = segment(courseDistance(racer.metres + arc[start]));
            racer.rank = racer.index;
            racer.place = field.length - slot;
        }
    }

    int next(int i) { return i < path.length - 1 ? i + 1 : world ? -1 : 0; }
    int pointCount() { return path.length; }
    float[] point(int i) { return path[i]; }
    float segmentAlpha(int slot) { return field[slot].segmentAlpha; }
    float rank(int slot) { return field[slot].rank; }
    void startOpponent(int slot, int index) {
        Racer racer = field[slot];
        racer.index = index;
        racer.rank = index;
        // Some open courses start inside the checkpoint. A CPU at the upper
        // edge can leave it before any change of nearest waypoint is seen.
        int third = path.length / 3;
        if (world && elapsed == 0 && start > third && start < 2*third
                && index > third && index < 2*third)
            racer.checkpoint = true;
    }
    float initialOffset(int slot) { return -field[slot].gridOffset; }
    JsonValue profile(String stem) {
        if (opponentProfiles == null || !(waypointRadius > 0 && angleBrakeThreshold > 0))
            throw new IllegalArgumentException("Missing opponent settings");
        return opponentProfiles.require(stem);
    }

    private float courseDistance(float d) {
        if (world) return Math.max(0, Math.min(length, d));
        float value = d % length;
        return value < 0 ? value + length : value;
    }

    private int segment(float d) {
        int i = Arrays.binarySearch(arc, d);
        i = i < 0 ? -i - 2 : i;
        if (!world) return Math.min(finish, i);
        // Repeated coordinates represent distinct race indices. Never divide
        // by their zero-length spans when sampling a physical pose.
        i = Math.max(start, Math.min(finish - 1, i));
        while (i < finish - 1 && arc[i+1] == arc[i]) i++;
        while (i > start && arc[i+1] == arc[i]) i--;
        return i;
    }

    /** Sample the straight chords between authored points. Pose = X, Y, Z, yaw.
     * Query the ground before placing a physical vehicle. Returns the following point's speed in mph. */
    public float sample(float metres, float offset, float[] pose) {
        float d = courseDistance(metres + arc[start]);
        int i = segment(d);
        float t = (d - arc[i]) / (arc[i+1] - arc[i]);
        float[] a = path[i], b = path[next(i)];
        int direction = tangent(i);
        float[] heading = path[direction], ahead = path[next(direction)];
        float dx = ahead[0] - heading[0], dz = ahead[2] - heading[2];
        float side = offset / (float)Math.sqrt(dx*dx + dz*dz);
        pose[0] = a[0] + t * (b[0] - a[0]) + side * dz;
        pose[1] = a[1] + t * (b[1] - a[1]);
        pose[2] = a[2] + t * (b[2] - a[2]) - side * dx;
        pose[3] = (float)Math.toDegrees(Math.atan2(dx, dz));
        return speedAt(i);
    }

    public float gridDistance(int slot) {
        checkSlot(slot);
        return slot == 0 ? 1 : spacing * (slot + 1) + .1f * spacing;
    }

    /** Each opponent uses a separate uniform draw in [0,1] for lateral position. */
    public float gridOffset(int slot, float sample) {
        checkSlot(slot);
        checkSample(sample);
        if (slot == 0) return 2;
        return slot <= 5 ? (3 - slot) * .5f * lateral : lateral - 2 * lateral * sample;
    }

    public void grid(int slot, float sample, float[] pose) {
        float offset = gridOffset(slot, sample);
        field[slot].gridOffset = offset;
        if (gridPoses != null) {
            System.arraycopy(gridPoses[slot], 0, pose, 0, 4);
            return;
        }
        float metres = gridDistance(slot);
        sample(metres, 0, pose);
        if (offset == 0) return;
        // Placement offsets use the direction over a tenth of the path.
        // The body itself keeps the tangent at the grid point.
        float[] ahead = new float[4];
        sample(metres + .1f * length, 0, ahead);
        float dx = ahead[0] - pose[0], dy = ahead[1] - pose[1], dz = ahead[2] - pose[2];
        float norm = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (norm > 1e-5f) {
            pose[0] += offset * (dz / norm);
            pose[2] -= offset * (dx / norm);
        }
    }

    /** Goal origin followed by its unit forward vector, in physics coordinates. */
    public void goalPose(float[] pose) {
        System.arraycopy(path[finish],0,pose,0,3);
        pose[1]-=.5f;
        pose[3]=forwardX;
        pose[4]=forwardY;
        pose[5]=forwardZ;
    }

    /** Candidate pairs in driving order. Circuits only display their endpoints. */
    public int markerCount() { return divisions + 1; }

    public void markerPose(int marker, boolean right, float[] pose) {
        if (marker < 0 || marker > divisions) throw new IndexOutOfBoundsException("Marker");
        if (markerPoses != null) {
            System.arraycopy(markerPoses[2*marker + (right ? 1 : 0)], 0, pose, 0, 4);
            return;
        }
        float distance = marker == 0 ? 12 : ((float)marker / divisions) * raceDistance;
        float offset = marker == 0 || marker == divisions ? 9 : checkpointOffset;
        sample(distance, right ? offset : -offset, pose);
    }

    /** Draw from the serialized opponent list, preserving duplicate entries. */
    public String opponent(int slot, int playerClass, float sample) {
        checkSlot(slot);
        checkSample(sample);
        if (slot == 0) throw new IllegalArgumentException("Player slot");
        int group = slot == 3 ? secondaryClass : playerClass;
        String[] cars = classes[group >= 0 && group < classes.length ? group : 2];
        return cars[Math.min((int)(sample * cars.length), cars.length-1)];
    }

    private static void checkSample(float sample) {
        if (!(sample >= 0 && sample <= 1)) throw new IllegalArgumentException("Random sample");
    }

    private void checkSlot(int slot) {
        if (slot < 0 || slot >= field.length) throw new IndexOutOfBoundsException("Racer slot");
    }

    /** Start the race clock at GO. Repeated calls cannot restart or pay a finished race. */
    public void begin() { started = true; }

    private double flyDuration() { return Math.min(flySeconds, (flyDistance - 1) / flySpeed); }

    /** Pass smoothed frame time while the introductory camera and countdown are playing. */
    public boolean advanceIntro(float seconds) {
        checkTime(seconds);
        if (!started) {
            intro += seconds;
            if (intro >= flyDuration() + START_SECONDS) begin();
        }
        return active();
    }

    /** Camera XYZ followed by look-at XYZ. Returns false once the flyby has ended. */
    public boolean introPose(float[] pose) {
        if (started || intro >= flyDuration()) return false;
        sample((float)(flyDistance - flySpeed * intro), 0, pose);
        pose[1] += flyHeight;
        float[] look = path[start+2];
        pose[3] = look[0];
        pose[4] = look[1] + .25f * flyHeight;
        pose[5] = look[2];
        return true;
    }

    /** 3, 2, 1, 0 for GO, or -1 when no countdown is visible. */
    public int countdown() {
        if (started) return elapsed < 1.5 ? 0 : -1;
        double t = intro - flyDuration();
        return t < 0 ? -1 : Math.max(1, 3 - (int)(t / NUMBER_SECONDS));
    }

    private static void checkTime(float seconds) {
        if (!(seconds >= 0 && Float.isFinite(seconds))) throw new IllegalArgumentException("Elapsed time");
    }

    /** Positions must come from the full race field, in grid order. */
    public void step(float seconds, VehicleState[] cars) {
        checkTime(seconds);
        if (!active() || seconds == 0) return;
        if (cars.length != field.length) throw new IllegalArgumentException("Incomplete field");
        for (VehicleState car : cars) {
            if (car == null || !Float.isFinite(car.x) || !Float.isFinite(car.y) || !Float.isFinite(car.z))
                throw new IllegalArgumentException("Invalid circuit pose");
        }
        elapsed += seconds;
        // The original orders racers by the preceding update's progress before updating each one.
        for (int i = 0; i < field.length; i++) {
            Racer r = field[i];
            int place = 1;
            for (int j = 0; j < field.length; j++) {
                if (field[j].rank > r.rank || (field[j].rank == r.rank && j > i)) place++;
            }
            r.place = place;
        }
        for (int i = 0; i < field.length; i++) {
            if (!field[i].finished && field[i].recovery < 0) update(i, cars[i], seconds);
        }
    }

    float distanceSquared(VehicleState car, int point) {
        float[] p = path[point];
        float dx = car.x - p[0], dy = car.y - p[1], dz = car.z - p[2];
        return dx*dx + dy*dy + dz*dz;
    }

    int nearest(VehicleState car, int index, boolean all) {
        float best = Float.MAX_VALUE;
        int found = index, end = all ? path.length - 1 : index + 6;
        for (int k = all ? 0 : index-2; k <= end; ++k) {
            int i = k < 0 ? path.length - 7 : k >= path.length ? k - path.length : k;
            float d = distanceSquared(car, i);
            if (d < best) {
                found = i;
                best = d;
            }
        }
        return found;
    }

    private boolean inGoal(VehicleState car) {
        float[] p = path[finish];
        float dx = car.x - p[0], dy = car.y - p[1] + .5f, dz = car.z - p[2];
        float side = dx * rightX + dz * rightZ;
        float height = dx * forwardY * rightZ + dy * (forwardZ * rightX - forwardX * rightZ)
                - dz * forwardY * rightX;
        float depth = dx * forwardX + dy * forwardY + dz * forwardZ;
        return Math.abs(side - goalCenter[0]) <= goalSize[0] * .5f
                && Math.abs(height - goalCenter[1]) <= goalSize[1] * .5f
                && Math.abs(depth - goalCenter[2]) <= goalSize[2] * .5f;
    }

    private boolean vertical(int i) {
        return path[i][0] == path[i+1][0] && path[i][2] == path[i+1][2];
    }

    /** Use the incoming heading at an open endpoint. Repeated points have no yaw. */
    private int tangent(int i) {
        if (!world) return i;
        while (i < path.length - 1 && vertical(i)) i++;
        if (i == path.length - 1) {
            do i--; while (i > 0 && vertical(i));
        }
        return i;
    }

    private void update(int slot, VehicleState car, float dt) {
        Racer r = field[slot];
        boolean entered = inGoal(car);
        if (entered && !r.inGoal && r.checkpoint) {
            if (r.lap == laps) {
                r.finished = true;
                r.rank += 36000 - 1000 * r.place;
                if (world) r.metres = length;
                return;
            }
            r.lap++;
            r.index = start;
            r.cachedDistance = 0;
            r.checkpoint = false;
        }
        r.inGoal = entered;
        int previous = r.index;
        float distance = distanceSquared(car, previous);
        int i = nearest(car, previous, false);
        int next = next(i);
        if (i != previous) {
            r.index = i;
            r.cachedDistance = next < 0 ? 0 : (float)Math.sqrt(distanceSquared(car, next));
            int third = path.length / 3;
            if (i > third && i < 2*third) r.checkpoint = true;
            if (slot == 0 && !r.checkpoint && i > 2*third) {
                r.recovery = finish / 2;
                r.checkpoint = true;
                return;
            }
            r.stalled = 0;
            if (slot > 0) r.outside = 0;
        } else r.stalled += dt;
        if (next < 0) r.segmentAlpha = 0;
        else {
            float nextDistance = (float)Math.sqrt(distanceSquared(car, next));
            r.segmentAlpha = nextDistance > 0 ? Math.min(1, .5f * r.cachedDistance / nextDistance) : 1;
        }
        r.rank = i + r.segmentAlpha + (r.lap-1) * finish;
        int direction = tangent(i);
        float[] a = path[direction], b = path[next(direction)];
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float projection = (car.x-a[0])*dx + (car.y-a[1])*dy + (car.z-a[2])*dz;
        float norm = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        r.metres = courseDistance(arc[direction] - arc[start] + projection/norm);
        r.outside = distance > maxDistance * maxDistance ? r.outside + dt : 0;
        if (car.y < path[i][1] - 24 || (slot > 0 && elapsed > 5 && (r.outside > 1 || r.stalled > 7.5f))) {
            r.recovery = nearest(car, i, true);
            return;
        }
        if (slot > 0) return;
        float speed = (float)Math.sqrt(car.vx*car.vx + car.vy*car.vy + car.vz*car.vz);
        float dot = speed > 0 ? (car.vx*dx + car.vy*dy + car.vz*dz) / (norm * speed) : 0;
        if (dot < -.33f && speed * 2.23694f >= 5) r.reversing += dt;
        else if (dot > 0) r.reversing = 0;
        if (r.reversing == 0 && r.outside < 1) r.warning = 0;
        if (r.warning <= 0) {
            if (elapsed >= 5 && (r.outside > 1 || r.reversing > 1)) r.warning = 3;
        } else if ((r.warning -= dt) <= 0) {
            r.warning = 0;
            r.recovery = nearest(car, i, true);
        }
    }

    public boolean recover(int slot, float[] pose) {
        if (!needsRecovery(slot)) return false;
        Racer r = field[slot];
        r.index = r.recovery;
        r.recovery = -1;
        r.reversing = r.stalled = r.outside = r.warning = r.cachedDistance = r.segmentAlpha = 0;
        r.metres = courseDistance(arc[r.index] - arc[start]);
        r.rank = r.index + (r.lap-1) * finish;
        int direction = tangent(r.index);
        float[] p = path[direction], q = path[next(direction)];
        System.arraycopy(path[r.index], 0, pose, 0, 3);
        pose[3] = (float)Math.toDegrees(Math.atan2(q[0] - p[0], q[2] - p[2]));
        // A stopped opponent can be just outside the trigger at the last waypoint.
        // Preserve its prior overlap so a real entry still reaches the checkpoint test.
        if (slot == 0) r.inGoal = true;
        return true;
    }

    private float rankBonus(int slot) {
        float delta = .5f * (field[0].rank - field[slot].rank);
        return Math.max(-rubberBand, Math.min(rubberBand, delta));
    }

    boolean hasSpeedSamples() { return speedCount > 0; }

    /** Without route speeds the driver supplies its model limits and upcoming bend angles. */
    void modelSpeed(int slot, float maximum, float corner, float bend, float mph) {
        Racer racer = field[slot];
        float bonus = rankBonus(slot);
        racer.cornerFloorMph = corner + .75f * bonus + cornerSpeedAdjustment;
        if (mph > racer.cornerFloorMph) bend *= mph / racer.cornerFloorMph;
        racer.modelTargetMph = maximum + bonus - bend * cornerAngleMultiplier + adjustment;
    }

    /** Unobstructed AI speed target before smoothing and collision responses. */
    public float targetMph(int slot) {
        if (!hasSpeedSamples()) return field[slot].modelTargetMph;
        return speedAt(field[slot].index) + rankBonus(slot) + adjustment;
    }

    private float speedAt(int index) {
        return speedCount == 0 ? 0 : path[Math.min(speedCount - 1, index+1)][3];
    }

    public float speedLimitMph(int slot, float previous) {
        float limit = previous + .2f * (targetMph(slot) - previous);
        return hasSpeedSamples() ? limit : Math.max(field[slot].cornerFloorMph, limit);
    }

    public static int driveDemand(float mph, float limitMph) {
        return mph < limitMph - 2 ? 1 : mph > limitMph + 2 ? -1 : 0;
    }

    /** Pure result calculation. The owning profile must commit any cost and award exactly once. */
    public int credits(int physicsMode) {
        if (!finished()) return 0;
        int place = position();
        float ratio = place <= PLACE_REWARD.length ? PLACE_REWARD[place-1] : .5f;
        float amount = CLASS_REWARD[raceClass] * ratio * multiplier;
        return (int)Math.rint(amount + (physicsMode == 1 ? 100 : physicsMode == 2 ? 200 : 0));
    }

    public int xp() {
        if (!finished()) return 0;
        int place = position();
        return (int)(baseXp * (place <= PLACE_XP.length ? PLACE_XP[place-1] : .1f));
    }

    public String name() { return name; }
    public int sourceId() { return sourceId; }
    public int attempt() { return attempt; }
    public int levelRequired() { return level; }
    public int fieldSize() { return field.length; }
    public int waypoint(int slot) { return field[slot].index; }
    public float distance(int slot) { return field[slot].metres; }
    public float lengthMetres() { return length; }
    public float elapsed() { return (float)elapsed; }
    public float recoverySeconds() { return field[0].warning; }
    public boolean needsRecovery(int slot) { return active() && field[slot].recovery >= 0; }
    public boolean active() { return started && !finished(); }
    public boolean finished(int slot) { return field[slot].finished; }
    public boolean finished() { return finished(0); }
    public int position() { return field[0].place; }
    public int lap(int slot) { return field[slot].lap; }
    public int lap() { return lap(0); }
    public int laps() { return laps; }
    public float progress() {
        if (finished()) return 1;
        return Math.max(0, Math.min(1, (field[0].rank - start) / (finish * laps - start)));
    }
    public int progressPercent() { return (int)Math.rint(100f * progress()); }
}
