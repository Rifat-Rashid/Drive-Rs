package com.genius.drivers.progression;

import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

/** One attempt at a city drift event or a timed stunt. The caller owns payment and saves. */
public final class CityEvent {
    private enum Phase { INTRO, RUNNING, EXPLOSION, FINISHED }
    private static final int TARMAC = 15;
    private static final double READY_SECONDS = 2;
    private static final double NUMBER_SECONDS = 1.25;
    private static final double START_SECONDS = READY_SECONDS + 3 * NUMBER_SECONDS + .01;
    private static final double EXPLOSION_SECONDS = 2;

    private final String name, title, car;
    private final boolean stunt;
    private final int level, tickets, goldFallback, laps, baseXp, timeLimit;
    private final int[] thresholds, rewards;
    private final float[] start, goal, center, size;
    private final float[][] route;
    private final float[] arc;
    private final float maxDistance, flagOffset;
    private final int markers;
    private final float rightX, rightZ;
    private Phase phase = Phase.INTRO;
    private int lap = 1, waypoint, recovery = -1, hits;
    private float score, elapsed, remaining, outside;
    private double intro, explosion;
    private float crashTime, timeScale = 1;
    private boolean checkpoint, reversing, inGoal;

    public CityEvent(JsonValue rules) {
        name = rules.getString("eventName");
        title = rules.getString("title");
        int type = rules.getInt("eventType");
        stunt = type == 11;
        car = rules.getString("carOverride", null);
        level = rules.getInt("level");
        tickets = rules.getInt("tickets");
        goldFallback = rules.getInt("goldFallback");
        laps = rules.getInt("numLaps");
        baseXp = rules.getInt("xpReward");
        timeLimit = rules.getInt("timeLimit");
        remaining = timeLimit;
        thresholds = rules.require("threshold").asIntArray();
        rewards = rules.require("reward").asIntArray();
        start = vector(rules.require("startPosition"), 4);
        goal = vector(rules.require("goalPose"), 6);
        center = vector(rules.require("goalCenter"), 3);
        size = vector(rules.require("goalSize"), 3);
        float horizontal = (float)Math.sqrt(goal[3]*goal[3] + goal[5]*goal[5]);
        if ((!stunt && type != 1) || level < 1 || laps < 1 || baseXp < 0
                || (stunt ? car == null || car.isEmpty() : car != null)
                || rules.getInt("rewardType") != (stunt ? 3 : 0)
                || tickets != (stunt ? 0 : 1) || goldFallback != tickets
                || thresholds.length != 3 || rewards.length != 3 || !(horizontal > 0)
                || Math.abs(horizontal*horizontal + goal[4]*goal[4] - 1) > .0001f)
            throw new IllegalArgumentException("Invalid event rules");
        for (int i = 0; i < 3; i++) {
            if (thresholds[i] <= 0 || rewards[i] < 0 || size[i] <= 0 || (i > 0
                    && (stunt ? thresholds[i-1] >= thresholds[i] : thresholds[i-1] <= thresholds[i])))
                throw new IllegalArgumentException("Invalid event targets");
        }
        rightX = goal[5] / horizontal;
        rightZ = -goal[3] / horizontal;
        if (stunt) {
            if (laps != 1 || timeLimit != thresholds[2]) throw new IllegalArgumentException("Stunt timer");
            route = new float[0][];
            arc = new float[0];
            maxDistance = flagOffset = 0;
            markers = 0;
            return;
        }
        JsonValue points = rules.require("route");
        route = new float[points.size][];
        arc = new float[route.length];
        maxDistance = rules.getFloat("maxSplineDist");
        flagOffset = .5f * rules.getFloat("driftFlagOffset");
        float spacing = rules.getFloat("driftFlagSpacing");
        if (route.length < 8 || !(maxDistance > 0 && flagOffset > 0 && spacing > 0) || timeLimit != 0)
            throw new IllegalArgumentException("Invalid drift route");
        int index = 0;
        for (JsonValue point = points.child; point != null; point = point.next) {
            route[index] = vector(point, 3);
            if (index > 0) {
                float[] a = route[index-1], b = route[index];
                float dx = b[0]-a[0], dy = b[1]-a[1], dz = b[2]-a[2];
                if (!(dx*dx + dz*dz > 0)) throw new IllegalArgumentException("Degenerate segment");
                arc[index] = arc[index-1] + (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
            }
            index++;
        }
        if (!java.util.Arrays.equals(route[0], route[route.length-1]))
            throw new IllegalArgumentException("Open drift route");
        markers = (int)(arc[arc.length-1] / spacing);
    }

    private static float[] vector(JsonValue src, int count) {
        float[] value = src.asFloatArray();
        if (value.length != count) throw new IllegalArgumentException("Vector length");
        for (float v : value) if (!Float.isFinite(v)) throw new IllegalArgumentException("Coordinate");
        return value;
    }

    /** Authored XYZ and yaw in degrees. Sample pavement below the start before spawning. */
    public void spawn(float[] pose) { System.arraycopy(start, 0, pose, 0, 4); }

    /** Authored or spawned goal pivot XYZ followed by unit forward XYZ. */
    public void goalPose(float[] pose) { System.arraycopy(goal, 0, pose, 0, 6); }

    public int markerCount() { return markers; }

    /** Marker pair on the route polyline. Each pose is XYZ and yaw in degrees. */
    public void markerPose(int marker, boolean right, float[] pose) {
        if (marker < 0 || marker >= markers) throw new IndexOutOfBoundsException("Drift marker");
        float distance = ((float)marker / markers) * arc[arc.length-1];
        int at = 0;
        while (at + 2 < route.length && arc[at+1] <= distance) at++;
        float alpha = (distance - arc[at]) / (arc[at+1] - arc[at]);
        float[] a = route[at], b = route[at+1];
        float dx = b[0]-a[0], dz = b[2]-a[2];
        float offset = (right ? flagOffset : -flagOffset) / (float)Math.sqrt(dx*dx + dz*dz);
        pose[0] = a[0] + alpha*dx + offset*dz;
        pose[1] = a[1] + alpha*(b[1]-a[1]) - .5f;
        pose[2] = a[2] + alpha*dz - offset*dx;
        pose[3] = (float)Math.toDegrees(Math.atan2(dx, dz));
    }

    public void begin() {
        if (phase == Phase.INTRO) phase = Phase.RUNNING;
    }

    public boolean advanceIntro(float seconds) {
        checkTime(seconds);
        if (phase == Phase.INTRO) {
            intro += seconds;
            if (!stunt || intro >= START_SECONDS) begin();
        }
        return active();
    }

    /** 3, 2, 1, 0 for GO, or -1 with no countdown. */
    public int countdown() {
        if (!stunt) return -1;
        if (phase != Phase.INTRO) return phase == Phase.RUNNING && elapsed < 1.5f ? 0 : -1;
        if (intro < READY_SECONDS) return -1;
        return Math.max(1, 3 - (int)((intro - READY_SECONDS) / NUMBER_SECONDS));
    }

    private static void checkTime(float seconds) {
        if (!(seconds >= 0 && Float.isFinite(seconds))) throw new IllegalArgumentException("Time");
    }

    /** Update once per unpaused frame. The fixed simulation consumes the scaled time. */
    public float frameSeconds(float unscaled) {
        checkTime(unscaled);
        if (!exploding()) return unscaled;
        crashTime += unscaled;
        float target = crashTime < .5f ? .75f : 1;
        timeScale = Math.min(1, timeScale + Math.min(5 * unscaled, .33f) * (target - timeScale));
        return unscaled * timeScale;
    }

    /** Pass this tick's drift increment once. Wheel and chassis contacts come from the same step. */
    public void step(float seconds, VehicleState state, float driftIncrement) {
        checkTime(seconds);
        if (!active() || seconds == 0 || needsRecovery()) return;
        if (stunt) {
            stepStunt(seconds, state);
            return;
        }
        if (!Float.isFinite(driftIncrement)) throw new IllegalArgumentException("Score increment");
        score += driftIncrement;
        boolean atGoal = inside(state);
        if (atGoal && !inGoal && checkpoint) {
            if (lap >= laps) {
                phase = Phase.FINISHED;
                return;
            }
            lap++;
            checkpoint = false;
        }
        inGoal = atGoal;
        float oldDistance = distanceSquared(state, waypoint);
        int nearest = closest(state, false);
        if (waypoint != nearest) {
            int third = route.length / 3;
            if (nearest > third && nearest < 2*third) checkpoint = true;
            reversing = nearest < waypoint;
            waypoint = nearest;
        }
        if (reversing || oldDistance > maxDistance*maxDistance) outside += seconds;
        else outside = 0;
        if (outside > 1 || state.y < route[waypoint][1] - 24) recovery = closest(state, true);
    }

    private boolean inside(VehicleState state) {
        float dx = state.x-goal[0], dy = state.y-goal[1], dz = state.z-goal[2];
        float side = dx*rightX + dz*rightZ;
        float height = dx*goal[4]*rightZ + dy*(goal[5]*rightX - goal[3]*rightZ) - dz*goal[4]*rightX;
        float depth = dx*goal[3] + dy*goal[4] + dz*goal[5];
        return Math.abs(side - center[0]) <= .5f*size[0] && Math.abs(height - center[1]) <= .5f*size[1]
                && Math.abs(depth - center[2]) <= .5f*size[2];
    }

    private void stepStunt(float seconds, VehicleState state) {
        if (remaining != 0) {
            elapsed += seconds;
            remaining -= seconds;
        }
        if (exploding()) {
            explosion += seconds;
            if (explosion >= EXPLOSION_SECONDS) phase = Phase.FINISHED;
            return;
        }
        if (remaining <= 0) {
            remaining = 0;
            obstacleHit();
            return;
        }
        int tarmac = 0;
        for (int i = 0; i < state.hitLayer.length; i++) {
            if (state.grounded[i] && state.hitLayer[i] == TARMAC && ++tarmac >= 2) {
                obstacleHit();
                return;
            }
        }
        for (int i = 0; i < state.impactCount; i++) {
            if (state.impactLayer[i] == TARMAC) {
                obstacleHit();
                return;
            }
        }
        if (inside(state)) phase = Phase.FINISHED;
    }

    /** Also used for an object explicitly tagged as an obstacle. */
    public void obstacleHit() {
        if (stunt && phase == Phase.RUNNING) {
            hits++;
            phase = Phase.EXPLOSION;
        }
    }

    private float distanceSquared(VehicleState state, int index) {
        float[] point = route[index];
        float dx = state.x - point[0], dy = state.y - point[1], dz = state.z - point[2];
        return dx*dx + dy*dy + dz*dz;
    }

    private int closest(VehicleState state, boolean wholeRoute) {
        float best = Float.MAX_VALUE;
        int index = waypoint;
        int from = wholeRoute ? 0 : waypoint - 2;
        int to = wholeRoute ? route.length - 1 : waypoint + 6;
        for (int n = from; n <= to; n++) {
            int i = n < 0 ? route.length - 7 : n >= route.length ? n - route.length : n;
            float distance = distanceSquared(state, i);
            if (distance < best) {
                best = distance;
                index = i;
            }
        }
        return index;
    }

    public boolean recover(float[] pose) {
        if (!needsRecovery()) return false;
        waypoint = recovery;
        recovery = -1;
        outside = 0;
        reversing = false;
        float[] point = route[waypoint];
        int at = Math.min(waypoint, route.length-2);
        float[] a = route[at], b = route[at+1];
        pose[0] = point[0];
        pose[1] = point[1] + 2;
        pose[2] = point[2];
        pose[3] = (float)Math.toDegrees(Math.atan2(b[0]-a[0], b[2]-a[2]));
        return true;
    }

    private int tier() {
        for (int i = 0; i < 3; i++) {
            if (stunt ? elapsed <= thresholds[i] : score >= thresholds[i]) return 3-i;
        }
        return 0;
    }

    /** No medal is zero, bronze through gold are one through three. */
    public int medal() { return finished() && !failed() ? tier() : 0; }

    public int target(int medal) {
        if (medal < 1 || medal > 3) throw new IllegalArgumentException("Medal");
        return thresholds[3-medal];
    }

    /** A stunt uses elapsed time for cash even on failure. Neither event scales cash by handling mode. */
    public int credits(int physicsMode) {
        if (!finished()) return 0;
        int tier = tier();
        return tier > 0 ? rewards[3-tier] : stunt ? 0 : 500;
    }

    public int xp() {
        if (!finished()) return 0;
        if (failed()) return 5;
        int medal = medal();
        return (int)(baseXp * (medal == 3 ? 1f : medal == 2 ? .75f : medal == 1 ? .5f : .1f));
    }

    /** The results-panel restart action is separate from a fresh menu entry. */
    public boolean canRetry(int availableTickets, int availableGold) {
        return finished() && (stunt || medal() == 0) && (availableTickets > 0 || availableGold > 0);
    }

    public String eventName() { return name; }
    public String title() { return title; }
    public int levelRequired() { return level; }
    public int tickets() { return tickets; }
    public int goldFallback() { return goldFallback; }
    public String carOverride() { return car; }
    public boolean stunt() { return stunt; }
    public int laps() { return laps; }
    public int lap() { return lap; }
    public int waypoint() { return waypoint; }
    public float elapsed() { return elapsed; }
    public float remaining() { return Math.max(remaining, 0); }
    public float score() { return score; }
    public int hits() { return hits; }
    public boolean passedCheckpoint() { return checkpoint; }
    public boolean needsRecovery() { return recovery >= 0; }
    public boolean active() { return phase == Phase.RUNNING || exploding(); }
    public boolean exploding() { return phase == Phase.EXPLOSION; }
    public boolean finished() { return phase == Phase.FINISHED; }
    public boolean failed() { return hits > 0; }

    public float progress() {
        if (finished() && !failed()) return 1;
        if (stunt) return 0;
        float fraction = waypoint == route.length - 1 && !checkpoint ? 0 : arc[waypoint] / arc[arc.length-1];
        return (lap - 1 + fraction) / laps;
    }
}
