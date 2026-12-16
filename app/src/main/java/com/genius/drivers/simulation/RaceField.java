package com.genius.drivers.simulation;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.CircuitRace;
import com.genius.drivers.progression.RaceOpponent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/** All opponents share the player's physics scene. The caller alone steps and closes it. */
public final class RaceField implements Disposable {
    private static final float RAY_START = 12f, RAY_LENGTH = 32f;

    public static final class Actor {
        public final int slot;
        public final JsonValue vehicle;
        public final VehicleConfig config;
        public final VehicleState state;
        public final DriveCommand command;
        public final SuperDriftController driver;
        public final RaceOpponent ai;
        private final VehiclePhysics body;
        private final HandlingConfig.Controller controls;
        private final float width, height, length;

        private Actor(CircuitRace race, int slot, VehiclePhysics scene, JsonValue vehicle, Random random,
                      RaceOpponent.Exit exit) {
            this.slot = slot;
            this.vehicle = vehicle;
            ai = new RaceOpponent(race, slot, vehicle.getString("id"), random, exit);
            JsonValue size = vehicle.require("size");
            width = size.getFloat(0);
            height = size.getFloat(1);
            length = size.getFloat(2);
            if (!(width > 0 && height > 0 && length > 0)) throw new IllegalArgumentException("Racer bounds");
            config = VehicleConfig.read(vehicle);
            command = new DriveCommand(config);
            HandlingConfig handling = HandlingConfig.read(vehicle);
            controls = handling.controller;
            controls.steerSpeed = .02f;
            controls.wheelReturnSpeed = .01f;
            controls.maxSteerAngle = ai.maxSteerDegrees();
            driver = new SuperDriftController(handling, config);
            body = scene.addVehicle(config, command);
            state = body.state();
        }

        private void place(float[] pose, SuperDriftController.Mode mode) {
            driver.setMode(mode);
            body.reset(pose[0], pose[1] + height + 1, pose[2], pose[3]);
            Arrays.fill(command.brakeTorque, controls.handbrakeTorque);
        }

        private void begin() {
            // The retained command replaces body velocities from this snapshot on the GO tick.
            state.vx = state.vy = state.vz = 0;
            state.wx = state.wy = state.wz = 0;
            ai.reset(state);
        }

        private void drive(boolean starting, boolean finished, float[] ray, float roadGrip, float dirtGrip) {
            if (starting) {
                driver.setRaceTransmission(true, false);
                driver.setInput(0, 0, 0, 1);
            } else {
                if (!finished) {
                    int mask = ai.frontSensor(state, width, length, ray);
                    ai.frontHit(body.linecastDistance(ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], mask));
                }
                ai.step(state, VehiclePhysics.STEP);
                controls.extraBrakePower = ai.extraBrakePower();
                driver.setRaceTransmission(finished, ai.shiftToDrive());
                driver.setInput(ai.steering(), ai.throttle(), ai.brake(), 0);
            }
            for (int i = 0; i < config.count; ++i) {
                boolean dirt = state.grounded[i] && state.hitLayer[i] == 9;
                boolean road = state.grounded[i] && !dirt;
                driver.setSurface(i, dirt ? dirtGrip : road ? roadGrip : 1, dirt, road, false);
            }
            driver.step(state, command);
        }

        private void recover(float[] pose) {
            body.reset(pose[0], pose[1] + 2, pose[2], pose[3]);
            command.reset(config);
            ai.reset(state);
        }
    }

    private final ArrayList<Actor> cars = new ArrayList<>();
    /** CPU slots in spawn order, with stable state objects for the renderer. */
    public final List<Actor> actors = Collections.unmodifiableList(cars);
    private final CircuitRace race;
    private final VehiclePhysics scene;
    private final VehicleState[] states;
    private final int playerClass, gridLayerMask;
    private final RaceOpponent.Exit exit;
    private final float roadGrip, dirtGrip;
    private final Random random;
    private final float[] pose = new float[4], ray = new float[6];
    private final HashMap<String, JsonValue> models = new HashMap<>();
    private SuperDriftController.Mode mode = SuperDriftController.Mode.SIMCADE;
    private boolean started, closed;

    public RaceField(CircuitRace race, VehiclePhysics scene, int playerClass) {
        this(race, scene, playerClass, new Random());
    }

    /** Supply a shared draw sequence to replay the same grid and lateral choices. */
    public RaceField(CircuitRace race, VehiclePhysics scene, int playerClass, Random random) {
        this(race, scene, playerClass, random, null);
    }

    /** For a world event pass the same course row used to construct the race. */
    public RaceField(CircuitRace race, VehiclePhysics scene, int playerClass, Random random, JsonValue course) {
        if (playerClass < 0 || playerClass > 5) throw new IllegalArgumentException("Player class");
        if (course == null && race.world)
            throw new IllegalArgumentException("Missing world race data");
        if (course != null && (!race.name().equals(course.getString("name")) || !race.world
                || race.sourceId() != course.getInt("sourceId", 0)
                || race.fieldSize() != course.getInt("numOpponents") + 1))
            throw new IllegalArgumentException("World race mismatch");
        gridLayerMask = course == null ? 0 : course.getInt("gridLayerMask");
        if (course != null && gridLayerMask == 0) throw new IllegalArgumentException("Empty race ground mask");
        exit = course == null ? null : new RaceOpponent.Exit(course);
        this.random = java.util.Objects.requireNonNull(random);
        this.race = race;
        this.scene = scene;
        this.playerClass = playerClass;
        states = new VehicleState[race.fieldSize()];
        states[0] = scene.state();
        JsonReader reader = new JsonReader();
        JsonValue racers = reader.parse(Gdx.files.internal("local/racers/racers.json"));
        for (JsonValue car : racers) {
            if (car.getInt("schemaVersion") != 1 || car.getInt("controlSystem") != 2
                    || models.put(car.getString("id"), car) != null)
                throw new IllegalArgumentException("Invalid race vehicle");
        }
        JsonValue surfaces = reader.parse(Gdx.files.internal("local/surfaces.json")).require("rows");
        roadGrip = surfaces.get(0).getFloat("grip");
        dirtGrip = surfaces.get(1).getFloat("grip");
    }

    public void setMode(SuperDriftController.Mode mode) {
        if (mode == null) throw new IllegalArgumentException("Driving mode");
        this.mode = mode;
        for (int i = 0; i < cars.size(); i++) cars.get(i).driver.setMode(mode);
    }

    /** Call once after loading grid collision. Returns player X, surface Y, Z, yaw in spawn.
     * The owner remains responsible for positioning the player with its own clearance. */
    public void place(float[] spawn) {
        if (closed || !cars.isEmpty()) throw new IllegalStateException("Field already placed or disposed");
        if (spawn.length < 4) throw new IllegalArgumentException("Player pose");
        try {
            grid(0, spawn);
            for (int slot = 1; slot < states.length; ++slot) {
                String name = race.opponent(slot, playerClass, random.nextFloat());
                JsonValue car = models.get(name);
                if (car == null) throw new IllegalArgumentException("Missing race vehicle " + name);
                grid(slot, pose);
                Actor actor = new Actor(race, slot, scene, car, random, exit);
                cars.add(actor);
                actor.place(pose, mode);
                states[slot] = actor.state;
            }
        } catch (RuntimeException | Error failure) {
            dispose();
            throw failure;
        }
    }

    /** Once the grid is loaded again, replay with the same actors and mode.
     * As for place(), the owner positions the player using the returned ground height. */
    public void restart(float[] spawn) {
        if (closed || cars.isEmpty()) throw new IllegalStateException("No race field");
        if (spawn.length < 4) throw new IllegalArgumentException("Player pose");
        race.reset();
        started = false;
        grid(0, spawn);
        for (Actor car : cars) {
            grid(car.slot, pose);
            car.ai.restart();
            car.command.reset(car.config);
            car.driver.reset();
            car.controls.extraBrakePower = car.ai.extraBrakePower();
            car.place(pose, mode);
        }
    }

    private void grid(int slot, float[] out) {
        race.grid(slot, random.nextFloat(), out);
        float from = out[1] + RAY_START + (slot == 0 ? 1 : 0);
        if (exit == null) {
            float y = scene.roadHeight(out[0], from, out[2]);
            if (!Float.isFinite(y) || from - y > RAY_LENGTH)
                throw new IllegalStateException("Missing pavement at circuit slot " + slot);
            out[1] = y;
            return;
        }
        // Dirt grids can have terrain as their only support. Use the closest
        // surface selected by the course, including when layers overlap.
        float gap = scene.linecastDistance(out[0], from, out[2], out[0], from - RAY_LENGTH, out[2],
                gridLayerMask);
        if (!Float.isFinite(gap))
            throw new IllegalStateException("Missing ground at " + race.name() + " slot " + slot);
        out[1] = from - gap;
    }

    /** Call immediately before the owner scene's single fixed step, including the countdown. */
    public void step() {
        if (cars.isEmpty()) throw new IllegalStateException("No race field");
        if (!started && race.active()) {
            started = true;
            for (int i = 0; i < cars.size(); i++) cars.get(i).begin();
        }
        for (int i = 0; i < cars.size(); i++) {
            Actor car = cars.get(i);
            car.drive(!started, race.finished(car.slot), ray, roadGrip, dirtGrip);
        }
    }

    /** Consume the entire scene's refreshed snapshots once. Player recovery stays with the caller. */
    public void afterStep() {
        if (cars.isEmpty()) throw new IllegalStateException("No race field");
        race.step(VehiclePhysics.STEP, states);
        for (int i = 0; i < cars.size(); i++) {
            Actor car = cars.get(i);
            if (race.recover(car.slot, pose)) car.recover(pose);
        }
    }

    /** Refresh drift friction on the render clock, matching the player controller. */
    public void update(float frameDelta) {
        for (int i = 0; i < cars.size(); i++) cars.get(i).driver.update(frameDelta);
    }

    @Override public void dispose() {
        if (closed) return;
        closed = true;
        for (int i = cars.size() - 1; i >= 0; --i) cars.get(i).body.close();
        cars.clear();
        models.clear();
        Arrays.fill(states, null);
    }
}
