package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/** Offline world records. Array positions are for selection only. Course IDs survive reordering. */
public final class WorldProgress {
    /** Cup values increase from none (0) through bronze, silver and gold (3). */
    static final class Gate {
        final int id, raceIndex, nextId, requiredCup;
        private Gate next;
        private int cup;
        private boolean unlocked;

        Gate(JsonValue data) {
            id = data.getInt("sourceId", 0);
            raceIndex = data.getInt("raceIndex", -1);
            nextId = data.getInt("unlockSourceId", -1);
            int requirement = data.getInt("unlockRequirement", 0);
            if (requirement < 0 || requirement > 3) throw new IllegalArgumentException("Unknown cup");
            requiredCup = requirement == 0 ? 1 : requirement;
            // The original three solo courses predate the expanded catalog and have no ID.
            unlocked = id == 0 || !data.getBoolean("locked");
        }

        boolean unlocked() { return unlocked; }
        boolean completed() { return cup > 0; }

        /** Unlock from earned records only. A played course below bronze remains incomplete. */
        boolean record(int bestCup) {
            boolean first = !completed() && bestCup > 0;
            cup = Math.max(cup, bestCup);
            propagate();
            return first;
        }

        private void propagate() {
            Gate gate = this;
            while (gate.unlocked && gate.cup >= gate.requiredCup && gate.next != null && !gate.next.unlocked) {
                gate.next.unlocked = true;
                gate = gate.next;
            }
        }
    }

    private static final class Race {
        final JsonValue data;
        final Gate gate;
        final float[] position;
        final String key;
        final int carClass;
        final boolean allClasses;
        JsonValue poses;
        int plays, place;
        float time = 600f, cooldownUntil;

        Race(JsonValue data, Preferences save) {
            this.data = data;
            gate = new Gate(data);
            carClass = data.getInt("performanceClass");
            allClasses = data.getBoolean("allClassesUnlocked");
            position = data.require("mapPosition").asFloatArray();
            if (gate.id <= 0 || !data.getBoolean("isActive") || data.getInt("eventType") != 0
                    || data.getInt("rewardType") != 0 || data.getInt("tickets") != 1
                    || data.getInt("goldFallback") != 1 || carClass < 0 || carClass > 5
                    || position.length != 3 || data.getInt("numOpponents") <= 0) {
                throw new IllegalArgumentException("Unsupported world race");
            }
            key = "world." + gate.id + ".";
            if (save == null) return;
            plays = Math.max(0, save.getInteger(key + "plays", 0));
            if (plays == 0) return;
            place = save.getInteger(key + "place", 0);
            if (place < 1 || place > data.getInt("numOpponents") + 1) place = 0;
            time = save.getFloat(key + "time", 600f);
            if (!(time > 0 && time < 600f)) time = 600f;
            if (place > 0) gate.record(Math.max(0, 4 - place));
        }

        void save(Preferences target) {
            target.putInteger(key + "plays", plays).putInteger(key + "place", place)
                    .putFloat(key + "time", time).putFloat(key + "cooldown", cooldownUntil);
        }
    }

    private final PlayerProgress player;
    private final Race[] races;
    private final DriftEvent[] activities;
    private CircuitRace session;
    private int selected = -1, selectedClass, lastPaidAttempt = -1;
    private String selectedCar;

    WorldProgress(PlayerProgress player, Preferences save, JsonValue catalog, JsonValue poseData,
                  DriftEvent[] activities) {
        this.player = player;
        this.activities = activities;
        JsonValue rows = catalog == null ? null : rows(catalog, "races");
        JsonValue poses = poseData == null ? null : rows(poseData, "races");
        races = new Race[rows == null ? 0 : rows.size];
        Map<Integer, Gate> byId = new HashMap<>();
        for (DriftEvent event : activities) {
            if (event.sourceId() > 0) add(byId, event.gate);
        }
        if (rows != null) {
            if (poses != null && poses.size != rows.size) throw new IllegalArgumentException("Race pose count");
            JsonValue pose = poses == null ? null : poses.child;
            int i = 0;
            for (JsonValue row : rows) {
                Race race = new Race(row, save);
                add(byId, race.gate);
                if (pose != null) {
                    if (pose.getInt("raceIndex") != race.gate.raceIndex
                            || pose.getInt("sourceId", race.gate.id) != race.gate.id) {
                        throw new IllegalArgumentException("Mismatched race poses");
                    }
                    race.poses = pose;
                    pose = pose.next;
                }
                races[i++] = race;
            }
        }
        // A partial catalog may end before the next course. Never resolve by raceIndex or name.
        for (Gate gate : byId.values()) gate.next = byId.get(gate.nextId);
        for (Gate gate : byId.values()) gate.propagate();
    }

    private static void add(Map<Integer, Gate> gates, Gate gate) {
        if (gates.put(gate.id, gate) != null) throw new IllegalArgumentException("Duplicate course ID");
    }

    static JsonValue rows(JsonValue data, String key) {
        if (data.getInt("schemaVersion") != 1 || !data.require(key).isArray())
            throw new IllegalArgumentException("World catalog version");
        return data.get(key);
    }

    public int size() { return races.length; }
    public boolean isRace(int i) { return i >= 0 && i < races.length; }
    public JsonValue course(int i) { return races[i].data; }
    public JsonValue poses(int i) { return races[i].poses; }
    public int plays(int i) { return races[i].plays; }
    public int bestPlace(int i) { return races[i].place; }
    public float bestTime(int i) { return races[i].time; }
    public boolean unlocked(int i) { return isRace(i) && races[i].gate.unlocked(); }
    public boolean completed(int i) { return unlocked(i) && races[i].gate.completed(); }

    public boolean accepts(int i, int carClass) {
        return isRace(i) && carClass >= 0 && carClass <= 5
                && (races[i].allClasses || carClass == races[i].carClass);
    }

    public boolean eligible(int i, int carClass) {
        return unlocked(i) && accepts(i, carClass) && player.tickets() > 0;
    }

    /** The result panel may retry with gold after the last ordinary ticket was spent. */
    public boolean canRetry(int i, int carClass) {
        return session != null && selected == i && selectedClass == carClass && session.finished()
                && lastPaidAttempt == session.attempt() && (player.tickets() > 0 || player.gold() > 0);
    }

    /** The prompt chooses a destination before it checks the player's class at the start. */
    public int choose(float x, float y, float z) {
        if (player.tickets() <= 0) return -1;
        int incomplete = -1, closest = -1;
        float best = Float.POSITIVE_INFINITY, now = player.epochSeconds();
        for (int i = 0; i < races.length; ++i) {
            Race race = races[i];
            if (!race.gate.unlocked() || race.cooldownUntil - now >= 1) continue;
            if (!race.gate.completed()) {
                incomplete = i;
                continue;
            }
            float[] p = race.position;
            float dx = x - p[0], dy = y - p[1], dz = z - p[2];
            float distance = dx*dx + dy*dy + dz*dz;
            if (distance < best) {
                best = distance;
                closest = i;
            }
        }
        return incomplete >= 0 ? incomplete : closest;
    }

    /** Ticket mode clears live timers when the map icons are shown, including after a reload. */
    public void mapOpened() {
        for (Race race : races) race.cooldownUntil = 0;
        for (DriftEvent event : activities) event.refreshMapTimer();
    }

    boolean enter(CircuitRace race, int i, String car, int carClass, boolean retry) {
        if (race == null || !race.world || !isRace(i) || !player.owns(car)
                || race.sourceId() != races[i].gate.id || race.active()) return false;
        if (retry) {
            if (race != session || !canRetry(i, carClass) || !car.equals(selectedCar)) return false;
        } else {
            if (race.finished() || !eligible(i, carClass)) return false;
            lastPaidAttempt = -1;
        }
        session = race;
        selected = i;
        selectedClass = carClass;
        selectedCar = car;
        return true;
    }

    void leave() {
        session = null;
        selected = lastPaidAttempt = -1;
        selectedCar = null;
    }

    /** Stage the record in the same preference transaction as the debit and rewards. */
    boolean finish(CircuitRace race, Preferences save) {
        if (race != session || !race.finished() || race.attempt() <= lastPaidAttempt
                || race.position() < 1 || race.position() > race.fieldSize()
                || !(race.elapsed() > 0) || !Float.isFinite(race.elapsed())) return false;
        Race record = races[selected];
        lastPaidAttempt = race.attempt();
        ++record.plays;
        record.cooldownUntil = player.epochSeconds() + 900f;
        if (race.elapsed() < record.time) record.time = race.elapsed();
        if (record.place == 0 || race.position() < record.place) record.place = race.position();
        boolean first = record.gate.record(Math.max(0, 4 - record.place));
        if (first && record.gate.raceIndex >= 6) player.countUnlock(false);
        if (save != null) record.save(save);
        return true;
    }
}
