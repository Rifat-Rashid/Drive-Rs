package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** A single continuous wave grid replaces the static sea faces in Enhanced views. */
final class CoastalWater implements Disposable {
    private static final String BASE="local/coast/";
    private static final int RADIUS=100, SIDE=2*RADIUS+1;
    private static final String[] FIELDS={"amplitude","directionAB","directionCD","frequency",
            "speed","steepness","bumpTiling","bumpSpeed01","bumpSpeed23"};
    private final BoundingBox bounds=new BoundingBox();
    private final float[][] vectors=new float[FIELDS.length][];
    private float[] center,extent,intensity,fog,translucency;
    private float ior,reflection,fresnel;
    private ShaderProgram shader;
    private Mesh grid;
    private Texture detail,bathymetry;
    private final WeatherCycle weather;
    private double seconds;

    CoastalWater(WeatherCycle weather) {
        this.weather=weather;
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
        ior=data.getFloat("ior");
        reflection=data.getFloat("reflection");
        fresnel=data.getFloat("fresnelPower");
        bounds.set(new Vector3(center[0]-extent[0],center[1]-2,-center[2]-extent[1]),
                new Vector3(center[0]+extent[0],center[1]+2,-center[2]+extent[1]));
    }

    private static float[] field(JsonValue data,String key,int count) {
        float[] values=data.require(key).asFloatArray();
        if (values.length!=count) throw new IllegalArgumentException(key);
        for (float value:values) if (!Float.isFinite(value)) throw new IllegalArgumentException(key);
        return values;
    }

    boolean available() { return center!=null; }
    void advance(float dt) { seconds+=dt; }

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
        return Math.abs(vertices[p+1]-9)<.00001f && Float.floatToRawIntBits(vertices[p+8])==0xff386f29;
    }

    // Fixed spacing near the viewer, widening out toward the horizon.
    static float coordinate(int offset) {
        float extra=Math.max(0,Math.abs(offset)-52);
        return 2*offset+Math.copySign(.25f*extra*extra,offset);
    }

    private void prepare() {
        shader=new ShaderProgram(Gdx.files.internal("shaders/ocean.vert"),Gdx.files.internal("shaders/ocean.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        detail=new Texture(Gdx.files.internal(BASE+"normal.png"),true);
        detail.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        detail.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        bathymetry=new Texture(Gdx.files.internal(BASE+"depth.png"));
        bathymetry.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        float[] xy=new float[SIDE*SIDE*2];
        short[] triangles=new short[(SIDE-1)*(SIDE-1)*6];
        int k=0;
        for (int y=0;y<SIDE;y++) for (int x=0;x<SIDE;x++) {
            int a=y*SIDE+x;
            xy[2*a]=coordinate(x-RADIUS);
            xy[2*a+1]=coordinate(y-RADIUS);
            if (x+1==SIDE || y+1==SIDE) continue;
            triangles[k++]=(short)a;
            triangles[k++]=(short)(a+1);
            triangles[k++]=(short)(a+SIDE);
            triangles[k++]=(short)(a+1);
            triangles[k++]=(short)(a+SIDE+1);
            triangles[k++]=(short)(a+SIDE);
        }
        grid=new Mesh(true,SIDE*SIDE,triangles.length,new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"));
        grid.setVertices(xy);
        grid.setIndices(triangles);
    }

    void draw(Camera camera,Sky sky,float horizonGain) {
        if (!available() || !camera.frustum.boundsInFrustum(bounds)) return;
        if (grid==null) prepare();
        GL20 gl=Gdx.gl;
        shader.bind();
        shader.setUniformMatrix("u_viewProjection",camera.combined);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_clock",(float)seconds);
        shader.setUniformf("u_horizonGain",horizonGain);
        shader.setUniform3fv("u_center",center,0,3);
        shader.setUniformf("u_extent",extent[0],extent[1]);
        shader.setUniform3fv("u_intensity",intensity,0,3);
        shader.setUniform3fv("u_fog",fog,0,3);
        shader.setUniform3fv("u_translucency",translucency,0,3);
        shader.setUniformf("u_optics",ior,fresnel,reflection);
        for (int i=0;i<FIELDS.length;i++) shader.setUniform4fv("u_"+FIELDS[i],vectors[i],0,4);
        shader.setUniformf("u_sun",weather.sun);
        shader.setUniformf("u_zenith",weather.zenith);
        shader.setUniformf("u_haze",weather.haze);
        shader.setUniformf("u_sky",weather.clouds,weather.storm,weather.night,weather.phase);
        shader.setUniformi("u_detail",0);
        shader.setUniformi("u_depth",1);
        shader.setUniformi("u_cloud",2);
        sky.bindClouds(2);
        bathymetry.bind(1);
        detail.bind(0);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glEnable(GL20.GL_BLEND);
        // Transmit a little of the actual seabed near shore. Zero alpha is
        // static scenery in the temporal buffer, never player or vehicle glass.
        gl.glBlendFuncSeparate(GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ZERO,GL20.GL_ZERO);
        grid.render(shader,GL20.GL_TRIANGLES);
        gl.glDisable(GL20.GL_BLEND);
        gl.glEnable(GL20.GL_CULL_FACE);
    }

    @Override public void dispose() {
        if (shader!=null) shader.dispose();
        if (grid!=null) grid.dispose();
        if (bathymetry!=null) bathymetry.dispose();
        if (detail!=null) detail.dispose();
    }
}
