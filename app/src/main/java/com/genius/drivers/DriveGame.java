package com.genius.drivers;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.*;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.rendering.ActivityMarkers;
import com.genius.drivers.simulation.*;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.world.SpeedCameras;
import com.genius.drivers.world.RegionPacks;
import com.badlogic.gdx.audio.Sound;
import com.genius.drivers.ui.DriveHud;
import com.genius.drivers.ui.WorldPrompt;
import com.genius.drivers.ui.CircuitHud;
import com.genius.drivers.ui.CityHud;
import com.genius.drivers.ui.OptionsMenu;
import com.genius.drivers.ui.MainMenu;
import com.genius.drivers.ui.Startup;
import com.genius.drivers.ui.CourseLoading;
import com.genius.drivers.ui.Garage;
import com.genius.drivers.ui.EventMap;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PickupEvent;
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
    private final float weatherStart;
    private final DriveView view = new DriveView();
    private VehiclePhysics scene;
    private SuperDriftController driver;
    private DriveCommand command;
    private VehicleConfig config, showroomConfig;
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
    private final boolean aeroTest, testGarage;
    private boolean paused, flat;
    private PhysicsBench bench;
    private EngineAudio audio;
    private enum Destination {
        HOME("MAIN_MENU"), GARAGE("CarSelectScenePaint"), WORLD("MainSceneNewWorldRelease");
        final String key;
        Destination(String key) { this.key=key; }
    }

    private Startup startup;
    private ProfileSession profile;
    private CourseLoading loader;
    private Destination destination;
    private boolean scenePrepared;
    private Garage garage;
    private ActiveAero aero;
    private MainMenu home;
    private CircuitSession circuit;
    private WorldPrompt prompt;
    private int offered=-1,carClass;
    private float[] returnPoint;
    private CitySession city;
    private MenuMusic music;
    private boolean atHome;
    private int activeCar;
    private PaintShop paint;
    private UpgradeShop parts;
    private EventMap map;
    private SpeedCameras cameras;
    private Sound shutter;
    private boolean sensorsActive;
    private DriftEvent event;
    private ActivityMarkers activityMarkers;
    private JsonValue vehicles,cameraBounds,triggers;
    private int selected;
    private SuperDriftController.Mode mode;
    private boolean choosing;
    private Preferences save;
    private PlayerProgress progress;
    private float length;
    private TrafficSystem traffic;
    private boolean trafficEnabled;

    DriveGame(String run,FrameRate refresh,float weatherStart,boolean testGarage) {
        this.testGarage=testGarage;
        this.weatherStart=weatherStart;
        this.run=run;
        aeroTest="aero".equals(run) || "huayra".equals(run) || "ferrari-straight".equals(run);
        this.refresh=refresh;
    }

    @Override public void create() {
        if (!Gdx.graphics.isGL30Available()) throw new IllegalStateException("OpenGL ES 3.0 is required");
        Gdx.app.log("Drive","Creating scene on "+Gdx.gl.glGetString(GL20.GL_RENDERER));
        if (!Gdx.files.internal("local/garage.json").exists() || "bench".equals(run)) {
            bench = new PhysicsBench();
            return;
        }
        save=Gdx.app.getPreferences("driving-v1");
        refresh.select(run==null ? save.getInteger("fps",60) : 60);
        if ("choice".equals(run) || "zone".equals(run)) Gdx.input.setCatchKey(Input.Keys.BACK,true);
        if (run==null) {
            // Determine the profile before any gameplay constructor writes initial values.
            profile=new ProfileSession(save);
            Gdx.input.setCatchKey(Input.Keys.BACK,true);
            startup=new Startup(save);
        } else initialize();
    }

    private void initialize() {
        JsonReader reader = new JsonReader();
        vehicles = reader.parse(Gdx.files.internal("local/garage.json"));
        cameraBounds=reader.parse(Gdx.files.internal("local/camera.json"));
        if (Gdx.files.internal("local/dealer/cars.json").exists()) {
            JsonValue dealer = reader.parse(Gdx.files.internal("local/dealer/cars.json"));
            while (dealer.size>0) vehicles.addChild(dealer.remove(0));
        }
        progress = new PlayerProgress(run==null ? save : null);
        if (testGarage && run==null) {
            progress.enableTestGarage();
            int count=0;
            for (JsonValue v:vehicles) if (progress.owns(v.getString("id"))) count++;
            Gdx.app.log("Drive","Test garage ready "+count+"/"+vehicles.size);
        }
        mode = SuperDriftController.Mode.SIMCADE;
        if (run==null) {
            String id=save.getString("car","");
            for (int i=0;i<vehicles.size;i++) if (vehicles.get(i).getString("id").equals(id) && progress.owns(id)) selected=i;
            mode=SuperDriftController.Mode.values()[profile.mode()];
        }
        traffic = run==null ? new TrafficSystem() : new TrafficSystem(Integer.MAX_VALUE, new java.util.Random(176));
        renderer = new DriveRenderer(traffic);
        if (Float.isFinite(weatherStart)) renderer.setWeatherTime(weatherStart);
        renderer.holdWeather="lamps".equals(run) || "downpour".equals(run) || coastPreview();
        hud = new DriveHud();
        hud.setProgress(progress);
        view.tilt=view.hasTilt() && run==null && save.getBoolean("tilt",false);
        hud.metric=run==null && save.getBoolean("metric",false);
        options=new OptionsMenu(refresh,view,hud,run==null?save:null,Float.isFinite(weatherStart),
                renderer.roads,renderer.landscape);
        paint = new PaintShop(save,progress);
        if (run==null) {
            music=new MenuMusic(save);
            parts=new UpgradeShop(save,progress,reader.parse(Gdx.files.internal("local/upgrades/upgrades.json")),
                    reader.parse(Gdx.files.internal("local/wheels/wheels.json")),
                    reader.parse(Gdx.files.internal("local/underglow/underglow.json")));
            garage = new Garage(paint,progress,music,parts);
            garage.setFirstVisitListener(profile);
        }
        event = progress.event();
        if (progress.pickups().length>0 || Gdx.files.internal("local/road27/masks.bin").exists()
                || Gdx.files.internal("local/radar/speed-cameras.json").exists())
            triggers=reader.parse(Gdx.files.internal("local/circuits/city/trigger.json"));
        if (Gdx.files.internal("local/radar/speed-cameras.json").exists()) {
            cameras=new SpeedCameras(reader.parse(Gdx.files.internal("local/radar/speed-cameras.json")),
                    triggers,run==null?save:null);
            shutter=Gdx.audio.newSound(Gdx.files.internal("local/radar/camera.ogg"));
        }
        map = new EventMap(progress,cameras);
        Gdx.input.setInputProcessor(new InputMultiplexer(map,view));
        for (int code:new int[]{Input.Keys.W,Input.Keys.A,Input.Keys.S,Input.Keys.D,
                Input.Keys.LEFT,Input.Keys.RIGHT,Input.Keys.UP,Input.Keys.DOWN,Input.Keys.C})
            Gdx.input.setCatchKey(code,true);
        choosing = run==null;
        if (choosing) {
            home=new MainMenu(progress,save);
            activeCar=selected;
            atHome=destination==Destination.HOME;
        }
        if (regionPreview()!=null || "grove".equals(run) || "lamps".equals(run) || "downpour".equals(run) || coastPreview()) {
            for (int i=0;i<vehicles.size;i++)
                if (HuayraAero.ID.equals(vehicles.get(i).getString("id"))) selected=i;
        }
        if ("laferrari".equals(run) || "shoreline".equals(run)) {
            for (int i=0;i<vehicles.size;i++)
                if (LaFerrariAero.ID.equals(vehicles.get(i).getString("id"))) selected=i;
            if (!LaFerrariAero.ID.equals(vehicles.get(selected).getString("id")))
                throw new IllegalStateException("LaFerrari preview requires the model pack");
        }
        if (aeroTest) {
            String id="ferrari-straight".equals(run) ? LaFerrariAero.ID
                    : "huayra".equals(run) ? HuayraAero.ID : "VeyronSS";
            for (int i=0;i<vehicles.size;i++)
                if (id.equals(vehicles.get(i).getString("id"))) selected=i;
            if (!id.equals(vehicles.get(selected).getString("id"))
                    || !Gdx.files.internal("local/straight.drz").exists()) {
                throw new IllegalStateException("Aero test requires "+id+" and the debug straight");
            }
            renderer.testStraight();
            hud.metric=true;
        }
        if ("zone".equals(run)) {
            for (int i=0;i<vehicles.size;i++) if (vehicles.get(i).getString("id").equals("S15")) selected=i;
        }
        loadVehicle(selected);
        if (run!=null) {
            // Unsaved driving previews start directly, without CourseLoading.
            renderer.enhanced=options.enhancedGraphics();
            if (!flat && renderer.enhanced)
                while (!renderer.prepareDrive(hud.metric,trafficEnabled)) { /* one model per call */ }
            log = new RunLog(config.count);
        }
    }

    // Only supplied by MainActivity for a debuggable build. No profile writes.
    private String regionPreview() {
        if (run==null) return null;
        if (run.startsWith("alpine-") && Gdx.files.internal("alpine/index.json").exists()) return "alpine";
        return run.startsWith("riviera-") && RegionPacks.riviera() ? "riviera" : null;
    }

    private boolean coastPreview() {
        return "coast".equals(run) || "beach".equals(run);
    }

    private void transition(Destination next) {
        destination=next;
        scenePrepared=false;
        loader=new CourseLoading();
        // Present the first frame before synchronous decoding and physics initialization.
        loader.drawScene(next.key,0);
    }

    private void advanceTransition() {
        if (!scenePrepared) {
            if (scene==null) {
                initialize();
                renderer.resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
            } else if (destination==Destination.HOME) {
                prepareHome();
            } else if (destination==Destination.GARAGE) {
                atHome=false;
                if (showroomConfig!=null) changeScene(true);
            } else drive();
            scenePrepared=true;
            loader.drawScene(destination.key,destination==Destination.WORLD ? renderer.worldProgress() : .5f);
            return;
        }
        if (destination==Destination.WORLD) {
            if (!renderer.stream(scene.state().x,scene.state().z))
                throw new IllegalStateException("Missing spawn cell");
            boolean ready=!options.enhancedGraphics() || renderer.prepareDrive(hud.metric,trafficEnabled);
            float loaded=renderer.worldProgress();
            loader.drawScene(destination.key,loaded);
            if (loaded<1 || !ready) return;
            if (!progress.lowFuel()) audio.resume();
        } else {
            boolean showroom=destination==Destination.GARAGE;
            if (showroom) {
                renderer.prepareShowroom();
                garage.enter(profile.awarded(),profile.chosePhysics(),profile.choseControls());
            } else {
                renderer.prepareHangar();
                home.enter();
            }
            music.enter(showroom);
            loader.drawScene(destination.key,1);
        }
        Gdx.app.log("Drive","Loaded "+destination.key);
        loader.dispose();
        loader=null;
        destination=null;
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
        boolean loaner=city!=null && city.course.stunt();
        if (parts!=null && !loaner) {
            parts.select(vehicle);
            vehicle=parts.apply();
        }
        if (vehicle.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Vehicle data version");
        String carId=vehicle.getString("id");
        if (garage!=null) carClass=parts.raceClass(garage.performanceClass(carId));
        else {
            JsonValue stats=new JsonReader().parse(Gdx.files.internal("local/showroom/stats.json"));
            for (JsonValue row:stats) if (carId.equals(row.getString("id")))
                carClass=Garage.classIndex(row.getString("performanceClass"));
        }
        config = VehicleConfig.read(vehicle);
        aero=ActiveAero.create(vehicle.getString("id"));
        showroomConfig=vehicle.has("wheelUpgrade")?VehicleConfig.read(parts.showroomVehicle()):null;
        driver = new SuperDriftController(HandlingConfig.read(vehicle),config);
        driver.setMode(mode);
        command = new DriveCommand(config);
        effects = new SurfaceSystem(config,vehicle.require("tire"));
        audio = new EngineAudio(vehicle);
        float[] size=vehicle.require("size").asFloatArray();
        length=size[2];
        JsonValue chase=cameraBounds.require(vehicle.getString("id"));
        float[] bounds=chase.require("bounds").asFloatArray();
        view.setVehicleSize(bounds[2],bounds[1],chase.getFloat("distance",0),chase.getFloat("height",0));
        boolean offer=vehicle.has("currency");
        paint.select(vehicle.getString("id"),offer,vehicle.get("paint"),vehicle.getBoolean("paintAvailable",!offer));
        renderer.setPaint(loaner && paint.available() ? PaintShop.factory(vehicle.get("paint"))
                : paint.available()?paint.material:null);
        renderer.setVehicle(config,offer?"local/dealer/":GEOMETRY,vehicle.getString("mesh"),vehicle.getString("id"),size);
        renderer.accessories(loaner?null:parts,false);
        startScene();
        Gdx.app.log("Drive","Ready "+vehicle.getString("name")+" wheels="+config.count+" mass="+config.mass);
    }

    private VehicleConfig sceneConfig() {
        return choosing && !atHome && showroomConfig!=null ? showroomConfig : config;
    }

    private void startScene() {
        scene = new VehiclePhysics(sceneConfig());
        flat = choosing || aeroTest || "flat".equals(run) || "turn".equals(run) || "drift".equals(run);
        sensorsActive=cameras!=null && !flat && city==null && circuit==null;
        hud.reading=null;
        renderer.flash=null;
        if (!flat && city==null && (circuit==null || circuit.course!=null) && triggers!=null) {
            String id=vehicles.get(selected).getString("id");
            scene.setFlagTrigger(triggers.require("cars").require(id).asFloatArray(),
                    triggers.require("bodyLayers").getInt(id));
        }
        // Keep the fixed foliage view and straight-line sensor test clear of traffic.
        trafficEnabled = !flat && !"road".equals(run) && !"manual".equals(run)
                && !"cones".equals(run) && !"grove".equals(run) && !"radar".equals(run);
        if (city!=null) {
            trafficEnabled=false;
            spawn=new float[4];
            city.configure(scene);
            renderer.circuit(null,city.course.eventName(),scene);
            paused=false;
            return;
        }
        if (circuit!=null) {
            trafficEnabled=false;
            spawn=new float[4];
            circuit.start(renderer,scene,spawn);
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
            spawn = "grove".equals(run) ? new float[]{-1923.75f,84.57f,-822.56f,70.1f}
                    : "lamps".equals(run) ? new float[]{-479.2f,24.52f,3600.0f,97.4f}
                    : "coast".equals(run) ? new float[]{-4633,14.07f,1220,-35}
                    : "shoreline".equals(run) ? new float[]{-3812.8f,9.55f,2148,-9}
                    : ("beach".equals(run) || "laferrari".equals(run)) ? new float[]{-3808,11.24f,2180,-49}
                    : "radar".equals(run) ? new float[]{2084.4053f,40.67978f,3916.9644f,-89.56928f}
                    : "cones".equals(run) ? new float[]{-494.006f,25.462f,3342.466f,90}
                    : new JsonReader().parse(Gdx.files.internal(GEOMETRY+origin)).asFloatArray();
        }
        String region=regionPreview();
        if (region!=null && !flat && returnPoint==null) {
            for (JsonValue site:new JsonReader().parse(Gdx.files.internal(region+"/sites.json")))
                if (run.substring(region.length()+1).equals(site.getString("id"))) spawn=site.require("spawn").asFloatArray();
        }
        if ("zone".equals(run) && !flat && returnPoint==null) event.mapSpawn(spawn);
        if (returnPoint==null || flat) reset();
        if (choosing) for (int i=0;i<100;i++) scene.step(command);
        if (!flat && returnPoint!=null) {
            projectToGround(returnPoint);
            spawn=returnPoint;
            returnPoint=null;
            reset();
        } else if (!flat && (run==null || "choice".equals(run))) {
            view.update(renderer.camera,scene.state(),0);
            com.badlogic.gdx.math.Vector3 eye=renderer.camera.position;
            offered=progress.world().choose(eye.x,eye.y,-eye.z);
            if (offered>=0 && !progress.lowFuel()) prompt=new WorldPrompt();
        }
    }

    private void projectToGround(float[] point) {
        if (!renderer.stream(point[0],point[2])) throw new IllegalStateException("No destination");
        float from=point[1]+6;
        float gap=scene.linecastDistance(point[0],from,point[2],point[0],from-50,point[2],(1<<9)|(1<<15)|1);
        if (Float.isFinite(gap)) point[1]=from-gap;
    }

    private void travelToRace(int index) {
        JsonValue course=progress.world().course(index);
        spawn=course.require("teleportPose").asFloatArray();
        projectToGround(spawn);
        reset();
        map.arrive(index,scene.state());
        Gdx.app.log("Race","Arrival "+course.getString("name"));
    }

    private void startWorldRace(int index) {
        CircuitSession race=new CircuitSession(progress.world().course(index),progress.world().poses(index),index,carClass);
        if (!progress.enterWorldRace(race.race,index,vehicles.get(selected).getString("id"),carClass,false)) {
            race.dispose();
            return;
        }
        circuit=race;
        audio.pause();
        map.arrive(-1,scene.state());
        changeScene(false);
    }

    private void exitWorldRace() {
        returnPoint=new float[4];
        if (circuit.finished()) circuit.race.sample(circuit.race.distance(0),0,returnPoint);
        else returnPoint=circuit.course.require("teleportPose").asFloatArray();
        progress.leaveRace();
        circuit.dispose();
        circuit=null;
        driver.setMode(mode);
        changeScene(false);
        if (!progress.lowFuel()) audio.resume();
    }

    private boolean showChoice(boolean back) {
        if (prompt==null) return false;
        view.update(renderer.camera,scene.state(),0);
        renderer.draw(scene.state(),command,0,false);
        hud.draw(view,driver,false,false);
        WorldPrompt.Choice choice=back?WorldPrompt.Choice.ROAM:prompt.draw();
        if (choice!=WorldPrompt.Choice.NONE) {
            prompt.dispose();
            prompt=null;
            paused=false;
            if (choice==WorldPrompt.Choice.RACE) travelToRace(offered);
            if (!progress.lowFuel()) audio.resume();
        }
        return true;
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
        if (aero!=null) aero.reset();
        renderer.setAero(aero);
        effects.reset();
        renderer.resetCoast();
        audio.reset();
        command.reset(config);
        float clearance = 0;
        VehicleConfig body=sceneConfig();
        for (int i=0; i<body.count; i++)
            clearance=Math.max(clearance,body.radius[i]-body.wheelY[i]+body.suspensionDistance[i]);
        scene.reset(spawn[0],spawn[1]+clearance,spawn[2],spawn[3]);
        if (!flat && !renderer.stream(spawn[0],spawn[2])) throw new IllegalStateException("Start outside world");
        String vehicleId=vehicles.get(selected).getString("id");
        boolean owned = progress.beginDrive(vehicleId,scene.state());
        if (sensorsActive) {
            cameras.beginDrive(vehicleId);
            hud.reading=null;
            renderer.flash=null;
        }
        if (!choosing && !owned) throw new IllegalStateException("Unowned vehicle");
        view.reset();
        accumulator = 0;
        paused = false;
    }

    private void returnHome() {
        if (map!=null) map.cancelSprint();
        audio.pause();
        if (choosing) {
            // The last choice can close the setup panel and return SELECT in one frame.
            mode=SuperDriftController.Mode.values()[profile.mode()];
            driver.setMode(mode);
            view.tilt=view.hasTilt() && save.getBoolean("tilt",false);
        }
        music.stop();
        transition(Destination.HOME);
    }

    private void clearActivityMarkers() {
        if (activityMarkers!=null) activityMarkers.dispose();
        activityMarkers=null;
    }

    private void abortActivity() {
        clearActivityMarkers();
        renderer.clearBarriers();
        if (city==null && circuit==null && !flat) renderer.raceRoads(false);
        if (map.activity()!=null) map.activity().abort();
        event.abort();
    }

    private void prepareHome() {
        renderer.cockpit.dispose();
        abortActivity();
        map.arrive(-1,scene.state());
        if (circuit!=null) {
            circuit.dispose();
            circuit=null;
            progress.leaveRace();
            driver.setMode(mode);
        }
        boolean fromCity=city!=null;
        if (fromCity) {
            city.dispose();
            city=null;
            progress.leaveCity();
        }
        progress.save();
        boolean parked=choosing && !atHome && showroomConfig!=null;
        atHome=true;
        boolean reload=garage.takeChanges();
        if (fromCity || activeCar!=selected || reload) {
            choosing=true;
            loadVehicle(activeCar);
        } else if (!choosing || parked) changeScene(true);
        parts.leaveShowroom();
        renderer.accessories(parts,false);
    }

    private void selectCourse() {
        JsonValue item=home.selected();
        if ("CityEvents01".equals(item.getString("sceneName"))) {
            CitySession next=new CitySession(item,vehicles,activeCar);
            if (!next.enter(progress)) {
                next.dispose();
                return;
            }
            city=next;
            music.stop();
            atHome=choosing=false;
            loadVehicle(city.car);
            return;
        }
        if (!CircuitSession.available(item)) {
            home.message("COURSE DATA UNAVAILABLE");
            return;
        }
        CircuitSession next=new CircuitSession(item,carClass);
        if (!progress.enterRace(next.race)) {
            next.dispose();
            return;
        }
        circuit=next;
        drive();
    }

    private void positionCity(boolean recover) {
        city.position(scene,spawn,recover);
        reset();
        if (!recover) audio.resume();
    }

    private boolean cityTransition(boolean back,float delta) {
        if (city.loading) {
            if (back) { returnHome(); return true; }
            if (renderer.enhanced) renderer.prepareDrive(hud.metric,false);
            if (city.load(renderer,scene)) {
                city.position(scene,spawn,false);
                reset();
                if (renderer.enhanced) {
                    view.update(renderer.camera,scene.state(),0);
                    renderer.prepareCityView(scene.state(),command,driver.brake());
                    view.reset();
                    city.hud.loading();
                }
                audio.resume();
                Gdx.app.log("City","Ready "+city.course.eventName()+" at "+spawn[0]+","+spawn[1]+","+spawn[2]);
            }
            return true;
        }
        if (!city.course.finished()) return false;
        CityHud.Action action=back?CityHud.Action.CONTINUE:city.hud.resultAction();
        if (action==CityHud.Action.CONTINUE) { returnHome(); return true; }
        if (action==CityHud.Action.RETRY && city.retry(progress,renderer,scene)) {
            positionCity(false);
            return true;
        }
        renderer.draw(scene.state(),command,driver.brake(),false);
        city.markers.draw(renderer.camera,scene.state(),delta,1);
        hud.draw(view,driver,true);
        city.hud.draw(city.course,progress,mode.ordinal());
        return true;
    }

    private void drive() {
        music.stop();
        activeCar=selected;
        save.putString("car",vehicles.get(selected).getString("id")).putInteger("mode",mode.ordinal()).flush();
        atHome=false;
        changeScene(false);
    }

    @Override public void resize(int w,int h) {
        if (bench!=null) { bench.resize(w,h); return; }
        if (renderer!=null) renderer.resize(w,h);
    }

    @Override public void render() {
        if (bench!=null) { bench.render(); return; }
        float delta = Math.min(.1f,Gdx.graphics.getDeltaTime());
        if (startup!=null) {
            if (startup.draw(delta)) {
                startup.dispose();
                startup=null;
                transition(profile.firstPlay ? Destination.GARAGE : Destination.HOME);
            }
            return;
        }
        if (loader!=null) {
            advanceTransition();
            return;
        }
        if (renderer.enhanced && !options.enhancedGraphics()) renderer.cockpit.dispose();
        renderer.enhanced=options.enhancedGraphics();
        if (trafficEnabled) traffic.setEnhanced(renderer.enhanced,scene.state());
        boolean interior=prompt==null && options.cockpit() && !flat && !choosing && !atHome && !resultReady()
                && !progress.lowFuel() && !map.visible() && (city==null || city.driving())
                && (circuit==null || circuit.racing());
        if (renderer.cockpit.active && !interior) {
            renderer.cockpit.leave();
            if (!choosing && !atHome && !flat) {
                view.reset();
                view.update(renderer.camera,scene.state(),0);
            }
        }
        hud.cockpit=renderer.cockpit.active=interior;
        if (interior) renderer.cockpit.maxRpm=driver.maxRpm();
        if (!flat && (circuit==null || !circuit.loading()) && !renderer.stream(scene.state().x,scene.state().z)) reset();
        if (!options.mirrorEnabled()) renderer.releaseMirror();
        view.cameraInput(prompt==null && !flat && !choosing && !paused && !map.visible() && !progress.lowFuel()
                && !resultReady() && (city==null || city.driving()) && (circuit==null || circuit.racing()),
                options.freeCamera());
        view.sample();
        boolean back=(run==null || "choice".equals(run) || "zone".equals(run)) && Gdx.input.isKeyJustPressed(Input.Keys.BACK);
        if (back && options.backToOptions()) back=false;
        if (showChoice(back)) return;
        if (atHome) {
            if (homeOptions) {
                if (back || options.closeRequested()) homeOptions=false;
            } else {
                if (back) home.back();
                switch (home.input(delta)) {
                    case OPTIONS: homeOptions=true; break;
                    case WORLD: transition(Destination.WORLD); return;
                    case GARAGE:
                        music.stop();
                        transition(Destination.GARAGE);
                        return;
                    case COURSE: selectCourse(); return;
                    default: break;
                }
            }
            if (home.showsCar()) {
                home.camera(renderer.camera,scene.state(),length,delta);
                renderer.drawHome(scene.state(),command);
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
                    save.putString("car",id).flush();
                    returnHome();
                    return;
                default: break;
            }
            if (choosing) {
                String current=vehicles.get(selected).getString("id");
                renderer.accessories(parts,true);
                if (aero!=null) aero.preview(garage.wingStage(),delta);
                renderer.drawShowroom(scene.state(),command,garage.yaw(),garage.pitch());
                garage.draw(current);
                return;
            }
        }
        if (city!=null && cityTransition(back,delta)) return;
        if (circuit!=null) {
            if (back && (!paused || circuit.selecting() || circuit.loading() || circuit.finished())) {
                if (circuit.race.world) exitWorldRace();
                else returnHome();
                return;
            }
            if (circuit.loading()) {
                if (renderer.enhanced) renderer.prepareDrive(hud.metric,false);
                if (circuit.load(renderer,scene,spawn)) {
                    reset();
                    Gdx.app.log("Race","Grid "+circuit.race.fieldSize()+" vehicles "+circuit.race.name());
                }
                return;
            }
            if (circuit.finished()) {
                if (circuit.race.world) {
                    circuit.hud.canRetry=progress.world().canRetry(circuit.worldIndex,carClass);
                    CircuitHud.Result result=circuit.hud.resultAction();
                    if (result==CircuitHud.Result.CONTINUE) { exitWorldRace(); return; }
                    if (result==CircuitHud.Result.RETRY && progress.enterWorldRace(circuit.race,circuit.worldIndex,
                            vehicles.get(selected).getString("id"),carClass,true)) {
                        circuit.restart(spawn);
                        reset();
                        audio.resume();
                        return;
                    }
                } else if (Gdx.input.justTouched()) { returnHome(); return; }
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
        if (back && !map.visible() && !map.resultReady()) {
            if (!paused && (event.active() || map.activity()!=null && map.activity().active())) {
                abortActivity();
                return;
            }
            if (paused) { paused=false; audio.resume(); }
            else if (run==null) { returnHome(); return; }
        }
        if (city==null && circuit==null && (!paused || map.visible() || map.resultReady()) && !flat) {
            EventMap.Action action=map.input(scene.state(),options.minimapEnabled(),options.mirrorEnabled(),renderer.camera,driver.mph(),carClass);
            event=progress.event();
            PickupEvent challenge=map.activity();
            switch (action) {
                case MAP: audio.pause(); break;
                case CLOSE: paused=false; audio.resume(); break;
                case START_RACE:
                    map.cancelSprint();
                    startWorldRace(map.raceSelection());
                    return;
                case REGION:
                case SPRINT:
                    spawn=action==EventMap.Action.SPRINT?new float[]{4882,55.52f,335,90}:map.regionArrival();
                    reset();
                    map.arrive(-1,scene.state());
                    audio.resume();
                    break;
                case TRAVEL_RACE:
                    map.cancelSprint();
                    travelToRace(map.raceSelection());
                    audio.resume();
                    return;
                case TRAVEL:
                    map.cancelSprint();
                    map.arrive(-1,scene.state());
                    if (challenge!=null?challenge.mapSpawn(spawn):event.mapSpawn(spawn)) reset();
                    audio.resume();
                    break;
                case ENTER:
                    map.cancelSprint();
                    if (challenge!=null) {
                        challenge.prepare(scene,triggers,vehicles.get(selected));
                        if (challenge.start(scene.state(),vehicles.get(selected).getString("id"))) {
                            renderer.raceRoads(true);
                            renderer.pickups(scene,challenge);
                            activityMarkers=new ActivityMarkers(scene,challenge.sourceId(),challenge);
                            if (challenge.bomb()) audio.prepareExplosion();
                            if (challenge.area()) traffic.reset();
                            else {
                                challenge.spawn(spawn);
                                reset();
                            }
                        }
                    } else if (event.start(scene.state())) {
                        renderer.raceRoads(event.timed());
                        renderer.barriers(scene,event.sourceId());
                        activityMarkers=new ActivityMarkers(scene,event.sourceId(),null);
                        event.spawn(spawn);
                        reset();
                    }
                    break;
                case DISMISS:
                    clearActivityMarkers();
                    renderer.clearBarriers();
                    renderer.raceRoads(false);
                    if (challenge!=null) challenge.abort();
                    else event.dismiss();
                    paused=false;
                    if (!progress.lowFuel()) audio.resume();
                    break;
                default: break;
            }
            if (map.visible()) {
                map.draw(scene.state(),options.minimapEnabled(),options.mirrorEnabled(),hud.metric);
                return;
            }
            if (map.resultReady()) {
                renderer.draw(scene.state(),command,driver.brake(),trafficEnabled);
                map.draw(scene.state(),options.minimapEnabled(),options.mirrorEnabled(),hud.metric);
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
            if (options.closeRequested()) { paused=false; audio.resume(); }
        } else if (view.pausePressed || tapped(DriveView.Control.SETTINGS)) { paused=true; audio.pause(); }
        else if (view.resetPressed) {
            if (city!=null) {
                if (city.driving()) positionCity(false);
            } else if (circuit!=null) recoverCircuit(false);
            else { abortActivity(); reset(); }
        }
        if (!paused) {
            if (city!=null) delta=city.course.frameSeconds(delta);
            PickupEvent challenge=map.activity();
            if (challenge!=null) delta=challenge.frameSeconds(delta);
            if (sensorsActive) cameras.updateFrame(delta);
            accumulator+=delta;
            while (accumulator>=VehiclePhysics.STEP) {
                accumulator -= VehiclePhysics.STEP;
                advance();
                if (resultReady()) break;
                if (city!=null && city.course.needsRecovery()) positionCity(true);
                if (circuit!=null && circuit.race.needsRecovery(0)) recoverCircuit(true);
                if (event.needsRecovery() && event.recover(spawn)) reset();
            }
            driver.update(delta);
            if (circuit!=null) circuit.field.update(delta);
            effects.update(delta,driver);
            audio.update(driver,delta,effects);
            progress.update(delta);
            if (sensorsActive) {
                hud.reading=cameras.notice();
                renderer.flash=cameras.flash();
            }
            renderer.advanceWeather(delta);
            if (progress.lowFuel() || resultReady()) audio.pause();
            if (!interior && (circuit==null || !circuit.flyby(renderer.camera))) {
                view.update(renderer.camera,scene.state(),delta);
                if (!flat) view.avoidObstacles(renderer.camera,scene);
            }
        }
        if (interior) renderer.cockpit.position(renderer.camera,scene.state());
        if (!flat) renderer.interpolateProps(accumulator);
        boolean rear=options.mirrorEnabled() && !flat && !paused && !progress.lowFuel() && !resultReady()
                && (circuit==null || circuit.racing()) && (city==null || city.driving());
        // Re-evaluate after this frame's simulation and camera changes. All
        // marker and surface draws below depth-test against the outdoor scene.
        boolean noLaterDepth=renderer.enhanced && !paused && !interior && city==null && circuit==null
                && activityMarkers==null && !effects.needsSceneDepth();
        renderer.drawDriving(scene.state(),command,driver.brake(),trafficEnabled,rear,noLaterDepth);
        if (city!=null) city.markers.draw(renderer.camera,scene.state(),paused?0:delta,
                Math.min(accumulator/VehiclePhysics.STEP,1));
        if (circuit!=null) circuit.drawMarkers(renderer.camera,paused?0:delta);
        if (activityMarkers!=null) activityMarkers.draw(renderer.camera,scene.state(),paused?0:delta,
                Math.min(accumulator/VehiclePhysics.STEP,1));
        effects.draw(renderer.camera);
        if (interior) renderer.cockpit.draw(renderer.camera,command,driver.mph(),driver.rpm(),
                driver.gear(),driver.shifting(),hud.metric);
        if (rear) renderer.drawMirror();
        if (paused) options.draw(true);
        else hud.draw(view,driver,city!=null || circuit!=null);
        if (city!=null && !paused) city.hud.draw(city.course,progress,mode.ordinal());
        else if (circuit!=null && !paused) circuit.hud.draw(circuit.race,circuit.mode);
        else if (!flat && !paused) map.draw(scene.state(),options.minimapEnabled(),options.mirrorEnabled(),hud.metric);
        if (log!=null) log.frame(step);
    }

    private boolean resultReady() {
        return map.resultReady() || (circuit!=null && circuit.finished()) || (city!=null && city.course.finished());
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
        if (circuit.race.world) projectToGround(spawn);
        else {
            float y=scene.roadHeight(spawn[0],spawn[1]+12,spawn[2]);
            if (Float.isFinite(y)) spawn[1]=y;
        }
        reset();
    }

    private void advance() {
        float gas=view.throttle, brake=view.brake, steer=view.steer, hand=view.handbrake;
        if (aeroTest) {
            gas=step>=480 && step<3280 ? 1:0;
            brake=step>=3280 && driver.forwardSpeed()>.7f ? 1:0;
            hand=step>=3280 && driver.forwardSpeed()<=.7f ? 1:0;
            steer=0;
            view.throttle=gas;
            view.brake=brake;
        } else if ("radar".equals(run)) {
            gas=step>=100 && scene.state().x>1600 ? 1:0;
            hand=scene.state().x<=1600 ? 1:0;
            brake=hand>0 && driver.forwardSpeed()>1 ? 1:0;
            steer=0;
            view.throttle=gas;
            view.brake=brake;
        } else if (flat || "road".equals(run) || "cones".equals(run)) {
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
        if (city!=null) {
            city.course.advanceIntro(VehiclePhysics.STEP);
            if (!city.driving()) {
                gas=brake=steer=0;
                hand=1;
            }
        }
        PickupEvent challenge=map.activity();
        boolean collecting=challenge!=null && challenge.active();
        driver.setEvent(circuit!=null || (city!=null && city.course.stunt()) || collecting ||
                        (event.active() && event.timed()),
                (city!=null && !city.course.stunt()) || (event.active() && !event.timed()));
        driver.setInput(steer,gas,brake,hand);
        if (view.usingTilt() && !flat && !"road".equals(run) && (circuit==null || circuit.racing()) && (city==null || city.driving())) driver.setTilt(steer);
        VehicleState state = scene.state();
        SurfaceSystem.Coast coast=renderer.stepCoast(state,VehiclePhysics.STEP,trafficEnabled);
        effects.sampleCoast(state,driver,coast);
        effects.useTerrainRelief(coast!=null,renderer.drawsMudTracks(),renderer.winter);
        driver.step(state,command);
        effects.applyResistance(command);
        if (aero!=null) {
            aero.step(command,state,driver.forwardSpeed(),driver.brake(),VehiclePhysics.STEP);
            renderer.stepExhaust(VehiclePhysics.STEP,driver.forwardSpeed(),driver.rpm(),gas,driver.gear(),driver.shifting());
        }
        audio.step(driver,effects,gas);
        audio.splash(coast!=null && coast.nearWater(state.y-2),renderer.splashStrength());
        if (trafficEnabled && !event.active() && !collecting) traffic.step(state,renderer.camera);
        if (!flat && (city==null || !city.course.stunt())) scene.setPlayerMph(driver.mph());
        scene.step(command,renderer.roadWetness(),renderer.winter);
        if (!flat && circuit==null && city==null) map.sprintStep(state);
        if (sensorsActive) {
            SpeedCameras.Camera previous=cameras.flash();
            cameras.step(state);
            SpeedCameras.Camera flash=cameras.flash();
            if (flash!=null && flash!=previous) {
                long stream=shutter.play();
                if (run!=null) Gdx.app.log("SpeedCamera",flash.name+" mph="+flash.mph()+" stars="+flash.stars()
                        +" best="+flash.bestMph()+" shutter="+stream+" step="+step+" position="+state.x+","+state.y+","+state.z);
            }
        }
        for (int i=0;i<state.impactCount;i++)
            audio.impact(state.impactLayer[i],state.impactImpulse[i],state.impactSpeed[i]);
        progress.step(state,driver);
        if (collecting) {
            boolean failed=challenge.failed();
            challenge.step(state,VehiclePhysics.STEP);
            if (!failed && challenge.failed()) audio.explosion();
        }
        if (city!=null) {
            city.course.step(VehiclePhysics.STEP,state,driver.driftIncrement());
            if (city.course.finished() && !progress.finishCity(city.course,mode.ordinal()))
                throw new IllegalStateException("City result rejected");
        }
        if (circuit!=null) {
            circuit.afterStep();
            if (circuit.finished() && !progress.finishRace(circuit.race,circuit.mode))
                throw new IllegalStateException("Circuit result rejected");
        }
        if (!Float.isFinite(state.x+state.y+state.z)) throw new IllegalStateException("Nonfinite pose at step "+step);
        ++step;
        if (log!=null && step%200==0) {
            StringBuilder report=new StringBuilder("vehicles="+traffic.activeCount()+" limit="+traffic.limit());
            for (TrafficSystem.Car actor:traffic.cars) if (actor.active)
                report.append(" ").append(actor.model).append('@').append(actor.state.x)
                        .append(',').append(actor.state.y).append(',').append(actor.state.z);
            Gdx.app.log("Traffic",report.toString());
        }
        if (log!=null) log.record(step,steer,gas,brake,hand,state,command,driver);
        if (aeroTest && step%20==0 && step<4600) {
            String position;
            if (aero instanceof HuayraAero) {
                HuayraAero flaps=(HuayraAero)aero;
                position=" front="+flaps.degrees(0)+","+flaps.degrees(1)
                        +" rear="+flaps.degrees(2)+","+flaps.degrees(3);
            } else if (aero instanceof LaFerrariAero) {
                position=" spoiler="+((LaFerrariAero)aero).extension();
            } else {
                ActiveWing wing=(ActiveWing)aero;
                position=" lift="+wing.rise()+" deg="+wing.wingDegrees();
            }
            Gdx.app.log("WingTest","t="+step+" kmh="+driver.forwardSpeed()*3.6f
                    +position+" Cd="+aero.cd()
                    +" brake="+driver.brake()+" x="+state.x);
        }
        if (log!=null && step>=(aeroTest?4600:1500)) { log.dispose(); log=null; }
        if (!flat && city==null && (renderer.belowMap(state.y) || effects.submerged())) {
            if (circuit!=null) recoverCircuit(false);
            else reset();
        }
    }

    @Override public void resume() {
        if (startup!=null) startup.resume();
    }

    @Override public void pause() {
        view.releaseKeys();
        if (map!=null) map.cancelTouch();
        if (startup!=null) startup.pause();
        if (log!=null) log.flush();
        if (scene!=null) { progress.save(); paused=!choosing && !progress.lowFuel(); audio.pause(); }
    }

    @Override public void dispose() {
        if (bench!=null) { bench.dispose(); return; }
        if (startup!=null) startup.dispose();
        if (prompt!=null) prompt.dispose();
        if (loader!=null) loader.dispose();
        if (scene==null) return;
        if (log!=null) log.dispose();
        progress.save();
        map.dispose();
        if (shutter!=null) shutter.dispose();
        options.dispose();
        hud.dispose();
        if (garage!=null) garage.dispose();
        if (music!=null) music.dispose();
        if (home!=null) home.dispose();
        audio.dispose();
        effects.dispose();
        clearActivityMarkers();
        if (city!=null) city.dispose();
        if (circuit!=null) circuit.dispose();
        renderer.dispose();
        scene.close();
    }
}
