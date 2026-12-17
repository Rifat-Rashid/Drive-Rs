package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Debug;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.profiling.GLErrorListener;
import com.badlogic.gdx.graphics.profiling.GLProfiler;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.MainActivity;
import com.genius.drivers.physics.*;
import com.genius.drivers.traffic.TrafficSystem;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in A/B probe. The CSV specifies a ground anchor, heading, camera
 * lift, pitch and clock. The bench hosts the real outdoor renderer without opening a save. */
@RunWith(AndroidJUnit4.class)
public final class RoadRenderingTest {
    @Test public void views() throws Exception {
        assumeTrue("Supply a private road-views.csv and set roadViews=1",
                "1".equals(InstrumentationRegistry.getArguments().getString("roadViews")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        List<String[]> jobs=new ArrayList<>();
        try (BufferedReader file=new BufferedReader(new InputStreamReader(app.openFileInput("road-views.csv")))) {
            for (String row;(row=file.readLine())!=null;) jobs.add(row.split(","));
        }
        assertFalse(jobs.isEmpty());
        Intent bench=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> host=ActivityScenario.launch(bench);
             PrintWriter out=new PrintWriter(app.openFileOutput("road-results.jsonl",0))) {
            CompletableFuture<Void> done=new CompletableFuture<>();
            host.onActivity(activity->activity.postRunnable(new Runnable() {
                Probe probe;
                int index;
                @Override public void run() {
                    try {
                        if (probe==null) probe=new Probe();
                        out.println(probe.capture(app,jobs.get(index)));
                        assertFalse(out.checkError());
                        if ("1".equals(InstrumentationRegistry.getArguments().getString("shadowMotion")))
                            probe.shadowMotion(app,jobs.get(index)[0]);
                        if (++index<jobs.size()) Gdx.app.postRunnable(this);
                        else {
                            probe.close();
                            done.complete(null);
                        }
                    } catch (Throwable e) { done.completeExceptionally(e); }
                }
            }));
            done.get(140,TimeUnit.SECONDS);
        }
    }

    private static Object field(Object object,String name) throws ReflectiveOperationException {
        Field f=object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(object);
    }

    private static final class Probe {
        final int width=Gdx.graphics.getBackBufferWidth(), height=Gdx.graphics.getBackBufferHeight();
        final ByteBuffer pixels=ByteBuffer.allocateDirect(width*height*4);
        final byte[] top=new byte[width*4],bottom=new byte[width*4];
        final Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        final DriveRenderer renderer=new DriveRenderer(new TrafficSystem());
        final PerspectiveCamera camera=renderer.camera;
        final GLProfiler profiler=new GLProfiler(Gdx.graphics);
        final WorldStream world;
        final List<?> active,desired;
        final VehiclePhysics scene;
        final DriveCommand controls;
        final WeatherCycle weather;
        final JsonValue materials;
        float clearance;

        Probe() throws Exception {
            JsonReader reader=new JsonReader();
            materials=reader.parse(Gdx.files.internal("local/road-detail/index.json"));
            JsonValue car=reader.parse(Gdx.files.internal("local/garage.json")).get(0);
            String id=car.getString("id");
            VehicleConfig body=VehicleConfig.read(car);
            for (int i=0;i<body.count;i++) clearance=Math.max(clearance,
                    body.radius[i]-body.wheelY[i]+body.suspensionDistance[i]);
            controls=new DriveCommand(body);
            scene=new VehiclePhysics(body);
            JsonValue triggers=reader.parse(Gdx.files.internal("local/circuits/city/trigger.json"));
            scene.setFlagTrigger(triggers.require("cars").require(id).asFloatArray(),
                    triggers.require("bodyLayers").getInt(id));
            renderer.setVehicle(body,"local/geometry/",car.getString("mesh"),id,car.require("size").asFloatArray());
            renderer.bind(scene);
            renderer.resize(width,height);
            renderer.holdWeather=true;
            world=(WorldStream)field(renderer,"world");
            desired=(List<?>)field(world,"desired");
            active=(List<?>)field(world,"active");
            weather=(WeatherCycle)field(renderer,"weather");
            profiler.setListener(GLErrorListener.THROWING_LISTENER);
            image.setHasAlpha(false);
        }

        void close() {
            renderer.bind(null);
            renderer.dispose();
            scene.close();
            image.recycle();
        }

        // Reflection lets the identical test APK measure a build before these controls existed.
        void select(String mode) throws Exception {
            renderer.enhanced=!mode.equals("legacy");
            if (!renderer.enhanced) return;
            LandscapeSettings scenery=renderer.landscape;
            scenery.enabled=!mode.equals("previousLandscape");
            scenery.terrain=!mode.equals("bare");
            scenery.trees=!mode.equals("bare");
            scenery.wind=!mode.equals("still");
            scenery.interaction=!mode.equals("still");
            scenery.grass=mode.equals("low") ? LandscapeSettings.LOW :
                    mode.equals("medium") ? LandscapeSettings.MEDIUM : LandscapeSettings.HIGH;
            Object roads=field(renderer,"roads");
            for (String key:new String[]{"enabled","detail","wear","visibleWetness","wetGrip"})
                roads.getClass().getField(key).setBoolean(roads,!mode.equals(key));
            roads.getClass().getField("reflections").setInt(roads,mode.equals("sky")?0:mode.equals("local")?1:2);
        }

        long settle(float x,float y,float z,float yaw) throws Exception {
            long start=System.nanoTime();
            long until=System.nanoTime()+15_000_000_000L;
            while (true) {
                assertTrue(renderer.stream(x,z));
                if (active.size()==desired.size() && active.containsAll(desired)) break;
                if (System.nanoTime()>until) throw new AssertionError("Road view streaming stalled");
                Thread.sleep(1);
            }
            assertTrue(world.loaded(x,z));
            long nanos=System.nanoTime()-start;
            scene.reset(x,y+clearance,z,yaw);
            // Use real suspension hits so the renderer can fit its local wet reflection plane.
            for (int step=0;step<150;step++) scene.step(controls);
            return nanos;
        }

        JSONObject foliage() throws Exception {
            CloseFoliage f=(CloseFoliage)field(renderer,"foliage");
            if (f==null) return null;
            return new JSONObject().put("trees",f.treeInstances).put("treeDraws",f.treeDraws)
                    .put("treeTriangles",f.treeTriangles).put("patches",f.grassPatches)
                    .put("roots",f.grassRoots).put("grassDraws",f.grassDraws)
                    .put("grassTriangles",f.grassTriangles).put("pending",f.grassPending)
                    .put("quality",renderer.landscape.grass).put("enabled",renderer.landscape.enabled);
        }

        void draw() {
            // This probe ends at the scene, with no subsequent depth-tested overlays.
            renderer.drawDriving(scene.state(),controls,0,false,false,true);
        }

        // Fixed camera and raster sample. Advancing only the weather clock within one GL frame
        // keeps the eight-sample camera jitter from disguising steps in the tree shadows.
        void shadowMotion(Context app, String id) throws IOException {
            GL20 gl = Gdx.gl;
            int w = Math.min(960, width), h = Math.min(420, height);
            byte[] rgba = new byte[w * h * 4], light = new byte[(w / 2) * (h / 2)];
            renderer.holdWeather = false;
            try (DataOutputStream file = new DataOutputStream(new BufferedOutputStream(
                    app.openFileOutput("shadow-" + id + ".bin", 0)))) {
                file.writeInt(w / 2);
                file.writeInt(h / 2);
                for (int i = 0; i < 204; ++i) {
                    renderer.advanceWeather(1f / 60f);
                    long start = System.nanoTime();
                    draw();
                    gl.glFinish();
                    long duration = System.nanoTime() - start;
                    if (i < 24) continue;
                    pixels.clear();
                    gl.glReadPixels((width-w)/2, (height-h)/4, w, h,
                            GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, pixels);
                    pixels.get(rgba);
                    int cursor = 0;
                    for (int y = h/2-1; y >= 0; --y) for (int x = 0; x < w/2; ++x) {
                        int p = 8 * (y * w + x);
                        light[cursor++] = (byte)(((rgba[p]&255) + 2*(rgba[p+1]&255) + (rgba[p+2]&255))/4);
                    }
                    file.writeLong(duration);
                    file.write(light);
                }
                assertEquals(GL20.GL_NO_ERROR, gl.glGetError());
            } finally {
                renderer.holdWeather = true;
            }
        }

        // Inspect only after the independent timing and call-count passes. The old
        // renderer has no RoadFinish object. Keep its original measurements valid.
        JSONObject finish(Object road) throws Exception {
            Object shared;
            try { shared=field(road,"finish"); }
            catch (NoSuchFieldException before) { return null; }
            JSONObject options=new JSONObject(), maps=new JSONObject();
            for (String key:new String[]{"enabled","detail","wear","wet","reflections","anisotropy"})
                options.put(key,field(shared,key));
            String extension="GL_EXT_texture_filter_anisotropic";
            String names=Gdx.gl.glGetString(GL20.GL_EXTENSIONS);
            assertNotNull(names);
            boolean advertised=Arrays.asList(names.split("\\s+")).contains(extension);
            options.put("anisotropicExtension",advertised)
                    .put("gdxAdvertised",Gdx.graphics.supportsExtension(extension))
                    .put("gdxMaxAnisotropy",Texture.getMaxAnisotropicFilterLevel());
            if (advertised) {
                FloatBuffer value=BufferUtils.newFloatBuffer(1);
                Gdx.gl.glGetFloatv(0x84ff,value); // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
                options.put("glMaxAnisotropy",value.get(0));
                int sampler=((int[])field(shared,"sampler"))[0];
                if (sampler!=0) {
                    value.clear();
                    Gdx.gl30.glGetSamplerParameterfv(sampler,0x84fe,value); // GL_TEXTURE_MAX_ANISOTROPY_EXT
                    options.put("samplerAnisotropy",value.get(0));
                }
            }
            assertEquals(GL20.GL_NO_ERROR,Gdx.gl.glGetError());
            for (String key:new String[]{"aggregate","weathering"}) {
                Texture tex=(Texture)field(shared,key);
                if (tex==null) continue;
                Object format=tex.getTextureData() instanceof CityTexture
                        ?field(tex.getTextureData(),"format"):tex.getTextureData().getFormat().name();
                maps.put(key,new JSONArray().put(tex.getWidth()).put(tex.getHeight())
                        .put(tex.getTextureData().useMipMaps()).put(format));
            }
            return options.put("textures",maps);
        }

        JSONObject capture(Context app,String[] row) throws Exception {
            String id=row[0];
            assertTrue(id.matches("[a-z0-9_]+"));
            float x=Float.parseFloat(row[1]),y=Float.parseFloat(row[2]),z=Float.parseFloat(row[3]);
            float yaw=Float.parseFloat(row[4]),lift=Float.parseFloat(row[5]),pitch=Float.parseFloat(row[6]);
            float clock=Float.parseFloat(row[7]);
            select(row[8]);
            renderer.setWeatherTime(clock);
            long streamNanos=settle(x,y,z,yaw);
            double heading=Math.toRadians(yaw);
            camera.position.set(x+3.4f*(float)Math.sin(heading),y+lift,-z-3.4f*(float)Math.cos(heading));
            camera.direction.set(0,0,-1);
            camera.up.set(0,1,0);
            camera.rotate(pitch,1,0,0);
            camera.rotate(-yaw,0,1,0);
            camera.fieldOfView=58;
            camera.update();
            for (int i=0;i<12;i++) draw();
            CloseFoliage foliage=(CloseFoliage)field(renderer,"foliage");
            int extra=0;
            while (foliage!=null && foliage.grassPending>0 && extra<80) {
                draw();
                extra++;
            }
            GL20 gl=Gdx.gl;
            gl.glFinish();
            JSONArray completed=new JSONArray(),submitted=new JSONArray();
            for (int i=0;i<24;i++) {
                long begin=System.nanoTime();
                draw();
                long queued=System.nanoTime();
                gl.glFinish();
                long end=System.nanoTime();
                submitted.put(queued-begin);
                completed.put(end-begin);
            }
            assertEquals(GL20.GL_NO_ERROR,gl.glGetError());
            pixels.clear();
            gl.glReadPixels(0,0,width,height,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,pixels);
            // GL starts at the lower left. Deliver upright lossless screenshots.
            for (int i=0;i<height/2;i++) {
                int a=i*top.length,b=(height-1-i)*top.length;
                pixels.position(a); pixels.get(bottom);
                pixels.position(b); pixels.get(top);
                pixels.position(a); pixels.put(top);
                pixels.position(b); pixels.put(bottom);
            }
            pixels.rewind();
            image.copyPixelsFromBuffer(pixels);
            try (OutputStream output=app.openFileOutput("road-"+id+".png",0)) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,output));
            }
            assertEquals(GL20.GL_NO_ERROR,gl.glGetError());
            long previousColorOnly=renderer.colorOnlyFrames();
            profiler.enable();
            try {
                profiler.reset();
                draw();
            } finally { profiler.disable(); }
            JSONObject details=new JSONObject(),batches=new JSONObject();
            WorldDrawList draws=(WorldDrawList)field(renderer,"draws");
            for (WorldDrawList.Pass pass:draws.passes) for (int i=0;i<pass.size;i++) {
                String name=pass.get(i).part.name;
                JsonValue material=materials.get(name);
                if (material==null) continue;
                String key=material.getString("image");
                batches.put(key,batches.optInt(key)+1);
            }
            JSONObject settings=null;
            if (renderer.enhanced) {
                Object road=field(field(renderer,"lighting"),"road");
                settings=finish(road);
                Map<?,?> maps=(Map<?,?>)field(field(road,"output"),"images");
                for (Map.Entry<?,?> entry:maps.entrySet()) {
                    Texture tex=(Texture)entry.getValue();
                    details.put(entry.getKey().toString(),new JSONArray().put(tex.getWidth()).put(tex.getHeight())
                            .put(tex.getTextureData().useMipMaps()).put(tex.getTextureData().getFormat()));
                }
            }
            VehicleState s=scene.state();
            // GLProfiler does not count the instances of a shared index buffer.
            // Record the actual work separately from its raw index count.
            Highlands terrain=(Highlands)field(renderer,"highlands");
            return new JSONObject().put("id",id).put("width",width).put("height",height)
                    .put("colorOnly",renderer.colorOnlyFrames()>previousColorOnly)
                    .put("mountainDraws",terrain==null?0:terrain.submittedDraws)
                    .put("mountainTriangles",terrain==null?0:terrain.submittedTriangles)
                    .put("renderer",gl.glGetString(GL20.GL_RENDERER)).put("gl",gl.glGetString(GL20.GL_VERSION))
                    .put("eye",new JSONArray().put(camera.position.x).put(camera.position.y).put(-camera.position.z))
                    .put("yaw",yaw).put("pitch",pitch).put("fov",camera.fieldOfView).put("clock",clock)
                    .put("wet",weather.wet).put("rain",weather.rain).put("night",weather.night)
                    .put("vehicle",field(renderer.cockpit,"vehicle")).put("wheelLayers",new JSONArray(s.hitLayer))
                    .put("cells",active.size()).put("draws",profiler.getDrawCalls()).put("calls",profiler.getCalls())
                    .put("bindings",profiler.getTextureBindings()).put("indices",profiler.getVertexCount().total)
                    .put("roadBatches",batches).put("roadTextures",details).put("pssKiB",Debug.getPss())
                    .put("finish",settings).put("foliage",foliage())
                    .put("streamNanos",streamNanos).put("extraWarmup",extra)
                    .put("submitNs",submitted).put("finishNs",completed).put("mode",row[8]);
        }
    }
}
