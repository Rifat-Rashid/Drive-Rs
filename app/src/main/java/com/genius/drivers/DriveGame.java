package com.genius.drivers;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.*;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.simulation.*;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.ui.DriveHud;
import com.genius.drivers.surfaces.SurfaceSystem;

final class DriveGame extends ApplicationAdapter {
    private static final String GEOMETRY = "local/geometry/";
    private final String run;
    private final DriveView view = new DriveView();
    private VehiclePhysics scene;
    private SuperDriftController driver;
    private DriveCommand command;
    private VehicleConfig config;
    private DriveRenderer renderer;
    private DriveHud hud;
    private SurfaceSystem effects;
    private RunLog log;
    private float[] spawn;
    private float accumulator;
    private int step;
    private boolean paused, flat;
    private PhysicsBench bench;

    DriveGame(String run) { this.run=run; }

    @Override public void create() {
        if (!Gdx.graphics.isGL30Available()) throw new IllegalStateException("OpenGL ES 3.0 is required");
        Gdx.app.log("Drive","Creating scene on "+Gdx.gl.glGetString(GL20.GL_RENDERER));
        if (!Gdx.files.internal("local/vehicle.json").exists() || "bench".equals(run)) {
            bench = new PhysicsBench();
            return;
        }
        JsonReader reader = new JsonReader();
        JsonValue vehicle = reader.parse(Gdx.files.internal("local/vehicle.json"));
        if (vehicle.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Vehicle data version");
        config = VehicleConfig.read(vehicle);
        driver = new SuperDriftController(HandlingConfig.read(vehicle),config);
        command = new DriveCommand(config);
        effects = new SurfaceSystem(config);
        scene = new VehiclePhysics(config);
        flat = "flat".equals(run) || "turn".equals(run);
        if (flat) {
            scene.addPlane(0);
            spawn = new float[4];
        } else {
            DriveRenderer.collision(scene,GEOMETRY+"collision.bin",15);
            DriveRenderer.collision(scene,GEOMETRY+"terrain.bin",9);
            spawn = reader.parse(Gdx.files.internal(GEOMETRY+"spawn.json")).asFloatArray();
        }
        renderer = new DriveRenderer(config,GEOMETRY);
        Gdx.input.setInputProcessor(view);
        hud = new DriveHud();
        if (run!=null) log = new RunLog(config.count);
        reset();
        Gdx.app.log("Drive","Ready "+vehicle.getString("name")+" wheels="+config.count+" mass="+config.mass);
    }

    private void reset() {
        driver.reset();
        effects.reset();
        command.reset(config);
        float clearance = 0;
        for (int i=0; i<config.count; i++)
            clearance=Math.max(clearance,config.radius[i]-config.wheelY[i]+config.suspensionDistance[i]);
        scene.reset(spawn[0],spawn[1]+clearance,spawn[2],spawn[3]);
        view.reset();
        accumulator = 0;
        paused = false;
    }

    @Override public void resize(int w,int h) {
        if (bench!=null) { bench.resize(w,h); return; }
        renderer.resize(w,h);
    }

    @Override public void render() {
        if (bench!=null) { bench.render(); return; }
        float delta = Math.min(.1f,Gdx.graphics.getDeltaTime());
        view.sample();
        if (paused) {
            if (Gdx.input.justTouched()) paused=false;
        } else if (view.pausePressed) paused=true;
        else if (view.resetPressed) reset();
        if (!paused) {
            accumulator+=delta;
            while (accumulator>=VehiclePhysics.STEP) {
                advance();
                accumulator -= VehiclePhysics.STEP;
            }
            driver.update(delta);
            effects.update(delta,driver);
            view.update(renderer.camera,scene.state(),delta);
        }
        renderer.draw(scene.state(), command, driver.brake());
        effects.draw(renderer.camera);
        hud.draw(view,driver,paused);
        if (log!=null) log.frame(step);
    }

    private void advance() {
        float gas=view.throttle, brake=view.brake, steer=view.steer, hand=view.handbrake;
        if (flat || "road".equals(run)) {
            gas = step>=100 && step<900 ? 1:0;
            brake = step>=900 && step<1350 ? 1:0;
            steer = "turn".equals(run) && step>=320 && step<720 ? .55f:0;
            hand=0;
        }
        driver.setInput(steer,gas,brake,hand);
        VehicleState state = scene.state();
        effects.sample(state,driver);
        driver.step(state,command);
        scene.step(command);
        if (!Float.isFinite(state.x+state.y+state.z)) throw new IllegalStateException("Nonfinite pose at step "+step);
        ++step;
        if (log!=null) log.record(step,steer,gas,brake,hand,state,command,driver);
        if (log!=null && step>=1500) { log.dispose(); log=null; }
        if (!flat && state.y < spawn[1]-65) reset();
    }

    @Override public void pause() {
        if (log!=null) log.flush();
        if (scene!=null) paused=true;
    }

    @Override public void dispose() {
        if (bench!=null) { bench.dispose(); return; }
        if (log!=null) log.dispose();
        hud.dispose();
        effects.dispose();
        renderer.dispose();
        scene.close();
    }
}
