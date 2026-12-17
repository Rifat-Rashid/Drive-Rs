package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.util.Log;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.AndroidGraphics;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.MainActivity;
import com.genius.drivers.physics.*;
import com.genius.drivers.traffic.TrafficSystem;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.DeflaterOutputStream;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in instrumentation. Supply a CSV in app-private files/world-plan.csv:
 * id, enhanced (0/1), X, Z, eye height above ground, yaw, pitch, weather time,
 * race switch, displacement before crossing (metres), optional absolute eye Y.
 * The output is a sequence of length-prefixed UTF-8 JSON, JPEG and zlib RGBA blocks.
 * The extra geometry pass stores static batch ID in RG and view depth in BA (little endian). */
@RunWith(AndroidJUnit4.class)
public final class WorldAuditTest {
    private static final int WIDTH=640, HEIGHT=360, MASK=160;
    private static final String TAG="WorldAudit";

    @Test public void sweep() throws Exception {
        assumeTrue("Set the worldAudit runner option to 1",
                "1".equals(InstrumentationRegistry.getArguments().getString("worldAudit")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        List<String[]> jobs=new ArrayList<>();
        try (BufferedReader file=new BufferedReader(new InputStreamReader(app.openFileInput("world-plan.csv"),"UTF-8"))) {
            for (String line;(line=file.readLine())!=null;) {
                if (!line.trim().isEmpty()) jobs.add(line.trim().split(","));
            }
        }
        assertFalse(jobs.isEmpty());
        Intent intent=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("run","bench");
        try (ActivityScenario<MainActivity> host=ActivityScenario.launch(intent);
             DataOutputStream stream=new DataOutputStream(new BufferedOutputStream(app.openFileOutput("world-audit.bin",0)))) {
            CompletableFuture<Integer> result=new CompletableFuture<>();
            host.onActivity(activity->{
                GLSurfaceView view=(GLSurfaceView)((AndroidGraphics)activity.getGraphics()).getView();
                view.getHolder().setFixedSize(WIDTH,HEIGHT);
                activity.postRunnable(new Runnable() {
                    int index;
                    int resizeFrames;
                    Probe probe;
                    @Override public void run() {
                        try {
                            if (Gdx.graphics.getBackBufferWidth()!=WIDTH || Gdx.graphics.getBackBufferHeight()!=HEIGHT) {
                                if (++resizeFrames>180) throw new AssertionError("Capture surface resize timed out");
                                Gdx.app.postRunnable(this);
                                return;
                            }
                            if (probe==null) probe=new Probe();
                            probe.capture(jobs.get(index),stream);
                            if (++index%16==0 || index==jobs.size()) {
                                stream.flush();
                                Log.i(TAG,index+"/"+jobs.size());
                            }
                            if (index<jobs.size()) Gdx.app.postRunnable(this);
                            else {
                                probe.close();
                                result.complete(index);
                            }
                        } catch (Throwable e) {
                            Log.e(TAG,"At "+jobs.get(index)[0],e);
                            result.completeExceptionally(e);
                        }
                    }
                });
            });
            assertEquals(jobs.size(),result.get(30,TimeUnit.MINUTES).intValue());
        }
    }

    // Access the production streamer only from instrumentation. No special rendering path in the app.
    private static Object field(Object obj,String name) throws ReflectiveOperationException {
        Field f=obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }

    private static final class Probe {
        final DriveRenderer renderer=new DriveRenderer(new TrafficSystem());
        final WorldStream world;
        final DriveCommand controls;
        final VehicleState state;
        final VehiclePhysics physics;
        final FrameBuffer color=new FrameBuffer(Pixmap.Format.RGBA8888,WIDTH,HEIGHT,false);
        final FrameBuffer diagnostic=new FrameBuffer(Pixmap.Format.RGBA8888,MASK,MASK*9/16,true);
        final Bitmap bitmap=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        final ByteBuffer buffer=ByteBuffer.allocateDirect(WIDTH*HEIGHT*4);
        final byte[] aux=new byte[MASK*MASK*9/16*4];
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        final List<?> active,desired;
        final ShaderProgram shader=new ShaderProgram(
                "#version 300 es\nlayout(location=0) in vec3 a_position;uniform mat4 vp;void main(){gl_Position=vp*vec4(a_position,1.0);}",
                "#version 300 es\nprecision highp float;uniform vec2 id;out vec4 color;void main(){"+
                "float d=clamp(floor(20.0/gl_FragCoord.w+0.5),1.,65535.);color=vec4(id,mod(d,256.),floor(d/256.))/255.;}");
        String key="";
        float[] terrain;
        final PerspectiveCamera camera=renderer.camera;
        final com.badlogic.gdx.graphics.profiling.GLProfiler profiler;

        Probe() throws Exception {
            assertTrue(shader.getLog(),shader.isCompiled());
            JsonValue first=new JsonReader().parse(Gdx.files.internal("local/garage.json")).get(0);
            VehicleConfig config=VehicleConfig.read(first);
            controls=new DriveCommand(config);
            state=new VehicleState(config.count);
            physics=new VehiclePhysics(config);
            JsonValue triggers=new JsonReader().parse(Gdx.files.internal("local/circuits/city/trigger.json"));
            String vehicle=first.getString("id");
            physics.setFlagTrigger(triggers.require("cars").require(vehicle).asFloatArray(),
                    triggers.require("bodyLayers").getInt(vehicle));
            renderer.setVehicle(config,"local/geometry/",first.getString("mesh"),first.getString("id"),
                    first.require("size").asFloatArray());
            renderer.bind(physics);
            renderer.resize(WIDTH,HEIGHT);
            world=(WorldStream)field(renderer,"world");
            active=(List<?>)field(world,"active");
            desired=(List<?>)field(world,"desired");
            // GL interception changes execution time. Enable only for call-count comparisons.
            profiler="1".equals(InstrumentationRegistry.getArguments().getString("glStats"))
                    ? new com.badlogic.gdx.graphics.profiling.GLProfiler(Gdx.graphics) : null;
            if (profiler!=null) {
                profiler.setListener(com.badlogic.gdx.graphics.profiling.GLErrorListener.THROWING_LISTENER);
                profiler.enable();
            }
        }

        void close() {
            if (profiler!=null) profiler.disable();
            renderer.bind(null);
            renderer.dispose();
            physics.close();
            shader.dispose();
            diagnostic.dispose();
            color.dispose();
            bitmap.recycle();
        }

        float ground(float x,float z) {
            String cell=WorldStream.cell(x)+"_"+WorldStream.cell(z);
            if (!key.equals(cell)) {
                terrain=Geometry.collision("local/chunks/"+cell+".ter.drz");
                key=cell;
            }
            float nearest=Float.POSITIVE_INFINITY, height=0;
            for (int i=0;i<terrain.length;i+=9) {
                float dx=x-terrain[i],dz=z-terrain[i+2],d=dx*dx+dz*dz;
                if (d<nearest) { nearest=d; height=terrain[i+1]; }
                float ax=terrain[i+3]-terrain[i],az=terrain[i+5]-terrain[i+2];
                float bx=terrain[i+6]-terrain[i],bz=terrain[i+8]-terrain[i+2];
                float det=ax*bz-az*bx;
                if (det==0) continue;
                float u=(dx*bz-dz*bx)/det, v=(dz*ax-dx*az)/det;
                if (u>=0 && v>=0 && u+v<=1.00001f)
                    return (1-u-v)*terrain[i+1]+u*terrain[i+4]+v*terrain[i+7];
            }
            return height;
        }

        void settle(float x,float z) throws Exception {
            long end=System.nanoTime()+15_000_000_000L;
            while (true) {
                assertTrue("No streamed cell",renderer.stream(x,z));
                if (active.size()==desired.size() && active.containsAll(desired)) return;
                if (System.nanoTime()>end) throw new AssertionError("Streaming stalled");
                Thread.sleep(1);
            }
        }

        void orient(float x,float y,float z,float yaw,float pitch) {
            camera.position.set(x,y,-z);
            camera.direction.set(0,0,-1);
            camera.up.set(0,1,0);
            camera.rotate(pitch,1,0,0);
            camera.rotate(-yaw,0,1,0);
            camera.fieldOfView=pitch<-85?105:62;
            camera.update();
            state.x=x; state.y=pitch<-85?y+8:y-4; state.z=z;
        }

        void capture(String[] job,DataOutputStream out) throws Exception {
            float x=Float.parseFloat(job[2]),z=Float.parseFloat(job[3]),above=Float.parseFloat(job[4]);
            float yaw=Float.parseFloat(job[5]),pitch=Float.parseFloat(job[6]),clock=Float.parseFloat(job[7]);
            float travel=Float.parseFloat(job[9]);
            renderer.enhanced=job[1].equals("1");
            renderer.raceRoads(job[8].equals("1"));
            renderer.setWeatherTime(clock);
            long start=System.nanoTime();
            int transientMissing=0;
            if (travel>0) {
                float dx=(float)Math.sin(Math.toRadians(yaw)), dz=(float)Math.cos(Math.toRadians(yaw));
                for (int i=4;i>0;i--) {
                    float px=x-dx*i*travel/4,pz=z-dz*i*travel/4;
                    if (i==4) settle(px,pz);
                    else assertTrue(renderer.stream(px,pz));
                    if (!world.loaded(px,pz)) transientMissing++;
                    orient(px,Math.max(9,ground(px,pz))+above,pz,yaw,pitch);
                    renderer.draw(state,controls,0,false);
                }
            }
            settle(x,z);
            float y=job.length>10?Float.parseFloat(job[10]):Math.max(9,ground(x,z))+above;
            orient(x,y,z,yaw,pitch);
            long ready=System.nanoTime();
            if (profiler!=null) profiler.reset();
            renderer.draw(state,controls,0,false);
            int w=Gdx.graphics.getBackBufferWidth(), h=Gdx.graphics.getBackBufferHeight();
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER,color.getFramebufferHandle());
            GLES30.glBlitFramebuffer(0,0,w,h,0,HEIGHT,WIDTH,0,GLES30.GL_COLOR_BUFFER_BIT,GLES30.GL_LINEAR);
            color.bind();
            read(WIDTH,HEIGHT);
            bitmap.copyPixelsFromBuffer(buffer);
            bitmap.setHasAlpha(false);
            long rendered=System.nanoTime();
            FrameBuffer.unbind();
            JSONObject data=new JSONObject().put("id",job[0]).put("x",x).put("y",camera.position.y).put("z",z)
                    .put("yaw",yaw).put("pitch",pitch).put("fov",camera.fieldOfView).put("far",camera.far)
                    .put("enhanced",renderer.enhanced).put("weather",clock).put("race",job[8].equals("1"))
                    .put("width",w).put("height",h).put("transientMissing",transientMissing)
                    .put("prepareMs",(ready-start)*1e-6).put("drawReadMs",(rendered-ready)*1e-6);
            if (profiler!=null) {
                data.put("calls",profiler.getCalls()).put("draws",profiler.getDrawCalls())
                        .put("textures",profiler.getTextureBindings()).put("vertices",profiler.getVertexCount().total);
                if ("1".equals(InstrumentationRegistry.getArguments().getString("terrainStats")))
                    data.put("occluded",field(field(renderer,"draws"),"occluded"));
            }
            geometry(data);
            int gl=Gdx.gl.glGetError();
            if (gl!=0) throw new AssertionError("GL error "+gl);
            block(out,data.toString().getBytes("UTF-8"));
            bytes.reset();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,90,bytes));
            out.writeInt(bytes.size());
            bytes.writeTo(out);
            bytes.reset();
            try (DeflaterOutputStream zip=new DeflaterOutputStream(bytes)) { zip.write(aux); }
            out.writeInt(bytes.size());
            bytes.writeTo(out);
        }

        static void block(DataOutputStream out,byte[] data) throws IOException {
            out.writeInt(data.length);
            out.write(data);
        }

        void read(int w,int h) {
            buffer.clear();
            Gdx.gl.glReadPixels(0,0,w,h,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,buffer);
            buffer.rewind();
        }

        // Reproject the static geometry separately. IDs refer to cell, layer and batch order.
        // This deliberately excludes actors, alpha cutout tests, wind and post processing.
        void geometry(JSONObject data) throws Exception {
            diagnostic.begin();
            GL20 gl=Gdx.gl;
            gl.glDisable(GL20.GL_BLEND);
            gl.glDisable(GL20.GL_DITHER);
            gl.glEnable(GL20.GL_DEPTH_TEST);
            gl.glDepthMask(true);
            gl.glClearColor(0,0,0,0);
            gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
            shader.bind();
            shader.setUniformMatrix("vp",camera.combined);
            Map<Geometry,String> ids=new IdentityHashMap<>();
            for (Object tile:active) {
                String k=field(tile,"x")+"_"+field(tile,"z");
                data.accumulate("loaded",k);
                ids.put((Geometry)field(tile,"geometry"),k+"/world");
                ids.put((Geometry)field(tile,"overlay"),k+"/structure");
            }
            ArrayList<String> refs=new ArrayList<>();
            refs.add("background");
            for (Geometry model:world.visible) {
                int number=0;
                for (Geometry.Part p:model.parts) {
                    number++;
                    if (!camera.frustum.boundsInFrustum(p.bounds)) continue;
                    if (renderer.enhanced && !DriveRenderer.insideDetailRange(camera.position,p.bounds)) continue;
                    if ((p.flags&1)!=0) gl.glDisable(GL20.GL_CULL_FACE);
                    else gl.glEnable(GL20.GL_CULL_FACE);
                    int id=refs.size();
                    refs.add(ids.get(model)+"/"+number);
                    shader.setUniformf("id",id&255,id>>8);
                    p.mesh.render(shader,GL20.GL_TRIANGLES);
                }
            }
            read(MASK,MASK*9/16);
            buffer.get(aux);
            BitSet visible=new BitSet();
            for (int i=0;i<aux.length;i+=4) visible.set((aux[i]&255)+256*(aux[i+1]&255));
            JSONObject catalog=new JSONObject();
            for (int i=visible.nextSetBit(1);i>=0;i=visible.nextSetBit(i+1))
                catalog.put(String.valueOf(i),refs.get(i));
            data.put("batches",catalog);
            gl.glEnable(GL20.GL_CULL_FACE);
            gl.glEnable(GL20.GL_DITHER);
            diagnostic.end();
        }
    }
}
