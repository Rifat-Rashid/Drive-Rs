package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.vehicles.UpgradeShop;
import com.genius.drivers.vehicles.UpgradeShop.Part;

/** Replacement meshes belong to the player's vehicle, including six-wheel vehicles. */
final class Accessories implements Disposable {
    private static final String ROOT="local/wheels/";
    private final Matrix4 wheel=new Matrix4(), volume=new Matrix4();
    private final Quaternion inverse=new Quaternion();
    private Part rims, glow;
    private Geometry left, right;
    private float[][] anchors;
    private float[] color, size;
    private float center;

    void select(UpgradeShop shop,boolean preview) {
        Part wheels=shop==null?null:shop.style(UpgradeShop.WHEELS,preview);
        if (rims!=wheels) {
            clearWheels();
            rims=wheels;
            if (rims!=null) {
                JsonValue positions=rims.mount.require("positions");
                anchors=new float[positions.size][];
                for (int i=0;i<anchors.length;i++) anchors[i]=positions.get(i).asFloatArray();
                left=new Geometry(ROOT,rims.style.getString("mesh"));
                if (rims.style.has("meshRight")) right=new Geometry(ROOT,rims.style.getString("meshRight"));
            }
        }
        Part light=shop==null?null:shop.style(UpgradeShop.UNDERGLOW,preview);
        if (light!=glow) {
            glow=light;
            if (glow!=null) {
                color=glow.style.require("rgba").asFloatArray();
                size=glow.mount.require("scale").asFloatArray();
                center=glow.mount.getFloat("y");
                for (float v:size) if (!(v>0 && Float.isFinite(v))) throw new IllegalArgumentException("Glow volume");
            }
        }
    }

    void bind(ShaderProgram shader,Quaternion orientation) {
        shader.setUniformi("u_neon",glow==null?0:1);
        if (glow==null) return;
        // Shader receives the world-space offset from the vehicle origin.
        volume.setToScaling(1/size[0],1/size[1],1/size[2]).translate(0,-center,0)
                .rotate(inverse.set(orientation).conjugate());
        shader.setUniformMatrix("u_projector",volume);
        JsonValue spec=glow.shader;
        shader.setUniformf("u_neonShape",spec.getFloat("_RoundedCubeBias"),spec.getFloat("_RoundedCubePower"),
                spec.getFloat("_CubeToSphereBlend"),spec.getFloat("_Power"));
        shader.setUniformf("u_neonColor",color[0],color[1],color[2],spec.getFloat("_Intensity"));
    }

    boolean replacesWheels() { return rims!=null; }

    void drawWheels(ShaderProgram shader,Matrix4 car,VehicleConfig config,VehicleState s,
                    DriveCommand input,boolean showroom,ShadowBatch depth) {
        if (rims==null) return;
        if (anchors.length!=config.count) throw new IllegalArgumentException("Wheel mount count");
        for (int i=0;i<config.count;i++) {
            float[] anchor=anchors[i];
            boolean mirror=anchor[0]>0;
            Geometry model=mirror && right!=null?right:left;
            wheel.set(car);
            if (showroom) {
                wheel.translate(anchor[0],anchor[1],-anchor[2]);
            } else {
                float h=config.wheelY[i]-config.suspensionDistance[i]*(1-config.target[i])+s.jounce[i];
                wheel.translate(config.wheelX[i],h,-config.wheelZ[i])
                        .rotate(Vector3.Y,-input.steerDegrees[i])
                        .rotateRad(Vector3.X,-s.spinRadians[i]);
            }
            if (mirror && right==null) wheel.rotate(Vector3.Y,180);
            if (depth!=null) {
                for (Geometry.Part part:model.parts) depth.add(part,wheel);
                continue;
            }
            shader.setUniformMatrix("u_model",wheel);
            for (Geometry.Part part:model.parts) {
                shader.setUniformi("u_mode",part.flags|(showroom?1024:0));
                part.texture.bind(0);
                part.mesh.render(shader,GL20.GL_TRIANGLES);
            }
        }
    }

    private void clearWheels() {
        if (left!=null) left.dispose();
        if (right!=null) right.dispose();
        left=right=null;
        rims=null;
        anchors=null;
    }

    @Override public void dispose() { clearWheels(); }
}
