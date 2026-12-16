package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.GLOnlyTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** Player occupants and headlight volumes. All resources belong to the GL thread. */
public final class Showcase implements Disposable {
    private static final String BASE = "local/showcase/";
    private final JsonValue cars = new JsonReader().parse(Gdx.files.internal(BASE+"showcase.json"));
    private final Matrix4 world = new Matrix4(), inverse = new Matrix4(), seat = new Matrix4();
    private final Vector3 eye = new Vector3();
    private String selected;
    private Geometry driver, bulbs;
    private boolean occupied;
    private Beam[] beams;
    private Mesh cone;
    private ShaderProgram light, glow;
    private Texture noise, background;
    private float[] emission;
    private float elapsed;

    private static final class Beam {
        final Matrix4 pose;
        final float radius, inside, outside, noise;
        final boolean cap;

        Beam(JsonValue data) {
            pose = new Matrix4(data.get("transform").asFloatArray());
            radius = data.getFloat("radius");
            inside = data.getFloat("inside");
            outside = data.getFloat("outside");
            noise = data.getFloat("noise");
            cap = data.getBoolean("cap");
        }
    }

    public void select(String carId) {
        if (carId.equals(selected)) return;
        releaseCar();
        selected = carId;
        JsonValue car = cars.get(carId);
        if (car==null) return;
        occupied = car.has("driver");
        if (occupied) {
            seat.set(car.get("driver").asFloatArray());
            if (driver==null) driver = new Geometry(BASE,"driver.drz");
        }
        if (car.has("emission")) emission = car.get("emission").asFloatArray();
        JsonValue list = car.get("beams");
        beams = new Beam[list.size];
        int i = 0;
        for (JsonValue b : list) beams[i++] = new Beam(b);
    }

    /** Render with the vehicle's opaque pass, before its transparent windows. */
    public void drawDriver(ShaderProgram shader, Matrix4 carPose, boolean depthOnly) {
        if (!occupied) return;
        shader.setUniformMatrix("u_model",world.set(carPose).mul(seat));
        if (!depthOnly) shader.setUniformi("u_mode",0);
        for (Geometry.Part part : driver.parts) {
            if (!depthOnly) part.texture.bind(0);
            part.mesh.render(shader,GL20.GL_TRIANGLES);
        }
    }

    private static ShaderProgram program(String name) {
        ShaderProgram shader = new ShaderProgram(Gdx.files.internal(BASE+name+".vert"),
                Gdx.files.internal(BASE+name+".frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        return shader;
    }

    /** Render after the vehicle with depth testing still enabled. */
    public void drawLights(PerspectiveCamera camera, Matrix4 carPose, int hour) {
        if (beams==null || beams.length==0 || (hour>=8 && hour<=18)) return;
        if (light==null) {
            light = program("beam");
            noise = new Texture(Gdx.files.internal(BASE+"noise.png"));
            noise.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        if (cone==null) {
            JsonValue spec = cars.get(selected).get("beams").child;
            cone = cone(spec.getInt("sides"),spec.getInt("segments"));
        }
        GL20 gl = Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFunc(GL20.GL_ONE,GL20.GL_ONE);
        if (emission!=null) {
            if (glow==null) glow = program("lamp");
            if (bulbs==null) bulbs = new Geometry(BASE,selected+".drz");
            glow.bind();
            glow.setUniformMatrix("u_viewProjection",camera.combined);
            glow.setUniformMatrix("u_pose",carPose);
            glow.setUniformi("u_image",0);
            glow.setUniform3fv("u_emission",emission,0,3);
            // Emissive surfaces can share the exact triangles of the opaque pass.
            gl.glDepthFunc(GL20.GL_LEQUAL);
            for (Geometry.Part part : bulbs.parts) {
                part.texture.bind(0);
                part.mesh.render(glow,GL20.GL_TRIANGLES);
            }
            gl.glDepthFunc(GL20.GL_LESS);
        }
        // The surface pass writes display RGB. Read those colors in the beam shader
        // so light is added in linear space even on a non-sRGB default framebuffer.
        int w = Gdx.graphics.getBackBufferWidth(), h = Gdx.graphics.getBackBufferHeight();
        if (background==null || background.getWidth()!=w || background.getHeight()!=h) {
            if (background!=null) background.dispose();
            background = new Texture(new GLOnlyTextureData(w,h,0,GL20.GL_RGBA,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE) {
                @Override public boolean isManaged() { return true; }
            });
        }
        background.bind(1);
        gl.glCopyTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,0,0,w,h);
        gl.glDisable(GL20.GL_CULL_FACE);
        elapsed += Gdx.graphics.getDeltaTime();
        light.bind();
        light.setUniformMatrix("u_viewProjection",camera.combined);
        light.setUniformi("u_noise",0);
        light.setUniformi("u_background",1);
        noise.bind(0);
        light.setUniformf("u_time",elapsed);
        for (Beam b : beams) {
            world.set(carPose).mul(b.pose);
            eye.set(camera.position).mul(inverse.set(world).inv());
            light.setUniformMatrix("u_world",world);
            light.setUniformf("u_eye",eye);
            light.setUniformf("u_lamp",b.radius,b.inside,b.outside,b.noise);
            cone.render(light,GL20.GL_TRIANGLES,0,cone.getNumIndices()-(b.cap?0:capIndices));
        }
        gl.glEnable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    private int capIndices;

    /** A unit ring at each station, plus the inlet disk. The shader applies the radii. */
    private Mesh cone(int sides, int segments) {
        int last = segments+1;
        int rim = (last+1)*sides;
        float[] positions = new float[(rim+sides+1)*3];
        capIndices = sides*3;
        short[] indices = new short[last*sides*6+capIndices];
        int p = 0, q = 0;
        for (int i=0; i<=last+1; i++) {
            for (int k=0; k<sides; k++) {
                double angle = 2 * Math.PI * k / sides;
                positions[p++] = (float)Math.cos(angle);
                positions[p++] = (float)Math.sin(angle);
                positions[p++] = i>last ? -1f : i/(float)last;
                int a = i*sides+k, b = i*sides+(k+1)%sides;
                // Lamp transforms include the change of handedness into the render frame.
                if (i<last) {
                    indices[q++] = (short)a;
                    indices[q++] = (short)(a+sides);
                    indices[q++] = (short)b;
                    indices[q++] = (short)b;
                    indices[q++] = (short)(a+sides);
                    indices[q++] = (short)(b+sides);
                } else if (i>last) {
                    indices[q++] = (short)(rim+sides);
                    indices[q++] = (short)a;
                    indices[q++] = (short)b;
                }
            }
        }
        positions[positions.length-1] = -1f;
        Mesh m = new Mesh(true,positions.length/3,indices.length,VertexAttribute.Position());
        m.setVertices(positions);
        m.setIndices(indices);
        return m;
    }

    private void releaseCar() {
        if (bulbs!=null) bulbs.dispose();
        if (cone!=null) cone.dispose();
        occupied = false;
        bulbs = null;
        emission = null;
        cone = null;
        beams = null;
    }

    @Override public void dispose() {
        releaseCar();
        if (driver!=null) driver.dispose();
        if (light!=null) light.dispose();
        if (glow!=null) glow.dispose();
        if (noise!=null) noise.dispose();
        if (background!=null) background.dispose();
    }
}
