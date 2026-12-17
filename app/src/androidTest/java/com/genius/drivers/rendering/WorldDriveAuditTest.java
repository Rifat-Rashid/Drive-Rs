package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.android.AndroidGraphics;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.MainActivity;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.world.DriveView;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Unsaved driving audit. AndroidGraphics posts these callbacks just before
 * the next game frame, so samples describe the most recent completed render. */
@RunWith(AndroidJUnit4.class)
public final class WorldDriveAuditTest {
    @Test public void drive() throws Exception {
        assumeTrue("Set worldDrive to 1", "1".equals(
                InstrumentationRegistry.getArguments().getString("worldDrive")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        List<String[]> plan=new ArrayList<>();
        try (BufferedReader in=new BufferedReader(new InputStreamReader(app.openFileInput("drives.csv")))) {
            for (String row;(row=in.readLine())!=null;) plan.add(row.split(","));
        }
        assertFalse(plan.isEmpty());
        Map<String,?> profile=app.getSharedPreferences("driving-v1",0).getAll();
        // The grove preview starts the Huayra with no traffic, no scripted
        // steering or throttle and no persisted progression or camera settings.
        Intent start=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","grove").putExtra("weather",42f);
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(start);
             PrintWriter trace=new PrintWriter(app.openFileOutput("drive-frames.csv",0))) {
            Audit audit=new Audit(app,plan,trace);
            activity.onActivity(host->{
                audit.surface=(GLSurfaceView)((AndroidGraphics)host.getGraphics()).getView();
                host.postRunnable(audit);
            });
            audit.done.get(210,TimeUnit.SECONDS);
            for (CompletableFuture<Void> shot:audit.shots) shot.get(15,TimeUnit.SECONDS);
            assertFalse(trace.checkError());
        }
        assertEquals(profile,app.getSharedPreferences("driving-v1",0).getAll());
    }

    private static Field field(Object target,String name) throws Exception {
        Field field=target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object get(Object target,String name) throws Exception {
        return field(target,name).get(target);
    }

    private static final class Audit implements Runnable {
        final Context app;
        final List<String[]> plan;
        final PrintWriter trace;
        final CompletableFuture<Void> done=new CompletableFuture<>();
        final List<CompletableFuture<Void>> shots=new ArrayList<>();
        final Handler main=new Handler(Looper.getMainLooper());
        GLSurfaceView surface;
        Object game,orbit;
        Field step;
        DriveView keys;
        DriveRenderer renderer;
        WeatherCycle weather;
        WorldStream world;
        VehicleState car;
        String id;
        long last;
        int index,start;
        float target,originX,originZ;
        boolean city,ready,orbiting,captured;

        Audit(Context app,List<String[]> plan,PrintWriter trace) {
            this.app=app;
            this.plan=plan;
            this.trace=trace;
            trace.println("id,step,ns,x,y,z,vx,vy,vz,grounded,paved,loaded,throttle,orbit,cockpit,mirror,rain,wet,night,gl,width,height,roots,patches,pending,trees,foliageTriangles,grassBuildNs,grassUploadNs");
        }

        // Exercise the level-one city course with its ordinary requirements,
        // loading screen, vehicle, collision geometry and event state machine.
        void enterCity() throws Exception {
            JsonValue item=new JsonReader().parse(Gdx.files.internal("local/circuits/city/CITY_DRIFT_1/event.json"));
            Class<?> type=field(game,"city").getType();
            Constructor<?> ctor=type.getDeclaredConstructor(JsonValue.class,JsonValue.class,int.class);
            ctor.setAccessible(true);
            int car=(int)get(game,"selected");
            Object session=ctor.newInstance(item,get(game,"vehicles"),car);
            Method enter=type.getDeclaredMethod("enter",PlayerProgress.class);
            enter.setAccessible(true);
            assertTrue((boolean)enter.invoke(session,get(game,"progress")));
            field(game,"city").set(game,session);
            Method load=game.getClass().getDeclaredMethod("loadVehicle",int.class);
            load.setAccessible(true);
            load.invoke(game,car);
        }

        void begin(String[] row) throws Exception {
            id=row[0];
            assertTrue(id.matches("[a-z0-9_]+"));
            Log.i("WorldDrive","Start "+id);
            city=id.equals("city");
            target=Float.parseFloat(row[6]);
            renderer.holdWeather=true;
            renderer.setWeatherTime(Float.parseFloat(row[5]));
            if (row.length>7) {
                int preset=Integer.parseInt(row[7]);
                assertTrue(preset>=-1 && preset<=LandscapeSettings.HIGH);
                renderer.landscape.enabled=preset>=0;
                renderer.landscape.grass=preset<0?LandscapeSettings.HIGH:preset;
            }
            Object options=get(game,"options");
            field(options,"cockpit").setBoolean(options,false);
            if (city) {
                assertEquals(plan.size()-1,index);
                enterCity();
            } else {
                float[] spawn=(float[])get(game,"spawn");
                for (int i=0;i<4;i++) spawn[i]=Float.parseFloat(row[1+i]);
                Method reset=game.getClass().getDeclaredMethod("reset");
                reset.setAccessible(true);
                reset.invoke(game);
            }
            car=((VehiclePhysics)get(game,"scene")).state();
            ready=orbiting=captured=false;
        }

        // Copy the displayed game surface without adding a render pass or
        // changing the device resolution. PixelCopy is asynchronous.
        void capture(String name) {
            Bitmap bitmap=Bitmap.createBitmap(1024,Math.round(1024f*surface.getHeight()/surface.getWidth()),
                    Bitmap.Config.ARGB_8888);
            CompletableFuture<Void> copied=new CompletableFuture<>();
            shots.add(copied);
            PixelCopy.request(surface,bitmap,result->{
                try (OutputStream out=app.openFileOutput("drive-"+name+".jpg",0)) {
                    assertEquals(PixelCopy.SUCCESS,result);
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,92,out));
                    copied.complete(null);
                } catch (Throwable error) {
                    copied.completeExceptionally(error);
                } finally {
                    bitmap.recycle();
                }
            },main);
        }

        boolean frame() throws Exception {
            long now=System.nanoTime();
            if (game==null) {
                game=Gdx.app.getApplicationListener();
                keys=(DriveView)get(game,"view");
                orbit=get(keys,"orbit");
                step=field(game,"step");
                renderer=(DriveRenderer)get(game,"renderer");
                weather=(WeatherCycle)get(renderer,"weather");
                world=(WorldStream)get(renderer,"world");
                assertEquals("PaganiHuayra",get(renderer.cockpit,"vehicle"));
            }
            if (id==null) {
                begin(plan.get(index));
                return true;
            }
            int current=step.getInt(game);
            if (!ready) {
                if (city ? (boolean)get(get(game,"city"),"loading") : renderer.worldProgress()<1) return true;
                ready=true;
                start=current;
                last=now;
                originX=car.x;
                originZ=car.z;
                keys.keyDown(Input.Keys.W);
                return true;
            }
            assertTrue(renderer.enhanced);
            int grounded=0,paved=0;
            for (int layer:car.hitLayer) {
                if (layer>=0) grounded++;
                if (layer==15) paved++;
            }
            int ticks=current-start;
            double distance=Math.hypot(car.x-originX,car.z-originZ);
            RearView mirror=(RearView)get(renderer,"mirror");
            boolean rear=mirror!=null && mirror.camera.position.dst2(car.x,car.y,-car.z)<64;
            float yaw=(float)get(orbit,"yaw");
            CloseFoliage f=(CloseFoliage)get(renderer,"foliage");
            if (f!=null) f.grassProfile=plan.get(index).length>7;
            trace.println(id+","+ticks+","+(now-last)+","+car.x+","+car.y+","+car.z+","+car.vx+","+car.vy+","+car.vz
                    +","+grounded+","+paved+","+(city || world.loaded(car.x,car.z)?1:0)+","+keys.throttle+","+yaw
                    +","+(renderer.cockpit.active?1:0)+","+(rear?1:0)+","+weather.rain+","+weather.wet+","+weather.night
                    +","+Gdx.gl.glGetError()+","+Gdx.graphics.getWidth()+","+Gdx.graphics.getHeight()
                    +(f==null?",0,0,0,0,0,0,0":","+f.grassRoots+","+f.grassPatches+","+f.grassPending
                            +","+f.treeInstances+","+(f.treeTriangles+f.grassTriangles)
                            +","+f.grassBuildNs+","+f.grassUploadNs));
            last=now;
            if (!orbiting && ticks>=100) {
                capture(id+"_chase");
                assertTrue(keys.keyDown(Input.Keys.RIGHT));
                orbiting=true;
            } else if (orbiting && !captured && Math.abs(yaw)>65) {
                capture(id+"_orbit");
                keys.keyUp(Input.Keys.RIGHT);
                captured=true;
            } else if (captured && ticks>=215 && !renderer.cockpit.active) {
                Object ao=get(renderer.cockpit,"gtao");
                boolean warm=get(renderer.cockpit,"cabin")!=null && ao!=null && get(ao,"field")!=null;
                Log.i("WorldDrive","Prepared "+id+" cockpit="+warm
                        +" courseParts="+renderer.preparedCourseParts+" city="+renderer.preparedCityView);
                Object options=get(game,"options");
                field(options,"cockpit").setBoolean(options,true);
            }
            if (distance<target && ticks<(target>300?2200:700)) return true;
            keys.releaseKeys();
            capture(id+"_finish");
            trace.flush();
            if (world!=null && !city) {
                assertTrue(world.maxPending<=WorldStream.AHEAD_LIMIT);
                assertTrue(world.predictionReady<=world.predictionHits);
                Log.i("WorldDrive","Stream "+id+" predicted="+world.predictionDecodes
                        +" hits="+world.predictionHits+" ready="+world.predictionReady
                        +" roads="+world.roadForecasts+" synchronous="+world.synchronousDecodes
                        +" preloaded="+world.predictedUploads+" slices="+world.stagedSlices
                        +" uploadNs="+world.stagedNs+" longestNs="+world.maxStagedNs
                        +" pendingPeak="+world.maxPending+" colorOnly="+renderer.colorOnlyFrames());
            }
            Log.i("WorldDrive","Finish "+id+" step="+ticks+" distance="+distance);
            id=null;
            return ++index<plan.size();
        }

        @Override public void run() {
            try {
                if (frame()) Gdx.app.postRunnable(this);
                else done.complete(null);
            } catch (Throwable error) {
                done.completeExceptionally(error);
            }
        }
    }
}
