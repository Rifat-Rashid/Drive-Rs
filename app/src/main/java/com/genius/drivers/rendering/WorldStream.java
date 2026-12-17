package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.traffic.TrafficSystem;
import java.util.*;
import java.util.concurrent.*;

/** Decode and cook away from the GL thread. Attach and release between complete simulation ticks. */
final class WorldStream implements Disposable {
    private static final String BASE="local/chunks/";
    private static final String STRUCTURES="local/structures/";
    private static final int SIDE=500;
    // Start streaming just ahead of the far plane to cover the chase camera and decoding time.
    static final float MARGIN=DriveRenderer.ENHANCED_FAR+35-SIDE;
    private int edgeX,edgeZ,nearCount;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(task->new Thread(task,"World data"));
    private final Map<String,Texture> textures=new HashMap<>();
    private final Map<Integer,Tile> catalog=new HashMap<>();
    private final List<Tile> desired=new ArrayList<>();
    private final List<Tile> active=new ArrayList<>();
    private Future<Data> request;
    private Tile pending;
    // The graphics window follows the player. Distant competitors still need the entire road.
    private final Set<Tile> corridor=new LinkedHashSet<>();
    private final ArrayDeque<Tile> waiting=new ArrayDeque<>();
    private final ArrayList<Integer> raceMeshes=new ArrayList<>();
    private VehiclePhysics physics;
    private float[] boundaries;
    private int boundaryHandle;
    final RoadObjects objects=new RoadObjects();
    private boolean raceRoads;
    private boolean sandEnabled;
    private final TrafficSystem traffic;
    final List<Geometry> visible=new ArrayList<>();
    private int current=Integer.MIN_VALUE;

    final List<VehiclePhysics.Cones> activeCones=new ArrayList<>();
    private final JsonValue coneSpec;
    Geometry cone;

    private final class Tile {
        VehiclePhysics.Cones cones;
        final JsonValue sites;
        final int x,z;
        final boolean road;
        final String stem;
        Geometry geometry, overlay;
        TerrainMaterial material;
        boolean structures, collidable, simulated;
        final RoadObjects.Mask mask;

        float[] pavement() {
            float[] data=Geometry.collision(stem+".col.drz");
            return mask==null?data:mask.pavement(data,raceRoads);
        }

        BitSet hidden() {
            return mask==null?null:raceRoads?mask.racingFaces:mask.faces;
        }
        Data data;
        int ground, pavement, scenery, obstacleHandle;
        float[] obstacles;

        Tile(int x,int z,boolean road) {
            this.x=x;
            this.z=z;
            this.road=road;
            stem=BASE+x+"_"+z;
            mask=objects.mask(x,z);
            sites=coneSpec==null ? null : coneSpec.require("groups").get(x+"_"+z);
        }

        float distance(float px,float pz) {
            float dx=Math.max(0, Math.abs(px-(x+.5f)*SIDE)-SIDE*.5f);
            float dz=Math.max(0, Math.abs(pz-(z+.5f)*SIDE)-SIDE*.5f);
            return dx*dx+dz*dz;
        }

        void attach(VehiclePhysics world) {
            if (world==null || corridor.contains(this)) return;
            ground=world.addRoad(data.terrain,9);
            if (data.road!=null) pavement=world.addRoad(data.road,15);
            if (data.solids!=null) scenery=world.addRoad(data.solids,0);
            if (obstacles!=null) obstacleHandle=world.addScenery(obstacles);
        }

        void simulate(boolean enabled) {
            if (simulated==enabled) return;
            simulated=enabled;
            if (enabled) {
                attach(physics);
                traffic.addRoad(data.terrain,9,x,z);
                if (data.road!=null) traffic.addRoad(data.road,15,x,z);
            } else {
                detach(physics);
                traffic.removeRoad(data.terrain);
                if (data.road!=null) traffic.removeRoad(data.road);
            }
        }

        void refreshProps() {
            if (!simulated || sites==null || physics==null) return;
            if (cones!=null) {
                if (!physics.supportsCones(sites)) removeProps();
                return;
            }
            cones=physics.addCones(coneSpec,sites.name,true);
            if (cones==null) return;
            if (cone==null) {
                String images="local/circuits/images/";
                cone=new Geometry(images,Geometry.prepare(images,
                        Geometry.read("local/circuits/city/cone.drs.drz",0x31535244),null),null);
            }
            activeCones.add(cones);
        }

        void removeProps() {
            if (cones!=null) {
                activeCones.remove(cones);
                cones.close();
                cones=null;
            }
        }

        void detach(VehiclePhysics world) {
            removeProps();
            if (world!=null) {
                if (ground>0) world.removeRoad(ground);
                if (pavement>0) world.removeRoad(pavement);
                if (scenery>0) world.removeRoad(scenery);
                if (obstacleHandle>0) world.removeRoad(obstacleHandle);
            }
            ground=pavement=scenery=obstacleHandle=0;
        }
    }

    // A tunnel may be much deeper than the terrain-only recovery margin.
    static float lowestSurface(float[] terrain,float[] roads) {
        float lowest=Float.POSITIVE_INFINITY;
        for (int i=1;i<terrain.length;i+=3) lowest=Math.min(lowest,terrain[i]);
        if (roads!=null) for (int i=1;i<roads.length;i+=3) lowest=Math.min(lowest,roads[i]);
        return lowest;
    }

    private static final class Data implements AutoCloseable {
        VehiclePhysics.Road road, terrain, solids;
        Geometry.Upload render, props;
        BeachMask sand;
        final float lowest;

        Data(Tile tile,Set<String> cached,boolean enhanced) {
            try {
                float[] grid=Geometry.collision(tile.stem+".ter.drz");
                float[] pavement=tile.road?tile.pavement():null;
                lowest=lowestSurface(grid,pavement);
                terrain=VehiclePhysics.cookRoad(grid);
                if (pavement!=null) road=VehiclePhysics.cookRoad(pavement);
                render=Geometry.prepare(BASE, Geometry.read(tile.stem+".drs.drz",0x31535244),cached,tile.material,tile.hidden());
                if (tile.material!=null) sand=tile.material.prepare(render,cached,enhanced);
                if (tile.structures) {
                    String path=STRUCTURES+tile.x+"_"+tile.z;
                    if (tile.collidable) solids=VehiclePhysics.cookRoad(Geometry.collision(path+".col.drz"));
                    props=Geometry.prepare(STRUCTURES, Geometry.read(path+".drs.drz",0x31535244),cached);
                }
            } catch (RuntimeException failure) {
                close();
                throw failure;
            }
        }

        @Override public void close() {
            if (terrain!=null) terrain.close();
            if (road!=null) road.close();
            if (render!=null) render.close();
            if (solids!=null) solids.close();
            if (props!=null) props.close();
            render=null;
        }
    }

    WorldStream(TrafficSystem traffic) {
        this.traffic=traffic;
        coneSpec=Gdx.files.internal(BASE+"cones.json").exists()
                ? new JsonReader().parse(Gdx.files.internal(BASE+"cones.json")) : null;
        for (JsonValue item : new JsonReader().parse(Gdx.files.internal(BASE+"index.json"))) {
            Tile t=new Tile(item.getInt(0),item.getInt(1),item.getInt(2)!=0);
            if (catalog.put(id(t.x,t.z),t)!=null) throw new IllegalArgumentException("Duplicate cell "+t.stem);
        }
        com.badlogic.gdx.files.FileHandle shapes=Gdx.files.internal("local/world34/shapes.bin");
        if (shapes.exists()) {
            SceneryShapes.read(shapes.readBytes(),(x,z,values)->{
                if (x==SceneryShapes.GLOBAL && z==SceneryShapes.GLOBAL) boundaries=values;
                else {
                    Tile t=catalog.get(id(x,z));
                    if (t==null) throw new IllegalArgumentException("Unknown scenery cell");
                    t.obstacles=values;
                }
            });
        }
        if (Gdx.files.internal(STRUCTURES+"index.json").exists()) {
            for (JsonValue row:new JsonReader().parse(Gdx.files.internal(STRUCTURES+"index.json"))) {
                Tile t=catalog.get(id(row.getInt(0),row.getInt(1)));
                t.structures=true;
                t.collidable=row.getInt(2)!=0;
            }
        }
        if (Gdx.files.internal(TerrainMaterial.BASE+"index.json").exists()) {
            for (JsonValue row:new JsonReader().parse(Gdx.files.internal(TerrainMaterial.BASE+"index.json"))) {
                TerrainMaterial material=new TerrainMaterial(row);
                for (int i=0;i<2;i++) for (int j=0;j<2;j++) {
                    Tile t=catalog.get(id(cell(material.x)+i,cell(material.z)+j));
                    if (t==null || t.material!=null) throw new IllegalArgumentException("Terrain index");
                    t.material=material;
                }
            }
        }
    }

    static int cell(float p) { return (int)Math.floor(p/SIDE); }
    static int id(int x,int z) { return (x<<16) | (z&65535); }

    static int edge(float p,int cell,boolean enhanced) {
        if (!enhanced) return 0;
        float within=p-cell*SIDE;
        return within<MARGIN ? -1 : within>SIDE-MARGIN ? 1 : 0;
    }

    static boolean near(int dx,int dz) {
        return Math.abs(dx)<=1 && Math.abs(dz)<=1;
    }

    static boolean horizon(int dx,int dz,int ex,int ez) {
        // The outer diagonal begins at sqrt(2)*SIDE, beyond the visible horizon.
        return (ex!=0 && dx==2*ex && Math.abs(dz)<=1)
                || (ez!=0 && dz==2*ez && Math.abs(dx)<=1);
    }

    boolean loaded(float x,float z) {
        int cx=cell(x), cz=cell(z);
        for (int i=0;i<active.size();i++) {
            Tile tile=active.get(i);
            if (tile.x==cx && tile.z==cz) return true;
        }
        return false;
    }

    // Only solid architecture, terrain and roads block precipitation.
    // A tunnel shell can have either winding, so test both directions.
    static boolean sheltered(VehiclePhysics scene,float x,float y,float z) {
        if (scene==null) return false;
        int mask=1 | (1<<9) | (1<<15);
        return Float.isFinite(scene.linecastDistance(x,y,z,x,y+384,z,mask))
                || Float.isFinite(scene.linecastDistance(x,y+384,z,x,y,z,mask));
    }

    boolean sheltered(float x,float y,float z) {
        return sheltered(physics,x,y,z);
    }

    boolean hasSandNear(float x,float z) {
        for (int i=0;i<active.size();i++) {
            Tile t=active.get(i);
            if (t.material!=null && t.material.hasSand() && t.distance(x,z)<=6*6) return true;
        }
        return false;
    }

    float sand(float x,float z) {
        int cx=cell(x),cz=cell(z);
        for (int i=0;i<active.size();i++) {
            Tile t=active.get(i);
            if (t.x==cx && t.z==cz) return t.material==null ? 0 : t.material.sand(x,z);
        }
        return 0;
    }

    void stageRace(JsonValue course,VehiclePhysics scene) {
        if (physics!=null || !corridor.isEmpty()) throw new IllegalStateException("Race requires a new scene");
        raceRoads(true);
        JsonValue prev=null;
        float margin=Math.max(50,course.getFloat("maxSplineDist")+20);
        for (JsonValue p:course.require("route")) {
            float x=p.getFloat(0), z=p.getFloat(2);
            float x0=prev==null ? x : prev.getFloat(0), z0=prev==null ? z : prev.getFloat(2);
            for (int i=cell(Math.min(x,x0)-margin);i<=cell(Math.max(x,x0)+margin);i++)
                for (int j=cell(Math.min(z,z0)-margin);j<=cell(Math.max(z,z0)+margin);j++) {
                    Tile tile=catalog.get(id(i,j));
                    if (tile!=null) corridor.add(tile);
                }
            prev=p;
        }
        if (corridor.isEmpty()) throw new IllegalArgumentException("Course outside world");
        waiting.addAll(corridor);
        bind(scene);
    }

    boolean hasPendingRaceTiles() { return !waiting.isEmpty(); }

    boolean loadRaceTile() {
        Tile t=waiting.poll();
        if (t!=null) {
            // A PhysX actor retains its mesh even if the render tile gets evicted.
            if (t.obstacles!=null) raceMeshes.add(physics.addScenery(t.obstacles));
            if (t.data!=null) {
                raceMeshes.add(physics.addRoad(t.data.terrain,9));
                if (t.data.road!=null) raceMeshes.add(physics.addRoad(t.data.road,15));
                if (t.data.solids!=null) raceMeshes.add(physics.addRoad(t.data.solids,0));
            } else {
                raceMeshes.add(physics.addRoad(Geometry.collision(t.stem+".ter.drz"),9));
                if (t.road) {
                    float[] pavement=t.pavement();
                    if (pavement!=null) raceMeshes.add(physics.addRoad(pavement,15));
                }
                if (t.collidable) raceMeshes.add(physics.addRoad(Geometry.collision(STRUCTURES+t.x+"_"+t.z+".col.drz"),0));
            }
        }
        return !hasPendingRaceTiles() && progress()>=1;
    }

    float raceProgress() { return (progress()+corridor.size()-waiting.size())/(1+corridor.size()); }

    private void clearRace() {
        for (int handle:raceMeshes) physics.removeRoad(handle);
        raceMeshes.clear();
        corridor.clear();
        waiting.clear();
    }

    void bind(VehiclePhysics scene) {
        if (physics==scene) return;
        if (physics!=null) {
            clearRace();
            releaseBoundary();
        }
        for (Tile t : active) t.detach(physics);
        physics=scene;
        if (scene!=null && boundaries!=null) boundaryHandle=scene.addScenery(boundaries);
        objects.bind(scene);
        if (scene==null) raceRoads(false);
        for (Tile t : active) if (t.simulated) t.attach(scene);
        for (Tile t : active) t.refreshProps();
    }

    private void upload(Tile tile,Data data) {
        if (tile.data!=null || !desired.contains(tile)) {
            data.close();
            return;
        }
        tile.data=data;
        if (tile.material!=null) {
            tile.material.load(textures,data.render,data.sand,sandEnabled);
            data.sand=null;
        }
        if (data.props!=null) {
            tile.overlay=new Geometry(STRUCTURES,data.props,textures);
            visible.add(tile.overlay);
            data.props=null;
        }
        tile.geometry=new Geometry(BASE,data.render,textures);
        data.render=null;
        tile.simulate(desired.indexOf(tile)<nearCount);
        active.add(tile);
        for (Tile t : active) if (t.cones==null) t.refreshProps();
        visible.add(tile.geometry);
        Gdx.app.debug("World","Loaded "+tile.x+","+tile.z);
    }

    private Data finish() {
        try { return request.get(); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        catch (ExecutionException e) { throw new IllegalStateException("Loading "+pending.stem,e.getCause()); }
        finally { request=null; }
    }

    private void evict(int index) {
        Tile t=active.remove(index);
        visible.remove(t.geometry);
        if (t.overlay!=null) {
            visible.remove(t.overlay);
            t.overlay.dispose();
            t.overlay=null;
        }
        t.geometry.dispose();
        t.geometry=null;
        t.data.close();
        t.data=null;
        if (t.material!=null && t.material.hasSand()) {
            for (Tile other:active) if (other.material==t.material) return;
            t.material.releaseMask();
        }
    }

    void raceRoads(boolean enabled) {
        if (raceRoads==enabled) return;
        // A pending decode owns the old choice of triangle ranges until it returns.
        if (request!=null) finish().close();
        for (int i=active.size()-1;i>=0;i--) {
            Tile tile=active.get(i);
            if (tile.mask==null || !tile.mask.switches) continue;
            tile.simulate(false);
            evict(i);
        }
        raceRoads=enabled;
        current=Integer.MIN_VALUE;
    }

    private void select(int x,int z,float px,float pz) {
        current=id(x,z);
        desired.clear();
        for (int i=x-1;i<=x+1;i++) for (int j=z-1;j<=z+1;j++) {
            Tile t=catalog.get(id(i,j));
            if (t!=null) desired.add(t);
        }
        Comparator<Tile> order=Comparator.comparingDouble(t->t.distance(px,pz));
        desired.sort(order);
        nearCount=desired.size();
        // Append render-only rows after the original 3x3 core. Never delay the spawn for them.
        if (edgeX!=0 || edgeZ!=0) {
            for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++) {
                if (!horizon(i,j,edgeX,edgeZ)) continue;
                Tile t=catalog.get(id(x+i,z+j));
                if (t!=null) desired.add(t);
            }
            desired.subList(nearCount,desired.size()).sort(order);
        }
        for (int i=active.size()-1;i>=0;i--) {
            Tile t=active.get(i);
            t.simulate(near(t.x-x,t.z-z));
            if (desired.contains(t)) continue;
            evict(i);
        }
        for (Tile t : active) t.refreshProps();
        Set<Texture> used=new HashSet<>();
        for (Geometry geo:visible) for (Geometry.Part p:geo.parts) {
            used.add(p.texture);
            if (p.terrain!=null) p.terrain.retain(used);
        }
        Iterator<Map.Entry<String,Texture>> it=textures.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String,Texture> e=it.next();
            if (!e.getKey().isEmpty() && !used.contains(e.getValue())) {
                e.getValue().dispose();
                it.remove();
            }
        }
        Gdx.app.log("World","Cell "+x+","+z+" retained="+active.size()+" target="+desired.size());
    }

    float progress() {
        if (nearCount==0) return 0;
        int loaded=0;
        for (int i=0;i<nearCount;i++) if (desired.get(i).data!=null) loaded++;
        return (float)loaded/nearCount;
    }

    boolean belowMap(float y) {
        Tile tile=catalog.get(current);
        return tile!=null && tile.data!=null && y<tile.data.lowest-65;
    }

    boolean update(float px,float pz,boolean enhanced) {
        if (sandEnabled && !enhanced)
            for (Tile t:active) if (t.material!=null) t.material.releaseMask();
        sandEnabled=enhanced;
        int x=cell(px),z=cell(pz);
        int ex=edge(px,x,enhanced),ez=edge(pz,z,enhanced);
        if (id(x,z)!=current || edgeX!=ex || edgeZ!=ez) {
            edgeX=ex;
            edgeZ=ez;
            select(x,z,px,pz);
        }
        Tile here=catalog.get(current);
        if (here==null) return false;
        if (request!=null && (pending==here || request.isDone())) upload(pending,finish());
        if (here.data==null) upload(here,new Data(here,null,enhanced));
        if (request==null) {
            for (Tile t:desired) if (t.data==null) {
                pending=t;
                Set<String> cached=new HashSet<>(textures.keySet());
                request=worker.submit(()->new Data(t,cached,enhanced));
                break;
            }
        }
        return true;
    }

    private void releaseBoundary() {
        if (boundaryHandle!=0) physics.removeRoad(boundaryHandle);
        boundaryHandle=0;
    }

    @Override public void dispose() {
        clearRace();
        releaseBoundary();
        objects.dispose();
        worker.shutdown();
        if (request!=null) finish().close();
        for (Tile tile:active) {
            tile.simulate(false);
            tile.geometry.dispose();
            if (tile.overlay!=null) tile.overlay.dispose();
            tile.data.close();
        }
        if (cone!=null) cone.dispose();
        Geometry.releaseTextures(textures);
        active.clear();
        visible.clear();
    }
}
