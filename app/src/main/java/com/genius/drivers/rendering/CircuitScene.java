package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.vehicles.PaintShop;

import java.util.*;

/** Every opponent needs pavement, including those outside the player's camera. */
final class CircuitScene implements Disposable {
    private static final String TEXTURES="local/circuits/images/";
    final List<Geometry> visible=new ArrayList<>();
    final Map<String,Car> models=new HashMap<>();
    private final Map<String,Texture> images=new HashMap<>();
    private final List<VehiclePhysics.Road> colliders=new ArrayList<>();
    private final List<Integer> handles=new ArrayList<>();
    private final JsonValue catalog;
    private final VehiclePhysics world;
    private final String root;
    private JsonValue next;
    private float lowest=Float.POSITIVE_INFINITY;

    static final class Car {
        final Geometry mesh;
        final int[] mounts;
        final PaintShop.Material paint;
        Car(RaceField.Actor actor,Map<String,Texture> images) {
            JsonValue v=actor.vehicle;
            String base="local/"+v.getString("meshFolder")+"/";
            Geometry.Upload upload=Geometry.prepare(base,Geometry.read(base+v.getString("mesh"),0x31535244),null);
            mesh=new Geometry(base,upload,images);
            mounts=DriveRenderer.bindWheels(actor.config,mesh);
            paint=v.has("paint") && !v.get("paint").isNull()?PaintShop.factory(v.get("paint")):null;
        }
    }

    CircuitScene(String root,VehiclePhysics world) {
        this.root=root;
        this.world=world;
        catalog=new JsonReader().parse(Gdx.files.internal(root+"index.json"));
        next=catalog.child;
    }

    private void attach(String filename,int layer) {
        float[] positions=Geometry.collision(filename);
        if (layer==9 || layer==15)
            for (int i=1;i<positions.length;i+=3) lowest=Math.min(lowest,positions[i]);
        VehiclePhysics.Road surface=VehiclePhysics.cookRoad(positions);
        colliders.add(surface);
        handles.add(world.addRoad(surface,layer));
    }

    /** Upload one cell between frames and retain a single GPU copy of each image. */
    boolean load() {
        if (next==null) return true;
        String cell=root+next.getInt(0)+"_"+next.getInt(1);
        if (next.size<5 || next.getInt(4)!=0) {
            String terrain=cell+".ter.drz";
            if (!Gdx.files.internal(terrain).exists())
                terrain="local/circuits/shared/"+terrain.substring(root.length());
            attach(terrain,9);
        }
        if (next.getInt(2)!=0) attach(cell+".col.drz",15);
        int mask=next.getInt(3);
        while (mask!=0) {
            int layer=Integer.numberOfTrailingZeros(mask);
            attach(cell+".l"+layer+".drz",layer);
            mask&=mask-1;
        }
        Geometry.Upload mesh=Geometry.prepare(TEXTURES,Geometry.read(cell+".drs.drz",0x31535244),null);
        visible.add(new Geometry(TEXTURES,mesh,images));
        next=next.next;
        return next==null;
    }

    boolean belowMap(float y) { return y<lowest-65; }

    boolean preload(RaceField field) {
        for (RaceField.Actor actor:field.actors) {
            String key=actor.vehicle.getString("id");
            if (!models.containsKey(key)) {
                models.put(key,new Car(actor,images));
                return false;
            }
        }
        return true;
    }

    @Override public void dispose() {
        for (int handle:handles) world.removeRoad(handle);
        for (VehiclePhysics.Road road:colliders) road.close();
        for (Geometry mesh:visible) mesh.dispose();
        for (Car model:models.values()) model.mesh.dispose();
        Geometry.releaseTextures(images);
    }
}
