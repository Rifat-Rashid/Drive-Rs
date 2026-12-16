package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.*;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.vehicles.PaintShop.Material;
import com.genius.drivers.vehicles.UpgradeShop;

public final class DriveRenderer implements Disposable {
    public final PerspectiveCamera camera = new PerspectiveCamera(60,1,1);
    private final Quaternion rotation = new Quaternion();
    private final Matrix4 carPose = new Matrix4(), transform = new Matrix4(), identity = new Matrix4();
    private final Vector3 position = new Vector3(), front = new Vector3(), eye = new Vector3();
    private VehicleConfig vehicle;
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
    private CircuitScene circuit;
    private RaceField field;
    private final java.util.Set<String> wheelImages=new java.util.HashSet<>();
    private final Sky sky = new Sky();
    public boolean enhanced;
    private DriveLighting lighting;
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
        shader = new ShaderProgram(Gdx.files.internal("shaders/surface.vert"),
                                   Gdx.files.internal("shaders/surface.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        world = new WorldStream(traffic);
        camera.near = .16f;
        camera.far = 610;
    }

    public void setVehicle(VehicleConfig config, String base, String file, String id, float[] size) {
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
        if (scene==null && lighting!=null) lighting.invalidate();
        if (world!=null) world.bind(scene);
        if (scene==null && circuit!=null) {
            field=null;
            circuit.dispose();
            circuit=null;
            camera.near=.16f;
            camera.far=610;
            world=new WorldStream(traffic);
        }
    }

    public void circuit(String root,String eventName,VehiclePhysics scene) {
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
        if (circuit!=null && circuit.cones!=null)
            circuit.cones.interpolate(MathUtils.clamp(elapsed/VehiclePhysics.STEP,0,1));
    }

    private void drawProps(Camera camera) {
        float[] poses=circuit.cones.poses;
        for (int i=0;i<poses.length;i+=8) {
            Coordinates.vector(position,poses[i],poses[i+1],poses[i+2]);
            float scale=poses[i+7];
            if (!camera.frustum.sphereInFrustum(position,2*scale)) continue;
            Coordinates.rotation(rotation,poses[i+3],poses[i+4],poses[i+5],poses[i+6]);
            transform.set(position,rotation).scale(scale,scale,scale);
            shader.setUniformMatrix("u_model",transform);
            for (Geometry.Part part:circuit.cone.parts) render(part,part.flags|16);
        }
        shader.setUniformMatrix("u_model",identity);
    }

    public float trackProgress() { return circuit.progress(); }
    public boolean loadTrack() { return circuit.load(); }
    public boolean loadCompetitors(RaceField racers) {
        if (!circuit.preload(racers)) return false;
        field=racers;
        return true;
    }

    public boolean stream(float x,float z) {
        return circuit!=null || world.update(x,z);
    }

    public float worldProgress() { return world.progress(); }

    public boolean belowMap(float y) { return circuit!=null?circuit.belowMap(y):world.belowMap(y); }

    public void resize(int w, int h) {
        camera.viewportWidth = w;
        camera.viewportHeight = h;
        camera.update();
    }

    public void prepareHangar() {
        if (showroom!=null) {
            showroom.dispose();
            showroom=null;
            camera.near=.16f;
            camera.far=610;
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
        showroom.position(camera,yaw,pitch);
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
        if (enhanced && !garage) {
            if (lighting==null) lighting=new DriveLighting();
            java.util.List<Geometry> scene=circuit==null ? world.visible : circuit.visible;
            Coordinates.vector(lightOrigin,s.x,s.y,s.z);
            lighting.beginShadows(scene,lightOrigin);
            actors(showTraffic,null);
            vehicle(s,vehicle,input,car,mounts,braking,true);
            lighting.endShadows();
            if (lighting.beginReflection(scene,lightOrigin,s.vx*s.vx+s.vz*s.vz<1)) {
                // Capture nearby traffic and scenery, never the reflecting vehicle itself.
                actors(showTraffic,null);
                lighting.endReflection(sky,city);
            }
        } else if (lighting!=null) {
            lighting.dispose();
            lighting=null;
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
        drawView(camera,s,input,braking,showTraffic,garage,city,false);
    }

    private void drawView(PerspectiveCamera camera,VehicleState s,DriveCommand input,float braking,boolean showTraffic,
                          boolean garage,CityLight city,boolean rear) {
        Coordinates.vector(position,s.x,s.y,s.z);
        Coordinates.rotation(rotation,s.qx,s.qy,s.qz,s.qw);
        front.set(0,0,-1).rot(carPose.set(position,rotation));
        front.y = 0;
        front.nor();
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
        shader.setUniformf("u_body",eye.set(camera.position).sub(position));
        shader.setUniformf("u_front",front);
        if (enhanced) shader.setUniformf("u_halfSize",halfSize);
        equipment.bind(shader,rotation);
        shader.setUniformf("u_brake",braking);
        shader.setUniformi("u_enhanced",enhanced?1:0);
        shader.setUniformi("u_garage",garage?1:0);
        shader.setUniformi("u_room",showroom!=null?1:0);
        shader.setUniformi("u_city",city==null?0:1);
        DriveLighting.samplers(shader);
        shader.setUniformf("u_capture",0f);
        if (lighting!=null) lighting.bind(shader);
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
                render(p,p.flags|16|(showroom==null && floorAlbedo.equals(p.name)?64:0));
            }
            gl.glDepthMask(true);
            gl.glDisable(GL20.GL_BLEND);
            gl.glEnable(GL20.GL_CULL_FACE);
        } else {
            // Draw opaque road geometry before layered ground and two-sided cutouts.
            for (int pass=0; pass<3; pass++) {
                if (pass==2) gl.glDisable(GL20.GL_CULL_FACE);
                TerrainMaterial bound=null;
                for (Geometry tile : circuit==null?world.visible:circuit.visible) for (Geometry.Part part : tile.parts) {
                    int group = (part.flags&1)!=0 ? 2 : part.terrain!=null ? 1 : 0;
                    if (pass!=group || !camera.frustum.boundsInFrustum(part.bounds)) continue;
                    if (part.terrain!=null && part.terrain!=bound) {
                        bound=part.terrain;
                        bound.bind(shader);
                    }
                    int flags=part.flags|16;
                    if (part.terrain!=null) flags|=32;
                    else if (lighting!=null && lighting.pavement(part.name,shader)) flags|=2048;
                    render(part,flags);
                }
            }
        }
        if (circuit!=null && circuit.cones!=null) drawProps(camera);
        if (showroom==null) sky.draw(camera,garage ? light : null,city,enhanced);
        shader.bind();
        actors(showTraffic,camera);
        if (!rear) {
            paint(paint);
            if (lighting!=null) shader.setUniformf("u_capture",lighting.capture());
            vehicle(s,vehicle,input,car,mounts,braking,false);
            if (home) showcase.drawLights(camera,carPose,light.hour);
            else if (city!=null) showcase.drawLights(camera,carPose,city.light.hour);
        }
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    private boolean visible(VehicleState s,Camera camera) {
        return camera==null ? lighting.inView(s.x,s.y,-s.z) : camera.frustum.sphereInFrustum(s.x,s.y,-s.z,6);
    }

    // The two lighting passes use the light's own frustum.
    private void actors(boolean showTraffic,Camera camera) {
        boolean auxiliary=camera==null;
        if (showTraffic) for (TrafficSystem.Car actor:traffic.cars) {
            if (!actor.active) continue;
            VehicleState other=actor.state;
            if (!visible(other,camera)) continue;
            int i=actor.model;
            if (models[i]==null) {
                models[i]=new Geometry("local/traffic_models/","car"+i+".bin");
                trafficMount[i]=bindWheels(actor.config,models[i]);
            }
            vehicle(other,actor.config,actor.command,models[i],trafficMount[i],actor.brake,auxiliary);
        }
        if (field!=null) for (RaceField.Actor actor:field.actors) {
            VehicleState other=actor.state;
            if (!visible(other,camera)) continue;
            CircuitScene.Car model=circuit.models.get(actor.vehicle.getString("id"));
            if (!auxiliary) paint(model.paint);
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
        if (player) {
            // The player participates in the shadow pass, but never in its own reflection.
            ShaderProgram pass=auxiliary?lighting.casterShader():shader;
            showcase.drawDriver(pass,carPose,auxiliary);
            equipment.drawWheels(pass,carPose,vehicle,s,input,showroom!=null,auxiliary);
        }
        for (Geometry.Part part : car.parts) {
            if (player && part.mount!=0 && equipment.replacesWheels()) continue;
            transform.set(carPose);
            if (part.mount!=0) {
                int i = mounts[part.mount];
                float h = vehicle.wheelY[i] - vehicle.suspensionDistance[i]*(1-vehicle.target[i])+s.jounce[i];
                transform.translate(part.pivot.x,h,part.pivot.z)
                        .rotate(Vector3.Y,-input.steerDegrees[i])
                        .rotateRad(Vector3.X,-s.spinRadians[i]);
            }
            if (auxiliary) {
                lighting.vehiclePart(part,transform);
                continue;
            }
            if ((part.flags&2)!=0) {
                gl.glDepthMask(false);
                gl.glEnable(GL20.GL_BLEND);
                gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
            }
            shader.setUniformMatrix("u_model", transform);
            render(part,part.flags|(showroom!=null && (part.mount!=0 || wheelImages.contains(part.name)) ? 1024 : 0));
        }
        if (!auxiliary) {
            gl.glDisable(GL20.GL_BLEND);
            gl.glDepthMask(true);
        }
    }

    private void render(Geometry.Part part,int mode) {
        shader.setUniformi("u_mode",mode);
        part.texture.bind(0);
        part.mesh.render(shader,GL20.GL_TRIANGLES);
    }

    @Override public void dispose() {
        releaseMirror();
        if (lighting!=null) lighting.dispose();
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
        traffic.close();
        if (world!=null) world.dispose();
        if (circuit!=null) circuit.dispose();
    }
}
