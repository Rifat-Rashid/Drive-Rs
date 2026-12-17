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
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),task->new Thread(task,"World data"));
    private final Map<String,Texture> textures=new HashMap<>();
    private final Map<Integer,Tile> catalog=new HashMap<>();
    private final List<Tile> desired=new ArrayList<>();
    private final List<Tile> active=new ArrayList<>();
    // One render decode, plus at most one collision-only race cell. The same
    // worker owns both. Speculation only borrows the otherwise idle render slot.
    private CellDecode<Data> request, raceRequest;
    private Tile pending;
    private final List<Tile> projected=new ArrayList<>(15);
    private final WorldAhead ahead=new WorldAhead();
    private boolean pruneAfterUpload;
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

        float[] pavement(boolean racing) {
            float[] data=Geometry.collision(stem+".col.drz");
            return mask==null?data:mask.pavement(data,racing);
        }

        BitSet hidden(boolean racing) {
            return mask==null?null:racing?mask.racingFaces:mask.faces;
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
        MeadowField meadow;
        final float lowest;

        // Only immutable asset metadata and the submitted mask choice cross
        // threads. Active tiles, GL resources and scene handles stay on the caller.
        Data(Tile tile,boolean racing) {
            try {
                float[] grid=Geometry.collision(tile.stem+".ter.drz");
                float[] pavement=tile.road?tile.pavement(racing):null;
                lowest=lowestSurface(grid,pavement);
                terrain=VehiclePhysics.cookRoad(grid);
                if (pavement!=null) road=VehiclePhysics.cookRoad(pavement);
                if (tile.collidable)
                    solids=VehiclePhysics.cookRoad(Geometry.collision(STRUCTURES+tile.x+"_"+tile.z+".col.drz"));
            } catch (RuntimeException failure) {
                close();
                throw failure;
            }
        }

        Data(Tile tile,Set<String> cached,boolean enhanced,boolean racing) {
            this(tile,racing);
            try {
                render=Geometry.prepare(BASE, Geometry.read(tile.stem+".drs.drz",0x31535244),cached,tile.material,tile.hidden(racing));
                if (tile.material!=null) {
                    sand=tile.material.prepare(render,cached,enhanced);
                    // Mode changes can reuse an uploaded tile. Capture drawing
                    // triangles here, before the upload releases its vertex data.
                    for (Geometry.Part part:render.parts) if (part.terrain==tile.material) {
                        String file=MeadowField.BASE+tile.x+"_"+tile.z+".drz";
                        if (MeadowField.available() && Gdx.files.internal(file).exists())
                            meadow=new MeadowField(tile.x,tile.z,part.vertices,part.indices,
                                    Gdx.files.internal(file).readBytes());
                        else for (int i=0;i<part.vertices.length;i+=9)
                            GroundCover.verge(part.vertices,i,true);
                    }
                }
                if (tile.structures) {
                    String path=STRUCTURES+tile.x+"_"+tile.z;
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

    MeadowField meadow(float x,float z) {
        int cx=cell(x), cz=cell(z);
        for (int i=0;i<active.size();i++) {
            Tile tile=active.get(i);
            if (tile.x==cx && tile.z==cz) return tile.data.meadow;
        }
        return null;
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
        Tile t=waiting.peek();
        if (t!=null) {
            if (t.data==null && raceRequest==null) {
                // The spawn window already has a decode scheduled. Share its
                // cooked mesh instead of reading and cooking that cell twice.
                if (desired.contains(t)) return false;
                boolean racing=raceRoads;
                raceRequest=new CellDecode<>(worker,()->new Data(t,racing));
            }
            // Headless callers have no render loop to advance while waiting.
            if (raceRequest!=null && current!=Integer.MIN_VALUE && !raceRequest.isDone()) return false;
            Data data=raceRequest==null ? t.data : raceRequest.join();
            boolean temporary=raceRequest!=null;
            raceRequest=null;
            waiting.remove();
            // A PhysX actor retains its mesh even if the render tile gets evicted.
            try {
                if (t.obstacles!=null) raceMeshes.add(physics.addScenery(t.obstacles));
                raceMeshes.add(physics.addRoad(data.terrain,9));
                if (data.road!=null) raceMeshes.add(physics.addRoad(data.road,15));
                if (data.solids!=null) raceMeshes.add(physics.addRoad(data.solids,0));
            } finally { if (temporary) data.close(); }
        }
        return !hasPendingRaceTiles() && progress()>=1;
    }

    float raceProgress() { return (progress()+corridor.size()-waiting.size())/(1+corridor.size()); }

    private void clearRace() {
        discardRaceRequest();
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

    private void discardRaceRequest() {
        if (raceRequest!=null) raceRequest.discard(worker,Data::close);
        raceRequest=null;
    }

    private void discardRequest() {
        // Cancel would discard native resources returned by a running decode.
        // Transfer ownership to its completion instead, without waiting on GL.
        if (request!=null) request.discard(worker,Data::close);
        request=null;
        pending=null;
    }

    private void decode(Tile tile,boolean enhanced) {
        pending=tile;
        boolean racing=raceRoads;
        Set<String> cached=new HashSet<>(textures.keySet());
        request=new CellDecode<>(worker,()->new Data(tile,cached,enhanced,racing));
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
        if (pending!=null && pending.mask!=null && pending.mask.switches) discardRequest();
        discardRaceRequest();
        for (int i=active.size()-1;i>=0;i--) {
            Tile tile=active.get(i);
            if (tile.mask==null || !tile.mask.switches) continue;
            tile.simulate(false);
            evict(i);
        }
        raceRoads=enabled;
        current=Integer.MIN_VALUE;
    }

    private int gather(List<Tile> tiles,int x,int z,float px,float pz,int ex,int ez) {
        tiles.clear();
        for (int i=x-1;i<=x+1;i++) for (int j=z-1;j<=z+1;j++) {
            Tile t=catalog.get(id(i,j));
            if (t!=null) tiles.add(t);
        }
        Comparator<Tile> order=Comparator.comparingDouble(t->t.distance(px,pz));
        tiles.sort(order);
        int core=tiles.size();
        // Append render-only rows after the original 3x3 core. Never delay the spawn for them.
        if (ex!=0 || ez!=0) {
            for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++) {
                if (!horizon(i,j,ex,ez)) continue;
                Tile t=catalog.get(id(x+i,z+j));
                if (t!=null) tiles.add(t);
            }
            tiles.subList(core,tiles.size()).sort(order);
        }
        return core;
    }

    private void select(int x,int z,float px,float pz) {
        current=id(x,z);
        nearCount=gather(desired,x,z,px,pz,edgeX,edgeZ);
        for (int i=active.size()-1;i>=0;i--) {
            Tile t=active.get(i);
            t.simulate(near(t.x-x,t.z-z));
            if (desired.contains(t)) continue;
            evict(i);
        }
        for (Tile t : active) t.refreshProps();
        // Keep textures skipped by the arriving decoder alive through upload.
        pruneAfterUpload=pending!=null && desired.contains(pending);
        if (!pruneAfterUpload) pruneTextures();
        Gdx.app.log("World","Cell "+x+","+z+" retained="+active.size()+" target="+desired.size());
    }

    private void pruneTextures() {
        pruneAfterUpload=false;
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
        // Ground projection and resets require the current tile before return.
        // Never block for a different cell, or upload two tiles on a teleport.
        if (here.data==null && pending!=here) {
            upload(here,new Data(here,null,enhanced,raceRoads));
        } else if (pending!=null && desired.contains(pending) && (pending==here || request.isDone())) {
            upload(pending,request.join());
            request=null;
            pending=null;
            if (pruneAfterUpload) pruneTextures();
        }
        boolean moved=ahead.advance(px,pz);
        if (pending!=null && desired.contains(pending)) return true;
        for (int i=0;i<desired.size();i++) {
            Tile t=desired.get(i);
            if (t.data==null) {
                discardRequest();
                decode(t,enhanced);
                return true;
            }
        }
        if (moved && waiting.isEmpty()) {
            int ax=cell(ahead.x), az=cell(ahead.z);
            int axEdge=edge(ahead.x,ax,enhanced), azEdge=edge(ahead.z,az,enhanced);
            Tile next=null;
            if (ax!=x || az!=z || axEdge!=ex || azEdge!=ez) {
                gather(projected,ax,az,ahead.x,ahead.z,axEdge,azEdge);
                for (Tile t:projected) if (t.data==null) { next=t; break; }
            }
            if (next!=pending) {
                discardRequest();
                if (next!=null) decode(next,enhanced);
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
        discardRequest();
        worker.shutdown();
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
