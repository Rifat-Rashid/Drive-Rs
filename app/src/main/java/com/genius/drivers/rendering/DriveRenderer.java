package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.*;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.vehicles.PaintShop.Material;

public final class DriveRenderer implements Disposable {
    public final PerspectiveCamera camera = new PerspectiveCamera(60,1,1);
    private final Quaternion rotation = new Quaternion();
    private final Matrix4 carPose = new Matrix4(), transform = new Matrix4(), identity = new Matrix4();
    private final Vector3 position = new Vector3(), front = new Vector3(), eye = new Vector3();
    private VehicleConfig vehicle;
    private Geometry car;
    private Material paint;

    public void setPaint(Material material) { paint=material; }
    private final WorldStream world;
    private final Sky sky = new Sky();
    private final ShaderProgram shader;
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

    public void setVehicle(VehicleConfig config, String base, String file) {
        if (car!=null) car.dispose();
        vehicle = config;
        car = new Geometry(base,file);
        mounts = bindWheels(vehicle,car);
    }

    private static int[] bindWheels(VehicleConfig vehicle,Geometry car) {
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
        world.bind(scene);
    }

    public boolean stream(float x,float z) {
        return world.update(x,z);
    }

    public void resize(int w, int h) {
        camera.viewportWidth = w;
        camera.viewportHeight = h;
        camera.update();
    }

    public void draw(VehicleState s, DriveCommand input, float braking, boolean showTraffic) {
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
        sky.draw(camera);
        gl.glDisable(GL20.GL_BLEND);
        gl.glEnable(GL20.GL_CULL_FACE);
        gl.glCullFace(GL20.GL_BACK);
        shader.bind();
        shader.setUniformMatrix("u_viewProjection",camera.combined);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_body",eye.set(camera.position).sub(position));
        shader.setUniformf("u_front",front);
        shader.setUniformf("u_brake",braking);
        shader.setUniformi("u_tex",0);
        shader.setUniformi("u_paint",0);
        shader.setUniformMatrix("u_model",identity);
        for (Geometry tile : world.visible) for (Geometry.Part part : tile.parts) {
            if (!camera.frustum.boundsInFrustum(part.bounds)) continue;
            if ((part.flags&1)!=0) gl.glDisable(GL20.GL_CULL_FACE);
            render(part,part.flags|16);
            if ((part.flags&1)!=0) gl.glEnable(GL20.GL_CULL_FACE);
        }
        if (showTraffic) for (TrafficSystem.Car actor:traffic.cars) {
            if (!actor.active) continue;
            VehicleState other=actor.state;
            if (!camera.frustum.sphereInFrustum(other.x,other.y,-other.z,6)) continue;
            int i=actor.model;
            if (models[i]==null) {
                models[i]=new Geometry("local/traffic_models/","car"+i+".bin");
                trafficMount[i]=bindWheels(actor.config,models[i]);
            }
            vehicle(other,actor.config,actor.command,models[i],trafficMount[i],actor.brake);
        }
        if (paint!=null) {
            shader.setUniformi("u_paint",paint.layered ? 2 : 1);
            shader.setUniform3fv("u_base",paint.base,0,3);
            shader.setUniform3fv("u_inner",paint.inner,0,3);
            shader.setUniform3fv("u_outer",paint.outer,0,3);
            shader.setUniformf("u_finish",paint.glossIn,paint.glossOut,paint.metallic,paint.highlight);
        }
        vehicle(s,vehicle,input,car,mounts,braking);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    private void vehicle(VehicleState s, VehicleConfig vehicle, DriveCommand input, Geometry car,
                         int[] mounts,float brake) {
        GL20 gl=Gdx.gl;
        shader.setUniformf("u_brake",brake);
        Coordinates.vector(position,s.x,s.y,s.z);
        Coordinates.rotation(rotation,s.qx,s.qy,s.qz,s.qw);
        carPose.set(position,rotation);
        for (Geometry.Part part : car.parts) {
            transform.set(carPose);
            if (part.mount!=0) {
                int i = mounts[part.mount];
                float h = vehicle.wheelY[i] - vehicle.suspensionDistance[i]*(1-vehicle.target[i])+s.jounce[i];
                transform.translate(part.pivot.x,h,part.pivot.z)
                        .rotate(Vector3.Y,-input.steerDegrees[i])
                        .rotateRad(Vector3.X,-s.spinRadians[i]);
            }
            if ((part.flags&2)!=0) {
                gl.glDepthMask(false);
                gl.glEnable(GL20.GL_BLEND);
                gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
            }
            shader.setUniformMatrix("u_model", transform);
            render(part,part.flags);
        }
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    private void render(Geometry.Part part,int mode) {
        shader.setUniformi("u_mode",mode);
        part.texture.bind(0);
        part.mesh.render(shader,GL20.GL_TRIANGLES);
    }

    @Override public void dispose() {
        shader.dispose();
        sky.dispose();
        car.dispose();
        for (Geometry geometry:models) if (geometry!=null) geometry.dispose();
        traffic.close();
        world.dispose();
    }
}
