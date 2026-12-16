package com.genius.drivers.progression;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.SuperDriftController;

/** Local player records. Free driving does not complete an event or grant its reward. */
public final class PlayerProgress {
    private static final float MILES_PER_METRE = .000621371204f;
    private final Preferences preferences;
    private final JsonValue gauges;
    private final int[] thresholds;
    private final float noticeDuration, tankSeconds;
    private final int gold, refuelCost;
    private final DriftEvent event;
    private int credits, xp, level, tickets;
    private float x, y, z;
    private float totalMiles, driveMiles, bestDrift, noticeSeconds;
    private float tankSize, mpg, gallons, fuelSeconds;
    private boolean drifting;
    private String notice;

    /** Pass null for transient measurement runs. */
    public PlayerProgress(Preferences preferences) {
        this(preferences, new JsonReader().parse(Gdx.files.internal("local/progression/rules.json")));
    }

    PlayerProgress(Preferences preferences, JsonValue data) {
        if (data.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Progress data version");
        this.preferences = preferences;
        thresholds = data.require("thresholds").asIntArray();
        if (thresholds.length < 2) throw new IllegalArgumentException("Missing XP thresholds");
        gauges = data.require("gauges");
        noticeDuration = data.getFloat("notificationSeconds");
        credits = data.getInt("credits");
        gold = data.getInt("gold");
        tickets = data.getInt("tickets");
        refuelCost = data.getInt("refuelCost");
        tankSeconds = data.getFloat("fuelSeconds");
        if (refuelCost <= 0 || !(tankSeconds > 1)) throw new IllegalArgumentException("Invalid refuel data");
        fuelSeconds = tankSeconds;
        if (preferences != null) {
            credits = preferences.getInteger("credits", credits);
            tickets = preferences.getInteger("tickets", tickets);
            xp = preferences.getInteger("xp", 0);
            totalMiles = preferences.getFloat("miles", 0);
            bestDrift = preferences.getFloat("bestDrift", 0);
        }
        level = levelFor(xp, thresholds);
        JsonValue events = data.get("driftEvents");
        event = events == null || events.size == 0 ? null : new DriftEvent(this, events.get(0), preferences);
    }

    /** Re-anchor on every reposition so spawning and recovery are not counted as distance. */
    public void beginDrive(String id, VehicleState state) {
        JsonValue car = gauges.require(id);
        if (event != null) event.onDrive(id, car.getBoolean("driftCar", false));
        tankSize = car.getFloat("fuelTankSize");
        mpg = car.getFloat("milesPerGallon");
        gallons = car.getFloat("currentFuelLevel");
        if (!(tankSize > 0 && mpg > 0)) throw new IllegalArgumentException("Fuel gauge settings");
        x = state.x;
        y = state.y;
        z = state.z;
        driveMiles = 0;
        drifting = false;
        notice = null;
    }

    public void step(VehicleState state, SuperDriftController driver) {
        travel(state);
        if (event != null) event.step(state, driver.driftIncrement(), SuperDriftController.FIXED_SECONDS);
        if (drifting && !driver.drifting()) {
            finishDrift(driver.lastDriftScore(), driver.mph());
        }
        drifting = driver.drifting();
    }

    void travel(VehicleState state) {
        float dx = state.x - x, dy = state.y - y, dz = state.z - z;
        float miles = (float) Math.sqrt(dx*dx + dy*dy + dz*dz) * MILES_PER_METRE;
        x = state.x;
        y = state.y;
        z = state.z;
        driveMiles += miles;
        totalMiles += miles;
        gallons = Math.max(0, gallons - miles / mpg);
    }

    void finishDrift(float score, float mph) {
        if (score > bestDrift) {
            bestDrift = score;
            save();
        }
        if (mph <= 30 || score <= 500) return;
        notice = score > 2000 ? "AMAZING DRIFT! YOU GOTTA TEACH ME!"
                : score > 1000 ? "SUPER DRIFT!" : "GREAT DRIFT!";
        noticeSeconds = noticeDuration;
    }

    /** Call during active free-roam frames. Fuel time is separate from the distance gauge. */
    public void update(float smoothedDelta) {
        if (!(smoothedDelta > 0) || !Float.isFinite(smoothedDelta)) return;
        fuelSeconds = Math.max(0, fuelSeconds - smoothedDelta);
        if (notice != null && (noticeSeconds -= smoothedDelta) <= 0) notice = null;
    }

    public void save() {
        if (preferences == null) return;
        if (event != null) event.save(preferences);
        preferences.putFloat("miles", totalMiles).putFloat("bestDrift", bestDrift)
                .putInteger("credits", credits).putInteger("tickets", tickets).putInteger("xp", xp).flush();
    }

    /** Commit the selected in-game item and its price together after an explicit purchase tap. */
    public boolean spendCredits(int cost) {
        if (cost <= 0 || credits < cost) return false;
        credits -= cost;
        save();
        return true;
    }

    /** Only called by the displayed offline refuel action. */
    public boolean refuelWithCredits() {
        if (!lowFuel() || !spendCredits(refuelCost)) return false;
        fuelSeconds = tankSeconds;
        return true;
    }

    void completeDrift() {
        if (event == null || !event.finished() || tickets <= 0) throw new IllegalStateException("Invalid finish");
        credits += event.creditsWon();
        xp += event.xpWon();
        level = levelFor(xp, thresholds);
        tickets--;
        save();
    }

    public DriftEvent event() { return event; }
    static int levelFor(int xp, int[] thresholds) {
        int result = 1;
        while (result < thresholds.length && xp > thresholds[result]) ++result;
        return result;
    }

    public int level() { return level; }
    public int xp() { return xp; }
    public int nextLevelXp() { return thresholds[Math.min(level, thresholds.length - 1)]; }
    public float levelProgress() { return Math.min(1, (float) xp / nextLevelXp()); }
    public int credits() { return credits; }
    public int gold() { return gold; }
    public int tickets() { return tickets; }
    public float totalMiles() { return totalMiles; }
    public float driveMiles() { return driveMiles; }
    public float bestDrift() { return bestDrift; }
    public String notification() { return notice; }
    public float gaugeFraction() { return gallons / tankSize; }
    public float fuelSeconds() { return fuelSeconds; }
    public boolean lowFuel() {
        return fuelSeconds <= 1 && (event == null || (!event.active() && !event.finished()));
    }
    public int refuelCost() { return refuelCost; }
}
