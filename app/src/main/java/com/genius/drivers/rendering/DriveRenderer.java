package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.*;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.world.SpeedCameras;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.simulation.ActiveWing;
import com.genius.drivers.simulation.ActiveAero;
import com.genius.drivers.simulation.HuayraAero;
import com.genius.drivers.simulation.LaFerrariAero;
import com.genius.drivers.vehicles.PaintShop.Material;
import com.genius.drivers.vehicles.UpgradeShop;

public final class DriveRenderer implements Disposable {
    public final PerspectiveCamera camera = new PerspectiveCamera(60,1,1);
    private final Quaternion rotation = new Quaternion();
    private final Matrix4 carPose = new Matrix4(), transform = new Matrix4(), identity = new Matrix4();
    private final Matrix4 lastTransform=new Matrix4();
    private final ConeBatch coneBatch=new ConeBatch();
    private final WorldDrawList draws=new WorldDrawList();
    private final Vector3 position = new Vector3(), front = new Vector3(), eye = new Vector3();
    private static final int FIXED_HUB=8192, WING=16384, LIP=32768, STRUT=65536;
    private static final int MATERIAL_BITS=FIXED_HUB-1;
    private static final int FLAP_MASK=15<<17;
    private static final int SAND=1<<28;
    private ActiveAero aero;
    private VehicleConfig vehicle;
    private Geometry testStraight;

    public void testStraight() {
        testStraight=new Geometry("local/","straight.drz");
        world.visible.add(testStraight);
    }

    private ExhaustFlames flames;

    public void setAero(ActiveAero wing) {
        aero=wing;
        if (wing instanceof ActiveWing && flames==null) flames=new ExhaustFlames();
        if (flames!=null) flames.pulse.reset();
    }

    public void stepExhaust(float dt,float speed,float rpm,float throttle,int gear,boolean shifting) {
        if (aero instanceof ActiveWing) flames.pulse.step(dt,speed,rpm,throttle,gear,shifting);
    }

    // Pivots in the reflected frame relative to the vehicle origin. Positive Z points aft.
    private void articulate(int flags) {
        if (aero instanceof LaFerrariAero) {
            if ((flags & WING)!=0) {
                float lift=((LaFerrariAero)aero).extension();
                transform.translate(0,.080f*lift,.025f*lift);
            }
            return;
        }
        if (aero instanceof HuayraAero) {
            int mask=flags & FLAP_MASK;
            if (mask==0) return;
            int panel=Integer.numberOfTrailingZeros(mask)-17;
            float y=panel<2 ? -.130f : .215f;
            float z=panel<2 ? -2.245f : 1.845f;
            transform.translate(0,y,z).rotate(Vector3.X,-((HuayraAero)aero).degrees(panel))
                    .translate(0,-y,-z);
            return;
        }
        ActiveWing wing=(ActiveWing)aero;
        if ((flags & (WING|STRUT))!=0) {
            float height=wing.rise();
            transform.translate(0,height,height*(.07f/.27f));
            if ((flags & WING)!=0)
                transform.translate(0,.30f,1.94f).rotate(Vector3.X,-wing.wingDegrees()).translate(0,-.30f,-1.94f);
        } else if ((flags & LIP)!=0) {
            transform.translate(0,.2f+.035f*wing.rise()/.27f,2.136f)
                    .rotate(Vector3.X,-wing.spoilerDegrees()).translate(0,-.2f,-2.136f);
        }
    }
    public final Cockpit cockpit=new Cockpit();
    private final FoliageBend bend=new FoliageBend();
    private final Vector2 halfSize=new Vector2();
    private Geometry car, hangar;
    private final Showcase showcase=new Showcase();
    private final Accessories equipment=new Accessories();
    private Showroom showroom;
    private Texture floor;
    private String floorAlbedo;
    private boolean home;
    private MenuLight light;
    private long lastMinute=Long.MIN_VALUE;
    private Material paint;

    public void accessories(UpgradeShop shop,boolean preview) { equipment.select(shop,preview); }

    public void setPaint(Material material) { paint=material; }
    private WorldStream world;
    private CloseFoliage foliage;
    private Highlands highlands;
    private Boolean reliefAvailable;
    static final float WORLD_FAR=610f, DETAIL_SCALE=1.10f;
    // Extend only the forward open-world horizon. Near vegetation and the
    // short-range mirror retain their own visibility budgets.
    static final float HORIZON_GAIN=1.05f, WORLD_SCALE=DETAIL_SCALE*HORIZON_GAIN;
    // The full-detail streaming budget is independent of the distant terrain.
    static final float ENHANCED_FAR=WORLD_FAR*WORLD_SCALE;
    private CircuitScene circuit;
    private CourseProps barriers,items;

    public void pickups(VehiclePhysics scene,com.genius.drivers.progression.PickupEvent event) {
        barriers(scene,event.sourceId());
        items=CourseProps.pickups(scene,event);
    }

    public void barriers(VehiclePhysics scene,int courseId) {
        clearBarriers();
        barriers=CourseProps.barriers(scene,courseId);
    }

    public void clearBarriers() {
        if (items!=null) items.dispose();
        items=null;
        if (barriers!=null) barriers.dispose();
        barriers=null;
    }
    private RaceField field;
    private final CircuitScene.Competitors competitors=new CircuitScene.Competitors();
    private final java.util.Set<String> wheelImages=new java.util.HashSet<>();
    private final WeatherCycle weather = new WeatherCycle();
    public final LandscapeSettings landscape=weather.landscape;
    private final Sky sky = new Sky(weather);
    public boolean enhanced;
    public final RoadSettings roads=new RoadSettings();
    private DriveLighting lighting;
    private final TerrainDetail groundDetail=new TerrainDetail();
    private final IrradianceField irradiance=new IrradianceField();
    private EnhancedPost post;
    private RearView mirror;
    private float bodyHeight;
    private final Vector3 lightOrigin=new Vector3();
    private final ShaderProgram shader;
    private final Cubemap outdoors = ReflectionMap.open("local/reflections/world.cube");
    private final Cubemap indoors = ReflectionMap.open("local/reflections/garage.cube");
    private int[] mounts;
    private final TrafficSystem traffic;
    private final Geometry[] models = new Geometry[5];
    private final int[][] trafficMount = new int[5][];

    public DriveRenderer(TrafficSystem traffic) {
        this.traffic=traffic;
        shader=Headlamps.program("surface");
        world = new WorldStream(traffic);
        camera.near = .16f;
        camera.far = WORLD_FAR;
    }

    public void setVehicle(VehicleConfig config, String base, String file, String id, float[] size) {
        if (post!=null) post.invalidate();
        resetCoast();
        bend.reset();
        cockpit.select(id,size,config);
        halfSize.set(size[0]*.5f,size[2]*.5f);
        bodyHeight=size[1];
        showcase.select(id);
        if (car!=null) car.dispose();
        vehicle = config;
        car = new Geometry(base,file);
        mounts = bindWheels(vehicle,car);
        wheelImages.clear();
        for (Geometry.Part p:car.parts) if (p.mount!=0 && !p.name.isEmpty()) wheelImages.add(p.name);
    }

    public boolean holdWeather;
    public SpeedCameras.Camera flash;

    public float roadWetness() {
        return roads.gripWetness(enhanced,weather.wet);
    }

    private void prepareLighting() {
        if (lighting!=null) return;
        lighting=new DriveLighting(weather);
        post=new EnhancedPost();
    }

    public void resetCoast() {
        groundDetail.reset();
        irradiance.reset();
        if (lighting!=null) lighting.ocean.reset();
    }

    public float splashStrength() {
        return enhanced && world!=null && testStraight==null && lighting!=null
                ? lighting.ocean.splashStrength() : 0;
    }

    private boolean detailedWorld() {
        return enhanced && world!=null && circuit==null && testStraight==null;
    }

    public boolean drawsMudTracks() {
        return detailedWorld() && weather.wet>=TerrainTrails.MIN_WET;
    }

    /** Once per physics step, never per camera. */
    public Shoreline stepCoast(VehicleState state,float dt,boolean showTraffic) {
        if (!detailedWorld()) return null;
        prepareLighting();
        irradiance.advance(world.sheltered(state.x,state.y+bodyHeight*.5f,state.z),dt);
        Shoreline shoreline=lighting.ocean.step(world,state,vehicle,dt,showTraffic?traffic:null,field,
                irradiance.sheltered());
        groundDetail.step(state,vehicle,dt,weather.wet,shoreline);
        return shoreline;
    }

    public void advanceWeather(float delta) {
        if (enhanced) {
            if (!holdWeather) weather.advance(delta);
            else if (weather.rain>0) weather.animateRain(delta);
            bend.advance(delta);
            if (cockpit.active) cockpit.advanceGlass(delta);
        }
    }

    public void setWeatherTime(float seconds) {
        weather.seek(seconds);
        if (lighting!=null) lighting.invalidate();
        if (post!=null) post.invalidate();
    }

    static int[] bindWheels(VehicleConfig vehicle,Geometry car) {
        int[] mounts = new int[vehicle.count + 1];
        for (Geometry.Part part : car.parts) {
            if (part.mount==0) continue;
            float nearest = Float.POSITIVE_INFINITY;
            for (int i=0; i<vehicle.count; i++) {
                float d = Vector2.dst2(part.pivot.x, -part.pivot.z, vehicle.wheelX[i], vehicle.wheelZ[i]);
                if (d<nearest) {
                    nearest = d;
                    mounts[part.mount] = i;
                }
            }
        }
        return mounts;
    }

    public void bind(VehiclePhysics scene) {
        bend.reset();
        resetCoast();
        if (post!=null) post.invalidate();
        if (scene==null && lighting!=null) lighting.invalidate();
        if (world!=null) world.bind(scene);
        if (scene==null) {
            clearBarriers();
            field=null;
            competitors.clear();
        }
        if (scene==null && circuit!=null) {
            circuit.dispose();
            circuit=null;
            camera.near=.16f;
            camera.far=WORLD_FAR;
            world=new WorldStream(traffic);
        }
    }

    public void circuit(String root,String eventName,VehiclePhysics scene) {
        resetCoast();
        if (post!=null) post.invalidate();
        if (world!=null) world.dispose();
        world=null;
        circuit=new CircuitScene(root,eventName,scene);
        if (circuit.daylight!=null) {
            camera.near=circuit.daylight.near;
            camera.far=circuit.daylight.far;
        }
    }

    public void resetProps() { circuit.resetProps(); }

    public void interpolateProps(float elapsed) {
        float blend=MathUtils.clamp(elapsed/VehiclePhysics.STEP,0,1);
        if (circuit!=null && circuit.cones!=null) circuit.cones.interpolate(blend);
        if (world!=null) for (VehiclePhysics.Cones group:world.activeCones) group.interpolate(blend);
    }

    private void drawProps(Camera camera,Geometry model,float[] poses) {
        ShaderProgram pass=camera==null?lighting.casterShader():shader;
        ShadowBatch depth=camera==null?lighting.shadowBatch(false):null;
        for (int i=0;i<poses.length;i+=VehiclePhysics.Props.STRIDE) {
            Coordinates.vector(position,poses[i],poses[i+1],poses[i+2]);
            float scale=poses[i+7];
            if (camera==null ? !lighting.inView(position.x,position.y,position.z)
                    : !camera.frustum.sphereInFrustum(position,2*scale)) continue;
            Coordinates.rotation(rotation,poses[i+3],poses[i+4],poses[i+5],poses[i+6]);
            transform.set(position,rotation).scale(scale,scale,scale);
            if (depth==null) pass.setUniformMatrix("u_model",transform);
            for (Geometry.Part part:model.parts) {
                if (depth!=null) depth.add(part,transform);
                else {
                    pass.setUniformi("u_mode",camera==null?part.flags:(part.flags|16));
                    part.texture.bind(0);
                    part.mesh.render(pass,GL20.GL_TRIANGLES);
                }
            }
        }
        if (camera!=null) shader.setUniformMatrix("u_model",identity);
    }

    public void raceRoads(boolean enabled) { world.raceRoads(enabled); }

    public void worldRace(com.badlogic.gdx.utils.JsonValue course,VehiclePhysics scene) {
        world.stageRace(course,scene);
        barriers(scene,course.getInt("sourceId"));
    }
    public float trackProgress() { return circuit==null ? world.raceProgress() : circuit.progress(); }
    public boolean loadTrack() { return circuit==null ? world.loadRaceTile() : circuit.load(); }
    public boolean loadCompetitors(RaceField racers) {
        if (!competitors.preload(racers)) return false;
        field=racers;
        return true;
    }

    public boolean stream(float x,float z) {
        return circuit!=null || world.update(x,z,enhanced);
    }

    public float worldProgress() { return world.progress(); }

    public boolean belowMap(float y) { return circuit!=null?circuit.belowMap(y):world.belowMap(y); }

    public void resize(int w, int h) {
        if (post!=null) post.invalidate();
        camera.viewportWidth = w;
        camera.viewportHeight = h;
        camera.update();
    }

    public void prepareHangar() {
        if (showroom!=null || camera.far!=WORLD_FAR) {
            if (showroom!=null) showroom.dispose();
            showroom=null;
            camera.near=.16f;
            camera.far=WORLD_FAR;
            camera.update();
        }
        loadFloor();
        if (hangar==null) hangar=new Geometry("local/warehouse/","hangar.drz");
        if (light==null) light=new MenuLight();
    }

    public void drawHome(VehicleState s,DriveCommand input) {
        prepareHangar();
        long minute=System.currentTimeMillis()/60000;
        if (lastMinute!=minute) {
            lastMinute=minute;
            java.util.Calendar now=java.util.Calendar.getInstance();
            light.setTime(now.get(java.util.Calendar.HOUR_OF_DAY),now.get(java.util.Calendar.MINUTE));
        }
        home=true;
        draw(s,input,0,false,true,false);
        home=false;
    }

    public void prepareShowroom() {
        if (showroom==null) showroom=new Showroom();
        if (hangar!=null) { hangar.dispose(); hangar=null; }
        if (floor!=null) { floor.dispose(); floor=null; }
    }

    public void drawShowroom(VehicleState s,DriveCommand input,float yaw,float pitch) {
        prepareShowroom();
        showroom.position(camera,yaw,pitch,halfSize.len(),bodyHeight);
        draw(s,input,0,false,true,false);
        showroom.capture();
    }

    private void loadFloor() {
        if (floor==null) {
            floorAlbedo=new com.badlogic.gdx.utils.JsonReader()
                    .parse(Gdx.files.internal("local/showfloor/floor.json")).getString("albedo");
            floor=PackTexture.open("local/showfloor/wet.webp");
            floor.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
            floor.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
    }

    public void draw(VehicleState s,DriveCommand input,float braking,boolean showTraffic) {
        drawDriving(s,input,braking,showTraffic,false);
    }

    public void drawDriving(VehicleState s,DriveCommand input,float braking,boolean showTraffic,boolean showMirror) {
        if (hangar!=null) { hangar.dispose(); hangar=null; }
        if (floor!=null) { floor.dispose(); floor=null; }
        if (enhanced && world!=null && reliefAvailable==null) reliefAvailable=Highlands.available();
        boolean extended=enhanced && world!=null && testStraight==null && Boolean.TRUE.equals(reliefAvailable);
        if (extended && highlands==null) highlands=new Highlands();
        if (!extended && highlands!=null) {
            highlands.dispose();
            highlands=null;
        }
        if (world!=null) {
            float far=extended ? Highlands.FAR : enhanced ? ENHANCED_FAR : WORLD_FAR;
            if (camera.far!=far) {
                camera.far=far;
                camera.update();
            }
        }
        draw(s,input,braking,showTraffic,false,showMirror);
    }

    public void drawMirror() { mirror.draw(); }

    public void releaseMirror() {
        if (mirror==null) return;
        mirror.dispose();
        mirror=null;
    }

    private void draw(VehicleState s, DriveCommand input, float braking, boolean showTraffic, boolean garage,
                      boolean showMirror) {
        CityLight city=circuit==null ? null : circuit.daylight;
        boolean detail=!garage && detailedWorld();
        if (detail && foliage==null) foliage=new CloseFoliage();
        if (detail) foliage.configure(landscape,camera);
        if (!detail && foliage!=null) {
            bend.reset();
            foliage.dispose();
            foliage=null;
        }
        if (enhanced && !garage) {
            prepareLighting();
            lighting.roadSettings(roads.enabled,roads.detail,roads.wear,roads.visibleWetness,roads.reflections);
            if (detail) {
                if (!cockpit.active) lighting.ocean.keepAboveWater(camera,s);
                lighting.ocean.updateWash(s.x,s.y,s.z);
            }
            java.util.List<Geometry> scene=circuit==null ? world.visible : circuit.visible;
            Coordinates.vector(lightOrigin,s.x,s.y,s.z);
            lighting.reflectedActors(traffic,showTraffic,field,lightOrigin,braking);
            lighting.beginShadows(scene,lightOrigin,foliage);
            actors(showTraffic,null);
            vehicle(s,vehicle,input,car,mounts,braking,true);
            lighting.endShadows();
            if (lighting.beginHeadlights(showcase,carPose,headlights(city))) {
                actors(showTraffic,null);
                lighting.endHeadlights(scene,foliage,world==null?null:world.objects,barriers);
            }
            lighting.beginContacts(lightOrigin);
            actors(showTraffic,null);
            vehicle(s,vehicle,input,car,mounts,braking,true);
            lighting.endContacts();
            boolean atRest=s.vx*s.vx+s.vz*s.vz<1;
            if (lighting.beginPuddles(scene,camera,s,atRest)) {
                actors(showTraffic,null);
                lighting.vehicleTint(paint,braking);
                vehicle(s,vehicle,input,car,mounts,braking,true);
                lighting.endPuddles(sky,city);
            }
            if (lighting.beginReflection(scene,lightOrigin,atRest)) {
                // Capture nearby traffic and scenery, never the reflecting vehicle itself.
                actors(showTraffic,null);
                lighting.endReflection(sky,city,detail);
            }
        } else if (lighting!=null) {
            groundDetail.dispose();
            irradiance.dispose();
            lighting.dispose();
            lighting=null;
            post.dispose();
            post=null;
        }
        if (showMirror) {
            if (mirror==null) mirror=new RearView();
            if (mirror.begin(s,bodyHeight,halfSize.y)) {
                drawView(mirror.camera,s,input,braking,showTraffic,false,city,true);
                mirror.end();
            }
        } else if (mirror!=null) {
            // Reuse the target across pauses. A resumed view must start with a fresh frame.
            if (garage) releaseMirror();
            else mirror.invalidate();
        }
        if (lighting!=null) {
            post.prepare();
            lighting.shafts.prepare(camera,lighting,sky,weather,post.width(),post.height(),
                    world!=null && testStraight==null && circuit==null);
        }
        drawView(camera,s,input,braking,showTraffic,garage,city,false);
    }

    private float headlights(CityLight city) {
        if (city!=null && (city.light.hour<8 || city.light.hour>18)) return 1;
        return Math.max(weather.headlights,irradiance.enclosure());
    }

    private void drawView(PerspectiveCamera camera,VehicleState s,DriveCommand input,float braking,boolean showTraffic,
                          boolean garage,CityLight city,boolean rear) {
        Coordinates.vector(position,s.x,s.y,s.z);
        Coordinates.rotation(rotation,s.qx,s.qy,s.qz,s.qw);
        front.set(0,0,-1).rot(carPose.set(position,rotation));
        front.y = 0;
        front.nor();
        boolean resolve=post!=null && !rear;
        boolean raining=lighting!=null && world!=null && weather.rain>0;
        boolean covered=raining && world.sheltered(camera.position.x,camera.position.y,-camera.position.z);
        if (resolve) post.begin(camera,carPose);
        GL20 gl = Gdx.gl;
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(true);
        gl.glClearColor(.685f,.81f,.91f,1);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        gl.glDisable(GL20.GL_BLEND);
        gl.glEnable(GL20.GL_CULL_FACE);
        gl.glCullFace(GL20.GL_BACK);
        shader.bind();
        shader.setUniformMatrix("u_viewProjection",camera.combined);
        shader.setUniformf("u_eye",camera.position);
        if (flash!=null && !garage && world!=null) {
            shader.setUniformf("u_flash",flash.lampX-camera.position.x,flash.lampY-camera.position.y,
                    -flash.lampZ-camera.position.z,4);
        } else shader.setUniformf("u_flash",0,0,0,0);
        shader.setUniformf("u_body",eye.set(camera.position).sub(position));
        shader.setUniformf("u_front",front);
        if (enhanced) shader.setUniformf("u_halfSize",halfSize);
        equipment.bind(shader,rotation);
        shader.setUniformf("u_brake",braking);
        shader.setUniformi("u_enhanced",enhanced?1:0);
        boolean extended=!rear && !garage && highlands!=null;
        shader.setUniformf("u_terrainRange",extended ? Highlands.FAR : 0);
        shader.setUniformi("u_resolve",resolve?1:0);
        shader.setUniformf("u_trail",0f,0f,0f,0f);
        boolean detailedGround=resolve && detailedWorld();
        boolean natural=detailedGround && landscape.enabled;
        shader.setUniformf("u_landscapeDetail",natural?1:0,natural && landscape.terrain?1:0,
                natural && landscape.trees?1:0,natural?landscape.grass+1:0);
        irradiance.bind(shader,!garage && detailedWorld());
        shader.setUniformi("u_garage",garage?1:0);
        shader.setUniformi("u_room",showroom!=null?1:0);
        shader.setUniformi("u_city",city==null?0:1);
        DriveLighting.samplers(shader);
        shader.setUniformf("u_capture",0f);
        float headlights=headlights(city);
        if (lighting!=null) {
            lighting.bind(shader,camera,rear);
            if (world!=null && testStraight==null) lighting.ocean.bindSand(shader);
            if (world==null || testStraight!=null) shader.setUniformf("u_valleyScale",0f,0f);
            lighting.shafts.bind(shader,rear);
            FoliageWind.bind(shader,weather);
            if (!rear && foliage!=null && (!landscape.enabled || landscape.interaction))
                bend.bind(shader,s,halfSize,front);
            else shader.setUniformi("u_bendCount",0);
            float night=city!=null && (city.light.hour<6 || city.light.hour>=20)?1:weather.night;
            cockpit.light=1-.84f*night-Math.max(.38f*weather.storm,.55f*irradiance.enclosure())*(1-night);
            lighting.streets.bind(shader,camera,circuit==null?world.visible:circuit.visible,
                    night,headlights,showTraffic?traffic:null,field);
            shader.setUniformf("u_worldScale",city!=null ? 1f : rear || world==null ? DETAIL_SCALE : WORLD_SCALE);
            if (foliage!=null) foliage.bindRanges(shader);
            showcase.bindHeadlights(shader,carPose,headlights);
            sky.bindSurface(shader);
        }
        if (showroom!=null) showroom.bind(shader);
        else if (garage || city!=null) {
            if (garage && light==null) light=new MenuLight();
            MenuLight source=garage?light:city.light;
            shader.setUniform3fv("u_roof",source.sky,0,3);
            shader.setUniform3fv("u_wall",source.equator,0,3);
            shader.setUniform3fv("u_floorLight",source.ground,0,3);
            shader.setUniformf("u_ambient",source.ambient);
            shader.setUniformf("u_reflect",source.reflection);
            if (city!=null) city.bind(shader);
        }
        shader.setUniformi("u_environment",6);
        shader.setUniformi("u_floor",7);
        shader.setUniformi("u_grid",8);
        if (garage && floor!=null) floor.bind(7);
        (garage ? indoors : city!=null ? circuit.reflection : outdoors).bind(6);
        gl.glActiveTexture(GL20.GL_TEXTURE0);
        shader.setUniformi("u_tex",0);
        shader.setUniformi("u_weights",1);
        shader.setUniformi("u_ground0",2);
        shader.setUniformi("u_ground1",3);
        shader.setUniformi("u_ground2",4);
        shader.setUniformi("u_ground3",5);
        shader.setUniformi("u_paint",0);
        shader.setUniformMatrix("u_model",identity);
        if (garage) {
            gl.glDisable(GL20.GL_CULL_FACE);
            if (showroom!=null) showroom.screen(shader);
            for (Geometry.Part p:(showroom==null?hangar:showroom.geometry).parts) {
                if ((p.flags&128)!=0) continue;
                if ((p.flags&2)!=0) {
                    gl.glEnable(GL20.GL_BLEND);
                    gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
                    gl.glDepthMask(false);
                }
                // Both room planes face inward. Above the ceiling the orbit must see
                // through its back side, while the floor remains front-facing.
                boolean roomPlanes=showroom!=null && (p.flags&256)!=0;
                if (roomPlanes) gl.glEnable(GL20.GL_CULL_FACE);
                render(p,p.flags|16|(showroom==null && floorAlbedo.equals(p.name)?64:0),null);
                if (roomPlanes) gl.glDisable(GL20.GL_CULL_FACE);
            }
            gl.glDepthMask(true);
            gl.glDisable(GL20.GL_BLEND);
            gl.glEnable(GL20.GL_CULL_FACE);
        } else {
            boolean near=!rear && foliage!=null;
            draws.collect(circuit==null?world.visible:circuit.visible,camera,lighting,extended,rear);
            // Draw opaque road geometry before layered ground and two-sided cutouts.
            for (int pass=0; pass<3; pass++) {
                if (detailedGround) {
                    // The layered terrain pass borrows the pavement and weather units.
                    if (pass==2) {
                        lighting.bind(shader,camera,rear);
                        sky.bindSurface(shader);
                    }
                    groundDetail.bind(shader,pass,landscape);
                }
                if (pass==2) gl.glDisable(GL20.GL_CULL_FACE);
                TerrainMaterial bound=null;
                Texture texture=null;
                int lastMode=-1;
                WorldDrawList.Pass queue=draws.passes[pass];
                for (int i=0;i<queue.size;i++) {
                    WorldDrawList.Entry draw=queue.get(i);
                    Geometry.Part part=draw.part;
                    if (part.terrain!=null && part.terrain!=bound) {
                        bound=part.terrain;
                        bound.bind(shader);
                    }
                    int flags=part.flags|16|(lighting==null?0:part.lampKind);
                    if (lighting!=null && (flags&1)!=0) {
                        flags|=FoliageWind.mode(part.name);
                        if (near && foliage.hasTrees() && FoliageWind.isCard(flags))
                            flags|=FoliageWind.FAR|foliage.cardMode(part.name);
                    }
                    if (part.terrain!=null) {
                        flags|=32;
                        if (lighting!=null && world!=null && testStraight==null &&
                                part.terrain.hasSand() && lighting.ocean.available()) flags|=SAND;
                    }
                    else if (lighting!=null && lighting.pavement(part.name,shader)) flags|=2048;
                    else if (detailedGround && TerrainDetail.cliff(part.name)) flags|=1<<18;
                    if (flags!=lastMode) shader.setUniformi("u_mode",flags);
                    lastMode=flags;
                    Texture next=(flags&SAND)!=0 && lighting.ocean.wash()!=null
                            ? lighting.ocean.wash() : part.texture;
                    if (near && (flags&FoliageWind.FAR)!=0) next=foliage.card(part.name,next);
                    if (texture!=next) next.bind(0);
                    texture=next;
                    part.mesh.render(shader,GL20.GL_TRIANGLES,draw.first,draw.count);
                }
                if (lighting!=null) lighting.endPavement();
            }
            if (extended) {
                gl.glEnable(GL20.GL_CULL_FACE);
                if (detailedGround && landscape.enabled && landscape.terrain) groundDetail.highlands();
                highlands.draw(camera,shader);
                gl.glDisable(GL20.GL_CULL_FACE);
            }
            if (near) foliage.draw(camera,shader,world);
            if (circuit==null && world!=null) world.objects.draw(camera,enhanced?1-.67f*weather.night:1,lighting);
            if (barriers!=null) barriers.draw(camera,enhanced?1-.67f*weather.night:1,lighting);
            if (items!=null) items.draw(camera,enhanced?1-.67f*weather.night:1);
        }
        if (lighting!=null && world!=null && circuit==null && testStraight==null)
            lighting.ocean.draw(camera,sky,rear?1f:HORIZON_GAIN,lighting);
        if (showroom==null) sky.draw(camera,garage ? light : null,city,enhanced);
        shader.bind();
        if (resolve) shader.setUniformi("u_resolve",2);
        actors(showTraffic,camera);
        if (!rear && !(resolve && cockpit.active)) {
            paint(paint);
            if (resolve) {
                shader.setUniformi("u_resolve",3);
                // Stop new impacts on the car. Retain accumulated wetness and road grip.
                if (raining && irradiance.sheltered())
                    shader.setUniformf("u_weather",weather.clouds,weather.storm,0,weather.wet);
                shader.setUniformf("u_bodyRain",s.vx,s.vy,-s.vz,weather.phase*WeatherCycle.PERIOD);
                shader.setUniformf("u_capture",lighting.capture());
            }
            vehicle(s,vehicle,input,car,mounts,braking,false);
            if (resolve) gl.glColorMask(true,true,true,false);
            if (aero instanceof ActiveWing && !garage) flames.draw(camera,carPose);
            if (home) showcase.drawLights(camera,carPose,light.hour);
            else if (lighting!=null) showcase.drawBulbs(camera,carPose,headlights);
            else if (city!=null) showcase.drawLights(camera,carPose,city.light.hour);
            if (resolve) gl.glColorMask(true,true,true,true);
        }
        gl.glDisable(GL20.GL_CULL_FACE);
        if (resolve) post.resolve(camera);
        if (lighting!=null && world!=null && testStraight==null) lighting.ocean.drawSpray(camera);
        if (resolve && cockpit.active) cockpit.glass(post,covered?0:weather.rain,s);
        if (lighting!=null && !covered) lighting.drawRain(camera,s.vx,s.vy,-s.vz);
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    // Enlarging the camera for mountains must not submit entire distant town blocks.
    static boolean insideDetailRange(Vector3 eye,com.badlogic.gdx.math.collision.BoundingBox bounds) {
        float x=MathUtils.clamp(eye.x,bounds.min.x,bounds.max.x);
        float z=MathUtils.clamp(eye.z,bounds.min.z,bounds.max.z);
        return Vector2.dst2(eye.x,eye.z,x,z)<=ENHANCED_FAR*ENHANCED_FAR;
    }

    private boolean visible(VehicleState s,Camera camera) {
        return camera==null ? lighting.inView(s.x,s.y,-s.z) : camera.frustum.sphereInFrustum(s.x,s.y,-s.z,6);
    }

    // Auxiliary passes use their own frustum, including underneath the car.
    private void actors(boolean showTraffic,Camera camera) {
        boolean auxiliary=camera==null;
        if (!auxiliary) coneBatch.draw(camera,shader,circuit,world);
        else {
            if (circuit!=null && circuit.cones!=null) drawProps(camera,circuit.cone,circuit.cones.poses);
            if (world!=null) for (VehiclePhysics.Cones group:world.activeCones)
                drawProps(camera,world.cone,group.poses);
        }
        if (showTraffic) for (TrafficSystem.Car actor:traffic.cars) {
            if (!actor.active) continue;
            VehicleState other=actor.state;
            if (!visible(other,camera)) continue;
            int i=actor.model;
            if (models[i]==null) {
                models[i]=new Geometry("local/traffic_models/","car"+i+".bin");
                trafficMount[i]=bindWheels(actor.config,models[i]);
            }
            if (auxiliary) lighting.vehicleTint(null,actor.brake);
            vehicle(other,actor.config,actor.command,models[i],trafficMount[i],actor.brake,auxiliary);
        }
        if (field!=null) for (RaceField.Actor actor:field.actors) {
            VehicleState other=actor.state;
            if (!visible(other,camera)) continue;
            CircuitScene.Car model=competitors.models.get(actor.vehicle.getString("id"));
            if (!auxiliary) paint(model.paint);
            else lighting.vehicleTint(model.paint,actor.driver.brake());
            vehicle(other,actor.config,actor.command,model.mesh,model.mounts,actor.driver.brake(),auxiliary);
        }
    }

    private void paint(Material material) {
        if (material==null) { shader.setUniformi("u_paint",0); return; }
        shader.setUniformi("u_paint",material.layered ? 2 : 1);
        shader.setUniform3fv("u_base",material.base,0,3);
        shader.setUniform3fv("u_inner",material.inner,0,3);
        shader.setUniform3fv("u_outer",material.outer,0,3);
        shader.setUniformf("u_finish",material.glossIn,material.glossOut,material.metallic,material.highlight);
    }

    private void vehicle(VehicleState s, VehicleConfig vehicle, DriveCommand input, Geometry car,
                         int[] mounts,float brake,boolean auxiliary) {
        GL20 gl=Gdx.gl;
        if (!auxiliary) shader.setUniformf("u_brake",brake);
        Coordinates.vector(position,s.x,s.y,s.z);
        Coordinates.rotation(rotation,s.qx,s.qy,s.qz,s.qw);
        carPose.set(position,rotation);
        boolean player=car==this.car;
        ShaderProgram pass=auxiliary?lighting.casterShader():shader;
        ShadowBatch depth=auxiliary?lighting.shadowBatch(player):null;
        if (player) {
            // The road can reflect the player. Only the two depth passes skip textures.
            showcase.drawDriver(pass,carPose,depth);
            equipment.drawWheels(pass,carPose,vehicle,s,input,showroom!=null,depth);
        }
        // Cache only within this uninterrupted draw. Never reuse state across
        // another actor, a wheel replacement, or a GL context change.
        boolean first=true, glass=false;
        int lastMode=-1;
        Texture lastTexture=null;
        for (int index=0;index<car.parts.size();index++) {
            Geometry.Part part=car.parts.get(index);
            if (player && part.mount!=0 && equipment.replacesWheels()) continue;
            transform.set(carPose);
            if (part.mount!=0) {
                int i = mounts[part.mount];
                float h = vehicle.wheelY[i] - vehicle.suspensionDistance[i]*(1-vehicle.target[i])+s.jounce[i];
                transform.translate(part.pivot.x,h,part.pivot.z)
                        .rotate(Vector3.Y,-input.steerDegrees[i]);
                if ((part.flags & FIXED_HUB)==0) transform.rotateRad(Vector3.X,-s.spinRadians[i]);
            } else if (player && aero!=null) articulate(part.flags);
            if (depth!=null) {
                depth.add(part,transform);
                continue;
            }
            if (first || !java.util.Arrays.equals(lastTransform.val,transform.val)) {
                pass.setUniformMatrix("u_model",transform);
                lastTransform.set(transform);
                first=false;
            }
            if (!auxiliary && !glass && (part.flags&2)!=0) {
                glass=true;
                gl.glDepthMask(false);
                gl.glEnable(GL20.GL_BLEND);
                // Glass leaves both the depth and the material ID of the opaque receiver intact.
                if (post!=null && post.drawing)
                    gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ZERO,GL20.GL_ONE);
                else gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
            }
            int mode=auxiliary ? part.flags : part.flags & MATERIAL_BITS;
            if (!auxiliary && showroom!=null && (part.mount!=0 || wheelImages.contains(part.name))) mode|=1024;
            if (lastMode!=mode) pass.setUniformi("u_mode",mode);
            if (lastTexture!=part.texture) part.texture.bind(0);
            lastMode=mode;
            lastTexture=part.texture;
            part.mesh.render(pass,GL20.GL_TRIANGLES);
        }
        if (glass) {
            gl.glDisable(GL20.GL_BLEND);
            gl.glDepthMask(true);
        }
    }

    private void render(Geometry.Part part,int mode,WorldRange range) {
        shader.setUniformi("u_mode",mode);
        // Layered ground has no base image. Its spare unit carries the film history.
        if ((mode&SAND)!=0 && lighting.ocean.wash()!=null) lighting.ocean.wash().bind(0);
        else part.texture.bind(0);
        if (range==null) part.mesh.render(shader,GL20.GL_TRIANGLES);
        else part.mesh.render(shader,GL20.GL_TRIANGLES,range.offset,range.count);
    }

    @Override public void dispose() {
        cockpit.dispose();
        groundDetail.dispose();
        irradiance.dispose();
        if (highlands!=null) highlands.dispose();
        if (foliage!=null) foliage.dispose();
        if (flames!=null) flames.dispose();
        if (testStraight!=null) testStraight.dispose();
        releaseMirror();
        if (lighting!=null) lighting.dispose();
        if (post!=null) post.dispose();
        equipment.dispose();
        showcase.dispose();
        if (showroom!=null) showroom.dispose();
        if (floor!=null) floor.dispose();
        indoors.dispose();
        outdoors.dispose();
        shader.dispose();
        sky.dispose();
        car.dispose();
        if (hangar!=null) hangar.dispose();
        for (Geometry geometry:models) if (geometry!=null) geometry.dispose();
        clearBarriers();
        competitors.clear();
        traffic.close();
        if (world!=null) world.dispose();
        if (circuit!=null) circuit.dispose();
    }
}
