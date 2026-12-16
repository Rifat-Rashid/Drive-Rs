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
    private Texture captured;

    private Vector3 vector(String key) {
        float[] v=data.require(key).asFloatArray();
        return new Vector3(v[0],v[1],-v[2]);
    }

    // Fit the full footprint at steep angles, independently of yaw. Using the
    // diagonal prevents zoom pulsing when the car rotates under the camera.
    static float orbitDistance(float base,float down,float radius,float height,float fov,float aspect) {
        float t=Math.min(1,Math.max(0,(down-.20f)/.46f));
        if (t==0) return base;
        float horizontal=(float)Math.sqrt(Math.max(0,1-down*down));
        float extent=Math.max(.70f,height-.70f);
        float span=radius*down+extent*horizontal+.16f;
        float depth=radius*horizontal+extent*down;
        float tangent=(float)Math.tan(Math.toRadians(fov*.5));
        float fit=depth+Math.max(span,radius/aspect)/(.79f*tangent);
        return base+t*t*(3-2*t)*Math.max(0,fit-base);
    }

    void position(PerspectiveCamera camera,float yaw,float elevation,float radius,float height) {
        camera.near=data.getFloat("near");
        camera.far=data.getFloat("far");
        camera.fieldOfView=data.getFloat("fov");
        camera.up.set(Vector3.Y);
        camera.direction.set(forward).rotate(Vector3.Y,yaw);
        camera.normalizeUp();
        if (elevation!=0) camera.rotate(right.set(camera.direction).crs(camera.up),elevation);
        float distance=orbitDistance(data.getFloat("distance"),-camera.direction.y,radius,height,
                camera.fieldOfView,camera.viewportWidth/camera.viewportHeight);
        camera.position.set(center).mulAdd(camera.up,.16f).mulAdd(camera.direction,-distance);
        camera.update();
    }

    void bind(ShaderProgram shader) {
        int w=Math.max(1,Gdx.graphics.getBackBufferWidth()/4);
        int h=Math.max(1,Gdx.graphics.getBackBufferHeight()/4);
        if (display==null || display.getWidth()!=w || display.getHeight()!=h) {
            if (display!=null) display.dispose();
            display=new RenderTarget(w,h,false);
            captured=null;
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
        if (captured!=display.getColorBufferTexture()) return;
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
        captured=display.getColorBufferTexture();
    }

    @Override public void dispose() {
        if (display!=null) display.dispose();
        lights.dispose();
        slabs.dispose();
        geometry.dispose();
    }
}
