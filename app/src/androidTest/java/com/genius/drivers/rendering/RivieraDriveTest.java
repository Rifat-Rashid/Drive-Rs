package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.MainActivity;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.traffic.TrafficSystem;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt in with -e rivieraDrive 1. Exercise the installed region on the real game thread. */
@RunWith(AndroidJUnit4.class)
public final class RivieraDriveTest {
    @Test public void crossingsAndArrivals() throws Exception {
        assumeTrue("Supply rivieraDrive=1",
                "1".equals(InstrumentationRegistry.getArguments().getString("rivieraDrive","")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> host=ActivityScenario.launch(intent)) {
            Trial trial=new Trial();
            host.onActivity(a->a.postRunnable(trial));
            trial.done.get(4,TimeUnit.MINUTES);
        }
    }

    private static final class Trial implements Runnable {
        static final String TAG="RivieraDrive";
        // Enter at each original road edge and run back from inside the new
        // terrain. Starting just clear of the T-junction keeps yaw unambiguous.
        static final float[] X={-3456,843,3653,8420};
        static final float[] Z={-2722,-2890,-2812,-2099};
        static final float[] H={97.71f,109.95f,163.71f,102.67f};
        // Nearest installed route sample at each start. Travel the full link
        // toward the far junction, leaving the last few metres for braking.
        static final float[][] STARTS={{7000,-10714},{-7460,-6540},{-5729,-3688}};
        final CompletableFuture<Void> done=new CompletableFuture<>();
        TrafficSystem traffic;
        VehiclePhysics physics;
        WorldStream world;
        SuperDriftController controller;
        VehicleConfig config;
        DriveCommand command;
        JsonValue sites;
        float clearance,seam,driven;
        float wheelbase,rear,lock,along;
        float[] path;
        int station;
        int run,step;

        void open() {
            JsonValue car=new JsonReader().parse(Gdx.files.internal("local/garage.json")).get(0);
            config=VehicleConfig.read(car);
            controller=new SuperDriftController(HandlingConfig.read(car),config);
            float front=0;
            for (float p:config.wheelZ) { front=Math.max(p,front); rear=Math.min(p,rear); }
            wheelbase=front-rear;
            lock=(float)Math.toRadians(car.require("controller").getFloat("maxSteerAngle"));
            command=new DriveCommand(config);
            for (int w=0;w<config.count;w++)
                clearance=Math.max(clearance,config.radius[w]-config.wheelY[w]+config.suspensionDistance[w]);
            physics=new VehiclePhysics(config);
            JsonValue triggers=new JsonReader().parse(Gdx.files.internal("local/circuits/city/trigger.json"));
            String id=car.getString("id");
            physics.setFlagTrigger(triggers.require("cars").require(id).asFloatArray(),
                    triggers.require("bodyLayers").getInt(id));
            traffic=new TrafficSystem();
            world=new WorldStream(traffic);
            world.bind(physics);
            assertTrue(world.hasRiviera());
            sites=new JsonReader().parse(Gdx.files.internal("riviera/sites.json"));
            assertEquals(7,sites.size);
        }

        void trace(int route) {
            ByteBuffer b=ByteBuffer.wrap(Gdx.files.internal("riviera/navigation.bin").readBytes())
                    .order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x3256414e,b.getInt());
            int n=b.getInt(),edges=b.getInt();
            assertEquals(4,b.getInt());
            float d=6;
            int start=-1;
            float[] p=new float[3*n];
            for (int i=0;i<n;i++) {
                p[3*i]=b.getFloat(); p[3*i+1]=b.getFloat(); p[3*i+2]=b.getFloat();
                float m=(float)Math.hypot(p[3*i]-STARTS[route][0],p[3*i+2]-STARTS[route][1]);
                if (m<d) { start=i; d=m; }
            }
            assertTrue("Missing route start",start>=0);
            int[] next=new int[n],degree=new int[n];
            Arrays.fill(next,-1);
            for (int i=0;i<edges;i++) {
                int a=b.getInt(),t=b.getInt();
                next[a]=t<0 ? ~t:t;
                degree[a]++;
                degree[next[a]]++;
            }
            float[] segment=new float[3*400];
            int len=0;
            for (int k=start;k>=0 && degree[k]==2;k=next[k]) {
                System.arraycopy(p,3*k,segment,len,3);
                len+=3;
            }
            assertTrue("Approach too short",len>=3*150);
            path=Arrays.copyOf(segment,len);
            station=0;
        }

        float steer(VehicleState s,float speed) {
            for (;;) {
                int a=station*3;
                float dx=path[a+3]-path[a],dz=path[a+5]-path[a+2];
                along=((s.x-path[a])*dx+(s.z-path[a+2])*dz)/(dx*dx+dz*dz);
                if (along<1) break;
                station++;
            }
            float target=Math.max(0,station+along+(2.3f+.53f*speed)/3.9f);
            int j=(int)target,t=j*3;
            float dx=path[t]-s.x+(path[t+3]-path[t])*(target-j);
            float dz=path[t+2]-s.z+(path[t+5]-path[t+2])*(target-j);
            float hx=2*(s.qx*s.qz+s.qw*s.qy),hz=1-2*(s.qx*s.qx+s.qy*s.qy);
            float side=dx*hz-dz*hx,fwd=dx*hx+dz*hz-rear;
            float delta=(float)Math.atan2(2*wheelbase*side,side*side+fwd*fwd);
            return Math.max(-1,Math.min(1,delta/(lock*(1-.012f*speed))));
        }

        boolean frame() {
            if (world==null) open();
            boolean crossing=run<8,south=(run&1)==0;
            int k=run/2;
            float dir=south?-1:1;
            int route=run-8-sites.size;
            if (route>=0 && path==null) trace(route);
            float[] stop=crossing?null:route<0?sites.get(run-8).require("spawn").asFloatArray():
                    new float[]{path[0],path[1],path[2],(float)Math.toDegrees(Math.atan2(path[3]-path[0],path[5]-path[2]))};
            float x=crossing?X[k]:stop[0],z=crossing?(south?Z[k]-5:-3027):stop[2];
            boolean enhanced=crossing?south:(run&1)==0;
            if (step==0) {
                assertTrue(world.update(x,z,enhanced));
                if (world.progress()<1) return false;
                float y=physics.roadHeight(x,crossing?H[k]+35:stop[1]+1,z);
                assertTrue("Missing road "+run,Float.isFinite(y));
                if (!crossing) assertEquals(stop[1],y,.15f);
                physics.reset(x,y+clearance,z,crossing?(south?180:0):stop[3]);
                command.reset(config);
                controller.reset();
                seam=0;
                driven=0;
            }
            VehicleState s=physics.state();
            for (int tick=0;tick<50;tick++) {
                if (step%3==0) {
                    assertTrue(world.update(s.x,s.z,enhanced));
                    assertTrue(world.loaded(s.x,s.z));
                }
                float steer=crossing?dir*((x-s.x)*.05f-s.vx*.04f):0;
                float gas=step>=150 && Math.abs(s.vz)<29 ? 1:0;
                float brake=0;
                if (route>=0) {
                    float speed=(float)Math.hypot(s.vx,s.vz);
                    float goal=route==0?14:route==1?25:8;
                    steer=steer(s,speed);
                    gas=step<150?0:Math.min(1,Math.max(0,.15f+.4f*(goal-speed)));
                    brake=step<150?0:Math.min(.7f,Math.max(0,.27f*(speed-goal-.4f)));
                }
                controller.setInput(steer,gas,brake,0);
                if (route>=0) controller.setTilt(steer/1.2f);
                for (int w=0;w<config.count;w++)
                    controller.setSurface(w,1,false,s.hitLayer[w]==15,false);
                controller.step(s,command);
                physics.setPlayerMph(controller.mph());
                float lastX=s.x,lastZ=s.z;
                physics.step(command);
                controller.update(VehiclePhysics.STEP);
                int paved=0;
                for (int layer:s.hitLayer) if (layer==15) paved++;
                if (step>145) assertTrue("Lost wheel support "+run+" z="+s.z,paved>=2);
                assertTrue(Float.isFinite(s.x+s.y+s.z));
                if (crossing) assertTrue("Departed lane "+run+" z="+s.z,Math.abs(s.x-x)<2.2f);
                if (Math.abs(s.z+3000)<1) seam=Math.max(seam,dir*s.vz);
                driven+=(float)Math.hypot(lastX-s.x,lastZ-s.z);
                if (crossing?(south?s.z<=-3025:s.z>=Z[k]-1):route<0?driven>9:station>=path.length/3-8) {
                    Log.i(TAG,"run="+run+" tick="+step+" distance="+driven+" seamMps="+seam+" paved="+paved);
                    if (crossing) assertTrue("Did not pass the former barrier",seam>4);
                    step=0;
                    path=null;
                    return ++run==8+sites.size+STARTS.length;
                }
                assertTrue("Stalled "+run+" x="+s.x+" z="+s.z,++step<11000);
            }
            return false;
        }

        @Override public void run() {
            Throwable error=null;
            try {
                boolean finished=frame();
                assertEquals("GL error",0,Gdx.gl.glGetError());
                if (!finished) {
                    Gdx.app.postRunnable(this);
                    return;
                }
            } catch (Throwable e) {
                error=e;
                Log.e(TAG,"run="+run+" step="+step,e);
            }
            try {
                if (world!=null) { world.bind(null); world.dispose(); }
                if (traffic!=null) traffic.close();
                if (physics!=null) physics.close();
            } catch (Throwable e) {
                if (error==null) error=e;
                else error.addSuppressed(e);
            }
            if (error==null) done.complete(null);
            else done.completeExceptionally(error);
        }
    }
}
