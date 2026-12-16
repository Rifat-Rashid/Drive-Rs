package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.FrameBufferCubemap;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.Disposable;
import java.util.ArrayList;
import java.util.List;

/** Enhanced outdoor passes. All positions here have already been converted to render coordinates. */
final class DriveLighting implements Disposable {
    private static final Cubemap.CubemapSide[] SIDES = Cubemap.CubemapSide.values();
    private static final int STATIC_UNIT=10, MOVING_UNIT=11, CUBE_UNIT=12;
    private final ShaderProgram sun=program("sun"), probe=program("probe"), rain=program("rain");
    private final WeatherCycle weather;
    private final Depth landscape=new Depth(1280,768), cars=new Depth(768,512);
    private final LocalCube reflections=new LocalCube();
    private final OrthographicCamera fixed=new OrthographicCamera(), moving=new OrthographicCamera();
    private final PerspectiveCamera lens=new PerspectiveCamera(90,256,256);
    private final Vector3 anchor=new Vector3(), center=new Vector3(), cachedSun=new Vector3();
    private final Matrix4 identity=new Matrix4();
    private final List<Geometry> previous=new ArrayList<>();
    private final RoadDetail road=new RoadDetail();
    private Camera pass;
    private ShaderProgram program;
    private int face, filled;
    private float sinceFace, blend;

    /** Depth-only framebuffer with filtered hardware comparisons, including on GL context reload. */
    private static final class Depth extends FrameBuffer {
        boolean dirty;
        Depth(int w,int h) {
            super(new FrameBufferBuilder(w,h).addDepthTextureAttachment(GL30.GL_DEPTH_COMPONENT24,GL20.GL_UNSIGNED_INT));
        }
        @Override protected void build() {
            textureAttachments.clear();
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

    private static final class LocalCube extends FrameBufferCubemap {
        boolean dirty;
        LocalCube() { super(Pixmap.Format.RGBA8888,256,256,true); }
        @Override protected void build() {
            textureAttachments.clear();
            super.build();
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
        this.weather=weather;
        lens.near=.22f;
        lens.far=128;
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

    private void beginDepth(Depth buffer,OrthographicCamera view,Vector3 origin,float w,float h) {
        view.viewportWidth=w;
        view.viewportHeight=h;
        view.position.set(origin).mulAdd(weather.sun,152);
        view.direction.set(weather.sun).scl(-1);
        view.up.set(Vector3.Y);
        view.normalizeUp();
        view.near=1;
        view.far=288;
        view.update();
        buffer.begin();
        Gdx.gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
        start(view,sun);
    }

    private void start(Camera view,ShaderProgram shader) {
        pass=view;
        program=shader;
        shader.bind();
        shader.setUniformMatrix("u_light",view.combined);
        shader.setUniformMatrix("u_model",identity);
        shader.setUniformi("u_tex",0);
        shader.setUniformi("u_cutout",0);
    }

    /** Keep stationary shadows stable while the player moves within the cached region. */
    void beginShadows(List<Geometry> scene,Vector3 position) {
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_BLEND);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(true);
        gl.glEnable(GL20.GL_POLYGON_OFFSET_FILL);
        gl.glPolygonOffset(1.3f,2);
        boolean changed=!previous.equals(scene);
        if (resetProbe(center.dst2(position),changed || reflections.dirty)) {
            face=filled=0;
            blend=0;
            reflections.dirty=false;
        }
        if (filled==6) blend=Math.min(.94f,blend+Gdx.graphics.getDeltaTime()*6);
        if (refreshShadow(anchor.dst2(position),changed || landscape.dirty) || sunMoved(cachedSun,weather.sun)) {
            if (changed) {
                previous.clear();
                previous.addAll(scene);
            }
            anchor.set(position);
            cachedSun.set(weather.sun);
            beginDepth(landscape,fixed,anchor,112,52);
            scenery(scene);
            landscape.end();
            landscape.dirty=false;
        }
        beginDepth(cars,moving,position,62,28);
    }

    void endShadows() {
        cars.end();
        Gdx.gl.glDisable(GL20.GL_POLYGON_OFFSET_FILL);
    }

    /** Refresh one face per tick, using a common origin for a full six-face sweep. */
    boolean beginReflection(List<Geometry> scene,Vector3 position,boolean atRest) {
        sinceFace+=Gdx.graphics.getDeltaTime();
        float interval=atRest ? 1f/20 : 1f/60;
        if (filled==6 && sinceFace<interval) return false;
        sinceFace=Math.min(interval,Math.max(0,sinceFace-interval));
        if (face==0) center.set(position).add(0,.48f,0);
        Cubemap.CubemapSide side=SIDES[face];
        lens.position.set(center);
        side.getDirection(lens.direction);
        side.getUp(lens.up);
        lens.update();
        reflections.begin();
        reflections.attach(side);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        start(lens,probe);
        probe.setUniformf("u_center",center);
        probe.setUniformf("u_haze",weather.haze);
        probe.setUniformf("u_storm",weather.storm);
        probe.setUniformi("u_weights",1);
        probe.setUniformi("u_ground0",2);
        probe.setUniformi("u_ground1",3);
        probe.setUniformi("u_ground2",4);
        probe.setUniformi("u_ground3",5);
        scenery(scene);
        probe.setUniformi("u_ground",0);
        return true;
    }

    void endReflection(Sky sky,CityLight city) {
        sky.draw(lens,null,city,true);
        reflections.end();
        face=(face+1)%6;
        filled=Math.min(6,filled+1);
        if (filled==6) {
            Cubemap cube=reflections.getColorBufferTexture();
            cube.bind(0);
            Gdx.gl.glGenerateMipmap(GL20.GL_TEXTURE_CUBE_MAP);
            cube.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
    }

    private void scenery(List<Geometry> scene) {
        for (int i=0;i<scene.size();i++) {
            List<Geometry.Part> items=scene.get(i).parts;
            for (int j=0;j<items.size();j++) {
                Geometry.Part part=items.get(j);
                if (!pass.frustum.boundsInFrustum(part.bounds)) continue;
                boolean cutout=(part.flags&1)!=0;
                if ((part.flags&2)!=0) continue;
                program.setUniformi("u_cutout",cutout?1:0);
                if (program==probe) {
                    probe.setUniformi("u_ground",part.terrain!=null?1:0);
                    if (part.terrain!=null) part.terrain.bind(probe);
                }
                if (cutout || program==probe) part.texture.bind(0);
                part.mesh.render(program,GL20.GL_TRIANGLES);
            }
        }
        program.setUniformi("u_cutout",0);
    }

    boolean inView(float x,float y,float z) {
        return pass.frustum.sphereInFrustum(x,y,z,5);
    }

    ShaderProgram casterShader() { return sun; }

    void vehiclePart(Geometry.Part part,Matrix4 pose) {
        if (program==probe) part.texture.bind(0);
        program.setUniformMatrix("u_model",pose);
        part.mesh.render(program,GL20.GL_TRIANGLES);
    }

    static void samplers(ShaderProgram shader) {
        // Keep sampler types on distinct units even when the enhanced branch is disabled.
        shader.setUniformi("u_landscape",STATIC_UNIT);
        shader.setUniformi("u_moving",MOVING_UNIT);
        shader.setUniformi("u_local",CUBE_UNIT);
        shader.setUniformi("u_pavement",13);
        shader.setUniformi("u_waterBreakup",14);
    }

    void bind(ShaderProgram shader) {
        shader.setUniformf("u_roadCapture",blend);
        shader.setUniformMatrix("u_fixedVP",fixed.combined);
        shader.setUniformMatrix("u_movingVP",moving.combined);
        landscape.getColorBufferTexture().bind(STATIC_UNIT);
        cars.getColorBufferTexture().bind(MOVING_UNIT);
        if (filled==6) {
            reflections.getColorBufferTexture().bind(CUBE_UNIT);
        }
        road.beginFrame();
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
        rain.setUniformMatrix("u_viewProjection",camera.combined);
        rain.setUniformf("u_eye",camera.position);
        rain.setUniformf("u_viewport",camera.viewportWidth,camera.viewportHeight);
        rain.setUniformf("u_velocity",vx,vy,vz);
        rain.setUniformf("u_time",weather.phase*WeatherCycle.PERIOD);
        rain.setUniformf("u_rain",weather.rain);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3*2600);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    boolean pavement(String name,ShaderProgram shader) { return road.bind(name,shader); }

    void invalidate() {
        previous.clear();
        landscape.dirty=reflections.dirty=true;
    }

    @Override public void dispose() {
        landscape.dispose();
        cars.dispose();
        reflections.dispose();
        road.dispose();
        sun.dispose();
        probe.dispose();
        rain.dispose();
        previous.clear();
    }
}
