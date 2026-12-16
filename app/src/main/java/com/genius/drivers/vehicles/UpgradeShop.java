package com.genius.drivers.vehicles;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;
import com.genius.drivers.progression.PlayerProgress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Per-car performance parts. The preview can change the displayed stats without changing a drive. */
public final class UpgradeShop {
    public static final int WHEELS = 15, UNDERGLOW = 18;
    private static final int TURBO = 1, FLYWHEEL = 2, EXHAUST = 6, BRAKES = 11, SUSPENSION = 16, WEIGHT = 17;
    private static final int DRIFT = 3;
    // Each successive engine item uses the horsepower and speed accumulated so far.
    private static final int[] ORDER = {BRAKES, SUSPENSION, WEIGHT, FLYWHEEL, 3, 4, 5, 6, 7, 8, 9, 10, TURBO};
    private static final String[] CLASSES = {"S2", "S1", "A", "B", "C", "D"};

    public static final class Part {
        public final int type, level, cost, rgba;
        public final String name;
        public final JsonValue style, mount, shader;
        private final String identity;
        private final float hp, mph, weight, rpm, spring, damper, height, brakeTorque, brakePower;
        private final JsonValue turbo;

        private Part(JsonValue item, float priceScale, JsonValue turbos) {
            type = item.getInt("type");
            level = item.getInt("level");
            name = item.getString("name");
            identity = Integer.toString(level);
            style = mount = shader = null;
            cost = (int) (item.getInt("cost") * priceScale);
            int[] color = item.require("color").asIntArray();
            if (level < 0 || level > 5 || cost < 0 || (level == 0) != (cost == 0)
                    || color.length != 3 || name.isEmpty()) {
                throw new IllegalArgumentException("Invalid upgrade item");
            }
            rgba = (color[0] << 24) | (color[1] << 16) | (color[2] << 8) | 255;
            hp = item.getFloat("horsepowerBaseline", 0);
            mph = item.getFloat("mphBaseline", 0);
            weight = item.getFloat("weight", 0);
            rpm = item.getFloat("rpmBoost", 0);
            spring = item.getFloat("spring", 0);
            damper = item.getFloat("damper", 0);
            height = item.getFloat("rideHeightAdjustment", 0);
            brakeTorque = item.getFloat("brakeTorque", 0);
            brakePower = item.getFloat("brakePower", 0);
            turbo = type == TURBO && level != 0 ? turbos.require(String.valueOf(level)) : null;
        }

        private Part(int category, JsonValue item, JsonValue vehicle, JsonValue effect, float priceScale) {
            shader = effect;
            type = category;
            style = item;
            mount = vehicle;
            name = item.getString("name");
            level = item.getInt("level");
            cost = (int) (item.getInt("cost") * priceScale);
            // Several sets share a tier. Their ownership and selection are independent.
            identity = type == WHEELS ? item.getString("address") : item.getString("key");
            if (name.isEmpty() || cost < 0 || (level == 0) != (cost == 0)
                    || (level == 0) != (item.getInt("id") == 0) || (level != 0 && identity.isEmpty()))
                throw new IllegalArgumentException("Invalid appearance item");
            if (type == UNDERGLOW) {
                float[] tint = item.require("tint").asFloatArray();
                rgba = (Math.round(255 * tint[0]) << 24) | (Math.round(255 * tint[1]) << 16)
                        | (Math.round(255 * tint[2]) << 8) | Math.round(255 * tint[3]);
            } else {
                if (level != 0 && !(item.getFloat("radius") > 0)) throw new IllegalArgumentException("Wheel radius");
                rgba = -1;
            }
            turbo = null;
            hp = mph = weight = rpm = spring = damper = height = brakeTorque = brakePower = 0;
        }
    }

    private final Preferences store;
    private final PlayerProgress progress;
    private final JsonValue catalog, wheels, underglow;
    private final Map<Integer, Part> previews = new HashMap<>();
    private final Map<Integer, List<Part>> options = new HashMap<>();
    private final Map<Integer, Part> fitted = new HashMap<>();
    private JsonValue stock, spec;
    private String id, prefix;
    private Part preview;
    private Build displayed, installed;

    public UpgradeShop(Preferences store, PlayerProgress progress, JsonValue catalog) {
        this(store, progress, catalog, null, null);
    }

    public UpgradeShop(Preferences store, PlayerProgress progress, JsonValue catalog,
                       JsonValue wheels, JsonValue underglow) {
        this.wheels = wheels;
        this.underglow = underglow;
        if (catalog.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Upgrade data version");
        this.store = store;
        this.progress = progress;
        this.catalog = catalog;
    }

    /** Supply the unmodified entry from the garage or dealer catalog. */
    public void select(JsonValue stockVehicle) {
        stock = stockVehicle;
        id = stock.getString("id");
        prefix = "parts." + id + ".";
        spec = catalog.require("cars").get(id);
        preview = null;
        previews.clear();
        options.clear();
        fitted.clear();
        if (spec != null && stock.has("upgrade") && !stock.get("upgrade").isNull()) {
            float price = PaintShop.priceScale(spec.getFloat("powerToWeightRatio"));
            JsonValue turbos = catalog.require("turboProfiles").require(spec.getInt("turboProfile"));
            for (JsonValue entry : catalog.require("parts")) {
                int type = entry.getInt("type");
                if (type < BRAKES && !spec.getBoolean("engine")) continue;
                Part item = new Part(entry, price, turbos);
                List<Part> choices = options.computeIfAbsent(type, ignored -> new ArrayList<>());
                for (Part prior : choices) {
                    if (prior.level == item.level) throw new IllegalArgumentException("Duplicate upgrade");
                }
                choices.add(item);
            }
            addStyles(WHEELS, wheels, price);
            addStyles(UNDERGLOW, underglow, price);
            for (Map.Entry<Integer, List<Part>> entry : options.entrySet()) {
                int type = entry.getKey();
                entry.setValue(Collections.unmodifiableList(entry.getValue()));
                String selection = "";
                if (store != null) {
                    selection = isStyle(type) ? store.getString(prefix + type + ".selection", "")
                            : Integer.toString(store.getInteger(prefix + type + ".level", 0));
                }
                Part selected = entry.getValue().get(0);
                if (selected.level != 0) throw new IllegalArgumentException("Missing stock part");
                for (Part item : entry.getValue()) {
                    if (item.identity.equals(selection) && owns(item)) selected = item;
                }
                fitted.put(type, selected);
            }
        }
        displayed = installed = new Build(null);
    }

    public static boolean isStyle(int type) { return type == WHEELS || type == UNDERGLOW; }

    private void addStyles(int type, JsonValue data, float scale) {
        if (data == null) return;
        JsonValue car = data.require("cars").require(id);
        if (!car.getBoolean("available", true)) return;
        List<Part> items = new ArrayList<>();
        for (JsonValue entry : data.require("items")) {
            Part part = new Part(type, entry, car, data.get("shader"), scale);
            for (Part other : items) if (other.identity.equals(part.identity))
                throw new IllegalArgumentException("Duplicate appearance item");
            items.add(part);
        }
        options.put(type, items);
    }

    /** Pending appearance choices coexist only in the showroom. */
    public Part style(int type, boolean showroom) {
        Part part = showroom && previews.containsKey(type) ? previews.get(type) : fitted.get(type);
        return part == null || part.level == 0 ? null : part;
    }

    public int tokens() { return progress.upgradeTokens(id); }

    public boolean editable() {
        return !options.isEmpty() && store != null && progress.owns(id);
    }

    public List<Part> options(int type) { return options.getOrDefault(type, Collections.emptyList()); }
    public Part current() { return preview; }
    public boolean equipped(Part item) { return item != null && fitted.get(item.type) == item; }

    public boolean owns(Part item) {
        return item != null && options(item.type).contains(item)
                && (item.level == 0 || (editable() && store.getBoolean(key(item), false)));
    }

    private String key(Part item) { return prefix + item.type + "." + item.identity; }

    /** An owned item equips on selection. Unowned items require a separate purchase. */
    public boolean preview(Part item) {
        if (!editable() || item == null || !options(item.type).contains(item)) return false;
        preview = item;
        if (item.style != null) previews.put(item.type, item);
        if (owns(item)) {
            if (!equipped(item)) fit(item);
            displayed = installed;
        } else {
            displayed = item.style != null ? installed : new Build(item);
        }
        return true;
    }

    public boolean buy() {
        if (!editable() || preview == null || owns(preview) || !progress.spendForUpgrade(id, preview.cost)) {
            return false;
        }
        store.putBoolean(key(preview), true);
        fit(preview);
        return true;
    }

    private void fit(Part item) {
        fitted.put(item.type, item);
        if (item.style != null) store.putString(prefix + item.type + ".selection", item.identity);
        else store.putInteger(prefix + item.type + ".level", item.level);
        store.flush();
        displayed = installed = new Build(null);
    }

    public void leaveShowroom() {
        close();
        previews.clear();
    }

    public void close() {
        preview = null;
        displayed = installed;
    }

    public float horsepower() { return displayed.horsepower; }
    public float weight() { return displayed.weight; }
    public float fittedHorsepower() { return installed.horsepower; }
    public float fittedWeight() { return installed.weight; }
    public String upgradedClass() { return displayed.performanceClass; }

    /** Match opponents to fitted parts. The displayed horsepower is rounded for the garage only. */
    public int raceClass(int stockClass) {
        if (installed==null || installed.count==0) return stockClass;
        float torque=stock.require("engine").getFloat("engineTorque")+installed.torque;
        return installed.classIndex(installed.horsepower,torque,stock.getFloat("weight"));
    }

    /** Only installed, purchased parts affect the independent physics and handling configuration. */
    public JsonValue apply() { return buildVehicle(true); }

    /** The preview meshes are fitted to the stock wheel anchors in the selection room. */
    public JsonValue showroomVehicle() { return buildVehicle(false); }

    private JsonValue buildVehicle(boolean fitWheels) {
        JsonValue vehicle = copy(stock);
        if (!editable()) return vehicle;
        Part wheels = style(WHEELS, false);
        if (fitWheels && wheels != null) {
            vehicle.addChild("wheelUpgrade", copy(wheels.style));
            float radius = wheels.style.getFloat("radius");
            for (JsonValue wheel : vehicle.require("physics").require("wheels")) put(wheel, "radius", radius);
        }
        Build build = installed;
        if (build.count == 0) return vehicle;
        JsonValue upgrade = vehicle.require("upgrade");
        put(upgrade, "fittedHorsepower", build.horsepower);
        put(upgrade, "turboLevel", fitted.containsKey(TURBO) ? fitted.get(TURBO).level : 0);
        put(upgrade, "exhaustLevel", fitted.containsKey(EXHAUST) ? fitted.get(EXHAUST).level : 0);
        put(upgrade, "totalHorsepower", build.hp);
        put(upgrade, "totalTorque", build.torque);
        put(upgrade, "totalMPH", build.mph);
        put(upgrade, "totalWeight", build.weightDelta);
        put(upgrade, "rpmBoost", build.rpm);
        put(upgrade, "rpmPercentBoost", build.rpm / 100f);
        if (build.turbo != null) {
            JsonValue turbo = copy(build.turbo);
            put(turbo, "rpmScale", 1f);
            vehicle.remove("turbo");
            vehicle.addChild("turbo", turbo);
        }
        if (build.weightDelta != 0) {
            put(vehicle, "weight", build.weight);
            JsonValue controller = stock.require("controller");
            float factor = controller.getBoolean("useCustomMassIncrease") ? controller.getFloat("massIncrease") : 1.4f;
            put(vehicle.require("physics"), "mass", build.weight * factor);
        }
        Part brakes = fitted.get(BRAKES);
        if (brakes != null && brakes.level != 0) {
            // These are separate upgrade totals. The controller keeps its own stock brake constants.
            put(upgrade, "brakeTorque", brakes.brakeTorque);
            put(upgrade, "brakePower", brakes.brakePower);
            upgrade.addChild("driftBrakes", new JsonValue(brakes.level == DRIFT));
            if (brakes.level == DRIFT) put(vehicle.require("drift"), "brakeUpgradeScale", spec.getFloat("brakeUpgradeScale"));
        }
        Part suspension = fitted.get(SUSPENSION);
        if (suspension != null && suspension.level != 0) {
            fitSuspension(vehicle, suspension);
        }
        return vehicle;
    }

    private void fitSuspension(JsonValue vehicle, Part item) {
        JsonValue upgrade = vehicle.require("upgrade");
        put(upgrade, "spring", item.spring);
        put(upgrade, "damper", item.damper);
        put(upgrade, "rideHeightAdjustment", item.height);
        upgrade.addChild("driftSuspension", new JsonValue(item.level == DRIFT));
        float minimum = spec.getFloat("minSuspensionHeight");
        for (JsonValue wheel : vehicle.require("physics").require("wheels")) {
            put(wheel, "travel", Math.max(minimum, wheel.getFloat("travel") + item.height));
            if (wheel.require("position").getFloat(2) > 0) continue;
            if (item.spring != 0) put(wheel, "spring", item.spring);
            if (item.damper != 0) put(wheel, "damper", item.damper);
        }
        if (item.level == DRIFT) {
            JsonValue drift = vehicle.require("drift");
            put(drift, "inertiaScale", drift.getFloat("inertiaScale") * spec.getFloat("suspensionUpgradeScale"));
        }
    }

    private static JsonValue copy(JsonValue object) {
        return new JsonReader().parse(object.toJson(JsonWriter.OutputType.json));
    }

    private static void put(JsonValue object, String field, float value) {
        object.remove(field);
        object.addChild(field, new JsonValue((double) value));
    }

    private static float scale(float high, float low, float start, float end, float value) {
        float ratio = (1f / (end - start)) * (Math.min(value, end) - start);
        return high + (low - high) * ratio;
    }

    private static float reduction(int level) {
        switch (level) {
            case 1: return .09f;
            case 2: return .12f;
            case 3: return .15f;
            case 4: return .19f;
            default: return 0;
        }
    }

    private final class Build {
        private float hp, torque, mph, weightDelta, rpm;
        private int count;
        private JsonValue turbo;
        private final float horsepower, weight;
        private final String performanceClass;

        Build(Part candidate) {
            JsonValue engine = stock.require("engine");
            float base = engine.getFloat("horsepower");
            float baseWeight = stock.getFloat("weight");
            float speed = stock.require("controller").getFloat("maxMPH");
            JsonValue u = stock.get("upgrade");
            float boosted = 0;
            for (int type : ORDER) {
                // The stats panel excludes the previewed category from the installed list.
                if (candidate != null && candidate.type == type) continue;
                Part part = fitted.get(type);
                if (part == null || part.level == 0) continue;
                ++count;
                float before = base + hp;
                float factor = horsepowerScale(u, before);
                hp += part.hp * factor;
                // Torque samples the scaling curve after this part's horsepower has been credited.
                torque += (part.hp * .5f) * horsepowerScale(u, base + hp);
                float gain = part.mph;
                if (gain == 0 && part.hp > 0) gain = part.hp * .15f;
                if (part.turbo != null) {
                    turbo = part.turbo;
                    boosted = before * (factor * (turbo.getFloat("powerIncreasePercentage") / 100f));
                    gain = boosted * .15f;
                }
                mph += gain * scale(1.2f, .25f, 100, 200, speed + mph);
                rpm += part.rpm;
                weightDelta += type == WEIGHT ? -baseWeight * reduction(part.level) : part.weight;
            }
            float previewGain = 0;
            if (candidate != null) {
                float before = base + hp;
                float factor = horsepowerScale(u, before);
                previewGain = candidate.turbo == null ? candidate.hp * factor
                        : before * (factor * (candidate.turbo.getFloat("powerIncreasePercentage") / 100f));
                weightDelta += candidate.type == WEIGHT ? -baseWeight * reduction(candidate.level) : candidate.weight;
            }
            horsepower = base + hp + previewGain + boosted;
            weight = baseWeight + weightDelta;
            performanceClass = count == 0 ? "--" : grade(engine.getFloat("engineTorque") + torque, baseWeight);
        }

        private float horsepowerScale(JsonValue u, float value) {
            return scale(u.getFloat("maxHorsepowerScale"), u.getFloat("minHorsepowerScale"),
                    u.getFloat("horsepowerScaleThreshold"), u.getFloat("horsepowerScaleMaxHP"), value);
        }

        private String grade(float totalTorque, float baseWeight) {
            return CLASSES[classIndex((float)Math.rint(horsepower),totalTorque,baseWeight)];
        }

        private int classIndex(float power,float totalTorque,float baseWeight) {
            float ratio = (.667f * power + .333f * totalTorque) / baseWeight
                    + spec.getFloat("performanceClassOffset");
            int index = ratio > .9f ? 0 : ratio > .45f ? 1 : ratio > .25f ? 2 :
                    ratio > .2f ? 3 : ratio > .14f ? 4 : 5;
            int original = spec.getInt("performanceClass");
            return Math.max(original - 2, Math.min(original, index));
        }
    }
}
