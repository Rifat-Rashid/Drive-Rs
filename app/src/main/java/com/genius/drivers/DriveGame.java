package com.genius.drivers;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.*;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.simulation.*;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.ui.DriveHud;
import com.genius.drivers.ui.MainMenu;
import com.genius.drivers.ui.Garage;
import com.genius.drivers.ui.EventMap;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.audio.EngineAudio;
import com.genius.drivers.audio.MenuMusic;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.vehicles.PaintShop;
import com.genius.drivers.traffic.TrafficSystem;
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
    private EngineAudio audio;
    private Garage garage;
    private MainMenu home;
    private MenuMusic music;
    private boolean atHome;
    private int activeCar;
    private PaintShop paint;
    private EventMap map;
    private DriftEvent event;
    private JsonValue vehicles;
    private int selected;
    private SuperDriftController.Mode mode;
    private boolean choosing;
    private Preferences save;
    private PlayerProgress progress;
    private float length;
    private TrafficSystem traffic;
    private boolean trafficEnabled;

    DriveGame(String run) { this.run=run; }

    @Override public void create() {
        if (!Gdx.graphics.isGL30Available()) throw new IllegalStateException("OpenGL ES 3.0 is required");
        Gdx.app.log("Drive","Creating scene on "+Gdx.gl.glGetString(GL20.GL_RENDERER));
        if (!Gdx.files.internal("local/garage.json").exists() || "bench".equals(run)) {
            bench = new PhysicsBench();
            return;
        }
        JsonReader reader = new JsonReader();
        vehicles = reader.parse(Gdx.files.internal("local/garage.json"));
        if (Gdx.files.internal("local/dealer/cars.json").exists()) {
            JsonValue dealer = reader.parse(Gdx.files.internal("local/dealer/cars.json"));
            while (dealer.size>0) vehicles.addChild(dealer.remove(0));
        }
        save = Gdx.app.getPreferences("driving-v1");
        progress = new PlayerProgress(run==null ? save : null);
        mode = SuperDriftController.Mode.SIMCADE;
        if (run==null) {
            String id=save.getString("car","");
            for (int i=0;i<vehicles.size;i++) if (vehicles.get(i).getString("id").equals(id) && progress.owns(id)) selected=i;
            int choice=save.getInteger("mode",1);
            if (choice>=0 && choice<3) mode=SuperDriftController.Mode.values()[choice];
        }
        traffic = run==null ? new TrafficSystem() : new TrafficSystem(Integer.MAX_VALUE, new java.util.Random(176));
        renderer = new DriveRenderer(traffic);
        Gdx.input.setInputProcessor(view);
        hud = new DriveHud();
        hud.setProgress(progress);
        view.tilt=view.hasTilt() && run==null && save.getBoolean("tilt",false);
        hud.metric=run==null && save.getBoolean("metric",false);
        paint = new PaintShop(save,progress);
        if (run==null) {
            music=new MenuMusic(save);
            garage = new Garage(paint,progress,music);
        }
        event = progress.event();
        map = new EventMap(progress);
        choosing = run==null;
        if (choosing) {
            home=new MainMenu(progress,save);
            activeCar=selected;
            atHome=true;
            home.enter();
            music.enter(false);
            Gdx.input.setCatchKey(Input.Keys.BACK,true);
        }
        loadVehicle(selected);
        if (run!=null) log = new RunLog(config.count);
    }

    private void loadVehicle(int index) {
        if (scene!=null) {
            audio.dispose();
            effects.dispose();
            traffic.bind(null);
            renderer.bind(null);
            scene.close();
        }
        selected=(index+vehicles.size)%vehicles.size;
        JsonValue vehicle = vehicles.get(selected);
        if (vehicle.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Vehicle data version");
        config = VehicleConfig.read(vehicle);
        driver = new SuperDriftController(HandlingConfig.read(vehicle),config);
        driver.setMode(mode);
        command = new DriveCommand(config);
        effects = new SurfaceSystem(config,vehicle.require("tire"));
        audio = new EngineAudio(vehicle.getString("id"));
        float[] size=vehicle.require("size").asFloatArray();
        length=size[2];
        view.setVehicleSize(length,size[1]);
        boolean offer=vehicle.has("currency");
        paint.select(vehicle.getString("id"),offer,vehicle.get("paint"),vehicle.getBoolean("paintAvailable",!offer));
        renderer.setPaint(paint.available()?paint.material:null);
        renderer.setVehicle(config,offer?"local/dealer/":GEOMETRY,vehicle.getString("mesh"));
        startScene();
        Gdx.app.log("Drive","Ready "+vehicle.getString("name")+" wheels="+config.count+" mass="+config.mass);
    }

    private void startScene() {
        scene = new VehiclePhysics(config);
        flat = choosing || "flat".equals(run) || "turn".equals(run) || "drift".equals(run);
        trafficEnabled = !flat && !"road".equals(run) && !"manual".equals(run);
        if (flat) {
            scene.addPlane(0);
            spawn = new float[4];
        } else {
            renderer.bind(scene);
            traffic.bind(scene);
            String origin = "road".equals(run) || "manual".equals(run) || "highway".equals(run) ? "spawn.json" : "roundabout.json";
            spawn = new JsonReader().parse(Gdx.files.internal(GEOMETRY+origin)).asFloatArray();
        }
        reset();
        if (choosing) for (int i=0;i<100;i++) scene.step(command);
    }

    private void changeScene(boolean garage) {
        traffic.bind(null);
        renderer.bind(null);
        scene.close();
        choosing=garage;
        startScene();
    }

    private void reset() {
        traffic.reset();
        driver.reset();
        effects.reset();
        audio.reset();
        command.reset(config);
        float clearance = 0;
        for (int i=0; i<config.count; i++)
            clearance=Math.max(clearance,config.radius[i]-config.wheelY[i]+config.suspensionDistance[i]);
        scene.reset(spawn[0],spawn[1]+clearance,spawn[2],spawn[3]);
        if (!flat && !renderer.stream(spawn[0],spawn[2])) throw new IllegalStateException("Start outside world");
        boolean owned = progress.beginDrive(vehicles.get(selected).getString("id"),scene.state());
        if (!choosing && !owned) throw new IllegalStateException("Unowned vehicle");
        view.reset();
        accumulator = 0;
        paused = false;
    }

    private void returnHome() {
        audio.pause();
        event.abort();
        progress.save();
        if (!choosing) changeScene(true);
        if (activeCar!=selected) loadVehicle(activeCar);
        boolean returning=atHome;
        atHome=true;
        home.enter();
        if (!returning) music.enter(false);
    }

    private void drive() {
        music.stop();
        activeCar=selected;
        save.putString("car",vehicles.get(selected).getString("id")).putInteger("mode",mode.ordinal()).flush();
        atHome=false;
        changeScene(false);
        if (!progress.lowFuel()) audio.resume();
    }

    @Override public void resize(int w,int h) {
        if (bench!=null) { bench.resize(w,h); return; }
        renderer.resize(w,h);
    }

    @Override public void render() {
        if (bench!=null) { bench.render(); return; }
        float delta = Math.min(.1f,Gdx.graphics.getDeltaTime());
        if (!flat && !renderer.stream(scene.state().x,scene.state().z)) reset();
        view.sample();
        boolean back=run==null && Gdx.input.isKeyJustPressed(Input.Keys.BACK);
        if (atHome) {
            if (back) home.back();
            switch (home.input(delta)) {
                case WORLD: drive(); return;
                case GARAGE: music.enter(true); garage.enter(); atHome=false; return;
                case COURSE: home.message("COURSE DATA UNAVAILABLE"); break;
                default: break;
            }
            if (home.showsCar()) {
                home.camera(renderer.camera,scene.state(),length,delta);
                renderer.drawHome(scene.state(),command,vehicles.get(selected).getString("id"));
            }
            home.draw();
            return;
        }
        if (choosing) {
            String id=vehicles.get(selected).getString("id");
            switch (back ? garage.back() : garage.input(id,delta)) {
                case HOME: returnHome(); return;
                case NEXT: loadVehicle(garage.neighbour(id,1,vehicles)); break;
                case PREVIOUS: loadVehicle(garage.neighbour(id,-1,vehicles)); break;
                case BUY:
                    progress.buyCar(id);
                    break;
                case SELECT:
                    if (!progress.owns(id)) break;
                    activeCar=selected;
                    save.putString("car",id).putInteger("mode",mode.ordinal()).flush();
                    returnHome();
                    return;
                default: break;
            }
            if (choosing) {
                String current=vehicles.get(selected).getString("id");
                renderer.drawShowroom(scene.state(),command,current,garage.yaw(),garage.pitch());
                garage.draw(current);
                return;
            }
        }
        if (back && !map.visible() && !event.finished()) {
            if (paused) { paused=false; audio.resume(); }
            else { returnHome(); return; }
        }
        if ((!paused || map.visible() || event.finished()) && !flat) {
            EventMap.Action action=map.input(scene.state());
            event=progress.event();
            switch (action) {
                case MAP: audio.pause(); break;
                case CLOSE: paused=false; audio.resume(); break;
                case TRAVEL:
                    if (event.mapSpawn(spawn)) reset();
                    audio.resume();
                    break;
                case ENTER:
                    if (event.start(scene.state())) {
                        event.spawn(spawn);
                        reset();
                    }
                    break;
                case DISMISS:
                    event.dismiss();
                    paused=false;
                    if (!progress.lowFuel()) audio.resume();
                    break;
                default: break;
            }
            if (map.visible()) {
                map.draw(scene.state());
                return;
            }
            if (event.finished()) {
                renderer.draw(scene.state(),command,driver.brake(),trafficEnabled);
                map.draw(scene.state());
                return;
            }
        }
        if (run==null && !paused && tapped(DriveView.Control.HOME)) {
            returnHome();
            return;
        }
        if (progress.lowFuel()) {
            if (Gdx.input.justTouched() && hud.tapRefuel(Gdx.input.getX(),Gdx.input.getY())) {
                paused=false;
                audio.resume();
            } else {
                renderer.draw(scene.state(),command,driver.brake(),trafficEnabled);
                effects.draw(renderer.camera);
                hud.draw(view,driver,false);
                return;
            }
        }
        if (paused) {
            if (Gdx.input.justTouched()) {
                if (hud.settingTapped(view)) {
                    if (run==null) save.putBoolean("tilt",view.tilt).putBoolean("metric",hud.metric).flush();
                } else { paused=false; audio.resume(); }
            }
        } else if (view.pausePressed || tapped(DriveView.Control.SETTINGS)) { paused=true; audio.pause(); }
        else if (view.resetPressed) { event.abort(); reset(); }
        if (!paused) {
            accumulator+=delta;
            while (accumulator>=VehiclePhysics.STEP) {
                accumulator -= VehiclePhysics.STEP;
                advance();
                if (event.finished()) break;
                if (event.needsRecovery() && event.recover(spawn)) reset();
            }
            driver.update(delta);
            effects.update(delta,driver);
            audio.update(driver,delta,effects);
            progress.update(delta);
            if (progress.lowFuel() || event.finished()) audio.pause();
            view.update(renderer.camera,scene.state(),delta);
        }
        renderer.draw(scene.state(), command, driver.brake(),trafficEnabled);
        effects.draw(renderer.camera);
        hud.draw(view,driver,paused);
        if (!flat && !paused) map.draw(scene.state());
        if (log!=null) log.frame(step);
    }

    private boolean tapped(DriveView.Control control) {
        return Gdx.input.justTouched() && control.hit(Gdx.input.getX(),Gdx.input.getY(),
                Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    private void advance() {
        float gas=view.throttle, brake=view.brake, steer=view.steer, hand=view.handbrake;
        if (flat || "road".equals(run)) {
            gas = step>=100 && step<900 ? 1:0;
            brake = step>=900 && step<1350 ? 1:0;
            steer = "turn".equals(run) && step>=320 && step<720 ? .55f:0;
            hand=0;
            if ("drift".equals(run)) {
                steer=step>=610 && step<760 ? .65f:0;
                hand=step>=640 && step<705 ? 1:0;
            }
        }
        driver.setInput(steer,gas,brake,hand);
        if (view.tilt && !flat && !"road".equals(run)) driver.setTilt(steer);
        VehicleState state = scene.state();
        effects.sample(state,driver);
        driver.step(state,command);
        audio.step(driver,effects,gas);
        if (trafficEnabled && !event.active()) traffic.step(state,renderer.camera);
        scene.step(command);
        for (int i=0;i<state.impactCount;i++)
            audio.impact(state.impactLayer[i],state.impactImpulse[i],state.impactSpeed[i]);
        progress.step(state,driver);
        if (!Float.isFinite(state.x+state.y+state.z)) throw new IllegalStateException("Nonfinite pose at step "+step);
        ++step;
        if (log!=null && step%200==0) {
            StringBuilder report=new StringBuilder("vehicles="+traffic.activeCount());
            for (TrafficSystem.Car actor:traffic.cars) if (actor.active)
                report.append(" ").append(actor.model).append('@').append(actor.state.x)
                        .append(',').append(actor.state.y).append(',').append(actor.state.z);
            Gdx.app.log("Traffic",report.toString());
        }
        if (log!=null) log.record(step,steer,gas,brake,hand,state,command,driver);
        if (log!=null && step>=1500) { log.dispose(); log=null; }
        if (!flat && renderer.belowMap(state.y)) reset();
    }

    @Override public void pause() {
        if (log!=null) log.flush();
        if (scene!=null) { progress.save(); paused=!choosing && !progress.lowFuel(); audio.pause(); }
    }

    @Override public void dispose() {
        if (bench!=null) { bench.dispose(); return; }
        if (log!=null) log.dispose();
        progress.save();
        map.dispose();
        hud.dispose();
        if (garage!=null) garage.dispose();
        if (music!=null) music.dispose();
        if (home!=null) home.dispose();
        audio.dispose();
        effects.dispose();
        renderer.dispose();
        scene.close();
    }
}
