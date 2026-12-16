package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** Selection room. The display samples the preceding scene before controls were drawn. */
final class Showroom implements Disposable {
    private static final String BASE="local/showroom/";
    final Geometry geometry=new Geometry(BASE,"room.drz");
    private final JsonValue data=new JsonReader().parse(Gdx.files.internal(BASE+"scene.json"));
    private final Vector3 center=vector("target"), forward=vector("forward").nor();
    private final Vector3 sun=vector("sunForward").scl(-1), spot=vector("spotPosition");
    private final Vector3 spotDirection=vector("spotForward");
    private final float[] color=data.require("lightColor").asFloatArray();
    private final float[] sky=data.require("ambientSky").asFloatArray();
    private final float[] horizon=data.require("ambientEquator").asFloatArray();
    private final float[] ground=data.require("ambientGround").asFloatArray();
    private final float outer=(float)Math.cos(.5*Math.toRadians(data.getFloat("spotAngle")));
    private final ShowroomLights lights=new ShowroomLights();
    private final Texture slabs=PackTexture.open(BASE+"slabs.webp");
    private FrameBuffer display;
    private final Vector3 right=new Vector3();

    Showroom() {
        slabs.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        slabs.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
    }
    private boolean ready;

    private Vector3 vector(String key) {
        float[] v=data.require(key).asFloatArray();
        return new Vector3(v[0],v[1],-v[2]);
    }

    void position(PerspectiveCamera camera,float yaw,float elevation) {
        camera.near=data.getFloat("near");
        camera.far=data.getFloat("far");
        camera.fieldOfView=data.getFloat("fov");
        camera.up.set(Vector3.Y);
        camera.direction.set(forward).rotate(Vector3.Y,yaw);
        camera.normalizeUp();
        if (elevation!=0) camera.rotate(right.set(camera.direction).crs(camera.up),elevation);
        camera.position.set(center).mulAdd(camera.up,.16f).mulAdd(camera.direction,-data.getFloat("distance"));
        camera.update();
    }

    void bind(ShaderProgram shader) {
        int w=Math.max(1,Gdx.graphics.getBackBufferWidth()/4);
        int h=Math.max(1,Gdx.graphics.getBackBufferHeight()/4);
        if (display==null || display.getWidth()!=w || display.getHeight()!=h) {
            if (display!=null) display.dispose();
            display=new FrameBuffer(Pixmap.Format.RGBA8888,w,h,false);
            ready=false;
        }
        slabs.bind(7);
        lights.bind(shader);
        shader.setUniform3fv("u_roof",sky,0,3);
        shader.setUniform3fv("u_wall",horizon,0,3);
        shader.setUniform3fv("u_floorLight",ground,0,3);
        shader.setUniformf("u_ambient",data.getFloat("ambientIntensity"));
        shader.setUniformf("u_reflect",1.2f);
        shader.setUniformf("u_roomSun",sun);
        shader.setUniform3fv("u_roomTint",color,0,3);
        shader.setUniformf("u_spot",spot);
        shader.setUniformf("u_spotDir",spotDirection);
        shader.setUniformf("u_roomPower",data.getFloat("sunIntensity"),data.getFloat("spotIntensity"),
                outer,data.getFloat("spotRange"));
        shader.setUniformf("u_roomFog",data.getFloat("fogStart"),data.getFloat("fogEnd"),
                data.getFloat("skyExposure"),data.getFloat("skyTint"));
    }

    void screen(ShaderProgram shader) {
        if (!ready) return;
        for (Geometry.Part p:geometry.parts) if ((p.flags&128)!=0) {
            display.getColorBufferTexture().bind(0);
            shader.setUniformi("u_mode",128);
            p.mesh.render(shader,GL20.GL_TRIANGLES);
        }
    }

    void capture() {
        GL30 gl=Gdx.gl30;
        gl.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,display.getFramebufferHandle());
        gl.glBlitFramebuffer(0,0,Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight(),
                0,0,display.getWidth(),display.getHeight(),GL20.GL_COLOR_BUFFER_BIT,GL20.GL_LINEAR);
        FrameBuffer.unbind();
        ready=true;
    }

    @Override public void dispose() {
        if (display!=null) display.dispose();
        lights.dispose();
        slabs.dispose();
        geometry.dispose();
    }
}
