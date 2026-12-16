package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;

import java.util.Arrays;
import java.util.Random;

/** One local collection or avoidance challenge. Rendering reads the live item list. */
public final class PickupEvent {
    private enum Phase { FREE, RUNNING, FINISHED }

    private final PlayerProgress player;
    private final int sourceId, xp, hitXp;
    private final String name, prefix;
    private final boolean bomb, area;
    private final float[] map, teleport, grid, goal, half, center, itemCenter;
    private final int[] targets, rewards;
    private final float range, duration, spread, radius, itemHeight;
    private final float[][] items, route;
    private final int first;
    private final boolean[] taken;
    private final Quaternion rotation = new Quaternion();
    private final Vector3 carCenter = new Vector3(), axis = new Vector3(), delta = new Vector3();
    private final Random random = new Random();
    private Phase phase = Phase.FREE;
    private JsonValue cars;
    private float[][] body;
    private String bodyCar;
    private int count, current, plays;
    private boolean checkpoint, failed, inside;
    private float record;
    private double elapsed, failureDelay;
    private float effectTime, timeScale;
    private int impact = -1;

    static PickupEvent[] load(PlayerProgress player, JsonValue catalog, Preferences save) {
        if (catalog == null || !catalog.has("pickups")) return new PickupEvent[0];
        JsonValue rows = WorldProgress.rows(catalog, "pickups");
        PickupEvent[] result = new PickupEvent[rows.size];
        int i = 0;
        for (JsonValue row : rows) {
            PickupEvent next = new PickupEvent(player, row, save);
            for (int j = 0; j < i; j++) {
                if (result[j].sourceId == next.sourceId) throw new IllegalArgumentException("Duplicate activity");
            }
            result[i++] = next;
        }
        return result;
    }

    private PickupEvent(PlayerProgress player, JsonValue row, Preferences save) {
        this.player = player;
        sourceId = row.getInt("sourceId");
        name = row.getString("name");
        prefix = "world." + sourceId + ".";
        int type = row.getInt("eventType");
        bomb = type == 10;
        area = row.getInt("collectArrangement") == 1;
        if (sourceId <= 0 || (type != 9 && !bomb) || area && bomb || row.getBoolean("locked")
                || !row.getBoolean("isActive") || !row.getBoolean("allClassesUnlocked")
                || row.getInt("rewardType") != 3 || row.getInt("tickets") != 0
                || row.getBoolean("isGachaRace") || row.getInt("unlockSourceId") != -1) {
            throw new IllegalArgumentException("Unsupported challenge rules");
        }
        map = vector(row, "mapPosition", 3);
        teleport = vector(row, "teleportPose", 4);
        range = row.getFloat("buttonRange");
        duration = row.getFloat("timeLimit");
        spread = row.getFloat("collectableArrayRandomRange");
        radius = row.getFloat("itemRadius");
        itemHeight = bomb ? row.getFloat("itemHeight") : radius * 2;
        itemCenter = bomb ? vector(row, "itemCenter", 3) : null;
        xp = row.getInt("xp");
        hitXp = bomb ? row.getInt("hitXp") : 0;
        targets = row.require(bomb ? "time" : "collectScore").asIntArray();
        rewards = row.require("reward").asIntArray();
        int n = row.getInt("numCollectables");
        if (!(n > 0 && radius > 0 && itemHeight >= radius * 2 && duration > 0 && range > 0
                && (!area || spread > 0) && targets.length == 3 && rewards.length == 3
                && (bomb ? targets[0] < targets[1] && targets[1] < targets[2]
                         : targets[0] > targets[1] && targets[1] > targets[2]))) {
            throw new IllegalArgumentException("Invalid challenge parameters");
        }
        taken = new boolean[n];
        items = area ? new float[n][4] : matrix(row.require("itemPoses"), 4);
        if (items.length != n) throw new IllegalArgumentException("Item count");
        route = area ? new float[0][] : matrix(row.require("route"), 3);
        first = row.getInt("startPoint");
        if (!area && (first < 0 || first >= row.getInt("finPoint") || row.getInt("finPoint") >= route.length
                || route.length < 8)) throw new IllegalArgumentException("Challenge route");
        grid = area ? teleport : vector(row, "grid", 4);
        goal = area ? null : vector(row, "goalPose", 6);
        if (!area && Math.hypot(goal[3], goal[5]) < 1e-5) throw new IllegalArgumentException("Goal direction");
        half = area ? null : vector(row, "goalSize", 3);
        center = area ? null : vector(row, "goalCenter", 3);
        if (!area) for (int i = 0; i < 3; i++) half[i] *= .5f;
        if (save != null) {
            plays = Math.max(0, save.getInteger(prefix + "plays", 0));
            record = save.getFloat(prefix + "record", 0);
            if (!Float.isFinite(record) || record < 0) record = 0;
        }
    }

    private static float[] vector(JsonValue row, String key, int size) {
        float[] v = row.require(key).asFloatArray();
        if (v.length != size) throw new IllegalArgumentException(key);
        for (float x : v) if (!Float.isFinite(x)) throw new IllegalArgumentException(key);
        return v;
    }

    private static float[][] matrix(JsonValue rows, int size) {
        float[][] data = new float[rows.size][];
        int i = 0;
        for (JsonValue row : rows) {
            float[] v = row.asFloatArray();
            if (v.length != size) throw new IllegalArgumentException("Invalid activity coordinate");
            for (float x : v) if (!Float.isFinite(x)) throw new IllegalArgumentException("Activity coordinate");
            data[i++] = v;
        }
        return data;
    }

    /** Call after the area has loaded and before each attempt. */
    public void prepare(VehiclePhysics scene, JsonValue triggers) {
        prepare(scene, triggers, null);
    }

    public void prepare(VehiclePhysics scene, JsonValue triggers, JsonValue vehicle) {
        populate(triggers, (x, y, z) -> scene.linecastDistance(x, y, z, x, y - 128, z, 0x8200));
        if (phase != Phase.FREE || !bomb || vehicle == null) return;
        // Obstacles are solid, so prefer the player's two body capsules over the larger sensor.
        JsonValue capsules = vehicle.require("physics").get("capsules");
        if (capsules == null || capsules.size == 0) return;
        float[][] shapes = new float[capsules.size][];
        int i = 0;
        for (JsonValue capsule : capsules) {
            if (capsule.getInt("axis") != 2) return;
            float[] shape = Arrays.copyOf(vector(capsule, "center", 3), 5);
            shape[3] = capsule.getFloat("radius");
            shape[4] = capsule.getFloat("height");
            if (!(shape[3] > 0 && shape[4] >= 2 * shape[3])) return;
            shapes[i++] = shape;
        }
        body = shapes;
        bodyCar = vehicle.getString("id");
    }

    interface Probe { float distance(float x, float y, float z); }

    void populate(JsonValue triggers, Probe probe) {
        if (phase != Phase.FREE) return;
        body = null;
        bodyCar = null;
        if (triggers.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Vehicle data");
        cars = triggers.require("cars");
        if (!area) return;
        for (float[] item : items) {
            item[0] = map[0] + (2 * random.nextFloat() - 1) * spread;
            item[2] = map[2] + (2 * random.nextFloat() - 1) * spread;
            item[1] = map[1] + 2;
            float y = item[1] + 12;
            float gap = probe.distance(item[0], y, item[2]);
            if (Float.isFinite(gap)) item[1] = y - gap + radius;
        }
    }

    public boolean mapAvailable() {
        DriftEvent event = player.event();
        return phase == Phase.FREE && !player.inRace() && !player.lowFuel()
                && (event == null || (!event.active() && !event.finished()));
    }

    public boolean nearby(VehicleState state) {
        return mapAvailable() && Vector3.dst2(state.x, state.y, state.z, map[0], map[1], map[2]) < range * range
                && Vector3.len(state.vx, state.vy, state.vz) * 2.23694f < range;
    }

    public boolean mapSpawn(float[] out) {
        if (!mapAvailable()) return false;
        System.arraycopy(teleport, 0, out, 0, 4);
        return true;
    }

    public void spawn(float[] out) {
        System.arraycopy(grid, 0, out, 0, 4);
    }

    public boolean start(VehicleState state, String selected) {
        if (cars == null || selected == null || !cars.has(selected) || !nearby(state)) return false;
        float[] shape = vector(cars, selected, 5);
        if (shape[3] <= 0 || shape[4] < 2 * shape[3] || !player.enterPickup(this, selected)) return false;
        if (!selected.equals(bodyCar)) body = new float[][]{shape};
        cars = null;
        Arrays.fill(taken, false);
        current = first;
        count = 0;
        elapsed = failureDelay = 0;
        timeScale = 1;
        effectTime = 0;
        impact = -1;
        checkpoint = failed = inside = false;
        phase = Phase.RUNNING;
        return true;
    }

    /** The car's longitudinal trigger capsule against a sphere or an upright obstacle capsule. */
    private boolean touches(int i, float carRadius) {
        delta.set(carCenter).sub(x(i), y(i), z(i));
        if (bomb) {
            double angle = Math.toRadians(yaw(i));
            float c = (float)Math.cos(angle), s = (float)Math.sin(angle);
            delta.sub(c * itemCenter[0] + s * itemCenter[2], itemCenter[1], c * itemCenter[2] - s * itemCenter[0]);
        }
        float hit = carRadius + radius;
        float up = itemHeight * .5f - radius;
        float length2 = axis.len2();
        if (length2 == 0) {
            delta.y -= clamp(delta.y, up);
            return delta.len2() <= hit * hit;
        }
        float t = clamp(-delta.dot(axis) / length2, 1);
        if (up > 0) {
            float horizontal = axis.x * axis.x + axis.z * axis.z;
            if (horizontal > 0) t = clamp(-(delta.x * axis.x + delta.z * axis.z) / horizontal, 1);
            float vertical = clamp(delta.y + t * axis.y, up);
            t = clamp((vertical * axis.y - delta.dot(axis)) / length2, 1);
        }
        delta.mulAdd(axis, t);
        delta.y -= clamp(delta.y, up);
        return delta.len2() <= hit * hit;
    }

    private static float clamp(float v, float limit) {
        return Math.max(-limit, Math.min(limit, v));
    }

    /** Ease the failed challenge into slow motion on the render clock. */
    public float frameSeconds(float delta) {
        if (!failed || !active()) return delta;
        effectTime += delta;
        float target = effectTime < 4 ? .2f : 1;
        timeScale = Math.min(1, timeScale + Math.min(5 * delta, .33f) * (target - timeScale));
        return delta * timeScale;
    }

    public void step(VehicleState state, float seconds) {
        if (!active() || !(seconds > 0 && Float.isFinite(seconds))) return;
        if (elapsed < duration) elapsed += seconds;
        if (failed) {
            failureDelay += seconds;
            if (failureDelay >= 2 - 1e-6) finish();
            return;
        }
        rotation.set(state.qx, state.qy, state.qz, state.qw);
        for (float[] capsule : body) {
            carCenter.set(capsule[0], capsule[1], capsule[2]).mul(rotation).add(state.x, state.y, state.z);
            axis.set(0, 0, capsule[4] * .5f - capsule[3]).mul(rotation);
            for (int i = 0; i < items.length; i++) {
                if (taken[i] || !touches(i, capsule[3])) continue;
                taken[i] = true;
                if (bomb) {
                    impact = i;
                    failed = true;
                    return;
                }
                count++;
            }
        }
        if (elapsed >= duration && bomb) failed = true;
        else if (elapsed >= duration || (!area && crossedGoal(state))) finish();
    }

    private void finish() {
        phase = Phase.FINISHED;
        plays++;
        if (bomb) {
            if (!failed && (record == 0 || elapsed < record)) record = elapsed();
        } else record = Math.max(record, count);
        if (!player.finishPickup(this)) throw new IllegalStateException("Unregistered activity finish");
    }

    private boolean crossedGoal(VehicleState car) {
        float dx = car.x - goal[0], dy = car.y - goal[1], dz = car.z - goal[2];
        float horizontal = (float)Math.hypot(goal[3], goal[5]);
        float rx = goal[5] / horizontal, rz = -goal[3] / horizontal;
        boolean hit = Math.abs(rx * dx + rz * dz - center[0]) <= half[0]
                && Math.abs(goal[4] * (dx * rz - dz * rx) + dy * horizontal - center[1]) <= half[1]
                && Math.abs(goal[3] * dx + goal[4] * dy + goal[5] * dz - center[2]) <= half[2];
        if (hit && !inside && checkpoint) return true;
        inside = hit;
        int nearest = current;
        float best = Float.MAX_VALUE;
        for (int n = current - 2; n <= current + 6; n++) {
            int i = n < 0 ? route.length - 7 : n % route.length;
            float[] p = route[i];
            float d = Vector3.dst2(car.x, car.y, car.z, p[0], p[1], p[2]);
            if (d < best) {
                nearest = i;
                best = d;
            }
        }
        int third = route.length / 3;
        if (nearest != current && nearest > third && nearest < 2 * third) checkpoint = true;
        current = nearest;
        return false;
    }

    public void abort() {
        if (active()) player.leavePickup();
        phase = Phase.FREE;
        cars = null;
        elapsed = 0;
        count = 0;
        failed = false;
    }

    void save(Preferences prefs) {
        prefs.putInteger(prefix + "plays", plays).putFloat(prefix + "record", record);
    }

    public int medal() {
        if (!finished() || failed) return 3;
        for (int i = 0; i < targets.length; i++)
            if (bomb ? elapsed() <= targets[i] : count >= targets[i]) return i;
        return 3;
    }

    public int xpWon() {
        if (!finished()) return 0;
        if (failed) return hitXp;
        int medal = medal();
        return (int)(xp * (medal == 0 ? 1 : medal == 1 ? .75f : medal == 2 ? .5f : .1f));
    }

    public int creditsWon() {
        if (!finished()) return 0;
        // The time-based credit check is independent of the collision penalty to XP.
        for (int i = 0; i < targets.length; i++)
            if (bomb ? elapsed() <= targets[i] : count >= targets[i]) return rewards[i];
        return 0;
    }

    public String name() { return name; }
    public int sourceId() { return sourceId; }
    public boolean active() { return phase == Phase.RUNNING; }
    public boolean finished() { return phase == Phase.FINISHED; }
    public boolean area() { return area; }
    public boolean bomb() { return bomb; }
    public boolean failed() { return failed; }
    public boolean hitObstacle() { return failed && impact >= 0; }
    public int impactIndex() { return hitObstacle() ? impact : -1; }
    public int collected() { return count; }
    public int playCount() { return plays; }
    public float elapsed() { return (float)elapsed; }
    public float remaining() { return Math.max(0, duration - elapsed()); }
    public float record() { return record; }
    public float mapX() { return map[0]; }
    public float mapZ() { return map[2]; }
    public int itemCount() { return items.length; }
    public boolean visible(int i) { return active() && !taken[i]; }
    public float x(int i) { return items[i][0]; }
    public float y(int i) { return items[i][1]; }
    public float z(int i) { return items[i][2]; }
    public float yaw(int i) { return items[i][3]; }
    public float finishX() { return area ? map[0] : goal[0]; }
    public float finishY() { return area ? map[1] : goal[1] + .5f; }
    public float finishZ() { return area ? map[2] : goal[2]; }
}
