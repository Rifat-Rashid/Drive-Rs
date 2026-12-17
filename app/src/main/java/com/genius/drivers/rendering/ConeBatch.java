package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehiclePhysics;

/** Main and rear views share the cone mesh and surface lighting. Only the visible
 * transforms change. Depth and probe passes retain their own culling and shaders. */
final class ConeBatch {
    // Matches u_cones in surface.vert. 128 vec4s leave space for lighting and wind.
    static final int CAPACITY=32;
    private static final int INSTANCED=1<<30;
    private final Vector3 position=new Vector3();
    private final Quaternion rotation=new Quaternion();
    private final Matrix4 model=new Matrix4();
    final float[] transforms=new float[16*CAPACITY];
    int count;

    void draw(Camera camera,ShaderProgram shader,CircuitScene circuit,WorldStream world) {
        if (circuit!=null && circuit.cones!=null) {
            append(camera,shader,circuit.cone,circuit.cones.poses);
            flush(shader,circuit.cone);
        }
        if (world!=null && !world.activeCones.isEmpty()) {
            for (int i=0;i<world.activeCones.size();i++)
                append(camera,shader,world.cone,world.activeCones.get(i).poses);
            flush(shader,world.cone);
        }
    }

    private void append(Camera camera,ShaderProgram shader,Geometry geometry,float[] poses) {
        for (int start=0;start<poses.length;) {
            start=collect(camera,poses,start);
            if (count==CAPACITY) flush(shader,geometry);
        }
    }

    // Return the first unexamined pose. A partial batch can span several physics groups.
    int collect(Camera camera,float[] poses,int start) {
        int i=start;
        for (;i<poses.length && count<CAPACITY;i+=VehiclePhysics.Props.STRIDE) {
            Coordinates.vector(position,poses[i],poses[i+1],poses[i+2]);
            float scale=poses[i+7];
            if (!camera.frustum.sphereInFrustum(position,2*scale)) continue;
            Coordinates.rotation(rotation,poses[i+3],poses[i+4],poses[i+5],poses[i+6]);
            model.set(position,rotation).scale(scale,scale,scale);
            System.arraycopy(model.val,0,transforms,16*count++,16);
        }
        return i;
    }

    private void flush(ShaderProgram shader,Geometry geometry) {
        if (count==0) return;
        shader.setUniformMatrix4fv("u_cones[0]",transforms,0,16*count);
        for (int i=0;i<geometry.parts.size();i++) {
            Geometry.Part part=geometry.parts.get(i);
            shader.setUniformi("u_mode",part.flags|16|INSTANCED);
            part.texture.bind(0);
            part.mesh.bind(shader);
            Gdx.gl30.glDrawElementsInstanced(GL20.GL_TRIANGLES,part.mesh.getNumIndices(),
                    GL20.GL_UNSIGNED_SHORT,0,count);
            part.mesh.unbind(shader);
        }
        count=0;
    }
}
