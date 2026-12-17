package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.FrameBufferCubemap;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.vehicles.PaintShop.Material;
import java.util.List;

/** Enhanced outdoor passes. All positions here have already been converted to render coordinates. */
final class DriveLighting implements Disposable {
    private static final Cubemap.CubemapSide[] SIDES = Cubemap.CubemapSide.values();
    private static final int PROBE_UNIT=9, STATIC_UNIT=10, CUBE_UNIT=12, CONTACT_UNIT=15;
    static final int MOVING_UNIT=11;
    private static final float CONTACT_WIDTH=18, CONTACT_HEIGHT=12;
    private final ShaderProgram sun=program("sun"), probe=program("probe"), rain=Headlamps.program("rain");
    private final ShaderProgram depth=ShadowBatch.program();
    private final ShadowBatch shadows=new ShadowBatch(), player=new ShadowBatch(), undersides=new ShadowBatch();
    private final ShadowBatch oncoming=new ShadowBatch();
    final Headlamps headlights=new Headlamps();
    private ShaderProgram railLight;
    private boolean actorsChanged, lampDirty=true;
    private CourseProps previousBarriers;
    private RoadObjects previousRails;
    private final Matrix4 actorProjection=new Matrix4(), focused=new Matrix4();
    private final BoundingBox contactBounds=new BoundingBox();
    private final WeatherCycle weather;
    private final WeatherCycle sample=new WeatherCycle();
    private final ShadowTimeline nearTrees=new ShadowTimeline(12), farTrees=new ShadowTimeline(4);
    final SunShafts shafts=new SunShafts();
    final StreetLights streets=new StreetLights();
    final CoastalWater ocean;
    final WorldRange range=new WorldRange();
    // One sampler for both cascades. The surface shader already uses all sixteen ES3 units.
    static final int CASCADE_SIZE=1024;
    static final float NEAR_SPAN=56, FAR_SPAN=224;
    static final float CUBE_FAR=128;
    // Both tiles share a light axis and depth range. Only the projected XY spans differ.
    static final int VEHICLE_TILE=768;
    static final float TRAFFIC_WIDTH=62, TRAFFIC_HEIGHT=28, PLAYER_SPAN=8;
    static final float FOCUS_X=TRAFFIC_WIDTH/PLAYER_SPAN, FOCUS_Y=TRAFFIC_HEIGHT/PLAYER_SPAN;
    // Columns are near/far. Rows alternate independently as wind and sunlight advance.
    private final Depth landscape=new Depth(2*CASCADE_SIZE,2*CASCADE_SIZE),
            cars=new Depth(2*VEHICLE_TILE,VEHICLE_TILE+Headlamps.HEIGHT);
    private final Clearance contacts=new Clearance();
    private final OrthographicCamera underneath=new OrthographicCamera();
    private final LocalCube reflections=new LocalCube();
    private final OrthographicCamera fixed=new OrthographicCamera(), distant=new OrthographicCamera(),
            moving=new OrthographicCamera();
    private final Vector3 farAnchor=new Vector3(), farSun=new Vector3(), across=new Vector3();
    private final PerspectiveCamera lens=new PerspectiveCamera(90,256,256);
    private final PerspectiveCamera reflected=new PerspectiveCamera();
    private PuddlePlane plane=new PuddlePlane(), candidate=new PuddlePlane();
    private FrameBuffer puddles;
    private Texture puddleImage;
    private boolean contactChange;
    private int treeProfile;
    private final Vector3 lastCenter=new Vector3(), movingAnchor=new Vector3(), movingSun=new Vector3();
    private final Vector3 anchor=new Vector3(), center=new Vector3(), cachedSun=new Vector3();
    private final Matrix4 identity=new Matrix4();
    private final LightingScene tiles=new LightingScene();
    private final ReflectionSchedule schedule=new ReflectionSchedule();
    private final RoadDetail road=new RoadDetail();
    private Camera pass;
    private ShaderProgram program;
    private int face, filled;
    private float blend;

    /** Depth-only framebuffer with filtered hardware comparisons, including on GL context reload. */
    private static class Depth extends RenderTarget {
        boolean dirty;
        Depth(int w,int h) {
            super(new FrameBufferBuilder(w,h).addDepthTextureAttachment(GL30.GL_DEPTH_COMPONENT24,GL20.GL_UNSIGNED_INT));
        }
        @Override protected void build() {
            super.build();
            dirty=true;
        }
        @Override protected void attachFrameBufferColorTexture(Texture depth) {
            GL30 gl=Gdx.gl30;
            gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER,GL20.GL_DEPTH_ATTACHMENT,GL20.GL_TEXTURE_2D,
                    depth.getTextureObjectHandle(),0);
            gl.glDrawBuffers(1,BufferUtils.newIntBuffer(1).put(0,GL20.GL_NONE));
            gl.glReadBuffer(GL20.GL_NONE);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D,GL30.GL_TEXTURE_COMPARE_MODE,GL30.GL_COMPARE_REF_TO_TEXTURE);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D,GL30.GL_TEXTURE_COMPARE_FUNC,GL20.GL_LEQUAL);
        }
    }

    // Preserve the actual bottom height. Filtering depth against the cleared
    // background would invent a sloping surface around every tire and bumper.
    private static final class Clearance extends Depth {
        Clearance() { super(512,512); }
        @Override protected void attachFrameBufferColorTexture(Texture texture) {
            super.attachFrameBufferColorTexture(texture);
            Gdx.gl30.glTexParameteri(GL20.GL_TEXTURE_2D,GL30.GL_TEXTURE_COMPARE_MODE,GL20.GL_NONE);
            texture.setFilter(Texture.TextureFilter.Nearest,Texture.TextureFilter.Nearest);
        }
    }

    private static final class LocalCube extends FrameBufferCubemap {
        boolean dirty;
        LocalCube() { super(Pixmap.Format.RGBA8888,256,256,true); }
        @Override protected void build() {
            textureAttachments.clear();
            super.build();
            RenderTarget.keepSingleRegistration(this);
            dirty=true;
        }
        void attach(Cubemap.CubemapSide side) { bindSide(side); }
    }

    private static ShaderProgram program(String name) {
        ShaderProgram p=new ShaderProgram(Gdx.files.internal("shaders/"+name+".vert"),
                Gdx.files.internal("shaders/"+name+".frag"));
        if (!p.isCompiled()) throw new IllegalStateException(p.getLog());
        return p;
    }

    DriveLighting(WeatherCycle weather) {
        ocean=new CoastalWater(weather,headlights);
        this.weather=weather;
        lens.near=.22f;
        lens.far=CUBE_FAR;
    }

    void reflectedActors(TrafficSystem traffic,boolean showTraffic,RaceField field,Vector3 position,float braking) {
        schedule.begin(Gdx.graphics.getDeltaTime(),braking);
        if (showTraffic) for (TrafficSystem.Car actor:traffic.cars) {
            if (actor.active) schedule.actor(actor.state,position);
        }
        if (field!=null) for (int i=0;i<field.actors.size();i++)
            schedule.actor(field.actors.get(i).state,position);
        schedule.end();
    }

    static boolean refreshShadow(float travelled2,boolean changed) {
        return changed || travelled2>=36;
    }

    // One milliradian is about a texel of the static pass at its perimeter.
    static boolean sunMoved(Vector3 cached,Vector3 current) {
        return cached.dst2(current)>=.000001f;
    }

    /** A teleport or scene change must not show a face from the last location. */
    static boolean resetProbe(float travelled2,boolean changed) {
        return changed || travelled2>32*32;
    }

    static boolean refreshFar(float travelled2,float direction2,boolean changed) {
        return changed || travelled2>=16*16 || direction2>=.000009f;
    }

    static float snapOffset(float projected,float span) {
        float texel=span/CASCADE_SIZE;
        return Math.round(projected/texel)*texel-projected;
    }

    private void sunCamera(OrthographicCamera view,Vector3 origin,float w,float h,boolean stabilize,Vector3 light) {
        view.viewportWidth=w;
        view.viewportHeight=h;
        view.position.set(origin).mulAdd(light,152);
        view.direction.set(light).scl(-1);
        view.up.set(Vector3.Y);
        view.normalizeUp();
        if (stabilize) {
            // Snap along light-space axes, preserving the light's depth and orientation.
            across.set(view.direction).crs(view.up).nor();
            view.position.mulAdd(across,snapOffset(origin.dot(across),w))
                    .mulAdd(view.up,snapOffset(origin.dot(view.up),h));
        }
        view.near=1;
        view.far=288;
        view.update();
    }

    private void cascade(List<Geometry> scene,OrthographicCamera view,Vector3 origin,float span,
                         int x,CloseFoliage foliage,ShadowTimeline frames,Vector3 direction) {
        frames.previous.set(view.combined);
        weather.shadowSample(sample,frames.time);
        direction.set(sample.sun);
        sunCamera(view,origin,span,span,true,direction);
        int y=frames.row*CASCADE_SIZE;
        Gdx.gl.glScissor(x,y,CASCADE_SIZE,CASCADE_SIZE);
        Gdx.gl.glViewport(x,y,CASCADE_SIZE,CASCADE_SIZE);
        Gdx.gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
        start(view,sun,sample);
        boolean trees=foliage!=null && foliage.hasTrees();
        if (trees) sun.setUniformf("u_treeZone",origin.x,origin.z,CloseFoliage.FADE_START);
        frames.trees=scenery(scene,trees);
        if (trees) frames.trees|=foliage.castTrees(view,sun,origin);
    }

    private void start(Camera view,ShaderProgram shader) {
        start(view,shader,weather);
    }

    private void start(Camera view,ShaderProgram shader,WeatherCycle pose) {
        pass=view;
        program=shader;
        shader.bind();
        shader.setUniformMatrix("u_light",view.combined);
        shader.setUniformMatrix("u_model",identity);
        shader.setUniformi("u_tex",0);
        shader.setUniformi("u_cutout",0);
        shader.setUniformi("u_mode",0);
        FoliageWind.bind(shader,pose,weather.landscape);
    }

    /** Keep stationary shadows stable while the player moves within the cached region. */
    void beginShadows(List<Geometry> scene,Vector3 position,CloseFoliage foliage) {
        if (landscape.dirty) road.finish.restore();
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_BLEND);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(true);
        gl.glEnable(GL20.GL_POLYGON_OFFSET_FILL);
        gl.glPolygonOffset(1.3f,2);
        int changes=tiles.sync(scene,fixed,distant,reflected,center,lastCenter);
        lampDirty|=cars.dirty || changes!=0;
        if ((changes&LightingScene.ROAD)!=0) puddleImage=null;
        if (resetProbe(center.dst2(position),(changes&LightingScene.CUBE)!=0 || reflections.dirty)) {
            face=filled=0;
            blend=0;
            puddleImage=null;
            reflections.dirty=false;
            lastCenter.set(position).add(0,.48f,0);
        }
        if (filled==6) blend=Math.min(.94f,blend+Gdx.graphics.getDeltaTime()*6);
        LandscapeSettings options=weather.landscape;
        int profile=(foliage!=null && foliage.hasTrees()?1:0)
                | (options.enabled ? 2 | (options.wind?4:0) | (options.trees?8:0)
                | (options.grass==LandscapeSettings.HIGH?16:0) : 0);
        boolean reset=landscape.dirty || profile!=treeProfile;
        lampDirty|=profile!=treeProfile;
        treeProfile=profile;
        boolean close=nearTrees.update(weather.time(),refreshShadow(anchor.dst2(position),
                reset || (changes&LightingScene.NEAR)!=0),sunMoved(cachedSun,weather.sun));
        boolean far=farTrees.update(weather.time(),refreshFar(farAnchor.dst2(position),0,
                reset || (changes&LightingScene.FAR)!=0),refreshFar(0,farSun.dst2(weather.sun),false));
        if (close || far) {
            landscape.begin();
            gl.glEnable(GL20.GL_SCISSOR_TEST);
            if (close) cascade(scene,fixed,anchor.set(position),NEAR_SPAN,0,foliage,nearTrees,cachedSun);
            if (far) cascade(scene,distant,farAnchor.set(position),FAR_SPAN,CASCADE_SIZE,null,farTrees,farSun);
            gl.glDisable(GL20.GL_SCISSOR_TEST);
            landscape.end();
            landscape.dirty=false;
        }
        // A slowly changing sun formerly defeated every parked-car cache hit.
        // Limit angular drift to well below a texel at the edge of the car.
        if (cars.dirty || movingAnchor.dst2(position)>.0005f*.0005f
                || movingSun.dst2(weather.sun)>.00015f*.00015f) {
            movingAnchor.set(position);
            movingSun.set(weather.sun);
            sunCamera(moving,position,TRAFFIC_WIDTH,TRAFFIC_HEIGHT,false,weather.sun);
        }
        pass=moving;
        program=depth;
        shadows.begin(moving,cars.dirty);
        player.begin(moving,cars.dirty);
    }

    static void focus(Matrix4 result,Matrix4 projection) {
        result.setToScaling(FOCUS_X,FOCUS_Y,1).mul(projection);
    }

    void endShadows() {
        boolean trafficChanged=shadows.update(moving);
        boolean playerChanged=player.update(moving);
        actorsChanged=trafficChanged || playerChanged;
    }

    /** Collect an independent list, including traffic outside the directional
     * shadow frustum. The emitting car must never occlude its own lamps. */
    boolean beginHeadlights(Showcase model,Matrix4 pose,float power) {
        if (!model.project(headlights,pose,power)) {
            lampDirty=true;
            finishAtlas(null,null,null,null,false);
            return false;
        }
        pass=headlights.left;
        oncoming.begin(pass,lampDirty);
        return true;
    }

    void endHeadlights(List<Geometry> scene,CloseFoliage foliage,RoadObjects rails,CourseProps barriers) {
        boolean changed=oncoming.update(headlights.left);
        if (rails!=null) changed|=rails.update();
        changed|=rails!=previousRails || barriers!=previousBarriers;
        previousRails=rails;
        previousBarriers=barriers;
        finishAtlas(scene,foliage,rails,barriers,changed);
        lampDirty=false;
    }

    private void lampTile(int x,Camera view,List<Geometry> scene,CloseFoliage foliage,
                          RoadObjects rails,CourseProps barriers) {
        GL20 gl=Gdx.gl;
        gl.glViewport(x,VEHICLE_TILE,VEHICLE_TILE,Headlamps.HEIGHT);
        start(view,sun);
        boolean trees=foliage!=null && foliage.hasTrees();
        Vector3 eye=headlights.origin;
        if (trees) sun.setUniformf("u_treeZone",eye.x,eye.z,CloseFoliage.FADE_START);
        scenery(scene,trees);
        if (trees) foliage.castTrees(view,sun,eye);
        oncoming.draw(depth,view.combined);
        if (rails!=null) rails.cast(view);
        if (barriers!=null) barriers.cast(view);
        gl.glDisable(GL20.GL_CULL_FACE);
    }

    ShaderProgram railLight() {
        if (railLight==null) railLight=Headlamps.program("guard");
        railLight.bind();
        headlights.bind(railLight);
        return railLight;
    }

    private void finishAtlas(List<Geometry> scene,CloseFoliage foliage,RoadObjects rails,
                             CourseProps barriers,boolean lampsChanged) {
        GL20 gl=Gdx.gl;
        if (actorsChanged || lampsChanged) {
            // A single render pass on tile-based GPUs. When parked, preserve
            // the row whose casters and projection have not changed.
            cars.begin();
            boolean partial=scene!=null && actorsChanged!=lampsChanged;
            if (partial) {
                gl.glEnable(GL20.GL_SCISSOR_TEST);
                gl.glScissor(0,actorsChanged ? 0 : VEHICLE_TILE,2*VEHICLE_TILE,
                        actorsChanged ? VEHICLE_TILE : Headlamps.HEIGHT);
            }
            gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
            if (partial) gl.glDisable(GL20.GL_SCISSOR_TEST);
        }
        if (actorsChanged) {
            actorProjection.set(moving.combined);
            focus(focused,actorProjection);
            gl.glViewport(VEHICLE_TILE,0,VEHICLE_TILE,VEHICLE_TILE);
            shadows.draw(depth,actorProjection);
            gl.glViewport(0,0,VEHICLE_TILE,VEHICLE_TILE);
            gl.glPolygonOffset(1f,2);
            player.draw(depth,focused);
        }
        if (lampsChanged) {
            gl.glPolygonOffset(1.15f,2);
            lampTile(0,headlights.left,scene,foliage,rails,barriers);
            lampTile(VEHICLE_TILE,headlights.right,scene,foliage,rails,barriers);
        }
        if (actorsChanged || lampsChanged) {
            cars.end();
            cars.dirty=false;
        }
        gl.glDisable(GL20.GL_POLYGON_OFFSET_FILL);
    }

    /** Measure actual clearance to the underside of nearby vehicles and props.
     * Looking up along +Y with +Z up maps world (x,z,y) directly to (u,v,depth). */
    void beginContacts(Vector3 position) {
        underneath.viewportWidth=underneath.viewportHeight=CONTACT_WIDTH;
        underneath.near=1;
        underneath.far=1+CONTACT_HEIGHT;
        underneath.position.set(position).sub(0,1+CONTACT_HEIGHT*.5f,0);
        underneath.direction.set(Vector3.Y);
        underneath.up.set(Vector3.Z);
        underneath.update();
        pass=underneath;
        program=depth;
        undersides.begin(underneath,contacts.dirty);
    }

    void endContacts() {
        if (!undersides.update(underneath)) return;
        undersides.bounds(contactBounds);
        contacts.begin();
        Gdx.gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
        undersides.draw(depth,underneath.combined);
        contacts.end();
        contacts.dirty=false;
        contactChange=true;
    }

    /** A single local plane resolves parallax close to the driver. Beyond its
     * valid range or on a different grade the road falls back to the cube. */
    boolean beginPuddles(List<Geometry> scene,PerspectiveCamera camera,VehicleState state,boolean atRest) {
        if (!road.finish.planar() || weather.wet<=.12f || !candidate.fit(state)
                || candidate.height(camera.position)<=.08f) {
            puddleImage=null;
            return false;
        }
        if (puddles==null) {
            puddles=new RenderTarget(512,288,true);
        }
        if (!schedule.road(camera,plane,candidate,atRest,
                puddleImage!=puddles.getColorBufferTexture(),contactChange)) return false;
        // Keep the old plane with its projection while reusing an image.
        PuddlePlane previous=plane;
        plane=candidate;
        candidate=previous;
        contactChange=false;
        reflected.position.set(camera.position);
        reflected.direction.set(camera.direction);
        reflected.up.set(camera.up);
        plane.reflect(reflected.position,reflected.direction,reflected.up);
        reflected.viewportWidth=camera.viewportWidth;
        reflected.viewportHeight=camera.viewportHeight;
        reflected.fieldOfView=camera.fieldOfView+3;
        reflected.near=.12f;
        reflected.far=112;
        reflected.update();
        puddles.begin();
        beginProbe(scene,reflected);
        return true;
    }

    void endPuddles(Sky sky,CityLight city) {
        sky.draw(reflected,null,city,true);
        RenderTarget.discardDepth();
        puddles.end();
        puddleImage=puddles.getColorBufferTexture();
    }

    /** Refresh one face per tick, using a common origin for a full six-face sweep. */
    boolean beginReflection(List<Geometry> scene,Vector3 position,boolean atRest) {
        if (!schedule.face(position,atRest,filled<6,ocean.wash()!=null)) return false;
        if (face==0) center.set(position).add(0,.48f,0);
        Cubemap.CubemapSide side=SIDES[face];
        lens.position.set(center);
        side.getDirection(lens.direction);
        side.getUp(lens.up);
        lens.update();
        reflections.begin();
        reflections.attach(side);
        beginProbe(scene,lens);
        return true;
    }

    private void beginProbe(List<Geometry> scene,PerspectiveCamera view) {
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        start(view,probe);
        probe.setUniformf("u_center",view.position);
        if (view==reflected) {
            Vector3 n=plane.normal;
            probe.setUniformf("u_clipPlane",n.x,n.y,n.z,.035f-plane.height(view.position));
        } else probe.setUniformf("u_clipPlane",0,0,0,-1);
        probe.setUniformf("u_bodyTint",1,1,1,0);
        probe.setUniformf("u_haze",weather.haze);
        probe.setUniformf("u_storm",weather.storm);
        probe.setUniformi("u_weights",1);
        probe.setUniformi("u_ground0",2);
        probe.setUniformi("u_ground1",3);
        probe.setUniformi("u_ground2",4);
        probe.setUniformi("u_ground3",5);
        scenery(scene);
        probe.setUniformi("u_ground",0);
    }

    void endReflection(Sky sky,CityLight city,boolean openWorld) {
        if (openWorld) ocean.draw(lens,sky,1,this);
        sky.draw(lens,null,city,true);
        RenderTarget.discardDepth();
        reflections.end();
        face=(face+1)%6;
        if (face==0) lastCenter.set(center);
        boolean first=filled<6;
        filled=Math.min(6,filled+1);
        if (filled==6) {
            Cubemap cube=reflections.getColorBufferTexture();
            cube.bind(0);
            Gdx.gl.glGenerateMipmap(GL20.GL_TEXTURE_CUBE_MAP);
            if (first) cube.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
    }

    private void scenery(List<Geometry> scene) { scenery(scene,false); }

    boolean select(Geometry.Part part) {
        range.select(part.ranges,ocean.available()?part.landIndices:part.mesh.getNumIndices());
        return range.count>0;
    }

    private boolean scenery(List<Geometry> scene,boolean treeMeshes) {
        range.set(pass.combined);
        boolean trees=false;
        // start() clears both flags for every shadow or reflection view.
        int lastMode=0, lastCutout=0, lastGround=-1;
        TerrainMaterial bound=null;
        for (int i=0;i<scene.size();i++) {
            if (!tiles.visible(i,pass)) continue;
            List<Geometry.Part> items=scene.get(i).parts;
            for (int j=0;j<items.size();j++) {
                Geometry.Part part=items.get(j);
                if (!pass.frustum.boundsInFrustum(part.bounds)) continue;
                if ((part.flags&2)!=0 || !select(part)) continue;
                int cutout=part.flags&1;
                if (lastCutout!=cutout) program.setUniformi("u_cutout",cutout);
                lastCutout=cutout;
                int mode=cutout!=0?FoliageWind.mode(part.name):0;
                if (mode!=0) trees=true;
                if (program==probe) mode|=part.flags&AlpinePack.LAKE;
                if (treeMeshes && FoliageWind.isCard(mode)) mode|=FoliageWind.FAR;
                if (lastMode!=mode) program.setUniformi("u_mode",mode);
                lastMode=mode;
                if (program==probe) {
                    int ground=part.terrain!=null?1:0;
                    if (lastGround!=ground) probe.setUniformi("u_ground",ground);
                    lastGround=ground;
                    if (part.terrain!=null && part.terrain!=bound) {
                        bound=part.terrain;
                        bound.bind(probe);
                    }
                }
                if (cutout!=0 || program==probe) part.texture.bind(0);
                part.mesh.render(program,GL20.GL_TRIANGLES,range.offset,range.count);
            }
        }
        if (lastCutout!=0) program.setUniformi("u_cutout",0);
        if (lastMode!=0) program.setUniformi("u_mode",0);
        return trees;
    }

    boolean inView(float x,float y,float z) {
        return pass.frustum.sphereInFrustum(x,y,z,5)
                || (pass==headlights.left && headlights.right.frustum.sphereInFrustum(x,y,z,5));
    }

    ShaderProgram casterShader() { return program; }
    ShadowBatch shadowBatch(boolean ownCar) {
        if (program!=depth) return null;
        if (pass==underneath) return undersides;
        if (pass==headlights.left) return oncoming;
        return ownCar ? player : shadows;
    }

    void vehicleTint(Material material,float brake) {
        if (program!=probe) return;
        if (material==null) probe.setUniformf("u_bodyTint",1,1,1,brake);
        else probe.setUniformf("u_bodyTint",material.base[0],material.base[1],material.base[2],brake);
    }

    static void samplers(ShaderProgram shader) {
        // Keep sampler types on distinct units even when the enhanced branch is disabled.
        shader.setUniformi("u_landscape",STATIC_UNIT);
        shader.setUniformi("u_moving",MOVING_UNIT);
        shader.setUniformi("u_local",CUBE_UNIT);
        shader.setUniformi("u_pavement",13);
        shader.setUniformi("u_waterBreakup",14);
        shader.setUniformi("u_contact",CONTACT_UNIT);
    }

    boolean hasValleys() { return road.hasValleys(); }

    void bindValleys(ShaderProgram shader) { road.bindValleys(shader); }

    void bindSun(ShaderProgram shader) {
        shader.setUniformi("u_landscape",STATIC_UNIT);
        shader.setUniformMatrix("u_fixedVP",fixed.combined);
        shader.setUniformMatrix("u_farVP",distant.combined);
        shader.setUniformMatrix("u_previousFixedVP",nearTrees.previous);
        shader.setUniformMatrix("u_previousFarVP",farTrees.previous);
        shader.setUniformf("u_shadowFrames",nearTrees.row*.5f,farTrees.row*.5f,
                nearTrees.previousWeight,farTrees.previousWeight);
        landscape.getColorBufferTexture().bind(STATIC_UNIT);
    }

    void bindVehicles(ShaderProgram shader) {
        shader.setUniformMatrix("u_movingVP",actorProjection);
        shader.setUniformf("u_shadowCrop",FOCUS_X,FOCUS_Y,1f/VEHICLE_TILE,shadows.empty()?0f:1f);
        cars.getColorBufferTexture().bind(MOVING_UNIT);
    }

    void bind(ShaderProgram shader,PerspectiveCamera camera,boolean rear) {
        bindSun(shader);
        shader.setUniformf("u_roadCapture",blend);
        bindVehicles(shader);
        contacts.getColorBufferTexture().bind(CONTACT_UNIT);
        shader.setUniformf("u_contactScale",1/CONTACT_WIDTH,1/CONTACT_HEIGHT);
        // The widest tap reaches 24.1 cm along one axis. Include a texel and
        // the sub-millimetre tolerance of the stationary cache as well.
        float x=underneath.position.x,z=underneath.position.z;
        shader.setUniformf("u_contactRect",contactBounds.min.x-x-.29f,contactBounds.min.z-z-.29f,
                contactBounds.max.x-x+.29f,contactBounds.max.z-z+.29f);
        if (puddleImage!=null && !rear) {
            // The two-dimensional probe unit is shared with the indoor fixture atlas.
            puddleImage.bind(PROBE_UNIT);
            shader.setUniformi("u_probe",PROBE_UNIT);
            shader.setUniformMatrix("u_puddleVP",reflected.combined);
            Vector3 n=plane.normal;
            shader.setUniformf("u_poolPlane",n.x,n.y,n.z,plane.height(camera.position));
        } else shader.setUniformf("u_poolPlane",0,0,0,0);
        if (filled==6) {
            reflections.getColorBufferTexture().bind(CUBE_UNIT);
        }
        road.beginFrame(shader,rear);
    }

    float capture() { return blend; }

    /** Draw against opaque scene depth, after vehicles, before effects and interface. */
    void drawRain(Camera camera,float vx,float vy,float vz) {
        if (weather.rain<=0) return;
        GL20 gl=Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        rain.bind();
        headlights.bind(rain);
        rain.setUniformMatrix("u_viewProjection",camera.combined);
        rain.setUniformf("u_eye",camera.position);
        rain.setUniformf("u_viewport",camera.viewportWidth,camera.viewportHeight);
        rain.setUniformf("u_velocity",vx,vy,vz);
        rain.setUniformf("u_time",weather.phase*WeatherCycle.PERIOD);
        rain.setUniformf("u_rain",weather.rain);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3*(headlights.active()?3900:2600));
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    void roadSettings(boolean enabled,boolean detail,boolean wear,boolean visibleWetness,int reflections) {
        road.finish.settings(enabled,detail,wear,visibleWetness,reflections);
    }

    boolean pavement(String name,ShaderProgram shader) { return road.bind(name,shader); }

    void endPavement() { road.finish.filter(false); }

    void invalidate() {
        tiles.clear();
        landscape.dirty=reflections.dirty=cars.dirty=contacts.dirty=true;
        puddleImage=null;
    }

    @Override public void dispose() {
        landscape.dispose();
        cars.dispose();
        contacts.dispose();
        if (puddles!=null) puddles.dispose();
        reflections.dispose();
        road.dispose();
        depth.dispose();
        sun.dispose();
        probe.dispose();
        rain.dispose();
        if (railLight!=null) railLight.dispose();
        shafts.dispose();
        ocean.dispose();
        tiles.clear();
    }
}
