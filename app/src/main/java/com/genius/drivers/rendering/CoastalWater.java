package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.world.RegionPacks;

/** A single continuous wave grid replaces the static sea faces in Enhanced views. */
final class CoastalWater implements Disposable {
    private static final String BASE="local/coast/";
    private static final String[] FIELDS={"amplitude","directionAB","directionCD","frequency",
            "speed","steepness","bumpTiling","bumpSpeed01","bumpSpeed23"};
    private final BoundingBox bounds=new BoundingBox();
    private final float[][] vectors=new float[FIELDS.length][];
    private float[] center,extent,intensity,fog,translucency;
    private float ior,reflection,fresnel;
    private ShaderProgram shader;
    private Mesh grid;
    private Texture detail,bathymetry,rivieraDepth;
    private float[] westCenter,westExtent;
    private final float[] southCenter={2000,9,-11800},southExtent={12800,2900};
    private Shoreline west,south;
    private final WeatherCycle weather;
    private final Headlamps lights;
    private Shoreline shore;
    private WaterSpray spray,road;
    private SurfField surf;
    private Texture current;
    private Pixmap pixels;
    private boolean changed;
    private static final int SPAN=160, SIZE=2*SPAN;
    private RenderTarget film, next;
    private Texture image;
    private float previousX, previousZ, previousTime;

    CoastalWater(WeatherCycle weather,Headlamps lights) {
        this.weather=weather;
        this.lights=lights;
        FileHandle file=Gdx.files.internal(BASE+"ocean.json");
        if (!file.exists()) return;
        JsonValue data=new JsonReader().parse(file);
        if (data.getInt("schema")!=1) throw new IllegalArgumentException("Ocean version");
        center=field(data,"center",3);
        extent=field(data,"halfSize",2);
        intensity=field(data,"vertexIntensity",3);
        fog=field(data,"fog",3);
        translucency=field(data,"translucency",3);
        for (int i=0;i<FIELDS.length;i++) vectors[i]=field(data,FIELDS[i],4);
        westCenter=center;
        westExtent=extent;
        west=shore=new Shoreline(center,extent,intensity,vectors);
        if (RegionPacks.riviera() && Gdx.files.internal(AlpinePack.RIVIERA+"depth.png").exists())
            south=new Shoreline(southCenter,southExtent,intensity,vectors);
        ior=data.getFloat("ior");
        reflection=data.getFloat("reflection");
        fresnel=data.getFloat("fresnelPower");
        setBounds();
    }

    private void setBounds() {
        bounds.set(new Vector3(center[0]-extent[0],center[1]-2,-center[2]-extent[1]),
                new Vector3(center[0]+extent[0],center[1]+2,-center[2]+extent[1]));
    }

    // The two seas are separated by over 5 km of upland, beyond the far
    // plane. Reuse one wave grid, wash history and wake solver.
    private void selectSea(float z) {
        if (south==null) return;
        boolean coast=z< -5950;
        if (coast==(shore==south)) return;
        reset();
        center=coast?southCenter:westCenter;
        extent=coast?southExtent:westExtent;
        shore=coast?south:west;
        setBounds();
    }

    private static float[] field(JsonValue data,String key,int count) {
        float[] values=data.require(key).asFloatArray();
        if (values.length!=count) throw new IllegalArgumentException(key);
        for (float value:values) if (!Float.isFinite(value)) throw new IllegalArgumentException(key);
        return values;
    }

    boolean available() { return center!=null; }

    Shoreline step(WorldStream world,VehicleState s,VehicleConfig car,float dt,TrafficSystem traffic,
                   RaceField field,boolean covered,AlpineWinter winter,Shoreline lake) {
        selectSea(s.z);
        boolean snowy=winter.enabled() && s.x>5000 && s.y>149 && s.z>=-3000;
        if (weather.wet>.15f || snowy || (road!=null && road.live>0)) {
            if (road==null) road=new WaterSpray();
            road.stepRoad(world,s,traffic,field,weather.wet,dt,covered,snowy ? winter : null,lake);
        }
        if (shore==null) return null;
        shore.advance(world,dt);
        shore.inRange=shore.nearby(s.x,s.z,6);
        if (shore.inRange && Math.abs(s.y-shore.level)<6) {
            if (surf==null) surf=new SurfField();
            if (spray==null) spray=new WaterSpray(surf);
            surf.step(shore,s,car,dt);
            spray.step(shore,s,car,dt);
            changed=surf.active;
        } else if (spray!=null) {
            spray.reset();
            surf.reset();
        }
        return (shore.inRange && s.y<shore.level+6) || world.hasSandNear(s.x,s.z) ? shore : null;
    }

    float splashStrength() { return spray==null ? 0 : spray.impact; }

    void reset() {
        if (spray!=null) spray.reset();
        if (surf!=null) surf.reset();
        if (road!=null) road.reset();
        image=null;
    }

    boolean hasSpray() {
        return (spray!=null && spray.live>0) || (road!=null && road.live>0);
    }

    void drawSpray(Camera view) {
        if (spray!=null && spray.live>0) spray.draw(view,noise(),weather,lights);
        if (road!=null && road.live>0) road.draw(view,noise(),weather,lights);
    }

    void keepAboveWater(Camera camera,VehicleState s) {
        if (shore==null) return;
        Vector3 p=camera.position;
        float y=shore.chaseHeight(s,p.x,p.y,-p.z);
        if (y>p.y) {
            p.y=y;
            camera.update();
        }
    }

    // Untextured surfaces can share a batch. Keep every non-ocean triangle
    // in the leading index range, including river water and quays.
    static int partition(float[] vertices,short[] indices) {
        int solid=0;
        for (int i=0;i<indices.length;i+=3) {
            if (ocean(vertices,indices[i]) && ocean(vertices,indices[i+1]) && ocean(vertices,indices[i+2]))
                continue;
            if (solid!=i) for (int j=0;j<3;j++) {
                short index=indices[i+j];
                indices[i+j]=indices[solid+j];
                indices[solid+j]=index;
            }
            solid+=3;
        }
        return solid;
    }

    private static boolean ocean(float[] vertices,short index) {
        int p=(index&65535)*9;
        if (Math.abs(vertices[p+1]-9)>=.00001f) return false;
        int color=Float.floatToRawIntBits(vertices[p+8]);
        return color==0xff386f29 || (vertices[p+2]>=9000 && color==0xfea08028);
    }

    // Fixed spacing near the viewer, widening out toward the horizon.
    static float coordinate(int offset) {
        float extra=Math.max(0,Math.abs(offset)-52);
        return 2*offset+Math.copySign(.25f*extra*extra,offset);
    }

    private Texture noise() {
        if (detail!=null) return detail;
        detail=new Texture(Gdx.files.internal(BASE+"normal.png"),true);
        detail.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        detail.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        return detail;
    }

    private void prepare() {
        shader=new ShaderProgram(Gdx.files.internal("shaders/ocean.vert"),Gdx.files.internal("shaders/ocean.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        noise();
        bathymetry=new Texture(Gdx.files.internal(BASE+"depth.png"));
        bathymetry.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        SurfGrid sea=new SurfGrid();
        grid=new Mesh(true,sea.xy.length/2,sea.triangles.length,new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"));
        grid.setVertices(sea.xy);
        grid.setIndices(sea.triangles);
    }

    private boolean disturbed() { return surf!=null && surf.active; }

    private void bindSurf() {
        if (!disturbed()) {
            shader.setUniformf("u_surfMap",0,0,0,0);
            shader.setUniformi("u_surf",3);
            return;
        }
        // Upload once before the wash. The mirror and main view use the
        // same texture. Retain the pixels for GL context restoration.
        int size=SurfField.SIZE;
        if (pixels==null) pixels=new Pixmap(size,size,Pixmap.Format.RGBA8888);
        if (changed) surf.pack(pixels.getPixels());
        if (current==null) {
            current=new Texture(new PixmapTextureData(pixels,null,false,false,true));
            current.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
            changed=false;
        }
        current.bind(4);
        if (changed) {
            Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,size,size,GL20.GL_RGBA,
                    GL20.GL_UNSIGNED_BYTE,pixels.getPixels());
            changed=false;
        }
        shader.setUniformi("u_surf",4);
        shader.setUniformf("u_surfMap",surf.x,surf.z,1f/(size*SurfField.CELL),SurfField.RANGE);
    }

    private void waves(boolean write) {
        shader.bind();
        // Keep the depth comparison sampler distinct even during a wash-only stamp.
        shader.setUniformi("u_moving",DriveLighting.MOVING_UNIT);
        shader.setUniformf("u_clock",shore.time());
        shader.setUniform3fv("u_center",center,0,3);
        shader.setUniformf("u_extent",extent[0],extent[1]);
        shader.setUniform3fv("u_intensity",intensity,0,3);
        for (int i=0;i<FIELDS.length;i++) shader.setUniform4fv("u_"+FIELDS[i],vectors[i],0,4);
        shader.setUniformf("u_washMap",previousX,previousZ,image==null ? 0f : 1f/SPAN,write ? 2f/SPAN : 0f);
        bindSurf();
        shader.setUniformi("u_wash",3);
        (image==null ? detail : image).bind(3);
    }

    Texture wash() { return image; }

    void bindSand(ShaderProgram target) {
        if (!available()) return;
        target.setUniformf("u_beach",previousX,previousZ,image==null ? 0f : 1f/SPAN,shore.level);
        target.setUniformf("u_seaBounds",shore.minX,shore.minZ,shore.maxX,shore.maxZ);
    }

    // Advance by whole RGBA8 steps, even at 120 Hz. Subtracting a fraction of a
    // byte from an 8-bit texture every frame would leave the film wet forever.
    static float decay(float from,float to,float rate) {
        return ((int)(to*rate*255)-(int)(from*rate*255))/255f;
    }

    /** Once for all cameras. Rasterize the actual displaced mesh overhead,
     * carrying high water and wake foam forward at fixed world texel centers. */
    void updateWash(float x,float y,float z) {
        selectSea(z);
        if (!available() || !shore.nearby(x,z,SPAN*.5f) || Math.abs(y-shore.level)>17) {
            image=null;
            return;
        }
        if (grid==null) prepare();
        if (film==null) {
            film=new RenderTarget(SIZE,SIZE,true);
            next=new RenderTarget(SIZE,SIZE,true);
        }
        if (film.getColorBufferTexture()!=image) image=null;
        float time=shore.time();
        if (image!=null && previousTime==time) return;
        x=2*(float)Math.floor(x*.5f);
        z=2*(float)Math.floor(z*.5f);
        GL20 gl=Gdx.gl;
        next.begin();
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_BLEND);
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthFunc(GL20.GL_LESS);
        gl.glDepthMask(true);
        gl.glClearColor(0,0,0,0);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        waves(true);
        // Avoid accidental feedback from a previous frame's terrain bindings.
        shader.setUniformi("u_detail",3);
        shader.setUniformi("u_depth",3);
        shader.setUniformi("u_cloud",3);
        shader.setUniformf("u_eye",x,shore.level,-z);
        shader.setUniformf("u_drain",decay(previousTime,time,.18f/3),decay(previousTime,time,.032f/3),
                decay(previousTime,time,.90f));
        if (spray==null) shader.setUniformi("u_wheelCount",0);
        else spray.stamp(shader);
        // The middle 92 rows include the maximum horizontal displacement.
        if (disturbed()) {
            grid.render(shader,GL20.GL_TRIANGLES,SurfGrid.INNER,SurfGrid.WASH-SurfGrid.INNER);
            grid.render(shader,GL20.GL_TRIANGLES,SurfGrid.COARSE,SurfGrid.FINE);
        } else grid.render(shader,GL20.GL_TRIANGLES,0,SurfGrid.WASH);
        RenderTarget.discardDepth();
        next.end();
        RenderTarget old=film;
        film=next;
        next=old;
        image=film.getColorBufferTexture();
        previousX=x;
        previousZ=z;
        previousTime=time;
    }

    void draw(Camera camera,Sky sky,float horizonGain,DriveLighting lighting) {
        if (!available() || !camera.frustum.boundsInFrustum(bounds)) return;
        if (grid==null) prepare();
        GL20 gl=Gdx.gl;
        waves(false);
        lighting.bindVehicles(shader);
        shader.setUniformMatrix("u_viewProjection",camera.combined);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_horizonGain",horizonGain);
        shader.setUniform3fv("u_fog",fog,0,3);
        shader.setUniform3fv("u_translucency",translucency,0,3);
        shader.setUniformf("u_optics",ior,fresnel,reflection);
        shader.setUniformf("u_sun",weather.sun);
        shader.setUniformf("u_zenith",weather.zenith);
        shader.setUniformf("u_haze",weather.haze);
        shader.setUniformf("u_sky",weather.clouds,weather.storm,weather.night,weather.phase);
        shader.setUniformi("u_detail",0);
        shader.setUniformi("u_depth",1);
        shader.setUniformi("u_cloud",2);
        sky.bindClouds(2);
        if (shore==south && rivieraDepth==null) {
            rivieraDepth=new Texture(Gdx.files.internal(AlpinePack.RIVIERA+"depth.png"));
            rivieraDepth.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        (shore==south ? rivieraDepth : bathymetry).bind(1);
        detail.bind(0);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glEnable(GL20.GL_BLEND);
        // Transmit a little of the actual seabed near shore. Zero alpha is
        // static scenery in the temporal buffer, never player or vehicle glass.
        gl.glBlendFuncSeparate(GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ZERO,GL20.GL_ZERO);
        int start=disturbed() ? SurfGrid.INNER : 0;
        int end=SurfGrid.COARSE+(disturbed() ? SurfGrid.FINE : 0);
        grid.render(shader,GL20.GL_TRIANGLES,start,end-start);
        gl.glDisable(GL20.GL_BLEND);
        gl.glEnable(GL20.GL_CULL_FACE);
    }

    @Override public void dispose() {
        if (spray!=null) spray.dispose();
        if (road!=null) road.dispose();
        if (film!=null) film.dispose();
        if (next!=null) next.dispose();
        if (shader!=null) shader.dispose();
        if (grid!=null) grid.dispose();
        if (bathymetry!=null) bathymetry.dispose();
        if (rivieraDepth!=null) rivieraDepth.dispose();
        if (detail!=null) detail.dispose();
        if (current!=null) current.dispose();
        if (pixels!=null) pixels.dispose();
    }
}
