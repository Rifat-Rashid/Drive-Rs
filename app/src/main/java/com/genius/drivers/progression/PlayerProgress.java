package com.genius.drivers.progression;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.SuperDriftController;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Local player records. Free driving does not complete an event or grant its reward. */
public final class PlayerProgress {
    public enum Currency { CREDITS, GOLD, NONE }

    private static final class Car {
        final JsonValue settings;
        final Currency currency;
        final int cost;
        final float ratio;
        boolean owned;

        Car(JsonValue settings, Preferences preferences) {
            this.settings = settings;
            if (settings.getBoolean("starter", false)) {
                currency = Currency.NONE;
                cost = 0;
                ratio = 0;
                owned = true;
            } else {
                String sale = settings.getString("currency", "");
                currency = "CREDITS".equals(sale) ? Currency.CREDITS
                        : "GOLD".equals(sale) ? Currency.GOLD : Currency.NONE;
                cost = settings.getInt("cost", -1);
                ratio = settings.getFloat("powerToWeightRatio", 0);
                owned = offered() && preferences != null && preferences.getBoolean("owned." + settings.name, false);
            }
        }

        boolean offered() {
            return currency != Currency.NONE && cost > 0 && ratio > 0 && Float.isFinite(ratio);
        }
    }

    private static final float MILES_PER_METRE = .000621371204f;
    private final Preferences preferences;
    private final LongSupplier clock;
    private final Map<String, Car> cars = new HashMap<>();
    private final int[] thresholds;
    private final float noticeDuration, tankSeconds;
    private final int refuelCost, dailyTickets;
    private final DriftEvent[] courses;
    private DriftEvent event;
    private CircuitRace circuit;
    private CityEvent city;
    private String cityCar;
    private int credits, gold, xp, level, tickets;
    private float x, y, z;
    private float totalMiles, driveMiles, bestDrift, noticeSeconds;
    private float tankSize, mpg, gallons, fuelSeconds;
    private float ticketResetHour;
    private boolean drifting, driving;
    private String notice;

    /** Pass null for transient measurement runs. */
    public PlayerProgress(Preferences preferences) {
        this(preferences, new JsonReader().parse(Gdx.files.internal("local/progression/rules.json")),
                Gdx.files.internal("local/dealer/cars.json").exists());
    }

    PlayerProgress(Preferences preferences, JsonValue data) {
        this(preferences, data, true);
    }

    PlayerProgress(Preferences preferences, JsonValue data, boolean dealerAvailable) {
        this(preferences, data, dealerAvailable, System::currentTimeMillis);
    }

    PlayerProgress(Preferences preferences, JsonValue data, boolean dealerAvailable, LongSupplier clock) {
        if (data.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Progress data version");
        this.preferences = preferences;
        this.clock = clock;
        thresholds = data.require("thresholds").asIntArray();
        if (thresholds.length < 2) throw new IllegalArgumentException("Missing XP thresholds");
        for (JsonValue settings : data.require("gauges")) {
            if (!dealerAvailable && !settings.getBoolean("starter", false)) continue;
            Car car = new Car(settings, preferences);
            if (!car.owned && !car.offered()) continue;
            if (cars.put(settings.name, car) != null) throw new IllegalArgumentException("Duplicate vehicle");
        }
        noticeDuration = data.getFloat("notificationSeconds");
        credits = data.getInt("credits");
        gold = data.getInt("gold");
        dailyTickets = data.getInt("tickets");
        tickets = dailyTickets;
        refuelCost = data.getInt("refuelCost");
        tankSeconds = data.getFloat("fuelSeconds");
        if (refuelCost <= 0 || !(tankSeconds > 1)) throw new IllegalArgumentException("Invalid refuel data");
        fuelSeconds = tankSeconds;
        if (preferences != null) {
            credits = preferences.getInteger("credits", credits);
            gold = preferences.getInteger("gold", gold);
            tickets = preferences.getInteger("tickets", tickets);
            ticketResetHour = preferences.getFloat("tickets.resetHour", 0);
            xp = preferences.getInteger("xp", 0);
            totalMiles = preferences.getFloat("miles", 0);
            bestDrift = preferences.getFloat("bestDrift", 0);
        }
        level = levelFor(xp, thresholds);
        JsonValue drifts = data.get("driftEvents"), tours = data.get("timedEvents");
        courses = new DriftEvent[(drifts == null ? 0 : drifts.size) + (tours == null ? 0 : tours.size)];
        int index = 0;
        if (drifts != null) for (JsonValue item : drifts) {
            courses[index++] = new DriftEvent(this, item, preferences, false);
        }
        if (tours != null) for (JsonValue item : tours) {
            courses[index++] = new DriftEvent(this, item, preferences, true);
        }
        event = courses.length == 0 ? null : courses[0];
        refreshTickets();
    }

    /** A rolling UTC interval. The original converts whole epoch seconds to float before division. */
    private void refreshTickets() {
        if (preferences == null) return;
        float hour = (float)(clock.getAsLong() / 1000L) / 3600f;
        if (hour < ticketResetHour) return;
        // A profile created before the reset clock was added keeps its existing balance.
        if (ticketResetHour > 0) tickets = dailyTickets;
        ticketResetHour = hour + 24f;
        preferences.putFloat("tickets.resetHour", ticketResetHour).putInteger("tickets", tickets).flush();
    }

    float epochSeconds() { return (float)(clock.getAsLong() / 1000.0); }

    /** Re-anchor on reposition. Garage previews cannot drive or enter an event. */
    public boolean beginDrive(String id, VehicleState state) {
        driving = city==null ? owns(id) : id.equals(cityCar);
        drifting = false;
        notice = null;
        driveMiles = 0;
        if (!driving) {
            for (DriftEvent course : courses) course.onDrive("", false);
            return false;
        }
        JsonValue car = cars.get(id).settings;
        for (DriftEvent course : courses) course.onDrive(id, car.getBoolean("driftCar", false));
        tankSize = car.getFloat("fuelTankSize");
        mpg = car.getFloat("milesPerGallon");
        gallons = car.getFloat("currentFuelLevel");
        if (!(tankSize > 0 && mpg > 0)) throw new IllegalArgumentException("Fuel gauge settings");
        x = state.x;
        y = state.y;
        z = state.z;
        return true;
    }

    public void step(VehicleState state, SuperDriftController driver) {
        if (!driving) return;
        travel(state);
        if (city==null && event != null) event.step(state, driver.driftIncrement(), SuperDriftController.FIXED_SECONDS);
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

    /** Call during active driving frames. Fuel time is separate from the distance gauge. */
    public void update(float smoothedDelta) {
        refreshTickets();
        if (!(smoothedDelta > 0) || !Float.isFinite(smoothedDelta)) return;
        fuelSeconds = Math.max(0, fuelSeconds - smoothedDelta);
        if (notice != null && (noticeSeconds -= smoothedDelta) <= 0) notice = null;
    }

    public void save() {
        if (preferences == null) return;
        for (DriftEvent course : courses) course.save(preferences);
        preferences.putFloat("miles", totalMiles).putFloat("bestDrift", bestDrift)
                .putInteger("credits", credits).putInteger("gold", gold)
                .putInteger("tickets", tickets).putInteger("xp", xp).flush();
    }

    /** Session-only access to the loaded cars. No purchases, rewards or ownership writes. */
    public void enableTestGarage() {
        for (Car car:cars.values()) car.owned=true;
    }

    public boolean owns(String id) {
        Car car = cars.get(id);
        return car != null && car.owned;
    }

    public int price(String id) {
        Car car = cars.get(id);
        return car != null ? car.cost : -1;
    }

    public Currency currency(String id) {
        Car car = cars.get(id);
        return car != null ? car.currency : Currency.NONE;
    }

    public boolean canBuy(String id) {
        Car car = cars.get(id);
        return car != null && !car.owned && car.offered()
                && car.cost <= (car.currency == Currency.CREDITS ? credits : gold);
    }

    /** The garage invokes this only after the Buy action for the selected vehicle. */
    public boolean buyCar(String id) {
        if (!canBuy(id)) return false;
        Car car = cars.get(id);
        if (car.currency == Currency.CREDITS) credits -= car.cost;
        else gold -= car.cost;
        car.owned = true;
        xp += purchaseXp(car.ratio);
        level = levelFor(xp, thresholds);
        if (preferences != null) preferences.putBoolean("owned." + id, true);
        save();
        return true;
    }

    static int purchaseXp(float powerToWeight) {
        if (powerToWeight > .9f) return 25000;
        if (powerToWeight > .45f) return 10000;
        if (powerToWeight > .25f) return 5000;
        if (powerToWeight > .2f) return 2000;
        if (powerToWeight > .14f) return 1000;
        return 500;
    }

    public int upgradeTokens(String id) {
        return preferences == null || !owns(id) ? 0 : Math.max(0, preferences.getInteger("tokens." + id, 0));
    }

    /** Called by the per-car parts shop. Tokens and credits cannot be combined. */
    public boolean spendForUpgrade(String id, int cost) {
        if (cost <= 0 || !owns(id) || preferences == null) return false;
        int tokens = upgradeTokens(id);
        if (tokens >= cost) preferences.putInteger("tokens." + id, tokens - cost);
        else if (credits >= cost) {
            credits -= cost;
            preferences.putInteger("credits", credits);
        } else return false;
        // The shop flushes the payment, ownership and selection together.
        preferences.putInteger("upgradesPurchased", preferences.getInteger("upgradesPurchased", 0) + 1);
        return true;
    }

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

    void completeEvent(DriftEvent completed) {
        refreshTickets();
        if (event == null || event != completed || !event.finished() || tickets < event.ticketCost()) {
            throw new IllegalStateException("Invalid finish");
        }
        credits += event.creditsWon();
        xp += event.xpWon();
        level = levelFor(xp, thresholds);
        tickets -= event.ticketCost();
        save();
    }

    public boolean enterRace(CircuitRace race) {
        refreshTickets();
        if (race==null || inRace() || race.active() || race.finished() ||
                level<race.levelRequired() || (tickets<=0 && gold<=0)) return false;
        circuit=race;
        return true;
    }

    /** Only this attempt may use the assigned loaner. The garage and saved selection are untouched. */
    public boolean enterCity(CityEvent course,String selected) {
        refreshTickets();
        if (course==null || inRace() || course.active() || course.finished()
                || !owns(selected) || level<course.levelRequired()) return false;
        if (tickets<course.tickets() && (course.goldFallback()<=0 || gold<course.goldFallback())) return false;
        String id=course.stunt() ? course.carOverride() : selected;
        if (!cars.containsKey(id)) return false;
        cityCar=id;
        city=course;
        return true;
    }

    public void leaveCity() {
        if (city==null) return;
        city=null;
        cityCar=null;
        driving=false;
    }

    public float cityScore(CityEvent course) {
        return preferences==null ? 0 : preferences.getFloat("city."+course.eventName()+".score",0);
    }

    public boolean finishCity(CityEvent course,int mode) {
        if (course==null || course!=city || !course.finished() || mode<0 || mode>2) return false;
        refreshTickets();
        if (tickets>=course.tickets()) tickets-=course.tickets();
        else if (course.goldFallback()>0 && gold>=course.goldFallback()) gold-=course.goldFallback();
        else throw new IllegalStateException("Missing event entry");
        credits+=course.credits(mode);
        xp+=course.xp();
        level=levelFor(xp,thresholds);
        String key="city."+course.eventName()+".";
        if (preferences!=null)
            preferences.putInteger(key+"plays",preferences.getInteger(key+"plays",0)+1);
        if (!course.failed() && preferences!=null) {
            int medal=Math.max(course.medal(),preferences.getInteger(key+"medal",0));
            preferences.putInteger(key+"medal",medal);
            if (course.stunt()) {
                float time=preferences.getFloat(key+"time",Float.POSITIVE_INFINITY);
                preferences.putFloat(key+"time",Math.min(time,course.elapsed()));
            } else {
                float score=preferences.getFloat(key+"score",0);
                preferences.putFloat(key+"score",Math.max(score,course.score()));
            }
        }
        leaveCity();
        save();
        return true;
    }

    public boolean inRace() { return circuit!=null || city!=null; }

    public void leaveRace() { circuit=null; }

    public boolean finishRace(CircuitRace race,int mode) {
        if (race==null || circuit!=race || !race.finished() || mode<0 || mode>2) return false;
        refreshTickets();
        if (tickets>0) --tickets;
        else if (gold>0) --gold;
        else throw new IllegalStateException("Missing circuit entry");
        credits+=race.credits(mode);
        xp+=race.xp();
        level=levelFor(xp,thresholds);
        circuit=null;
        save();
        return true;
    }

    public DriftEvent event() { return event; }
    public int eventCount() { return courses.length; }
    public DriftEvent event(int index) { return courses[index]; }

    public boolean selectEvent(int index) {
        if (index < 0 || index >= courses.length || event.active() || event.finished()) return false;
        event = courses[index];
        return true;
    }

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
    public int tickets() { refreshTickets(); return tickets; }
    public float totalMiles() { return totalMiles; }
    public float driveMiles() { return driveMiles; }
    public float bestDrift() { return bestDrift; }
    public String notification() { return notice; }
    public float gaugeFraction() { return gallons / tankSize; }
    public float fuelSeconds() { return fuelSeconds; }
    public boolean lowFuel() {
        return !inRace() && fuelSeconds <= 1 && (event == null || (!event.active() && !event.finished()));
    }
    public int refuelCost() { return refuelCost; }
}
