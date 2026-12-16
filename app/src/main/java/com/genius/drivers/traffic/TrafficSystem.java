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
        private int outside;

        private Car(int index, VehicleConfig config, HandlingConfig handling,
                    TrafficNetwork network, JsonValue ai) {
            model = index;
            this.config = config;
            command = new DriveCommand(config);
            pilot = new TrafficPilot(network, ai);
            driver = new SuperDriftController(handling, config);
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

        private void step() {
            pilot.control(state, driver.mph(), driver.forwardSpeed());
            driver.setInput(pilot.steer, pilot.gas, pilot.brake, 0);
            for (int i = 0; i < config.count; ++i) {
                int layer = state.hitLayer[i];
                driver.setSurface(i, 1, layer == 9, layer == 15, false);
            }
            driver.step(state, command);
            scene.step(command);
            driver.update(VehiclePhysics.STEP);
            brake = driver.brake();
        }
    }

    private static final class Tile {
        final VehiclePhysics.Road mesh;
        final int layer, x, z;
        final int[] handles;

        Tile(VehiclePhysics.Road mesh, int layer, int x, int z, int capacity) {
            this.mesh = mesh;
            this.layer = layer;
            this.x = x;
            this.z = z;
            handles = new int[capacity];
        }
    }

    public final Car[] cars;
    private final TrafficNetwork network;
    private final ArrayDeque<Integer> pool = new ArrayDeque<>();
    private final ArrayList<Tile> tiles = new ArrayList<>();
    private final int limit;
    private boolean closed;

    /** The active count is capped separately from the number of models in the pool. */
    public TrafficSystem() { this(4); }

    public TrafficSystem(int maxActive) {
        this(maxActive, new Random());
    }

    public TrafficSystem(int maxActive, Random random) {
        this(maxActive, random, Gdx.files.internal(BASE + "lanes.bin").readBytes(),
                new JsonReader().parse(Gdx.files.internal(BASE + "models.json")));
    }

    TrafficSystem(int maxActive, Random random, byte[] graph, JsonValue settings) {
        if (settings.getInt("schemaVersion") != 1 || maxActive < 1)
            throw new IllegalArgumentException("Traffic configuration");
        limit = Math.min(maxActive, settings.getInt("density"));
        network = new TrafficNetwork(graph, settings, random);
        cars = new Car[settings.getInt("carsInPool")];
        JsonValue models = settings.require("models");
        for (int i = 0; i < models.size; ++i) {
            JsonValue model = models.get(i);
            VehicleConfig config = VehicleConfig.read(model);
            HandlingConfig handling = HandlingConfig.read(model);
            for (int j = i; j < cars.length; j += models.size) {
                cars[j] = new Car(i, config, handling, network, model.require("ai"));
            }
        }
        reset();
    }

    public void reset() {
        network.reset();
        pool.clear();
        for (int i = 0; i < cars.length; i++) {
            cars[i].active = false;
            pool.addLast(i);
        }
    }

    public int activeCount() { return cars.length - pool.size(); }

    /** Borrow until removeRoad or close. The stream owns the cooked mesh. */
    public void addRoad(VehiclePhysics.Road road, int layer) {
        addRoad(road, layer, UNBOUNDED, UNBOUNDED);
    }

    public void addRoad(VehiclePhysics.Road road, int layer, int tileX, int tileZ) {
        if (closed) throw new IllegalStateException("Traffic is closed");
        for (Tile tile : tiles) if (tile.mesh == road) throw new IllegalArgumentException("Duplicate tile");
        Tile tile = new Tile(road, layer, tileX, tileZ, cars.length);
        tiles.add(tile);
        for (int i = 0; i < cars.length; ++i) {
            if (cars[i].scene != null) tile.handles[i] = cars[i].scene.addRoad(road, layer);
        }
    }

    public void removeRoad(VehiclePhysics.Road road) {
        for (int j = 0; j < tiles.size(); ++j) {
            Tile tile = tiles.get(j);
            if (tile.mesh != road) continue;
            for (int i = 0; i < cars.length; ++i) {
                if (tile.handles[i] != 0) cars[i].scene.removeRoad(tile.handles[i]);
            }
            tiles.remove(j);
            return;
        }
    }

    private boolean resident(float px, float pz) {
        int x = (int)Math.floor(px / 500f), z = (int)Math.floor(pz / 500f);
        for (int i = 0; i < tiles.size(); ++i) {
            Tile t = tiles.get(i);
            if (t.x == UNBOUNDED || (x == t.x && z == t.z)) return true;
        }
        return false;
    }

    private void spawn(Point p) {
        int index = pool.removeFirst();
        Car car = cars[index];
        if (car.scene == null) {
            car.scene = new VehiclePhysics(car.config);
            for (Tile t : tiles) t.handles[index] = car.scene.addRoad(t.mesh, t.layer);
        }
        car.start(p);
        ++p.lane.density;
    }

    /** Advance once per physics tick with the latest rendered view for spawn visibility. */
    public void step(VehicleState player, PerspectiveCamera camera) {
        if (closed) throw new IllegalStateException("Traffic is closed");
        for (TrafficNetwork.Lane lane : network.lanes) lane.density = 0;
        for (int i = 0; i < cars.length; ++i) {
            Car car = cars[i];
            if (!car.active) continue;
            VehicleState s = car.state;
            float d2 = Vector3.dst2(player.x, player.y, player.z, s.x, s.y, s.z);
            car.outside = d2 > network.outer2 ? car.outside + 1 : 0;
            if (car.outside > 5 || !resident(s.x,s.z)) {
                car.active = false;
                pool.addLast(i);
                continue;
            }
            car.step();
            if (car.pilot.current != null) ++car.pilot.current.lane.density;
        }
        int slots = limit - activeCount();
        if (slots <= 0) return;
        network.scan(player, camera);
        for (int i = 0; i < slots && !pool.isEmpty(); ++i) {
            Point p = network.draw();
            if (p == null) break;
            if (p.lane.density < p.lane.limit && resident(p.x, p.z)) spawn(p);
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        tiles.clear();
        reset();
        for (Car car : cars) {
            if (car.scene != null) car.scene.close();
            car.scene = null;
            car.state = null;
        }
    }
}
