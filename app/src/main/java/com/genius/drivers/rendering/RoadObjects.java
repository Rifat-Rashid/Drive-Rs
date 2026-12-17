package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/** Replace baked rails with independent actors and switch race-only road obstructions by cell. */
final class RoadObjects implements Disposable {
    static final class Mask {
        final BitSet faces,collision,racingFaces,racingCollision;
        final boolean switches;

        Mask(ByteBuffer input) {
            faces=read(input);
            racingFaces=read(input);
            collision=read(input);
            racingCollision=read(input);
            switches=!racingFaces.isEmpty() || !racingCollision.isEmpty();
            racingFaces.or(faces);
            racingCollision.or(collision);
        }

        private static BitSet read(ByteBuffer input) {
            int n=input.getInt();
            if (n<0 || n>input.remaining()/4) throw new IllegalArgumentException("Road filter size");
            BitSet result=new BitSet();
            int prev=-1;
            for (int i=0;i<n;i++) {
                int face=input.getInt();
                if (face<=prev || face>2000000) throw new IllegalArgumentException("Road face");
                result.set(face);
                prev=face;
            }
            return result;
        }

        float[] pavement(float[] data,boolean racing) {
            BitSet skip=racing?racingCollision:collision;
            if (skip.isEmpty()) return data;
            int end=data.length/9;
            if (skip.length()>end) throw new IllegalArgumentException("Road collision range");
            if (skip.cardinality()==end) return null;
            float[] result=new float[data.length-9*skip.cardinality()];
            int dst=0;
            for (int face=skip.nextClearBit(0);face<end;face=skip.nextClearBit(face+1)) {
                System.arraycopy(data,face*9,result,dst,9);
                dst+=9;
            }
            return result;
        }
    }

    private static final String DIR="local/road27/";
    private final Map<Integer,Mask> cells=new HashMap<>();
    private final Quaternion rotation=new Quaternion();
    private final Vector3 axis=new Vector3();
    private JsonValue models;
    private CourseProps[] meshes;
    private float[] boxes,changes;
    private float[][] poses;
    private int[] offsets;
    private VehiclePhysics scene;
    private boolean reset;

    private static ByteBuffer data(String name) {
        return ByteBuffer.wrap(Gdx.files.internal(DIR+name+".bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN);
    }

    RoadObjects() {
        if (!Gdx.files.internal(DIR+"masks.bin").exists()) return;
        ByteBuffer input=data("masks");
        if (input.getInt()!=1) throw new IllegalArgumentException("Road filter version");
        int count=input.getInt();
        for (int k=0;k<count;k++) {
            int key=WorldStream.id(input.getInt(),input.getInt());
            if (cells.put(key,new Mask(input))!=null) throw new IllegalArgumentException("Repeated road cell");
        }
        if (input.hasRemaining()) throw new IllegalArgumentException("Unexpected road filters");
        JsonValue json=new JsonReader().parse(Gdx.files.internal(DIR+"rails.json"));
        if (json.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Road object version");
        models=json.require("groups");
        poses=new float[models.size][];
        offsets=new int[models.size];
        int index=0,total=0;
        for (JsonValue model:models) {
            offsets[index]=total;
            poses[index++]=new float[model.getInt("count")*9];
            total+=model.getInt("count");
        }
        boxes=new float[total*14];
        ByteBuffer rows=data("rails");
        if (rows.remaining()!=boxes.length*4) throw new IllegalArgumentException("Road object count");
        rows.asFloatBuffer().get(boxes);
        changes=new float[total*9];
    }

    Mask mask(int x,int z) { return cells.get(WorldStream.id(x,z)); }

    void bind(VehiclePhysics physics) {
        if (scene==physics || boxes==null) return;
        if (physics!=null) physics.addFences(boxes);
        scene=physics;
        reset=true;
    }

    private void place(int slot,float[] p,int at,boolean live) {
        int group=offsets.length-1;
        while (slot<offsets[group]) group--;
        int base=9*(slot-offsets[group]);
        float[] basis=poses[group];
        if (!live && basis[base]==Float.POSITIVE_INFINITY) return;
        meshes[group].moved(slot-offsets[group]);
        if (!live) { basis[base]=Float.POSITIVE_INFINITY; return; }
        System.arraycopy(p,at,basis,base,3);
        rotation.set(p[at+3],p[at+4],p[at+5],p[at+6]);
        axis.set(0,0,1).mul(rotation);
        basis[base+3]=axis.x; basis[base+4]=axis.y; basis[base+5]=axis.z;
        axis.set(0,1,0).mul(rotation);
        basis[base+6]=axis.x; basis[base+7]=axis.y; basis[base+8]=axis.z;
    }

    boolean update() {
        if (scene==null) return false;
        boolean changed=reset;
        if (meshes==null) {
            meshes=new CourseProps[models.size];
            int i=0;
            for (JsonValue model:models) {
                meshes[i]=new CourseProps(null,model,poses[i]);
                i++;
            }
        }
        if (reset) {
            for (int i=0;i<boxes.length/14;i++) place(i,boxes,i*14,true);
            reset=false;
        }
        int count=scene.readFences(changes);
        for (int i=0;i<count*9;i+=9) place((int)changes[i],changes,i+1,changes[i+8]!=0);
        return changed || count!=0;
    }

    void cast(Camera camera) {
        if (scene!=null) for (CourseProps mesh:meshes) mesh.cast(camera);
    }

    void draw(Camera camera,float brightness,DriveLighting lighting) {
        if (scene==null) return;
        // Active lamps already synchronized the rail poses before casting.
        if (lighting==null || !lighting.headlights.active()) update();
        for (CourseProps mesh:meshes) mesh.draw(camera,brightness,lighting);
    }

    @Override public void dispose() {
        if (meshes!=null) for (CourseProps mesh:meshes) mesh.dispose();
        meshes=null;
    }
}
