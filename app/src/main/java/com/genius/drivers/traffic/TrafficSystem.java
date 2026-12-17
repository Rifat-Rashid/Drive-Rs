package com.genius.drivers.traffic;

import com.badlogic.gdx.Gdx;
import com.genius.drivers.world.RegionPacks;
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
    private final TrafficNetwork[] initialRoads;
    private TrafficNetwork riviera;
    private boolean pendingRiviera;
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
                lanes("alpine/"));
        pendingRiviera=RegionPacks.riviera();
        terrainGrip = new JsonReader().parse(Gdx.files.internal("local/surfaces.json"))
                .require("rows").get(1).getFloat("grip");
    }

    private static byte[] lanes(String pack) {
        return Gdx.files.internal(pack+"index.json").exists() && Gdx.files.internal(pack+"lanes.bin").exists()
                ? Gdx.files.internal(pack+"lanes.bin").readBytes() : null;
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings) {
        this(maxActive,random,graph,settings,null,null);
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings, byte[] east) {
        this(maxActive,random,graph,settings,east,null);
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings, byte[] east,byte[] south) {
        if (settings.getInt("schemaVersion") != 1 || maxActive < 1)
            throw new IllegalArgumentException("Traffic configuration");
        int poolSize = settings.getInt("carsInPool");
        int density = settings.getInt("density");
        if (density<1 || poolSize<density) throw new IllegalArgumentException("Traffic capacity");
        normalLimit = Math.min(maxActive,density);
        denseLimit = Math.min(maxActive,Math.multiplyExact(density,2));
        network = new TrafficNetwork(graph, settings, random);
        // Each regional graph has its own random stream, spawn cursor and lane occupancy.
        alpine = east==null ? null : network.region(east,176);
        riviera = south==null ? null : network.region(south,945);
        initialRoads=new TrafficNetwork[]{network,alpine,riviera};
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
        if (riviera!=null) riviera.reset();
        pool.clear();
        for (int i = 0; i < cars.length; i++) {
            remove(cars[i]);
            pool.addLast(i);
        }
    }

    public int activeCount() { return cars.length - pool.size(); }
    public int limit() { return enhanced ? denseLimit : normalLimit; }

    // The predictor and the first southern spawn can request the same graph
    // in either order. Both run on the driving thread. Do not reload on reset
    // or when crossing a region boundary with traffic still in view.
    private TrafficNetwork riviera() {
        if (pendingRiviera) {
            byte[] south=lanes("riviera/");
            if (south!=null) riviera=network.region(south,945);
            pendingRiviera=false;
        }
        return riviera;
    }

    TrafficNetwork activeNetwork(float x,float z) {
        if (z< -3000 && riviera()!=null) return riviera;
        return alpine!=null && x>=5000 ? alpine : network;
    }

    /** Initial predictor geometry, including any explicitly supplied test graphs.
     * On Android the southern pack is separate even after visiting it. */
    public float[][] roadLanes() {
        return roadLanes(initialRoads);
    }

    public float[][] rivieraRoadLanes() {
        return roadLanes(riviera());
    }

    /** Independent XYZ polylines. Never inspect occupants or advance a spawn cursor. */
    private static float[][] roadLanes(TrafficNetwork... regions) {
        int count=0;
        for (TrafficNetwork graph:regions) if (graph!=null) count+=graph.lanes.length;
        float[][] result=new float[count][];
        int i=0;
        for (TrafficNetwork graph:regions) {
            if (graph==null) continue;
            for (TrafficNetwork.Lane road:graph.lanes) {
                float[] lane=result[i++]=new float[road.points.length*3];
                int n=0;
                for (Point p:road.points) {
                    lane[n++]=p.x;
                    lane[n++]=p.y;
                    lane[n++]=p.z;
                }
            }
        }
        return result;
    }

    private void clearDensity() {
        network.clearDensity();
        if (alpine!=null) alpine.clearDensity();
        if (riviera!=null) riviera.clearDensity();
    }

    /** Switch between simulation ticks. Preserve nearby traffic when reducing the limits. */
    public void setEnhanced(boolean enabled, VehicleState player) {
        if (enabled==enhanced) return;
        enhanced=enabled;
        if (enabled || activeCount()==0) return;
        clearDensity();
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
        if (point.profileMph>=0) for (Car car:cars) {
            if (!car.active) continue;
            Point other=car.pilot.current;
            if (other!=null && other.lane==point.lane && Math.abs(other.index-point.index)<32) return false;
        }
        return true;
    }

    private void occupy(Point p) {
        // An actor may still be visible after the player crosses a pack boundary.
        p.lane.owner.occupy(p.lane);
    }

    // Only vehicles ahead on this same directed path can form a queue.
    // This avoids braking for opposing traffic and nearby parallel bends.
    private float followingLimit(Point p,VehicleState player) {
        if (p==null || p.profileMph<0) return Float.POSITIVE_INFINITY;
        float mph=Math.min(p.profileMph,playerSpeedLimit(p,player));
        for (Car car:cars) {
            if (!car.active) continue;
            Point next=car.pilot.current;
            if (next!=null && next.lane==p.lane && next.index>p.index)
                mph=Math.min(mph,Math.max(0,(next.index-p.index-4)*2.5f));
        }
        return mph;
    }

    // Riviera has directed, non-wrapping samples every 2.5 m. Test the
    // player's position on the actual path ahead, including curves. At
    // 60 mph a 3 m/s² stop takes 120 m plus the vehicle and camera gap.
    static float playerSpeedLimit(Point p,VehicleState player) {
        if (p==null || p.profileMph<0 || p.distance2(player)>155*155)
            return Float.POSITIVE_INFINITY;
        for (int i=0;i<60 && p.next!=null;i++,p=p.next) {
            Point q=p.next;
            float dx=q.x-p.x,dz=q.z-p.z;
            float x=player.x-p.x,z=player.z-p.z;
            if (Math.abs(x)>5 || Math.abs(z)>5) continue;
            float length2=dx*dx+dz*dz, dot=x*dx+z*dz;
            if (i==0 && dot<0) return Float.POSITIVE_INFINITY;
            float t=Math.min(1,Math.max(0,dot/length2));
            x-=t*dx;
            z-=t*dz;
            if (x*x+z*z>2.1f*2.1f || Math.abs(player.y-p.y-t*(q.y-p.y))>2.5f) continue;
            // Limit closing speed near a queue, with extra braking distance
            // at speed. Use only the component along the lane at the leader.
            float leader=Math.max(0,(player.vx*dx+player.vz*dz)/(float)Math.sqrt(length2));
            float free=(i+t)*2.5f-12;
            float approach=Math.max(0,leader+free*.75f);
            float braking=(float)Math.sqrt(Math.max(0,leader*leader+6*free));
            return Math.min(approach,braking)*2.2369363f;
        }
        return Float.POSITIVE_INFINITY;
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
        clearDensity();
        for (int i = 0; i < cars.length; ++i) {
            Car car = cars[i];
            if (!car.active) continue;
            VehicleState s = car.state;
            float d2 = distance2(player,s);
            car.outside = d2 > network.outer2 ? car.outside + 1 : 0;
            car.road=resident(s.x,s.z,car.road);
            if (car.outside > 5 || car.road==null || (car.pilot.parked && car.pilot.current.profileMph==0
                    && network.eligible(d2,false)
                    && !camera.frustum.pointInFrustum(s.x,s.y,-s.z))) {
                remove(car);
                pool.addLast(i);
                continue;
            }
            car.step(terrainGrip,followingLimit(car.pilot.current,player));
            if (car.pilot.current != null) occupy(car.pilot.current);
        }
        int slots = limit() - activeCount();
        if (world == null || slots <= 0) return;
        TrafficNetwork active=activeNetwork(player.x,player.z);
        active.scan(player, camera, enhanced);
        // In dense traffic a rejected candidate must not exhaust the last open slot.
        // draw() consumes each of the bounded scan's candidates at most once.
        while (slots>0 && !pool.isEmpty()) {
            Point p = active.draw();
            if (p == null) break;
            int laneLimit = enhanced ? 2*p.lane.limit : p.lane.limit;
            Tile road=p.lane.density<laneLimit ? resident(p.x,p.z,null) : null;
            if (road!=null && ((!enhanced && p.profileMph<0) || freeSpace(p))) {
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
        pendingRiviera=false;
        riviera=null;
        for (Car car:cars) car.pilot.start(null);
        world = null;
    }
}
