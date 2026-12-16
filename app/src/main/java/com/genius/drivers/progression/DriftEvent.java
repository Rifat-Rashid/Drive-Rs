package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

/** Single forward, one-lap drift event. All distances are world metres. */
public final class DriftEvent {
    private enum Phase { FREE, RUNNING, FINISHED }

    private final PlayerProgress player;
    private final String name;
    private final float[][] route;
    private final int first, finish, xp;
    private final int[] points, reward;
    private final float range, maxDistance, mapOffset, mapHeight;
    private final float loadRange, metres, flagOffset, flagSpacing;
    private final float[] goalCenter, goalSize;
    private final float forwardX, forwardY, forwardZ, rightX, rightZ;
    private Phase phase = Phase.FREE;
    private String vehicle;
    private boolean driftCar, checkpoint, reverse, enteredGoal;
    private int current, recovery = -1, plays;
    private float score, offCourse, record, cooldownUntil;

    DriftEvent(PlayerProgress player, JsonValue settings, Preferences save) {
        this.player = player;
        name = settings.getString("name");
        JsonValue data = settings.require("route");
        route = new float[data.size][];
        for (int i = 0; i < route.length; i++) {
            route[i] = data.get(i).asFloatArray();
            if (route[i].length != 3) throw new IllegalArgumentException("Waypoint coordinates");
        }
        first = settings.getInt("startPoint");
        finish = settings.getInt("finPoint");
        range = settings.getFloat("buttonRange");
        loadRange = settings.getFloat("loadRange");
        metres = settings.getFloat("totalMetres");
        maxDistance = settings.getFloat("maxSplineDist");
        mapOffset = settings.getFloat("raceTeleportOffset");
        mapHeight = settings.getFloat("raceTeleportOffsetY");
        flagOffset = settings.getFloat("driftFlagOffset");
        flagSpacing = settings.getFloat("driftFlagSpacing");
        xp = settings.getInt("xp");
        points = settings.require("points").asIntArray();
        reward = settings.require("reward").asIntArray();
        goalCenter = settings.require("goalCenter").asFloatArray();
        goalSize = settings.require("goalSize").asFloatArray();
        if (first < 1 || first >= finish || finish + 1 >= route.length || route.length < 8
                || points.length != 3 || reward.length != 3 || goalSize.length != 3 || goalCenter.length != 3
                || points[0] <= points[1] || points[1] <= points[2] || !(maxDistance > 0 && range > 0)) {
            throw new IllegalArgumentException("Invalid drift course");
        }
        // Goal is lowered by half a metre, then oriented toward the next waypoint.
        float dx = x(finish+1) - finishX(), dy = y(finish+1) - finishY() + .5f, dz = z(finish+1) - finishZ();
        float horizontal = (float)Math.sqrt(dx*dx + dz*dz);
        float length = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (!(horizontal > 0)) throw new IllegalArgumentException("Invalid goal direction");
        forwardX = dx / length;
        forwardY = dy / length;
        forwardZ = dz / length;
        rightX = dz / horizontal;
        rightZ = -dx / horizontal;
        if (save != null) {
            record = save.getFloat("driftEvent.record", 0);
            plays = save.getInteger("driftEvent.plays", 0);
            cooldownUntil = save.getFloat("driftEvent.cooldown", 0);
        }
    }

    void save(Preferences target) {
        target.putFloat("driftEvent.record", record)
                .putInteger("driftEvent.plays", plays)
                .putFloat("driftEvent.cooldown", cooldownUntil);
    }

    void onDrive(String id, boolean eligible) {
        if (!id.equals(vehicle)) abort();
        vehicle = id;
        driftCar = eligible;
    }

    private static float now() {
        return (float)(System.currentTimeMillis() / 1000.0);
    }

    public float cooldownSeconds() { return Math.max(0, cooldownUntil - now()); }

    public boolean mapAvailable() {
        return phase == Phase.FREE && cooldownSeconds() < 1 && !player.lowFuel();
    }

    private float distanceSquared(VehicleState state, int i) {
        float dx = state.x - x(i), dy = state.y - y(i), dz = state.z - z(i);
        return dx*dx + dy*dy + dz*dz;
    }

    public boolean nearby(VehicleState state) {
        if (!mapAvailable() || distanceSquared(state, first) >= range * range) return false;
        float speed = (float)Math.sqrt(state.vx*state.vx + state.vy*state.vy + state.vz*state.vz);
        return speed * 2.23694f < range;
    }

    public boolean startable(VehicleState state) {
        return driftCar && player.tickets() > 0 && nearby(state);
    }

    public boolean start(VehicleState state) {
        if (!startable(state)) return false;
        phase = Phase.RUNNING;
        score = offCourse = 0;
        checkpoint = reverse = enteredGoal = false;
        recovery = -1;
        current = first;
        return true;
    }

    /** Positions returned here are road x, y, z and heading in degrees. Add chassis clearance separately. */
    public boolean mapSpawn(float[] out) {
        if (!mapAvailable()) return false;
        int index = first - 1;
        pose(out, index, mapHeight, index == 0 ? -mapOffset : mapOffset);
        return true;
    }

    public void spawn(float[] out) {
        // Approximate the initial two metres of the curved path by its first chord.
        pose(out, first, 0, 2);
    }

    private void pose(float[] out, int at, float height, float offset) {
        int next = at + 1 < route.length ? at + 1 : at - 1;
        float dx = x(next) - x(at), dy = y(next) - y(at) - height, dz = z(next) - z(at);
        if (next < at) { dx = -dx; dz = -dz; }
        float scale = offset / (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        out[0] = x(at) + dx * scale;
        out[1] = y(at) + height + dy * scale;
        out[2] = z(at) + dz * scale;
        out[3] = (float)Math.toDegrees(Math.atan2(dx, dz));
    }

    public boolean recover(float[] out) {
        if (!needsRecovery()) return false;
        current = recovery;
        recovery = -1;
        reverse = false;
        offCourse = 0;
        pose(out, current, 2, 0);
        return true;
    }

    private int closest(VehicleState state, boolean wholeRoute) {
        float best = Float.MAX_VALUE;
        int index = current;
        int from = wholeRoute ? 0 : current - 2;
        int to = wholeRoute ? route.length - 1 : current + 6;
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

    private boolean inGoal(VehicleState state) {
        float dx = state.x - finishX(), dy = state.y - finishY() + .5f, dz = state.z - finishZ();
        float side = dx * rightX + dz * rightZ;
        float height = dx * forwardY * rightZ + dy * (forwardZ * rightX - forwardX * rightZ)
                - dz * forwardY * rightX;
        float depth = dx * forwardX + dy * forwardY + dz * forwardZ;
        return Math.abs(side - goalCenter[0]) <= goalSize[0] * .5f
                && Math.abs(height - goalCenter[1]) <= goalSize[1] * .5f
                && Math.abs(depth - goalCenter[2]) <= goalSize[2] * .5f;
    }

    void step(VehicleState state, float earned, float seconds) {
        if (!active() || needsRecovery()) return;
        score += earned;
        // The physics trigger tests the checkpoint state from before this frame's route update.
        boolean atGoal = inGoal(state);
        if (atGoal && !enteredGoal && checkpoint) {
            phase = Phase.FINISHED;
            record = Math.max(record, score);
            plays++;
            cooldownUntil = now() + 900f;
            player.completeDrift();
            return;
        }
        enteredGoal = atGoal;
        float distance = distanceSquared(state, current);
        int nearest = closest(state, false);
        if (nearest != current) {
            int third = route.length / 3;
            if (nearest > third && nearest < third * 2) checkpoint = true;
            reverse = nearest < current;
            current = nearest;
        }
        if (distance > maxDistance * maxDistance || reverse) offCourse += seconds;
        else offCourse = 0;
        if (offCourse > 1 || state.y < y(current) - 24) recovery = closest(state, true);
    }

    private int tier() {
        return score >= points[0] ? 0 : score >= points[1] ? 1 : score >= points[2] ? 2 : 3;
    }

    public int creditsWon() {
        if (!finished()) return 0;
        int tier = tier();
        return tier < 3 ? reward[tier] : 500;
    }

    public int xpWon() {
        if (!finished()) return 0;
        int tier = tier();
        return (int)(xp * (tier == 0 ? 1f : tier == 1 ? .75f : tier == 2 ? .5f : .1f));
    }

    public void dismiss() { if (finished()) abort(); }

    public void abort() {
        phase = Phase.FREE;
        recovery = -1;
        checkpoint = false;
        score = 0;
    }

    public boolean eligibleCar() { return driftCar; }
    public boolean active() { return phase == Phase.RUNNING; }
    public boolean finished() { return phase == Phase.FINISHED; }
    public boolean needsRecovery() { return active() && recovery >= 0; }
    public boolean passedCheckpoint() { return checkpoint; }
    public int currentWaypoint() { return current; }
    public int playCount() { return plays; }
    public float score() { return score; }
    public float record() { return record; }
    public String name() { return name; }
    public float metres() { return metres; }
    public float loadRange() { return loadRange; }
    public float flagSpacing() { return flagSpacing; }
    public float flagOffset() { return flagOffset; }
    public int startIndex() { return first; }
    public int finishIndex() { return finish; }
    public float startX() { return x(first); }
    public float startY() { return y(first); }
    public float startZ() { return z(first); }
    public float finishX() { return x(finish); }
    public float finishY() { return y(finish); }
    public float finishZ() { return z(finish); }
    public int waypointCount() { return route.length; }
    public float x(int index) { return route[index][0]; }
    public float y(int index) { return route[index][1]; }
    public float z(int index) { return route[index][2]; }
}
