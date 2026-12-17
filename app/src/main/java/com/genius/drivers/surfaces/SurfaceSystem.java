package com.genius.drivers.surfaces;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.SuperDriftController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/** Contact sampling is fixed-step. Marks and particles use the last sampled hit once per frame. */
public final class SurfaceSystem implements Disposable {
    public interface Coast {
        default boolean nearWater(float y) { return true; }
        float sand(float x,float z);
        default float sandWeight(float x,float z) { return BeachContact.sandWeight(sand(x,z)); }
        static boolean isSand(float weight) { return weight>.15f; }
        float height(float x,float z);
        float wetness(float x,float y,float z);
    }

    public static final class Surface {
        public final int index;
        public final String material;
        public final float grip, drag;
        public final boolean water, offRoad;
        final TireTracks tracks;
        final TireParticles particles;

        Surface(JsonValue row, Map<String,TireTracks> marks, Map<String,TireParticles> emitters) {
            index = row.getInt("index");
            material = row.getString("material", null);
            grip = row.getFloat("grip");
            drag = row.getFloat("drag");
            water = row.getInt("surfaceType") == 2;
            offRoad = material != null && !water;
            tracks = marks.get(row.getString("marks", null));
            particles = emitters.get(row.getString("emitter"));
        }
    }

    static final class Wheel {
        final BeachContact beach=new BeachContact();
        final Vector3 point = new Vector3(), normal = new Vector3(), velocity = new Vector3();
        final boolean powered;
        final float centerX;
        Surface surface;
        TireTracks tracks;
        TireParticles emitter;
        float pressure, slip, forward, markDelta, warmth;
        int layer;
        boolean snowy;
        float primary = -1, secondary = -1;
        int last = -1;

        Wheel(boolean powered, float centerX) {
            this.powered = powered;
            this.centerX = centerX;
        }

        void reset() {
            beach.clear();
            surface = null;
            snowy=false;
            markDelta = warmth = 0;
            primary = secondary = -1;
            last = -1;
        }
    }

    private final Surface[] rows = new Surface[5];
    private final VehicleConfig config;
    private final Random random;
    private final TireTracks[] tracks;
    private final TireParticles[] particles;
    private final Wheel[] wheels;
    private final Quaternion rotation = new Quaternion();
    private final Vector3 center = new Vector3(), up = new Vector3(), right = new Vector3(), forward = new Vector3();
    private final Vector3 position = new Vector3(), tire = new Vector3();
    private final float width, load, minSlip, maxSlip, interval, intensity;
    private final float minTime, maxTime, limit, driftMultiplier, spinBoost, spinWarmth, brakeBoost, brakeWarmth;
    private float time, skidLevel, sunlight = 1, particleAlpha = 1;
    private float submergedSeconds;
    private boolean atCoast;
    private boolean sandRelief,mudRelief;
    private SurfaceRenderer renderer;

    public SurfaceSystem(VehicleConfig config) {
        this(config, new JsonReader().parse(Gdx.files.internal("local/surfaces.json")), new RandomXS128());
    }

    public SurfaceSystem(VehicleConfig config, JsonValue tire) {
        this(config, withTires(tire), new RandomXS128());
    }

    private static JsonValue withTires(JsonValue tire) {
        JsonValue rows = new JsonReader().parse(Gdx.files.internal("local/surfaces.json"));
        rows.remove("tire");
        rows.addChild("tire", new JsonReader().parse(tire.toJson(com.badlogic.gdx.utils.JsonWriter.OutputType.json)));
        return rows;
    }

    SurfaceSystem(VehicleConfig config, JsonValue data, Random random) {
        if (data.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Surface data version");
        this.random = random;
        this.config = config;
        Map<String,TireTracks> marks = new LinkedHashMap<>();
        Map<String,TireParticles> emitters = new LinkedHashMap<>();
        for (JsonValue c : data.require("marks")) marks.put(c.name, new TireTracks(c));
        for (JsonValue c : data.require("emitters")) emitters.put(c.name, new TireParticles(c, random));
        tracks = marks.values().toArray(new TireTracks[0]);
        particles = emitters.values().toArray(new TireParticles[0]);
        for (JsonValue row : data.require("rows")) {
            Surface s = new Surface(row, marks, emitters);
            rows[s.index] = s;
        }
        for (Surface s : rows) Objects.requireNonNull(s, "Missing surface");
        JsonValue fx = data.require("tire");
        width = config.radius[0];
        load = config.mass * 9.81f / config.count;
        minSlip = fx.getFloat("minSlip");
        maxSlip = fx.getFloat("maxSlip");
        interval = fx.getFloat("updateInterval");
        intensity = fx.getFloat("intensity");
        minTime = fx.getFloat("minIntensityTime");
        maxTime = fx.getFloat("maxIntensityTime");
        limit = fx.getFloat("limitIntensityTime");
        driftMultiplier = fx.getFloat("driftSmokeMultiplier");
        spinBoost = fx.getFloat("wheelSpinBoost");
        spinWarmth = fx.getFloat("wheelSpinMinTyreWarmth");
        brakeBoost = fx.getFloat("heavyBrakingBoost");
        brakeWarmth = fx.getFloat("heavyBrakingMinTyreWarmth");
        int drive = fx.getInt("driveTrain");
        wheels = new Wheel[config.count];
        JsonValue offsets = fx.require("centerX");
        if (offsets.size != config.count) throw new IllegalArgumentException("Tire effect wheel count");
        for (int i = 0; i < config.count; ++i) {
            boolean powered = drive == 2 || (drive == 0 ? config.wheelZ[i] > 0 : config.wheelZ[i] < 0);
            wheels[i] = new Wheel(powered, offsets.getFloat(i));
        }
    }

    public void reset() {
        for (Wheel w : wheels) w.reset();
        for (TireTracks t : tracks) t.count = t.segments = 0;
        for (TireParticles e : particles) e.live = 0;
        time = skidLevel = submergedSeconds = 0;
        atCoast=false;
        sandRelief=mudRelief=false;
    }

    public Surface contact(int wheel) { return wheels[wheel].surface; }
    public float skidLevel() { return skidLevel; }

    /** Material identity includes null. Only unlisted live materials fall back to exact static friction. */
    public Surface resolve(String material, float staticFriction, boolean water) {
        if (water) return rows[4];
        for (Surface row : rows) if (Objects.equals(material, row.material)) return row;
        if (staticFriction == 0.6f) return rows[2];
        if (staticFriction == 0.55f) return rows[4];
        return rows[1];
    }

    public void setSunlight(float value) {
        sunlight = value;
        particleAlpha = MathUtils.lerp(0.33f, 0.995f, sunlight / 1.9f);
    }

    public void sample(VehicleState s, SuperDriftController driver) {
        sample(s, driver, null);
    }

    /** Optional resolved material per wheel when the caller has explicit material identities. */
    public void sample(VehicleState s, SuperDriftController driver, Surface[] contacts) {
        sample(s,driver,contacts,null);
    }

    public void sampleCoast(VehicleState s, SuperDriftController driver, Coast coast) {
        sample(s,driver,null,coast);
    }

    private void sample(VehicleState s, SuperDriftController driver, Surface[] contacts, Coast coast) {
        if (atCoast && coast==null) {
            // A live switch to Legacy must also retire existing Enhanced marks and dust.
            rows[2].tracks.count=rows[2].tracks.segments=0;
            rows[2].particles.live=0;
        }
        atCoast=coast!=null;
        boolean underwater=false;
        rotation.set(s.qx, s.qy, s.qz, s.qw);
        rotation.transform(center.set(config.comX, config.comY, config.comZ)).add(s.x, s.y, s.z);
        rotation.transform(up.set(Vector3.Y));
        rotation.transform(right.set(Vector3.X));
        rotation.transform(forward.set(Vector3.Z));
        for (int i = 0; i < wheels.length; ++i) {
            Wheel w = wheels[i];
            w.beach.clear();
            if (!s.grounded[i]) {
                w.surface = null;
                driver.setSurface(i, 1, false, false, false);
                continue;
            }
            w.layer = s.hitLayer[i];
            boolean road = s.hitLayer[i] != 9;
            Surface row = contacts == null ? rows[road ? 0 : 1] : contacts[i];
            w.point.set(s.hitX[i], s.hitY[i], s.hitZ[i]);
            if (coast!=null && !road) {
                BeachContact b=w.beach;
                b.sample(coast,w.point,config.radius[i]);
                if (b.depth>.025f) row=rows[4];
                else if (Coast.isSand(b.sand)) row=rows[2];
                driver.setSurface(i,b.grip(rows[1].grip,rows[2].grip,rows[4].grip),true,false,b.flooded>=1);
                underwater|=b.depth>1;
            } else driver.setSurface(i,row.grip,row.offRoad,road,row.water);
            w.surface = row;
            w.normal.set(s.normalX[i], s.normalY[i], s.normalZ[i]);
            w.forward = s.forwardSlip[i];
            w.slip = Math.abs(w.forward) + Math.abs(s.sidewaysSlip[i]);
            w.pressure = s.load[i] / load;
            // Static ground. Velocity at contact = v + omega cross (point - world COM).
            w.velocity.set(s.wx, s.wy, s.wz).crs(position.set(w.point).sub(center)).add(s.vx, s.vy, s.vz);
            float n2 = w.normal.len2();
            if (n2 > Float.MIN_VALUE) w.velocity.mulAdd(w.normal, -w.velocity.dot(w.normal) / n2);
        }
        // Require sustained immersion over the cabin. Ignore a passing crest or a
        // road running under the sea and give the player time to back out.
        // Once the cabin has gone under, ripples around the roof should not keep
        // restarting the recovery timer. Clear it when the car comes back out.
        float clearance=submergedSeconds>0?.40f:.72f;
        if (underwater && coast.height(s.x,s.z)>s.y+clearance)
            submergedSeconds+=SuperDriftController.FIXED_SECONDS;
        else submergedSeconds=0;
    }

    public boolean submerged() { return submergedSeconds>=.90f; }

    /** Apply to the same fixed-step command as steering, tire forces and aero. */
    public void applyResistance(DriveCommand command) {
        if (!atCoast) return;
        for (int i=0;i<wheels.length;i++) {
            Wheel w=wheels[i];
            if (w.surface!=null && w.surface.water) command.waterContact(i);
            w.beach.resist(command,w.point,center,w.velocity,w.pressure,load,w.slip);
        }
    }

    static float fraction(float low, float high, float x) {
        return high == low ? 0 : MathUtils.clamp((x - low) / (high - low), 0, 1);
    }

    public void update(float dt, SuperDriftController driver) {
        if (dt <= 0) return;
        time += dt;
        for (TireParticles e : particles) e.advance(dt);
        for (Wheel w : wheels) {
            mark(w, dt);
            emit(w, dt, driver.drifting(), driver.mph(), driver.throttle(), driver.brake());
        }
    }

    /** The Enhanced ground shader stamps these contacts with its own ageing.
     * Keep the normal skid strips on asphalt and on dry off-road surfaces. */
    public void useTerrainRelief(boolean sand,boolean mud) {
        useTerrainRelief(sand,mud,null);
    }

    public void useTerrainRelief(boolean sand,boolean mud,AlpineWinter winter) {
        sandRelief=sand;
        mudRelief=mud;
        for (Wheel w:wheels) {
            w.snowy=w.surface!=null && !w.surface.water && winter!=null && winter.enabled()
                    && winter.coverage(w.layer,w.point.x,w.point.y,w.point.z)>.12f;
        }
    }

    void mark(Wheel w, float dt) {
        boolean sand=w.surface==rows[2] && w.beach.sand>0;
        if (w.snowy || (sand && sandRelief) || (mudRelief && w.surface==rows[1])) {
            w.markDelta=0;
            w.last=-1;
            return;
        }
        if (!sand && w.last >= 0 && w.surface != null && w.markDelta < interval) {
            w.markDelta += dt;
            return;
        }
        float used = w.markDelta == 0 ? dt : w.markDelta;
        w.markDelta = 0;
        if (w.surface == null) {
            w.last = -1;
            return;
        }
        if (w.surface.tracks != w.tracks) {
            w.tracks = w.surface.tracks;
            w.last = -1;
        }
        if (w.tracks == null) return;
        float pressure = MathUtils.clamp(0.5f * intensity * w.pressure, 0, 1);
        float skid = fraction(minSlip, maxSlip, w.slip + 0.25f * Math.abs(w.forward));
        if (sand) skid=w.beach.imprint(skid);
        position.set(w.point).mulAdd(right, -w.centerX).mulAdd(w.velocity, used);
        if (sand && w.tracks.gap(position,w.last)) w.last=-1;
        w.last = w.tracks.add(position, w.normal, pressure, skid, width, w.last);
    }

    void emit(Wheel w, float dt, boolean drifting, float mph, float throttle, float brake) {
        TireParticles e = w.surface == null ? null : w.surface.particles;
        // The wave renderer owns Enhanced spray. Do not also spawn the flat water emitter.
        if (w.beach.depth>0 || w.snowy) e=null;
        float dust=w.surface==rows[2] && w.beach.sand>0 ? w.beach.dust() : 1;
        if (dust<.01f) e=null;
        if (e == null || e != w.emitter) w.primary = w.secondary = -1;
        w.emitter = e;
        if (e == null) {
            w.warmth = Math.max(0, w.warmth - dt);
            return;
        }
        do {
            position.set(random.nextFloat()*2 - 1, random.nextFloat()*2 - 1, random.nextFloat()*2 - 1);
        } while (position.len2() > 1);
        position.scl(width).add(w.point).mulAdd(up, width * 0.5f);
        float boost = drifting && w.powered ? Math.max(driftMultiplier * mph / 75f, (driftMultiplier + 1) * 0.5f) : 1;
        float abs = Math.abs(w.forward);
        if (mph < 20 && abs > 0.9f && throttle > 0.9f) {
            boost += abs * spinBoost;
            w.warmth = Math.max(w.warmth, maxSlip * spinWarmth);
        }
        if (abs > 0.9f && brake > 0.9f) {
            boost += abs * brakeBoost;
            w.warmth = Math.max(w.warmth, maxSlip * brakeWarmth);
        }
        float pressure = MathUtils.clamp(boost * w.pressure, 0, 1);
        float skid = fraction(minSlip, maxSlip, boost * w.slip);
        skidLevel += (skid - skidLevel) * 0.2f;
        float heat = e.slipDriven && skid > 0 ? pressure * skid * dt : -dt;
        w.warmth = MathUtils.clamp(w.warmth + heat, 0, limit);
        float ratio = skid * fraction(minTime, maxTime, w.warmth);
        tire.set(forward).scl(w.forward);
        w.primary = e.emit(time, w.primary, false, position, w.velocity, tire, pressure, ratio, sunlight, particleAlpha*dust);
        if (e.secondary) {
            w.secondary = e.emit(time, w.secondary, true, position, w.velocity, tire, pressure, ratio, sunlight, particleAlpha);
        }
    }

    /** Check the actual draw lists. Skid strips can outlive the slip that created them. */
    public boolean needsSceneDepth() {
        for (TireTracks t : tracks) if (t.segments > 0) return true;
        for (TireParticles e : particles) if (e.live > 0) return true;
        return false;
    }

    public void draw(Camera camera) {
        if (renderer == null) renderer = new SurfaceRenderer(tracks, particles);
        renderer.draw(camera, tracks, particles, atCoast ? rows[2].tracks : null);
    }

    @Override public void dispose() {
        if (renderer != null) renderer.dispose();
        renderer = null;
    }
}
