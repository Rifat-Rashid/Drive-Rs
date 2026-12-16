package com.genius.drivers.rendering;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import com.badlogic.gdx.backends.android.AndroidPreferences;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.DefaultAndroidFiles;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.*;
import com.genius.drivers.progression.*;
import com.genius.drivers.simulation.*;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Six cars in the actual road scene. No GL context, saved game, or synthetic pose updates. */
@RunWith(AndroidJUnit4.class)
public final class WorldRaceDriveTest {
    private final boolean extended="true".equals(InstrumentationRegistry.getArguments().getString("allCourses"));

    private static JsonValue asset(String file) {
        return new JsonReader().parse(Gdx.files.internal("local/"+file+".json"));
    }

    @Test public void gridsRaceAndRestart() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String temporary="road-instrumentation-"+System.nanoTime();
        Files previous=Gdx.files;
        try {
            Gdx.files=new DefaultAndroidFiles(context.getAssets(),new ContextWrapper(context),true);
            assumeTrue(Gdx.files.internal("local/open/world.json").exists());
            SharedPreferences profile=context.getSharedPreferences(temporary,Context.MODE_PRIVATE);
            PlayerProgress progress=new PlayerProgress(new AndroidPreferences(profile));
            WorldProgress world=progress.world();
            JsonValue barriers=asset("open/barriers"),car=asset("garage").get(0);
            float dirt=asset("surfaces").require("rows").get(1).getFloat("grip");
            int initial=0,started=0,finished=0;
            WorldStream stream=new WorldStream(null);
            try {
                for (int i=0;i<world.size();i++) {
                    if (world.unlocked(i)) initial++;
                    JsonValue row=world.course(i);
                    CircuitRace race=new CircuitRace(row,row.require("route"),world.poses(i));
                    boolean record=race.sourceId()==50276;
                    if (record) assertTrue(progress.enterWorldRace(race,i,car.getString("id"),5,false));
                    if (exercise(stream,car,row,race,barriers,dirt,world.unlocked(i),record?progress:null)) finished++;
                    if (record) {
                        PlayerProgress next=new PlayerProgress(new AndroidPreferences(profile));
                        assertEquals(1,next.world().plays(i));
                        assertTrue(next.world().bestTime(i)>0);
                        assertEquals(progress.world().bestPlace(i),next.world().bestPlace(i));
                        assertEquals(progress.tickets(),next.tickets());
                        assertEquals(progress.credits(),next.credits());
                        assertEquals(progress.xp(),next.xp());
                    }
                    started++;
                }
            } finally {
                stream.dispose();
            }
            assertEquals(6,initial);
            assertEquals(55,started);
            assertTrue("No full distance finish",finished>0);
            if (extended) assertEquals("Unfinished courses",started,finished);
        } finally {
            Gdx.files=previous;
            context.deleteSharedPreferences(temporary);
        }
    }

    private boolean exercise(WorldStream stream,JsonValue car,JsonValue row,CircuitRace race,
                             JsonValue barriers,float dirt,boolean initial,PlayerProgress progress) {
        VehicleConfig config=VehicleConfig.read(car);
        try (VehiclePhysics physics=new VehiclePhysics(config)) {
            JsonValue triggers=asset("circuits/city/trigger");
            String id=car.getString("id");
            physics.setFlagTrigger(triggers.require("cars").require(id).asFloatArray(),
                    triggers.require("bodyLayers").getInt(id));
            stream.stageRace(row,physics);
            while (stream.hasPendingRaceTiles()) stream.loadRaceTile();
            int wallId=0;
            float x=0,y=0,z=0;
            int mask=1<<barriers.getInt("layer");
            for (JsonValue wall:barriers.require("races")) if (wall.getInt("sourceId")==race.sourceId()) {
                float[] points=CourseProps.read(wall);
                wallId=physics.addBarriers(CourseProps.box(barriers),points,barriers.getInt("layer"));
                x=points[0]+points[3]; y=points[1]; z=points[2]+points[5];
                assertTrue(race.name(),Float.isFinite(physics.linecastDistance(x,y+14,z,x,y-2,z,mask)));
            }
            RaceField field=new RaceField(race,physics,row.getInt("performanceClass"),new Random(73),row);
            try {
                float[] spawn=new float[4];
                field.place(spawn);
                assertEquals(5,field.actors.size());
                float lift=0;
                for (int i=0;i<config.count;i++)
                    lift=Math.max(lift,config.radius[i]-config.wheelY[i]+config.suspensionDistance[i]);
                physics.reset(spawn[0],spawn[1]+lift,spawn[2],spawn[3]);
                VehicleState state=physics.state();
                DriveCommand input=new DriveCommand(config);
                SuperDriftController driver=new SuperDriftController(HandlingConfig.read(car),config);
                driver.setEvent(true,false);
                float[] point=new float[4];
                float maxSpeed=0;
                int ticks=extended?5000+(int)(race.lengthMetres()*11):
                        initial?(race.sourceId()==50276?24000:1100):30;
                int lastMove=0;
                float lastDistance=0;
                for (int step=-150;step<ticks && !race.finished();step++) {
                    if (step==0) race.begin();
                    if (race.distance(0)>lastDistance+10) { lastMove=step; lastDistance=race.distance(0); }
                    if (step-lastMove>1800) break;
                    field.step();
                    // Test input follows a point ahead of the car. Only touch-equivalent inputs
                    // go into the player controller, never transforms or applied forces.
                    race.sample(race.distance(0)+12,0,point);
                    float fx=2*(state.qx*state.qz+state.qw*state.qy);
                    float fz=1-2*(state.qx*state.qx+state.qy*state.qy);
                    float dx=point[0]-state.x,dz=point[2]-state.z;
                    float error=(float)Math.atan2(dx*fz-dz*fx,dx*fx+dz*fz);
                    float steer=Math.min(1,Math.max(-1,error*1.9f));
                    float mph=driver.mph();
                    maxSpeed=Math.max(maxSpeed,mph);
                    float limit=Math.max(14,36-25*Math.abs(error));
                    driver.setInput(step<0?0:steer,step>=0 && mph<limit?1:0,mph>limit+3?.5f:0,step<0?1:0);
                    for (int i=0;i<config.count;i++) {
                        boolean terrain=state.grounded[i] && state.hitLayer[i]==9;
                        driver.setSurface(i,terrain?dirt:1,terrain,state.grounded[i] && !terrain,false);
                    }
                    driver.step(state,input);
                    physics.setPlayerMph(mph);
                    physics.step(input);
                    field.afterStep();
                    if (step%2==0) {
                        driver.update(.02f);
                        field.update(.02f);
                    }
                    assertTrue(Float.isFinite(state.x+state.y+state.z+mph));
                    for (RaceField.Actor actor:field.actors)
                        assertTrue(Float.isFinite(actor.state.x+actor.state.y+actor.state.z));
                }
                float[] moved=new float[9*8192];
                int broken=physics.readFences(moved);
                if (initial || extended) {
                    int arrivals=0;
                    for (int i=1;i<race.fieldSize();i++) if (race.finished(i)) arrivals++;
                    Log.i("RoadTest",race.sourceId()+" "+race.name()+" fallen="+broken+" cpu="+arrivals+" mph="+maxSpeed+" elapsed="+race.elapsed()+
                            " metres="+race.distance(0)+" progress="+race.progressPercent()+" finished="+race.finished()+
                            " leader="+race.distance(1)+" at="+state.x+","+state.y+","+state.z);
                }
                if (initial) {
                    assertTrue(race.name(),maxSpeed>10);
                    assertTrue(race.name(),race.distance(0)>15);
                    assertTrue(race.name(),race.distance(1)>race.gridDistance(1)+5);
                }
                boolean finish=race.finished();
                if (progress!=null) {
                    assertTrue(finish);
                    int balance=progress.tickets(),cash=progress.credits(),xp=progress.xp();
                    assertTrue(progress.finishRace(race,0));
                    assertFalse(progress.finishRace(race,0));
                    assertEquals(balance-1,progress.tickets());
                    assertEquals(cash+race.credits(0),progress.credits());
                    assertEquals(xp+race.xp(),progress.xp());
                    assertTrue(progress.enterWorldRace(race,0,car.getString("id"),5,true));
                    progress.leaveRace();
                }
                RaceField.Actor first=field.actors.get(0);
                race.reset();
                field.restart(spawn);
                assertSame(first,field.actors.get(0));
                assertFalse(race.finished());
                return finish;
            } finally {
                field.dispose();
                if (wallId!=0) {
                    physics.removeRoad(wallId);
                    assertFalse(Float.isFinite(physics.linecastDistance(x,y+14,z,x,y-2,z,mask)));
                }
                stream.bind(null);
            }
        }
    }
}
