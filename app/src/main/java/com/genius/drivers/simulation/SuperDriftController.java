package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import static com.genius.drivers.simulation.DrivingMath.*;

/** One locally driven vehicle. Advance exactly once before each physics step. */
public final class SuperDriftController {
    public enum Mode { ARCADE, SIMCADE, SIM }

    public static final float FIXED_SECONDS = DT;

    private final HandlingConfig config;
    private final VehicleConfig physics;
    private final DrivingBody body;
    private DriverState driver;
    private WheelControl wheels;
    private BodyControl forces;
    private Stability stability;
    private float frameDelta, smoothedDelta;

    public SuperDriftController(HandlingConfig config, VehicleConfig physics) {
        this.config = config;
        this.physics = physics;
        this.body = new DrivingBody(physics);
        reset();
    }

    /** A road pilot owns its inputs even when the player has enabled steering assists. */
    public static SuperDriftController traffic(HandlingConfig config, VehicleConfig physics) {
        SuperDriftController controller = new SuperDriftController(config, physics);
        controller.driver.role = DriverState.Role.TRAFFIC;
        return controller;
    }

    /** Clears the pedals, gearbox, filters and contact history. Keeps the mode and driver role. */
    public void reset() {
        Mode mode = driver == null ? Mode.SIMCADE : driver.mode;
        DriverState.Role role = driver == null ? DriverState.Role.PLAYER : driver.role;
        driver = new DriverState(config);
        driver.mode = mode;
        driver.role = role;
        wheels = new WheelControl(config, physics);
        forces = new BodyControl(config, physics);
        stability = new Stability(physics, wheels);
        frameDelta = smoothedDelta = DT;
    }

    public void setMode(Mode mode) {
        if (mode == null) throw new IllegalArgumentException("Driving mode is required");
        driver.mode = mode;
    }

    /** Refresh before stepping the player. A drift zone has its own traction rules. */
    public void setEvent(boolean activeRace, boolean activeDriftZone) {
        driver.racing = activeRace;
        driver.driftZone = activeDriftZone;
    }

    void setRaceTransmission(boolean holdNeutral, boolean requestDrive) {
        driver.engine.raceTransmission(driver, holdNeutral, requestDrive);
    }

    /** Signed steering, positive to the right. All three pedal axes range from 0 to 1. */
    public void setInput(float steer, float throttle, float brake, float handbrake) {
        driver.rawSteering = clamp(steer, -1, 1);
        driver.accelerate = clamp(throttle, 0, 1);
        driver.rawBrake = clamp(brake, 0, 1);
        driver.rawHandbrake = clamp(handbrake, 0, 1);
        driver.tilt = false;
    }

    /** Call after setInput when steering from the landscape accelerometer, in units of gravity. */
    public void setTilt(float x) {
        float axis = x * 1.2f;
        driver.rawSteering = Math.abs(axis) < 0.1f ? 0f : clamp(axis, -1, 1);
        driver.tilt = true;
    }

    /** Supply the current contact. Tire response uses the cached hit from the preceding step. */
    public void setSurface(int wheel, float grip, boolean offRoad, boolean onRoad, boolean water) {
        wheels.surface(wheel, grip, offRoad, onRoad, water);
    }

    public void setCollisionFrames(int frames) {
        driver.collisionFrames = Math.max(frames, 0);
    }

    /** Refresh the drift friction vector once per rendered frame, after the fixed updates. */
    public void update(float frameSeconds) {
        update(frameSeconds, frameSeconds);
    }

    /** Supply a separate smoothed render duration when available for handbrake and entry timers. */
    public void update(float frameSeconds, float smoothedSeconds) {
        if (frameSeconds <= 0) return;
        frameDelta = frameSeconds;
        smoothedDelta = smoothedSeconds;
        driver.vectors(frameSeconds);
    }

    public void step(VehicleState state, DriveCommand command) {
        if (!driver.player()) {
            for (int i = 0; i < state.impactCount; ++i) {
                int layer = state.impactLayer[i];
                if (layer == 10 || layer == 13) {
                    driver.collisionFrames = 50;
                    break;
                }
            }
        }
        body.begin(state, command, driver.frictionAngle * RAD);
        driver.controls();
        driver.sample(state, body, smoothedDelta);
        wheels.step(driver, state, body);
        forces.step(driver, state, body, wheels.rr);
        driver.drift.step(driver, body, wheels.rr, frameDelta);
        stability.step(driver, state, body);
        if (driver.collisionFrames > 0) --driver.collisionFrames;
    }

    public float rpm() { return driver.engine.rpm; }
    public float rpmScale() { return driver.engine.rpmScale; }
    public float maxRpm() { return config.engine.maxRPM; }
    public float turboPressure() { return driver.engine.boostPressure(); }
    public float turboRpmScale() { return driver.engine.turboRpmScale(); }
    public float turboTimeAtMaxPressure() { return driver.engine.turboTimeAtMaxPressure(); }
    public float currentHorsepowerOutput() { return driver.engine.currentHorsepowerOutput(); }
    public float power() { return driver.engine.power; }
    public float torque() { return driver.engine.torque; }
    public int gear() { return driver.engine.gear; }
    public boolean shifting() { return driver.engine.changingMillis > 0; }
    public float mph() { return driver.mph; }
    public float visualMph() { return driver.mph * (1f / MPH_SCALE); }
    public float steerAngle() { return driver.steerAngle; }
    public boolean drifting() { return driver.drift.active; }
    public float driftGauge() { return driver.drift.gauge; }
    public float driftIncrement() { return driver.drift.increment; }
    public float driftScore() { return driver.drift.score; }
    public float currentDriftScore() { return driver.drift.currentScore; }
    public float lastDriftScore() { return driver.drift.lastScore; }
    public float bestDriftScore() { return driver.drift.bestScore; }
    public float throttle() { return driver.throttle; }
    public float brake() { return driver.brake; }
    public float handbrake() { return driver.handbrake; }
    public float forwardSpeed() { return driver.forward; }
    public float lateralSpeed() { return driver.side; }
    public int groundedWheels() { return driver.groundedCount; }
}
