package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.GLOnlyTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix3;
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
    private final Matrix3 carAxes = new Matrix3();
    private final Vector3 leftLamp = new Vector3(), rightLamp = new Vector3();
    private String selected;
    private Geometry driver, bulbs;
    private boolean occupied;
    private Beam[] beams;
    private Mesh cone;
    private ShaderProgram light, glow, drivingGlow;
    private Texture noise, background;
    private float[] emission;
    private Lens lens;
    private float elapsed;

    // Six models have projector transforms but no separate emission mesh.
    // Centres are the measured intersections with the actual lens faces in
    // render metres. Use the material as a second mask, never light bodywork.
    static final class Lens {
        final int material;
        final float x,y,z,radius;

        private Lens(int material,float x,float y,float z,float radius) {
            this.material=material;
            this.x=x;
            this.y=y;
            this.z=z;
            this.radius=radius;
        }

        static Lens forCar(String id) {
            switch (id) {
                case "Tractor": return new Lens(0,.139f,-.112f,-1.618f,.045f);
                case "Audi_TT_Quattro_RS": return new Lens(2,.573f,.009f,-1.819f,.041f);
                case "NISSAN180sx": return new Lens(0,.519f,-.043f,-2.024f,.059f);
                case "VeyronSS": return new Lens(2,.582f,-.073f,-2.058f,.032f);
                case "PaganiHuayra": return new Lens(2,.668f,.055f,-1.952f,.032f);
                case "LaFerrari": return new Lens(4096,.753f,-.049f,-1.884f,.032f);
                default: return null;
            }
        }
    }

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
        else lens=Lens.forCar(carId);
        JsonValue list = car.get("beams");
        beams = new Beam[list.size];
        int i = 0;
        for (JsonValue b : list) {
            Beam beam = beams[i] = new Beam(b);
            // Some models have an additional inboard pair. Use the outer lamps
            // for the road pattern, independent of the ordering of the meshes.
            float x=beam.pose.val[Matrix4.M03];
            if (i==0 || x<leftLamp.x) beam.pose.getTranslation(leftLamp);
            if (i==0 || x>rightLamp.x) beam.pose.getTranslation(rightLamp);
            i++;
        }
    }

    private float intensity(float power) {
        return beams==null || beams.length==0 ? 0 : power;
    }

    boolean project(Headlamps lights,Matrix4 carPose,float power) {
        return lights.aim(carPose,leftLamp,rightLamp,intensity(power));
    }

    void bindHeadlights(ShaderProgram shader,Matrix4 carPose,float power) {
        power=intensity(power);
        shader.setUniformf("u_headlights",power);
        if (power<=0) return;
        Headlamps.projection(shader);
        shader.setUniformi("u_lensMode",lens==null ? -1 : lens.material);
        if (lens!=null) shader.setUniformf("u_lens",lens.x,lens.y,lens.z,lens.radius);
        shader.setUniformMatrix("u_carAxes",carAxes.set(carPose));
        shader.setUniformf("u_leftLamp",leftLamp);
        shader.setUniformf("u_rightLamp",rightLamp);
    }

    private void emit(ShaderProgram lamp, PerspectiveCamera camera, Matrix4 carPose, float power) {
        if (bulbs==null) bulbs = new Geometry(BASE,selected+".drz");
        lamp.bind();
        lamp.setUniformMatrix("u_viewProjection",camera.combined);
        lamp.setUniformMatrix("u_pose",carPose);
        lamp.setUniformi("u_image",0);
        lamp.setUniformf("u_emission",power*emission[0],power*emission[1],power*emission[2]);
        // Emissive surfaces can share the exact triangles of the opaque pass.
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        for (Geometry.Part part : bulbs.parts) {
            part.texture.bind(0);
            part.mesh.render(lamp,GL20.GL_TRIANGLES);
        }
        Gdx.gl.glDepthFunc(GL20.GL_LESS);
    }

    /** Enhanced driving lights the road in the surface pass. Only the lenses
     * need additive blending here, without copying the full back buffer. */
    void drawBulbs(PerspectiveCamera camera,Matrix4 carPose,float power) {
        if (emission==null || power<=0) return;
        if (drivingGlow==null) drivingGlow=program("shaders/drivingLamp");
        GL20 gl=Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFunc(GL20.GL_ONE,GL20.GL_ONE);
        emit(drivingGlow,camera,carPose,power);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    /** Render with the vehicle's opaque pass, before its transparent windows. */
    void drawDriver(ShaderProgram shader, Matrix4 carPose, ShadowBatch depth) {
        if (!occupied) return;
        world.set(carPose).mul(seat);
        if (depth!=null) {
            for (Geometry.Part part:driver.parts) depth.add(part,world);
            return;
        }
        shader.setUniformMatrix("u_model",world);
        shader.setUniformi("u_mode",0);
        for (Geometry.Part part : driver.parts) {
            part.texture.bind(0);
            part.mesh.render(shader,GL20.GL_TRIANGLES);
        }
    }

    private static ShaderProgram program(String path) {
        ShaderProgram shader = new ShaderProgram(Gdx.files.internal(path+".vert"),
                Gdx.files.internal(path+".frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        return shader;
    }

    /** Render after the vehicle with depth testing still enabled. */
    public void drawLights(PerspectiveCamera camera, Matrix4 carPose, int hour) {
        if (beams==null || beams.length==0 || (hour>=8 && hour<=18)) return;
        if (light==null) {
            light = program(BASE+"beam");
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
            if (glow==null) glow=program(BASE+"lamp");
            emit(glow,camera,carPose,1);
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
        lens = null;
        cone = null;
        beams = null;
    }

    @Override public void dispose() {
        releaseCar();
        if (driver!=null) driver.dispose();
        if (light!=null) light.dispose();
        if (glow!=null) glow.dispose();
        if (drivingGlow!=null) drivingGlow.dispose();
        if (noise!=null) noise.dispose();
        if (background!=null) background.dispose();
    }
}
