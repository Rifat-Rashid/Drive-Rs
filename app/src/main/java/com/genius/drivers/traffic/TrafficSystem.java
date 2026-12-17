package com.genius.drivers.traffic;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.traffic.TrafficNetwork.Point;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Random;

/** Fixed-step free-roam traffic. All changes run on the driving thread between scene steps. */
public final class TrafficSystem implements AutoCloseable {
    private static final String BASE = "local/traffic/";
    private static final String ALPINE = "alpine/";
    private static final int UNBOUNDED = Integer.MIN_VALUE;

    public static final class Car {
        public final int model;
        public final VehicleConfig config;
        public final DriveCommand command;
        public VehicleState state;
        public boolean active;
        public float brake;
        private final TrafficPilot pilot;
        private final SuperDriftController driver;
        private VehiclePhysics scene;
        private Tile road;
        private int outside;

        private Car(int index, VehicleConfig config, HandlingConfig handling,
                    TrafficNetwork network, JsonValue settings) {
            model = index;
            this.config = config;
            command = new DriveCommand(config);
            pilot = new TrafficPilot(network, settings, config);
            driver = SuperDriftController.traffic(handling, config);
        }

        private void start(Point p) {
            driver.reset();
            command.reset(config);
            pilot.start(p);
            scene.reset(p.x, p.y + 1, p.z, p.heading());
            state = scene.state();
            brake = 0;
            outside = 0;
            active = true;
        }

        private void step(float terrainGrip, float followingLimit) {
            pilot.control(state, driver.mph(), driver.forwardSpeed(),followingLimit);
            driver.setInput(pilot.steer, pilot.gas, pilot.brake, pilot.parked ? 1 : 0);
            for (int i = 0; i < config.count; ++i) {
                boolean dirt = state.grounded[i] && state.hitLayer[i] == 9;
                driver.setSurface(i, dirt ? terrainGrip : 1f, dirt, state.grounded[i] && !dirt, false);
            }
            driver.step(state, command);
            driver.update(VehiclePhysics.STEP);
            brake = driver.brake();
        }
    }

    private static final class Tile {
        final VehiclePhysics.Road mesh;
        final int x, z;
        boolean removed;
        Tile(VehiclePhysics.Road mesh, int x, int z) {
            this.mesh = mesh;
            this.x = x;
            this.z = z;
        }
    }

    private VehiclePhysics world;

    public void bind(VehiclePhysics scene) {
        if (world == scene) return;
        reset();
        world = scene;
    }

    private static void remove(Car car) {
        if (car.scene != null) car.scene.close();
        car.active = false;
        car.scene = null;
        car.state = null;
        car.road = null;
    }

    public final Car[] cars;
    private final TrafficNetwork network, alpine;
    private final ArrayDeque<Integer> pool = new ArrayDeque<>();
    private final ArrayList<Tile> tiles = new ArrayList<>();
    private final int normalLimit, denseLimit;
    private final int[] ordered;
    private final float[] distances;
    private float terrainGrip = 1f;
    private boolean enhanced;
    private boolean closed;

    /** The active count is capped separately from the number of models in the pool. */
    public TrafficSystem() { this(Integer.MAX_VALUE); }

    public TrafficSystem(int maxActive) {
        this(maxActive, new Random());
    }

    public TrafficSystem(int maxActive, Random random) {
        this(maxActive, random, Gdx.files.internal(BASE + "lanes.bin").readBytes(),
                new JsonReader().parse(Gdx.files.internal(BASE + "models.json")),
                Gdx.files.internal(ALPINE+"index.json").exists() && Gdx.files.internal(ALPINE+"lanes.bin").exists()
                        ? Gdx.files.internal(ALPINE+"lanes.bin").readBytes() : null);
        terrainGrip = new JsonReader().parse(Gdx.files.internal("local/surfaces.json"))
                .require("rows").get(1).getFloat("grip");
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings) {
        this(maxActive,random,graph,settings,null);
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings, byte[] expansion) {
        if (settings.getInt("schemaVersion") != 1 || maxActive < 1)
            throw new IllegalArgumentException("Traffic configuration");
        int poolSize = settings.getInt("carsInPool");
        int density = settings.getInt("density");
        if (density<1 || poolSize<density) throw new IllegalArgumentException("Traffic capacity");
        normalLimit = Math.min(maxActive,density);
        denseLimit = Math.min(maxActive,Math.multiplyExact(density,2));
        network = new TrafficNetwork(graph, settings, random);
        // Independent random stream and spawn cursor retain the original
        // population and drawing order everywhere west of the new cells.
        alpine = expansion==null ? null : new TrafficNetwork(expansion,settings,new Random(176),true);
        cars = new Car[Math.max(poolSize,denseLimit)];
        ordered = new int[cars.length];
        distances = new float[cars.length];
        JsonValue models = settings.require("models");
        for (int i = 0; i < models.size; ++i) {
            JsonValue model = models.get(i);
            VehicleConfig config = VehicleConfig.read(model);
            HandlingConfig handling = HandlingConfig.read(model);
            for (int j = i; j < poolSize; j += models.size) {
                cars[j] = new Car(i, config, handling, network, model);
                if (j+poolSize < cars.length)
                    cars[j+poolSize] = new Car(i, config, handling, network, model);
            }
        }
        reset();
    }

    public void reset() {
        network.reset();
        if (alpine!=null) alpine.reset();
        pool.clear();
        for (int i = 0; i < cars.length; i++) {
            remove(cars[i]);
            pool.addLast(i);
        }
    }

    public int activeCount() { return cars.length - pool.size(); }
    public int limit() { return enhanced ? denseLimit : normalLimit; }

    /** Independent XYZ polylines in simulation space for the streaming predictor.
     * Never follow random exits, inspect occupants or advance the spawn cursor. */
    public float[][] roadLanes() {
        int base=network.lanes.length;
        float[][] result=new float[base+(alpine==null ? 0 : alpine.lanes.length)][];
        for (int i=0;i<result.length;i++) {
            Point[] points=(i<base ? network.lanes[i] : alpine.lanes[i-base]).points;
            float[] lane=result[i]=new float[points.length*3];
            int n=0;
            for (Point p:points) {
                lane[n++]=p.x;
                lane[n++]=p.y;
                lane[n++]=p.z;
            }
        }
        return result;
    }

    /** Switch between simulation ticks. Preserve nearby traffic when reducing the limits. */
    public void setEnhanced(boolean enabled, VehicleState player) {
        if (enabled==enhanced) return;
        enhanced=enabled;
        if (enabled || activeCount()==0) return;
        network.clearDensity();
        if (alpine!=null) alpine.clearDensity();
        // Stable order for ties, with a single distance sample per car.
        int count=0;
        for (int i=0;i<cars.length;i++) if (cars[i].active) {
            float distance=distances[i]=distance2(cars[i].state,player);
            int j=count++;
            while (j>0 && Float.compare(distance,distances[ordered[j-1]])<0) {
                ordered[j]=ordered[j-1];
                j--;
            }
            ordered[j]=i;
        }
        int kept=0;
        for (int i=0;i<count;i++) {
            int index=ordered[i];
            Car car=cars[index];
            Point waypoint=car.pilot.current;
            if (kept<normalLimit && (waypoint==null || waypoint.lane.density<waypoint.lane.limit)) {
                kept++;
                if (waypoint!=null) occupy(waypoint);
            } else {
                remove(car);
                pool.addLast(index);
            }
        }
    }

    private static float distance2(VehicleState a,VehicleState b) {
        return Vector3.dst2(a.x,a.y,a.z,b.x,b.y,b.z);
    }

    private boolean freeSpace(Point point) {
        // At the higher density two neighboring waypoints may otherwise create
        // intersecting chassis before either driver has had a chance to move.
        for (Car car:cars) if (car.active && Math.abs(car.state.x-point.x)<8
                && point.distance2(car.state)<8*8) return false;
        if (point.alpineMph>=0) for (Car car:cars) {
            if (!car.active) continue;
            Point other=car.pilot.current;
            if (other!=null && other.lane==point.lane && Math.abs(other.index-point.index)<32) return false;
        }
        return true;
    }

    private void occupy(Point p) {
        (p.alpineMph>=0 ? alpine : network).occupy(p.lane);
    }

    // Only vehicles ahead on this same directed path can form a queue.
    // This avoids braking for opposing traffic and nearby parallel bends.
    private float followingLimit(Point p) {
        if (p==null || p.alpineMph<0) return Float.POSITIVE_INFINITY;
        float mph=p.alpineMph;
        for (Car car:cars) {
            if (!car.active) continue;
            Point next=car.pilot.current;
            if (next!=null && next.lane==p.lane && next.index>p.index)
                mph=Math.min(mph,Math.max(0,(next.index-p.index-4)*2.5f));
        }
        return mph;
    }

    /** Borrow until removeRoad or close. The stream owns the cooked mesh. */
    public void addRoad(VehiclePhysics.Road road, int layer) {
        addRoad(road, layer, UNBOUNDED, UNBOUNDED);
    }

    public void addRoad(VehiclePhysics.Road road, int layer, int tileX, int tileZ) {
        if (closed) throw new IllegalStateException("Traffic is closed");
        for (Tile tile : tiles) if (tile.mesh == road) throw new IllegalArgumentException("Duplicate tile");
        if (layer == 9) tiles.add(new Tile(road, tileX, tileZ));
    }

    public void removeRoad(VehiclePhysics.Road road) {
        for (int j = 0; j < tiles.size(); ++j) {
            if (tiles.get(j).mesh == road) {
                tiles.remove(j).removed=true;
                return;
            }
        }
    }

    private Tile resident(float px, float pz, Tile previous) {
        int x = (int)Math.floor(px / 500f), z = (int)Math.floor(pz / 500f);
        if (previous!=null && !previous.removed &&
                (previous.x==UNBOUNDED || (previous.x==x && previous.z==z))) return previous;
        for (int i = 0; i < tiles.size(); ++i) {
            Tile t = tiles.get(i);
            if (t.x == UNBOUNDED || (x == t.x && z == t.z)) return t;
        }
        return null;
    }

    private void spawn(Point p,Tile road) {
        int index = pool.removeFirst();
        Car car = cars[index];
        car.scene = world.addVehicle(car.config, car.command);
        car.start(p);
        car.road=road;
        occupy(p);
    }

    /** Advance once per physics tick with the latest rendered view for spawn visibility. */
    public void step(VehicleState player, PerspectiveCamera camera) {
        if (closed) throw new IllegalStateException("Traffic is closed");
        network.clearDensity();
        if (alpine!=null) alpine.clearDensity();
        for (int i = 0; i < cars.length; ++i) {
            Car car = cars[i];
            if (!car.active) continue;
            VehicleState s = car.state;
            float d2 = distance2(player,s);
            car.outside = d2 > network.outer2 ? car.outside + 1 : 0;
            car.road=resident(s.x,s.z,car.road);
            if (car.outside > 5 || car.road==null || (car.pilot.parked && car.pilot.current.alpineMph==0
                    && network.eligible(d2,false)
                    && !camera.frustum.pointInFrustum(s.x,s.y,-s.z))) {
                remove(car);
                pool.addLast(i);
                continue;
            }
            car.step(terrainGrip,followingLimit(car.pilot.current));
            if (car.pilot.current != null) occupy(car.pilot.current);
        }
        int slots = limit() - activeCount();
        if (world == null || slots <= 0) return;
        TrafficNetwork active=alpine!=null && player.x>=5000 ? alpine : network;
        active.scan(player, camera, enhanced);
        // In dense traffic a rejected candidate must not exhaust the last open slot.
        // draw() consumes each of the bounded scan's candidates at most once.
        while (slots>0 && !pool.isEmpty()) {
            Point p = active.draw();
            if (p == null) break;
            int laneLimit = enhanced ? 2*p.lane.limit : p.lane.limit;
            Tile road=p.lane.density<laneLimit ? resident(p.x,p.z,null) : null;
            if (road!=null && ((!enhanced && p.alpineMph<0) || freeSpace(p))) {
                spawn(p,road);
                slots--;
            } else if (!enhanced) slots--;
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        tiles.clear();
        reset();
        world = null;
    }
}
