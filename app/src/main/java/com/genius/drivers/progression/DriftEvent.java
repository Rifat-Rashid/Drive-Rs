package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

/** Forward solo courses. Drift zones and timed laps share route, start and goal handling. */
public final class DriftEvent {
    private enum Phase { FREE, RUNNING, FINISHED }

    private final PlayerProgress player;
    final WorldProgress.Gate gate;
    private final String name, savePrefix;
    private final boolean timed;
    private final float[][] route;
    private float[] grid;
    private final int first, finish, xp;
    private final int[] points, reward;
    private final float range, maxDistance, mapOffset, mapHeight;
    private final float loadRange, metres, flagOffset, flagSpacing;
    private final float[] goalCenter, goalSize, mapPosition, teleport;
    private final float forwardX, forwardY, forwardZ, rightX, rightZ;
    private Phase phase = Phase.FREE;
    private String vehicle;
    private boolean driftCar, checkpoint, reverse, enteredGoal, settled;
    private int current, recovery = -1, plays;
    private float score, offCourse, record, cooldownUntil, reversing, warning;
    private double elapsed;

    DriftEvent(PlayerProgress player, JsonValue settings, Preferences save, boolean timed) {
        this.player = player;
        this.timed = timed;
        gate = new WorldProgress.Gate(settings);
        name = settings.getString("name");
        String legacy = timed ? "tour." + name + "." : "driftEvent.";
        savePrefix = gate.id == 0 ? legacy : "world." + gate.id + ".";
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
        flagOffset = timed ? 2 * settings.getFloat("checkpointOffset") : settings.getFloat("driftFlagOffset");
        flagSpacing = settings.getFloat(timed ? "checkpointSpacing" : "driftFlagSpacing");
        xp = settings.getInt("xp");
        points = settings.require(timed ? "time" : "points").asIntArray();
        reward = settings.require("reward").asIntArray();
        goalCenter = settings.require("goalCenter").asFloatArray();
        goalSize = settings.require("goalSize").asFloatArray();
        if (first < 0 || first >= finish || finish >= route.length || route.length < 8
                || points.length != 3 || reward.length != 3 || goalSize.length != 3 || goalCenter.length != 3
                || (timed ? points[0] >= points[1] || points[1] >= points[2]
                          : points[0] <= points[1] || points[1] <= points[2])
                || !(maxDistance > 0 && range > 0 && flagSpacing > 0)) {
            throw new IllegalArgumentException("Invalid course");
        }
        mapPosition = settings.has("mapPosition") ? settings.require("mapPosition").asFloatArray() : route[first];
        teleport = settings.has("teleportPose") ? settings.require("teleportPose").asFloatArray() : null;
        if (mapPosition.length != 3 || (teleport != null && teleport.length != 4))
            throw new IllegalArgumentException("Invalid map position");
        // The last waypoint faces along the incoming segment. Other goals face the following waypoint.
        boolean last = finish + 1 == route.length;
        int a = last ? finish - 1 : finish, b = a + 1;
        float dx = x(b) - x(a), dy = y(b) - y(a) + (last ? 0 : .5f), dz = z(b) - z(a);
        float horizontal = (float)Math.sqrt(dx*dx + dz*dz);
        float length = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (!(horizontal > 0)) throw new IllegalArgumentException("Invalid goal direction");
        forwardX = dx / length;
        forwardY = dy / length;
        forwardZ = dz / length;
        rightX = dz / horizontal;
        rightZ = -dx / horizontal;
        record = timed ? 600f : 0;
        if (save != null) {
            // Import the two tours and the one initially open drift from older profiles.
            String key = savePrefix;
            if (gate.unlocked() && (timed || gate.raceIndex == 0) && !save.contains(key + "plays"))
                key = legacy;
            record = save.getFloat(key + "record", record);
            if (!Float.isFinite(record) || record <= 0) record = timed ? 600f : 0;
            plays = Math.max(0, save.getInteger(key + "plays", 0));
            cooldownUntil = save.getFloat(key + "cooldown", 0);
            if (plays > 0) gate.record(3 - tier(record));
            refreshMapTimer();
        }
    }

    void save(Preferences target) {
        target.putFloat(savePrefix + "record", record)
                .putInteger(savePrefix + "plays", plays)
                .putFloat(savePrefix + "cooldown", cooldownUntil);
    }

    void onDrive(String id, boolean eligible) {
        if (!id.equals(vehicle)) abort();
        vehicle = id;
        driftCar = eligible;
    }

    public float cooldownSeconds() { return Math.max(0, cooldownUntil - player.epochSeconds()); }

    void refreshMapTimer() {
        if (gate.id > 0) cooldownUntil = 0;
    }

    public boolean mapAvailable() {
        return gate.unlocked() && phase == Phase.FREE && !player.inRace()
                && !player.event().active() && !player.event().finished()
                && ((timed && gate.id > 0) || cooldownSeconds() < 1) && !player.lowFuel();
    }

    private float distanceSquared(VehicleState state, int i) {
        float dx = state.x - x(i), dy = state.y - y(i), dz = state.z - z(i);
        return dx*dx + dy*dy + dz*dz;
    }

    public boolean nearby(VehicleState state) {
        float dx = state.x - mapX(), dy = state.y - mapPosition[1], dz = state.z - mapZ();
        float distance = timed ? dx*dx + dy*dy + dz*dz : distanceSquared(state, first);
        if (!mapAvailable() || distance >= range * range) return false;
        float speed = (float)Math.sqrt(state.vx*state.vx + state.vy*state.vy + state.vz*state.vz);
        return speed * 2.23694f < range;
    }

    public boolean startable(VehicleState state) {
        return eligibleCar() && player.tickets() >= ticketCost() && nearby(state);
    }

    public boolean start(VehicleState state) {
        if (player.event() != this || !startable(state)) return false;
        player.world().leave();
        phase = Phase.RUNNING;
        score = offCourse = reversing = warning = 0;
        elapsed = 0;
        checkpoint = reverse = enteredGoal = settled = false;
        recovery = -1;
        current = first;
        return true;
    }

    /** Positions returned here are road x, y, z and heading in degrees. Add chassis clearance separately. */
    public boolean mapSpawn(float[] out) {
        if (!mapAvailable()) return false;
        if (teleport != null) {
            System.arraycopy(teleport, 0, out, 0, 4);
            return true;
        }
        int index = Math.max(0, first - 1);
        pose(out, index, mapHeight, index == 0 ? -mapOffset : mapOffset);
        return true;
    }

    void setGrid(float[] pose) {
        if (pose.length != 4) throw new IllegalArgumentException("Activity grid");
        for (float value : pose) if (!Float.isFinite(value)) throw new IllegalArgumentException("Activity grid");
        grid = pose;
    }

    public void spawn(float[] out) {
        if (grid != null) {
            System.arraycopy(grid, 0, out, 0, 4);
            return;
        }
        // Older tracks contain only the route. Use the first metre of its first chord.
        pose(out, first, 0, 1);
        double heading = Math.toRadians(out[3]);
        out[0] += 2 * (float)Math.cos(heading);
        out[2] -= 2 * (float)Math.sin(heading);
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
        offCourse = reversing = warning = 0;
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
        if (timed) elapsed += seconds;
        else score += earned;
        // The physics trigger tests the checkpoint state from before this frame's route update.
        boolean atGoal = inGoal(state);
        if (atGoal && !enteredGoal && checkpoint) {
            phase = Phase.FINISHED;
            player.completeEvent(this);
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
        if (timed) {
            updateTour(state, seconds, distance);
            return;
        }
        if (distance > maxDistance * maxDistance || reverse) offCourse += seconds;
        else offCourse = 0;
        if (offCourse > 1 || state.y < y(current) - 24) recovery = closest(state, true);
    }

    private void updateTour(VehicleState state, float seconds, float distanceSquared) {
        if (!checkpoint && current > 2 * (route.length / 3)) {
            recovery = finish / 2;
            checkpoint = true;
            return;
        }
        if (state.y < y(current) - 24) {
            recovery = closest(state, true);
            return;
        }
        if (current < route.length - 1) {
            float dx = x(current+1)-x(current), dy = y(current+1)-y(current), dz = z(current+1)-z(current);
            float speed = (float)Math.sqrt(state.vx*state.vx + state.vy*state.vy + state.vz*state.vz);
            float length = (float)Math.sqrt(dx*dx + dy*dy + dz*dz);
            float dot = speed > 0 && length > 0
                    ? (dx*state.vx + dy*state.vy + dz*state.vz) / (length * speed) : 0;
            if (speed * 2.23694f >= 5 && dot < -.33f) reversing += seconds;
            else if (dot > 0) reversing = 0;
        } else reversing = 0;
        if (distanceSquared > maxDistance * maxDistance) offCourse += seconds;
        else offCourse = 0;
        if (reversing == 0 && offCourse < 1) warning = 0;
        if (warning <= 0) {
            if (elapsed >= 5 && (offCourse > 1 || reversing > 1)) warning = 3;
        } else if ((warning -= seconds) <= 0) {
            warning = 0;
            recovery = closest(state, true);
        }
    }

    boolean settle() {
        if (settled || !finished() || !gate.unlocked()) return false;
        settled = true;
        record = timed ? Math.min(record, elapsed()) : Math.max(record, score);
        plays++;
        cooldownUntil = player.epochSeconds() + 900f;
        if (gate.record(3 - tier(record)) && (!timed || gate.raceIndex >= 0))
            player.countUnlock(!timed);
        return true;
    }

    private int tier(float value) {
        if (timed) return value <= points[0] ? 0 : value <= points[1] ? 1 : value <= points[2] ? 2 : 3;
        return value >= points[0] ? 0 : value >= points[1] ? 1 : value >= points[2] ? 2 : 3;
    }

    private int tier() { return tier(timed ? elapsed() : score); }

    public int creditsWon() {
        if (!finished()) return 0;
        int tier = tier();
        return tier < 3 ? reward[tier] : timed ? 0 : 500;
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
        score = warning = 0;
        elapsed = 0;
    }

    public boolean eligibleCar() { return vehicle != null && !vehicle.isEmpty() && (timed || driftCar); }
    public int sourceId() { return gate.id; }
    public boolean completed() { return gate.unlocked() && gate.completed(); }
    public boolean timed() { return timed; }
    public float elapsed() { return (float)elapsed; }
    public int targetSeconds(int medal) { return timed ? points[medal] : 0; }
    public int ticketCost() { return timed ? 0 : 1; }
    public int lap() { return active() || finished() ? 1 : 0; }
    public int laps() { return 1; }
    public int medal() { return finished() ? tier() : 3; }
    public float recoverySeconds() { return warning; }
    public float mapX() { return mapPosition[0]; }
    public float mapZ() { return mapPosition[2]; }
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
