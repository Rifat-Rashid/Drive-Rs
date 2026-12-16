package com.genius.drivers;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.*;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.simulation.*;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.ui.DriveHud;
import com.genius.drivers.ui.OptionsMenu;
import com.genius.drivers.ui.MainMenu;
import com.genius.drivers.ui.Garage;
import com.genius.drivers.ui.EventMap;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.audio.EngineAudio;
import com.genius.drivers.audio.MenuMusic;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.vehicles.PaintShop;
import com.genius.drivers.vehicles.UpgradeShop;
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
    private final FrameRate refresh;
    private OptionsMenu options;
    private boolean homeOptions;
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
    private CircuitSession circuit;
    private MenuMusic music;
    private boolean atHome;
    private int activeCar;
    private PaintShop paint;
    private UpgradeShop parts;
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

    DriveGame(String run,FrameRate refresh) {
        this.run=run;
        this.refresh=refresh;
    }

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
        refresh.select(run==null ? save.getInteger("fps",60) : 60);
        options=new OptionsMenu(refresh,view,hud,run==null?save:null);
        paint = new PaintShop(save,progress);
        if (run==null) {
            music=new MenuMusic(save);
            parts=new UpgradeShop(save,progress,reader.parse(Gdx.files.internal("local/upgrades/upgrades.json")));
            garage = new Garage(paint,progress,music,parts);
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
        if (parts!=null) {
            parts.select(vehicle);
            vehicle=parts.apply();
        }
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
        if (circuit!=null) {
            trafficEnabled=false;
            spawn=new float[4];
            circuit.start(renderer,scene);
            paused=false;
            return;
        }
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
        if (circuit!=null) {
            circuit.dispose();
            circuit=null;
            progress.leaveRace();
            driver.setMode(mode);
        }
        progress.save();
        if (!choosing) changeScene(true);
        boolean reload=garage.takeChanges();
        if (activeCar!=selected || reload) loadVehicle(activeCar);
        boolean returning=atHome;
        atHome=true;
        home.enter();
        if (!returning) music.enter(false);
    }

    private void selectCourse() {
        JsonValue item=home.selected();
        if (!CircuitSession.available(item)) {
            home.message("COURSE DATA UNAVAILABLE");
            return;
        }
        CircuitSession next=new CircuitSession(item,garage.performanceClass(vehicles.get(selected).getString("id")));
        if (!progress.enterRace(next.race)) {
            next.dispose();
            return;
        }
        circuit=next;
        drive();
    }

    private void drive() {
        music.stop();
        activeCar=selected;
        save.putString("car",vehicles.get(selected).getString("id")).putInteger("mode",mode.ordinal()).flush();
        atHome=false;
        changeScene(false);
        if (circuit==null && !progress.lowFuel()) audio.resume();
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
            if (homeOptions) {
                if (back || options.closeRequested()) homeOptions=false;
            } else {
                if (back) home.back();
                switch (home.input(delta)) {
                    case OPTIONS: homeOptions=true; break;
                    case WORLD: drive(); return;
                    case GARAGE: music.enter(true); garage.enter(); atHome=false; return;
                    case COURSE: selectCourse(); return;
                    default: break;
                }
            }
            if (home.showsCar()) {
                home.camera(renderer.camera,scene.state(),length,delta);
                renderer.drawHome(scene.state(),command,vehicles.get(selected).getString("id"));
            }
            home.draw();
            if (homeOptions) options.draw(false);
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
        if (circuit!=null) {
            if (back && (!paused || circuit.selecting() || circuit.loading())) { returnHome(); return; }
            if (circuit.loading()) {
                if (circuit.load(renderer,scene,spawn)) {
                    reset();
                    Gdx.app.log("Race","Grid "+circuit.race.fieldSize()+" vehicles "+circuit.race.name());
                }
                return;
            }
            if (circuit.finished()) {
                if (Gdx.input.justTouched()) { returnHome(); return; }
                renderer.draw(scene.state(),command,driver.brake(),false);
                circuit.drawMarkers(renderer.camera,0);
                circuit.hud.draw(circuit.race,circuit.mode);
                return;
            }
            if (circuit.selecting()) {
                paused=false;
                accumulator+=delta;
                while (accumulator>=VehiclePhysics.STEP) {
                    accumulator-=VehiclePhysics.STEP;
                    driver.setInput(0,0,0,1);
                    driver.step(scene.state(),command);
                    circuit.field.step();
                    scene.step(command);
                    circuit.field.afterStep();
                }
                view.update(renderer.camera,scene.state(),delta);
                renderer.draw(scene.state(),command,0,false);
                int picked=circuit.hud.mode();
                if (picked>=0) {
                    circuit.choose(picked);
                    SuperDriftController.Mode temporary=SuperDriftController.Mode.values()[picked];
                    driver.setMode(temporary);
                    circuit.field.setMode(temporary);
                    audio.resume();
                }
                return;
            }
        }
        if (back && !map.visible() && !event.finished()) {
            if (paused) { paused=false; audio.resume(); }
            else { returnHome(); return; }
        }
        if (circuit==null && (!paused || map.visible() || event.finished()) && !flat) {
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
                hud.draw(view,driver);
                return;
            }
        }
        if (paused) {
            if (options.closeRequested()) { paused=false; audio.resume(); }
        } else if (view.pausePressed || tapped(DriveView.Control.SETTINGS)) { paused=true; audio.pause(); }
        else if (view.resetPressed) {
            if (circuit!=null) recoverCircuit(false);
            else { event.abort(); reset(); }
        }
        if (!paused) {
            accumulator+=delta;
            while (accumulator>=VehiclePhysics.STEP) {
                accumulator -= VehiclePhysics.STEP;
                advance();
                if (event.finished() || (circuit!=null && circuit.finished())) break;
                if (circuit!=null && circuit.race.needsRecovery(0)) recoverCircuit(true);
                if (event.needsRecovery() && event.recover(spawn)) reset();
            }
            driver.update(delta);
            if (circuit!=null) circuit.field.update(delta);
            effects.update(delta,driver);
            audio.update(driver,delta,effects);
            progress.update(delta);
            if (progress.lowFuel() || event.finished() || (circuit!=null && circuit.finished())) audio.pause();
            if (circuit==null || !circuit.flyby(renderer.camera)) view.update(renderer.camera,scene.state(),delta);
        }
        renderer.draw(scene.state(), command, driver.brake(),trafficEnabled);
        if (circuit!=null) circuit.drawMarkers(renderer.camera,paused?0:delta);
        effects.draw(renderer.camera);
        if (paused) options.draw(true);
        else hud.draw(view,driver);
        if (circuit!=null && !paused) circuit.hud.draw(circuit.race,circuit.mode);
        else if (!flat && !paused) map.draw(scene.state());
        if (log!=null) log.frame(step);
    }

    private boolean tapped(DriveView.Control control) {
        return Gdx.input.justTouched() && control.hit(Gdx.input.getX(),Gdx.input.getY(),
                Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    private void recoverCircuit(boolean required) {
        if (!circuit.racing()) return;
        if (required) {
            if (!circuit.race.recover(0,spawn)) return;
        } else circuit.race.sample(circuit.race.distance(0),0,spawn);
        float y=scene.roadHeight(spawn[0],spawn[1]+12,spawn[2]);
        if (Float.isFinite(y)) spawn[1]=y;
        reset();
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
        if (circuit!=null) {
            circuit.beforeStep();
            if (!circuit.racing()) {
                gas=brake=steer=0;
                hand=1;
            }
        }
        driver.setInput(steer,gas,brake,hand);
        if (view.tilt && !flat && !"road".equals(run) && (circuit==null || circuit.racing())) driver.setTilt(steer);
        VehicleState state = scene.state();
        effects.sample(state,driver);
        driver.step(state,command);
        audio.step(driver,effects,gas);
        if (trafficEnabled && !event.active()) traffic.step(state,renderer.camera);
        scene.step(command);
        for (int i=0;i<state.impactCount;i++)
            audio.impact(state.impactLayer[i],state.impactImpulse[i],state.impactSpeed[i]);
        progress.step(state,driver);
        if (circuit!=null) {
            circuit.afterStep();
            if (circuit.finished() && !progress.finishRace(circuit.race,circuit.mode))
                throw new IllegalStateException("Circuit result rejected");
        }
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
        if (!flat && renderer.belowMap(state.y)) {
            if (circuit!=null) recoverCircuit(false);
            else reset();
        }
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
        options.dispose();
        hud.dispose();
        if (garage!=null) garage.dispose();
        if (music!=null) music.dispose();
        if (home!=null) home.dispose();
        audio.dispose();
        effects.dispose();
        if (circuit!=null) circuit.dispose();
        renderer.dispose();
        scene.close();
    }
}
