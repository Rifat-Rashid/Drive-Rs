package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Cubemap;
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

    private final Map<String,Texture> images=new HashMap<>();
    private final List<VehiclePhysics.Road> colliders=new ArrayList<>();
    private final List<Integer> handles=new ArrayList<>();
    private static final String CITY="local/circuits/city/";
    final CityLight daylight;
    final Cubemap reflection;
    VehiclePhysics.Cones cones;
    Geometry cone;
    private final VehiclePhysics world;
    private String root;
    private final String eventName;
    private JsonValue next,layout;
    private int total,loaded;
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

    CircuitScene(String track,String eventName,VehiclePhysics world) {
        this.world=world;
        this.eventName=eventName;
        daylight=eventName==null ? null : new CityLight(new JsonReader().parse(Gdx.files.internal(CITY+"light.json")));
        reflection=eventName==null ? null : ReflectionMap.open(CITY+"light.cube");
        root=eventName==null ? track : CITY+"common/";
        next=index(root);
        if (eventName!=null) layout=index(CITY+eventName+"/");
    }

    private JsonValue index(String path) {
        JsonValue cells=new JsonReader().parse(Gdx.files.internal(path+"index.json"));
        if (cells.size==0) throw new IllegalArgumentException("Empty course");
        total+=cells.size;
        return cells.child;
    }

    float progress() { return (float)loaded/total; }

    void resetProps() {
        if (eventName==null) return;
        if (cones!=null) cones.close();
        cones=world.addCones(new JsonReader().parse(Gdx.files.internal(CITY+"cones.json")),eventName);
        if (cones!=null && cone==null) {
            Geometry.Upload upload=Geometry.prepare(TEXTURES,Geometry.read(CITY+"cone.drs.drz",0x31535244),null);
            cone=new Geometry(TEXTURES,upload,images);
        }
    }

    private void attach(String filename,int layer) {
        float[] positions=Geometry.collision(filename);
        if (eventName!=null || layer==9 || layer==15)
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
            if (eventName==null && !Gdx.files.internal(terrain).exists())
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
        if (next.size<6 || next.getInt(5)!=0) {
            Geometry.Upload mesh=Geometry.prepare(TEXTURES,Geometry.read(cell+".drs.drz",0x31535244),null);
            visible.add(new Geometry(TEXTURES,mesh,images));
        }
        loaded++;
        next=next.next;
        if (next==null && layout!=null) {
            root=CITY+eventName+"/";
            next=layout;
            layout=null;
        } else if (next==null) resetProps();
        return next==null;
    }

    boolean belowMap(float y) { return y<lowest-65; }

    static final class Competitors {
        final Map<String,Car> models=new HashMap<>();
        private final Map<String,Texture> images=new HashMap<>();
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
        void clear() {
            for (Car model:models.values()) model.mesh.dispose();
            models.clear();
            Geometry.releaseTextures(images);
            images.clear();
        }
    }

    @Override public void dispose() {
        if (cones!=null) cones.close();
        if (cone!=null) cone.dispose();
        if (reflection!=null) reflection.dispose();
        for (int handle:handles) world.removeRoad(handle);
        for (VehiclePhysics.Road road:colliders) road.close();
        for (Geometry mesh:visible) mesh.dispose();
        Geometry.releaseTextures(images);
    }
}
