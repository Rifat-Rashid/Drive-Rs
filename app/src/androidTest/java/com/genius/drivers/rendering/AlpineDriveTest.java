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
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.surfaces.SurfaceSystem;
import com.genius.drivers.traffic.TrafficSystem;
import com.genius.drivers.ui.AlpineSprint;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt in with -e alpineDrive 1. The values gates and scan run either part separately.
 * Use sections for four input-only drives, course for the entire ordered sprint or
 * lakes for a controlled shore entry, dry baseline and viaduct crossing.
 * Use winter for grip and braking comparisons on the same Stelvio descent, or
 * wintercourse for a complete sprint with wet pavement and maximum snow and ice.
 * Uses the installed navigation polyline as a reference independent of cooked collision. */
@RunWith(AndroidJUnit4.class)
public final class AlpineDriveTest {
    private static final String TAG="AlpineDrive";

    @Test public void installedRoads() throws Exception {
        String mode=InstrumentationRegistry.getArguments().getString("alpineDrive","");
        boolean piloted=mode.equals("sections") || mode.equals("course") || mode.equals("lakes")
                || mode.equals("winter") || mode.equals("wintercourse");
        assumeTrue("Supply alpineDrive=1, gates, scan, sections, course, lakes, winter or wintercourse",
                piloted || mode.equals("1") || mode.equals("gates") || mode.equals("scan"));
        String report=piloted?mode:"drives", detail=piloted?mode+"-trace":"stations";
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> host=ActivityScenario.launch(intent);
             PrintWriter drive=new PrintWriter(app.openFileOutput("alpine-"+report+".csv",0));
             PrintWriter scan=new PrintWriter(app.openFileOutput("alpine-"+detail+".csv",0))) {
            Probe probe=new Probe(mode,drive,scan);
            host.onActivity(a->a.postRunnable(probe));
            probe.done.get(8,TimeUnit.MINUTES);
            assertFalse(drive.checkError());
            assertFalse(scan.checkError());
        }
    }

    private static final class Probe implements Runnable {
        final CompletableFuture<Void> done=new CompletableFuture<>();
        final PrintWriter drive,scan;
        final boolean survey;
        final Pilot pilot;
        final LakeDrive water;
        final WinterDrive snow;
        TrafficSystem traffic;
        WorldStream world;
        VehiclePhysics physics;
        VehicleConfig config;
        DriveCommand command;
        SuperDriftController controller;
        float[] nav;
        int gate,step,index,probes,roofs,rails,hairpins,seams,failures;
        float maxError,peak,atSeam,clearance;
        String firstFailure;

        Probe(String mode,PrintWriter drive,PrintWriter scan) {
            this.drive=drive;
            this.scan=scan;
            boolean course=mode.equals("course") || mode.equals("wintercourse");
            pilot=(mode.equals("sections") || course)?new Pilot(course,mode.equals("wintercourse")):null;
            water=mode.equals("lakes")?new LakeDrive():null;
            snow=mode.equals("winter")?new WinterDrive():null;
            survey=!mode.equals("gates");
            gate=mode.equals("scan")?4:0;
        }

        void open() {
            assertNotNull("Install the Alpine pack",AlpinePack.index());
            ByteBuffer data=ByteBuffer.wrap(Gdx.files.internal("alpine/navigation.bin").readBytes())
                    .order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x3156414e,data.getInt());
            int n=data.getInt();
            assertEquals(12*n,data.remaining());
            assertTrue(n>2);
            nav=new float[n*3];
            data.asFloatBuffer().get(nav);
            JsonValue car=new JsonReader().parse(Gdx.files.internal("local/garage.json")).get(0);
            config=VehicleConfig.read(car);
            controller=new SuperDriftController(HandlingConfig.read(car),config);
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
            if (snow!=null) snow.prepare(car);
            else if (water!=null) water.prepare(car);
            else if (pilot!=null) pilot.prepare(car);
            else {
                drive.println("run,step,x,y,z,vx,vy,vz,gas,steer,gear,paved,impacts");
                scan.println("station,x,y,z,center,left,right,clear,cover,leftWall,rightWall,bendRad,seam");
            }
            Log.i(TAG,car.getString("id")+" stations="+n);
        }

        /** Accelerate from rest, then brake at 36 km/h down one 9% grade. Each run
         * starts from the same pose. Only pedals are used after the initial reset. */
        private final class WinterDrive {
            final String[] names={"dry","rain","legacy","thaw","snow","ice"};
            final float[] stops=new float[names.length];
            final AlpineWinter winter=new AlpineWinter();
            SurfaceSystem effects;
            float wet,entrySpeed,entryX,entryZ,peakIce,peakSnow;
            int brakeTick;

            void prepare(JsonValue car) {
                effects=new SurfaceSystem(config,car.require("tire"));
                drive.println("run,wetness,snow,ice,entryMps,brakeTick,brakeTicks,brakingMetres,endMps");
                scan.println("run,step,x,y,z,speed,gas,brake,paved,snow,ice,slip,brakingMetres,impacts");
            }

            boolean run() {
                String name=names[gate];
                if (step==0) {
                    int a=2117*3,b=2129*3;
                    float x=nav[a],z=nav[a+2];
                    if (!ready(x,z)) return false;
                    float yaw=(float)Math.toDegrees(Math.atan2(nav[b]-x,nav[b+2]-z));
                    physics.reset(x,nav[a+1]+clearance,z,yaw);
                    command.reset(config);
                    controller.reset();
                    effects.reset();
                    brakeTick=-1;
                    peakIce=peakSnow=0;
                    wet=(gate==1 || gate==3 || gate==5)?1:0;
                    winter.update(gate>=2,gate!=2,gate>=4?1:0,wet,gate==3?.45f:.22f,0);
                }
                VehicleState s=physics.state();
                for (int i=0;i<48;i++) {
                    if (step%4==0) {
                        assertTrue(world.update(s.x,s.z,true));
                        assertTrue(world.loaded(s.x,s.z));
                    }
                    float speed=(float)Math.hypot(s.vx,s.vz);
                    if (brakeTick<0 && speed>=10) {
                        brakeTick=step;
                        entrySpeed=speed;
                        entryX=s.x;
                        entryZ=s.z;
                    }
                    float gas=step<150 || brakeTick>=0?0:1;
                    float brake=brakeTick<0?0:1;
                    float distance=brakeTick<0?0:(float)Math.hypot(s.x-entryX,s.z-entryZ);
                    int paved=0;
                    float snow=0,ice=0,slip=0;
                    for (int w=0;w<config.count;w++) {
                        if (!AlpineWinter.isRoad(s.hitLayer[w])) continue;
                        paved++;
                        snow+=winter.roadSnow(s.hitX[w],s.hitY[w],s.hitZ[w])/config.count;
                        ice+=winter.roadIce(s.hitX[w],s.hitY[w],s.hitZ[w])/config.count;
                        slip+=Math.abs(s.forwardSlip[w])/config.count;
                    }
                    peakSnow=Math.max(peakSnow,snow);
                    peakIce=Math.max(peakIce,ice);
                    scan.println(name+","+step+","+s.x+","+s.y+","+s.z+","+speed+","+gas+","+brake+
                            ","+paved+","+snow+","+ice+","+slip+","+distance+","+s.impactCount);
                    if (step>=150) {
                        assertEquals(name+" contact",config.count,paved);
                        assertEquals(name+" chassis impact",0,s.impactCount);
                    }
                    if (brakeTick>=0 && speed<.8f) {
                        stops[gate]=distance;
                        String result=name+","+wet+","+peakSnow+","+peakIce+","+entrySpeed+","+brakeTick+
                                ","+(step-brakeTick)+","+distance+","+speed;
                        Log.i(TAG,result);
                        drive.println(result);
                        drive.flush();
                        scan.flush();
                        assertEquals("Consistent braking entry",10,entrySpeed,.16f);
                        if (gate==5) assertTrue("Crossed an icy patch",peakIce>.5f);
                        step=0;
                        if (++gate<names.length) return false;
                        assertTrue("Legacy snow should extend braking vs dry asphalt",stops[2]>stops[0]);
                        assertTrue("Snow should extend braking vs thaw",stops[4]>stops[3]);
                        assertTrue("Ice should extend braking vs rain",stops[5]>stops[1]);
                        assertTrue("Ice should extend braking vs snow",stops[5]>stops[4]);
                        return true;
                    }
                    controller.setInput(0,gas,brake,0);
                    effects.sampleCoast(s,controller,null);
                    controller.step(s,command);
                    effects.applyResistance(command);
                    physics.setPlayerMph(controller.mph());
                    physics.step(command,wet,winter);
                    controller.update(VehiclePhysics.STEP);
                    assertTrue("Did not finish braking "+name,++step<1400);
                }
                return false;
            }
        }

        /** Drive the same shore twice with identical player inputs and terrain. In the dry
         * run only the optional lake interaction is absent. Stop at the real recovery signal
         * before DriveGame would reset the car. The third run crosses the lake above water. */
        private final class LakeDrive {
            final AlpineLakes lakes=new AlpineLakes();
            SurfaceSystem effects;
            final int start=876,end=903;
            int wetTicks,firstWet,firstUnder,sprayTicks,floodedTicks,mostWet;
            float x,z,maxDepth,maxForce,maxImpact,wetDistance,wetSpeed,entryDistance;

            void prepare(JsonValue car) {
                assertTrue("Missing basin data",Gdx.files.internal("alpine/lakes.bin").exists());
                effects=new SurfaceSystem(config,car.require("tire"));
                drive.println("run,ticks,metres,endMps,firstWet,wetTicks,mostWet,depthM,dragN,sprayTicks,impact,recovery");
                scan.println("run,step,x,y,z,speed,metres,gas,paved,ground,wet,depthM,dragN,spray,impact,recovery");
            }

            void checkDeck(float x,float z) {
                float d=physics.linecastDistance(x,70,z,x,67,z,1);
                assertEquals("Pier deck at "+x,68.188f,70-d,.012f);
            }

            boolean run() {
                boolean wet=gate==0,bridge=gate==2;
                String name=bridge?"bridge":wet?"lake":"dry";
                if (step==0) {
                    x=bridge?nav[3*start]:6745.87f;
                    z=bridge?nav[3*start+2]:1220.075f;
                    float y=bridge?nav[3*start+1]:72.324f;
                    if (!ready(x,z)) return false;
                    if (wet) {
                        // Cast onto each jetty, away from its posts. A hit on the hillside
                        // or the lake bed cannot pass the deck height check.
                        checkDeck(6793.19f,1226.877f);
                        checkDeck(6852.829f,1348.444f);
                        checkDeck(7037.707f,1420.430f);
                    }
                    float yaw=bridge?(float)Math.toDegrees(Math.atan2(nav[end*3]-x,nav[end*3+2]-z)):118.86f;
                    physics.reset(x,y+clearance,z,yaw);
                    command.reset(config);
                    controller.reset();
                    effects.reset();
                    lakes.reset();
                    firstWet=firstUnder=-1;
                    sprayTicks=floodedTicks=mostWet=0;
                    maxDepth=maxForce=maxImpact=0;
                    assertFalse(effects.submerged() || lakes.hasSpray());
                }
                VehicleState s=physics.state();
                for (int i=0;i<32;i++) {
                    if (step%4==0) {
                        assertTrue(world.update(s.x,s.z,true));
                        assertTrue(world.loaded(s.x,s.z));
                    }
                    float gas=step<150?0:.72f;
                    controller.setInput(0,gas,0,0);
                    Shoreline shore=wet || bridge?lakes.step(s,config,VehiclePhysics.STEP):null;
                    effects.sampleCoast(s,controller,shore);
                    controller.step(s,command);
                    float fx=command.forceX,fz=command.forceZ;
                    effects.applyResistance(command);
                    float speed=(float)Math.hypot(s.vx,s.vz);
                    float drag=((fx-command.forceX)*s.vx+(fz-command.forceZ)*s.vz)/Math.max(.01f,speed);
                    float dist=(float)Math.hypot(s.x-x,s.z-z);
                    int paved=0,ground=0,flooded=0;
                    float depth=0;
                    for (int w=0;w<config.count;w++) {
                        if (s.hitLayer[w]==15) paved++;
                        if (s.hitLayer[w]==9) {
                            ground++;
                            if (shore!=null) depth=Math.max(depth,shore.height(s.hitX[w],s.hitZ[w])-s.hitY[w]);
                        }
                        if (effects.contact(w)!=null && effects.contact(w).water) {
                            flooded++;
                            assertEquals("Water on raised pavement",9,s.hitLayer[w]);
                        }
                    }
                    if (flooded>0) {
                        if (firstWet<0) {
                            firstWet=step;
                            entryDistance=dist;
                        }
                        floodedTicks++;
                        mostWet=Math.max(mostWet,flooded);
                    }
                    if (shore!=null && shore.height(s.x,s.z)>s.y+.72f && firstUnder<0) firstUnder=step;
                    if (lakes.hasSpray()) sprayTicks++;
                    maxDepth=Math.max(maxDepth,depth);
                    maxImpact=Math.max(maxImpact,lakes.impact());
                    maxForce=Math.max(maxForce,drag);
                    scan.println(name+","+step+","+s.x+","+s.y+","+s.z+","+speed+","+dist+","+gas+","+
                            paved+","+ground+","+flooded+","+depth+","+drag+","+lakes.hasSpray()+","+
                            lakes.impact()+","+effects.submerged());
                    assertTrue("Invalid shore pose",Float.isFinite(s.y+speed+dist+drag));
                    if (!wet) {
                        assertEquals(0,flooded);
                        assertFalse(effects.submerged() || lakes.hasSpray());
                        assertEquals(0,drag,.01f);
                    }
                    if (bridge && step>120) assertEquals("Viaduct wheel support",config.count,paved);
                    if (gate==1 && step==wetTicks-1) assertFalse(effects.submerged());
                    physics.setPlayerMph(controller.mph());
                    physics.step(command);
                    controller.update(VehiclePhysics.STEP);
                    boolean finish=wet?effects.submerged():bridge?s.x>=nav[end*3]:step+1==wetTicks;
                    step++;
                    if (finish) {
                        String result=name+","+step+","+dist+","+speed+","+firstWet+","+floodedTicks+","+
                                mostWet+","+maxDepth+","+maxForce+","+sprayTicks+","+maxImpact+","+effects.submerged();
                        Log.i(TAG,result);
                        drive.println(result);
                        drive.flush();
                        scan.flush();
                        if (wet) {
                            assertTrue("Unexpected lake entry",entryDistance>36 && entryDistance<63);
                            assertTrue("No deep water",maxDepth>1 && mostWet==config.count && floodedTicks>=90);
                            assertTrue("Recovery timer",firstUnder>=firstWet && step-firstUnder>=90);
                            assertTrue("No water drag",maxForce>100);
                            assertTrue("No splash",maxImpact>0 && sprayTicks>0);
                            wetTicks=step;
                            wetDistance=dist;
                            wetSpeed=speed;
                        } else if (!bridge) {
                            assertTrue("No displacement difference",dist>wetDistance+1);
                            assertTrue("No speed difference",speed>wetSpeed+1);
                        } else assertTrue("No sustained bridge crossing",dist>100);
                        step=0;
                        return ++gate==3;
                    }
                    assertTrue("Incomplete "+name+" run at "+dist+" m, depth="+maxDepth,step<2100);
                }
                return false;
            }

            void close() {
                lakes.dispose();
                if (effects!=null) effects.dispose();
            }
        }

        boolean ready(float x,float z) {
            assertTrue("Unknown cell "+x+","+z,world.update(x,z,true));
            assertTrue("Activation failed",world.loaded(x,z));
            return world.progress()>=1;
        }

        /** A test driver using the ordinary player tilt and pedal inputs. No velocity writes,
         * respawns, traffic or AI handling. Follow the ordered centreline, including switchbacks. */
        private final class Pilot {
            final AlpineSprint sprint;
            final AlpineWinter winter;
            final int[][] runs;
            final String[] names;
            float[] speedPlan;
            float wheelbase,rear,lock,lateral,along,distance;
            int minPaved,impacts,previousTick,snowTicks,iceTicks;

            Pilot(boolean course,boolean storm) {
                sprint=course?new AlpineSprint():null;
                winter=storm?new AlpineWinter():null;
                if (storm) winter.update(true,true,1,1,.22f,0);
                runs=course?new int[][]{{4,4733}}:new int[][]{
                        {266,389},{1031,1172},{2156,2228},{3790,4044}};
                names=course?new String[]{storm?"wintercourse":"course"}:new String[]{
                        "StMoritz","Bernina","Stelvio","Livigno"};
            }

            void prepare(JsonValue car) {
                assertEquals("Recheck station ranges for this Alpine revision",4739,nav.length/3);
                drive.println("run,start,end,ticks,metres,peakMps,maxLateral,minPaved,impacts"+
                        (winter==null?"":",snowTicks,iceTicks"));
                scan.println("run,step,station,x,y,z,vx,vy,vz,goalMps,gas,brake,steer,lateral,gear,paved,impacts");
                float front=0;
                for (float p:config.wheelZ) { front=Math.max(p,front); rear=Math.min(p,rear); }
                wheelbase=front-rear;
                lock=(float)Math.toRadians(car.require("controller").getFloat("maxSteerAngle"));
                // Plan at 2.4 m/s^2 lateral, 2 m/s^2 braking, allowing two samples for response.
                speedPlan=new float[nav.length/3];
                java.util.Arrays.fill(speedPlan,15);
                for (int k=3;k<nav.length-3;k+=3) {
                    double a=Math.atan2(nav[k]-nav[k-3],nav[k+2]-nav[k-1]);
                    double b=Math.atan2(nav[k+3]-nav[k],nav[k+5]-nav[k+2]);
                    double angle=Math.acos(Math.cos(a-b));
                    float speed=(float)Math.sqrt(2.4*4/Math.max(.001,angle));
                    for (int j=Math.max(0,k/3-2);j<=k/3+1;j++) speedPlan[j]=Math.min(speedPlan[j],speed);
                }
                for (int j=speedPlan.length-2;j>=0;j--) {
                    float v=speedPlan[j+1];
                    speedPlan[j]=Math.min(speedPlan[j],(float)Math.sqrt(v*v+16));
                }
            }

            // Cross only the next station plane. The bend beyond a hairpin can be metres away.
            void locate(VehicleState s) {
                while (index<nav.length-3) {
                    float dx=nav[index+3]-nav[index],dz=nav[index+5]-nav[index+2];
                    float x=s.x-nav[index],z=s.z-nav[index+2];
                    float len2=dx*dx+dz*dz;
                    along=(x*dx+z*dz)/len2;
                    if (along<1) {
                        lateral=(x*dz-z*dx)/(float)Math.sqrt(len2);
                        return;
                    }
                    index+=3;
                    previousTick=step;
                }
                fail("Beyond navigation terminus");
            }

            float steer(VehicleState s,float speed) {
                // Pure pursuit measured from the rear axle. Interpolate the 4 m targets.
                float target=index/3+along+(2.3f+.53f*speed)/4;
                int i=(int)target,k=i*3;
                float dx=nav[k]-s.x+(nav[k+3]-nav[k])*(target-i);
                float dz=nav[k+2]-s.z+(nav[k+5]-nav[k+2])*(target-i);
                float hx=2*(s.qx*s.qz+s.qw*s.qy), hz=1-2*(s.qx*s.qx+s.qy*s.qy);
                float side=dx*hz-dz*hx,forward=dx*hx+dz*hz-rear;
                float delta=(float)Math.atan2(2*wheelbase*side,side*side+forward*forward);
                return Math.max(-1,Math.min(1,delta/(lock*(1-.012f*speed))));
            }

            boolean run() {
                int start=runs[gate][0],end=runs[gate][1];
                String name=names[gate];
                if (step==0) {
                    index=start*3;
                    float x=sprint==null?nav[index]:4882,z=nav[index+2];
                    if (!ready(x,z)) return false;
                    float h=physics.roadHeight(x,nav[index+1]+1,z);
                    assertTrue("No starting pavement",Float.isFinite(h));
                    float heading=(float)Math.toDegrees(Math.atan2(nav[index+3]-nav[index-3],
                            nav[index+5]-nav[index-1]));
                    physics.reset(x,h+clearance,z,heading);
                    controller.reset();
                    if (sprint!=null) sprint.begin();
                    previousTick=impacts=0;
                    minPaved=config.count;
                    maxError=peak=distance=0;
                }
                VehicleState s=physics.state();
                for (int i=0;i<144;i++) {
                    if (step%4==0) {
                        assertTrue(world.update(s.x,s.z,true));
                        assertTrue(world.loaded(s.x,s.z));
                    }
                    locate(s);
                    float speed=(float)Math.hypot(s.vx,s.vz);
                    float goal=speedPlan[index/3];
                    float steer=steer(s,speed);
                    float gas=step<120?0:Math.min(.8f,Math.max(0,.15f+.40f*(goal-speed)));
                    float brake=step<120?0:Math.min(.7f,Math.max(0,.27f*(speed-goal-.4f)));
                    controller.setInput(steer,gas,brake,0);
                    controller.setTilt(steer/1.2f);
                    for (int w=0;w<config.count;w++)
                        controller.setSurface(w,1,false,s.hitLayer[w]==15,false);
                    controller.step(s,command);
                    physics.setPlayerMph(controller.mph());
                    float x=s.x,z=s.z;
                    if (winter==null) physics.step(command);
                    else {
                        // The first grounded tire is a reproducible exposure sample.
                        for (int w=0;w<config.count;w++) if (AlpineWinter.isRoad(s.hitLayer[w])) {
                            if (winter.roadSnow(s.hitX[w],s.hitY[w],s.hitZ[w])>.1f) snowTicks++;
                            if (winter.roadIce(s.hitX[w],s.hitY[w],s.hitZ[w])>.2f) iceTicks++;
                            break;
                        }
                        physics.step(command,1,winter);
                    }
                    controller.update(VehiclePhysics.STEP);
                    if (sprint!=null) sprint.step(s);
                    locate(s);
                    distance+=Math.hypot(s.x-x,s.z-z);
                    int paved=0;
                    for (int layer:s.hitLayer) if (layer==15) paved++;
                    if (step%5==0 || s.impactCount!=0 || paved<config.count || index>=end*3)
                        scan.println(name+","+step+","+index/3+","+s.x+","+s.y+","+s.z+","+s.vx+","+s.vy+
                                ","+s.vz+","+goal+","+gas+","+brake+","+steer+","+lateral+","+controller.gear()+
                                ","+paved+","+s.impactCount);
                    if (step>=120) {
                        minPaved=Math.min(minPaved,paved);
                        impacts+=s.impactCount;
                        maxError=Math.max(maxError,Math.abs(lateral));
                        peak=Math.max(peak,speed);
                        assertTrue("Left roadway",maxError<2.6f && Float.isFinite(s.y) && minPaved>=2);
                        assertEquals("Chassis contact",0,impacts);
                    }
                    assertTrue("No forward progress",step-previousTick<800);
                    if (++step%5000==0) {
                        scan.flush();
                        Log.i(TAG,name+" station="+index/3+" ticks="+step+" maxLateral="+maxError);
                    }
                    if (index>=end*3) {
                        if (sprint!=null) assertTrue("Ordered finish not credited",sprint.finished());
                        if (winter!=null) assertTrue("Missing winter contacts",snowTicks>0 && iceTicks>0);
                        String result=name+","+start+","+end+","+step+","+distance+","+peak+","+maxError+
                                ","+minPaved+","+impacts+(winter==null?"":","+snowTicks+","+iceTicks);
                        Log.i(TAG,result);
                        drive.println(result);
                        drive.flush();
                        scan.flush();
                        step=0;
                        return ++gate==runs.length;
                    }
                }
                return false;
            }
        }

        /** Four launches from rest. Only the pedals and steering are commanded. */
        void crossing() {
            int direction=gate%2==0?1:-1;
            float z=gate<2?335:-2630;
            float start=direction>0?4876:5218;
            if (step==0) {
                if (!ready(start,z)) return;
                float h=physics.roadHeight(start,(gate<2?56:144)+1,z);
                assertTrue("No portal pavement",Float.isFinite(h));
                physics.reset(start,h+clearance,z,90*direction);
                controller.reset();
                peak=atSeam=0;
            }
            VehicleState s=physics.state();
            for (int i=0;i<30;i++) {
                if (step%3==0) {
                    assertTrue(world.update(s.x,s.z,true));
                    assertTrue(world.loaded(s.x,s.z));
                }
                float gas=step<170?0:1;
                float steer=direction*((s.z-z)*.05f+s.vz*.04f);
                controller.setInput(steer,gas,0,0);
                for (int w=0;w<config.count;w++)
                    controller.setSurface(w,1,false,s.hitLayer[w]==15,false);
                controller.step(s,command);
                physics.setPlayerMph(controller.mph());
                physics.step(command);
                controller.update(VehiclePhysics.STEP);
                int paved=0;
                for (int layer:s.hitLayer) if (layer==15) paved++;
                drive.println(gate+","+step+","+s.x+","+s.y+","+s.z+","+s.vx+","+s.vy+","+s.vz+
                        ","+gas+","+steer+","+controller.gear()+","+paved+","+s.impactCount);
                assertTrue("Invalid pose or lateral departure at run "+gate+" step "+step,
                        Float.isFinite(s.y) && Math.abs(s.z-z)<3.5f);
                if (step>150) assertTrue("Wheel support at run "+gate+" step "+step+" x="+s.x,paved>=2);
                peak=Math.max(peak,direction*s.vx);
                if (Math.abs(s.x-5000)<1) atSeam=Math.max(atSeam,direction*s.vx);
                if ((s.x-start)*direction>=322) {
                    drive.flush();
                    Log.i(TAG,"run="+gate+" completed ticks="+step+" peakMps="+peak+" seamMps="+atSeam);
                    assertTrue("Failed to cross original boundary",atSeam>10);
                    assertTrue("Insufficient speed",peak>20);
                    gate++;
                    step=0;
                    return;
                }
                assertTrue("Stalled at gate "+gate+" x="+s.x,++step<2700);
            }
        }

        // PhysX static triangles are single sided. Check from both endpoints.
        boolean solid(float x,float y,float z,float ex,float ey,float ez,int mask) {
            return Float.isFinite(physics.linecastDistance(x,y,z,ex,ey,ez,mask))
                    || Float.isFinite(physics.linecastDistance(ex,ey,ez,x,y,z,mask));
        }

        void verify(boolean valid,String what) {
            if (valid) return;
            if (firstFailure==null) firstFailure=what+" at station "+index/3+" ("+nav[index]+","+nav[index+2]+")";
            if (++failures<=10) Log.e(TAG,what+" station="+index/3+" x="+nav[index]+" z="+nav[index+2]);
        }

        void station() {
            int prev=Math.max(0,index-3),next=Math.min(nav.length-3,index+3);
            float x=nav[index],y=nav[index+1],z=nav[index+2];
            float dx=nav[next]-nav[prev],dz=nav[next+2]-nav[prev+2];
            float d=(float)Math.hypot(dx,dz),nx=-dz/d,nz=dx/d;
            double a=Math.atan2(z-nav[prev+2],x-nav[prev]);
            double b=Math.atan2(nav[next+2]-z,nav[next]-x);
            double bend=(prev==index || next==index)?0:Math.acos(Math.cos(b-a));
            boolean seam=WorldStream.cell(x)!=WorldStream.cell(nav[prev])
                    || WorldStream.cell(z)!=WorldStream.cell(nav[prev+2]);
            if (seam) seams++;
            if (bend>.19) hairpins++;
            float mid=physics.roadHeight(x,y+1,z);
            float left=physics.roadHeight(x+nx*1.9f,y+1,z+nz*1.9f);
            float right=physics.roadHeight(x-nx*1.9f,y+1,z-nz*1.9f);
            verify(Math.abs(mid-y)<.3f,"Center support");
            verify(Math.abs(left-y)<.55f && Math.abs(right-y)<.55f,"Lane support");
            if (Float.isFinite(mid)) maxError=Math.max(maxError,Math.abs(mid-y));
            boolean clear=true;
            for (int side=-1;side<=1;side++) {
                float px=x+side*nx*1.35f,pz=z+side*nz*1.35f;
                if (solid(px,y+.30f,pz,px,y+2.65f,pz,1|(1<<9)|(1<<15))) clear=false;
            }
            verify(clear,"Obstructed lane");
            boolean cover=solid(x,y+2.65f,z,x,y+10,z,1);
            if (cover) roofs++;
            boolean l=solid(x,y+.35f,z,x+nx*6.8f,y+.35f,z+nz*6.8f,1);
            boolean r=solid(x,y+.35f,z,x-nx*6.8f,y+.35f,z-nz*6.8f,1);
            if (l || r) rails++;
            if (x>4900 && x<5180 && (Math.abs(z-335)<.01f || Math.abs(z+2630)<.01f)) {
                verify(cover,"Tunnel roof missing");
                verify(l && r,"Tunnel wall missing");
            }
            scan.println(index/3+","+x+","+y+","+z+","+mid+","+left+","+right+","+clear+
                    ","+cover+","+l+","+r+","+bend+","+seam);
            probes++;
            if (probes%500==0) {
                scan.flush();
                Log.i(TAG,"stations="+probes+" failures="+failures);
            }
            index+=3;
        }

        boolean frame() {
            if (world==null) open();
            if (snow!=null) return snow.run();
            if (water!=null) return water.run();
            if (pilot!=null) return pilot.run();
            if (gate<4) {
                crossing();
                return false;
            }
            if (!survey) return true;
            for (int i=0;i<32 && index<nav.length;i++) {
                if (!ready(nav[index],nav[index+2])) return false;
                station();
            }
            if (index<nav.length) return false;
            Log.i(TAG,"stations="+probes+" maxCenterError="+maxError+" tightBends="+hairpins+
                    " seams="+seams+" covered="+roofs+" sideBarriers="+rails+" failures="+failures);
            assertEquals(firstFailure,0,failures);
            assertTrue(hairpins>0 && seams>0 && rails>0 && roofs>0);
            return true;
        }

        @Override public void run() {
            Throwable failure=null;
            try {
                boolean finished=frame();
                assertEquals("GL error",0,Gdx.gl.glGetError());
                if (!finished) {
                    Gdx.app.postRunnable(this);
                    return;
                }
            } catch (Throwable e) {
                failure=e;
                Log.e(TAG,"run="+gate+" step="+step+" station="+index/3,e);
            }
            try {
                if (snow!=null && snow.effects!=null) snow.effects.dispose();
                if (water!=null) water.close();
                if (world!=null) { world.bind(null); world.dispose(); }
                if (traffic!=null) traffic.close();
                if (physics!=null) physics.close();
            } catch (Throwable e) {
                if (failure==null) failure=e;
                else failure.addSuppressed(e);
            }
            if (failure==null) done.complete(null);
            else done.completeExceptionally(failure);
        }
    }
}
