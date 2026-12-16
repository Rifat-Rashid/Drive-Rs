package com.genius.drivers;

import android.content.res.AssetManager;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.ActiveWing;
import com.genius.drivers.simulation.ActiveAero;
import com.genius.drivers.simulation.HuayraAero;
import com.genius.drivers.simulation.LaFerrariAero;
import com.genius.drivers.simulation.HandlingConfig;
import com.genius.drivers.simulation.SuperDriftController;
import java.io.FileNotFoundException;
import java.io.InputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

@RunWith(AndroidJUnit4.class)
public final class ActiveWingDriveTest {
    private static JsonValue car(String id) throws Exception {
        AssetManager pack=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        try (InputStream stream=pack.open("local/dealer/cars.json")) {
            for (JsonValue item:new JsonReader().parse(stream))
                if (id.equals(item.getString("id"))) return item;
            return null;
        } catch (FileNotFoundException absent) {
            return null;
        }
    }

    private static final class Run {
        float speed, begin, distance, maxAngle;
    }

    // Use the same controller, tyres, dry contacts and handling wing in both trials.
    // Only the airbrake receives a different pedal signal.
    private Run stop(JsonValue car,boolean airbrake) {
        VehicleConfig body=VehicleConfig.read(car);
        SuperDriftController driver=new SuperDriftController(HandlingConfig.read(car),body);
        DriveCommand command=new DriveCommand(body);
        ActiveAero wing=ActiveAero.create(car.getString("id"));
        boolean flaps=wing instanceof HuayraAero;
        Run run=new Run();
        try (VehiclePhysics physics=new VehiclePhysics(body)) {
            physics.addPlane(0);
            physics.reset(0,.69f,0,0);
            VehicleState state=physics.state();
            boolean stopping=false;
            for (int tick=0;tick<5000;tick++) {
                if (!stopping && state.vz>=300/3.6f) {
                    stopping=true;
                    run.begin=state.z;
                    run.speed=state.vz;
                    assertEquals(flaps?13:18,rearAngle(wing),.01f);
                }
                driver.setInput(0,tick>=120 && !stopping?1:0,stopping?1:0,0);
                for (int i=0;i<body.count;i++) driver.setSurface(i,1,false,state.grounded[i],false);
                driver.step(state,command);
                wing.step(command,state,driver.forwardSpeed(),airbrake?driver.brake():0,VehiclePhysics.STEP);
                run.maxAngle=Math.max(run.maxAngle,rearAngle(wing));
                physics.step(command);
                driver.update(VehiclePhysics.STEP);
                assertTrue(Float.isFinite(state.z));
                if (tick%500==499) Log.i("AeroTrace",car.getString("id")+" step="+tick
                        +" kmh="+state.vz*3.6f+" gear="+driver.gear()+" rpm="+driver.rpm()
                        +" throttle="+driver.throttle()+" brake="+driver.brake()+" x="+state.x+" z="+state.z);
                if (stopping && state.vz<.25f) {
                    run.distance=state.z-run.begin;
                    assertEquals(0,rearAngle(wing),.001f);
                    return run;
                }
            }
        }
        throw new AssertionError("Did not complete 300 km/h braking run");
    }

    @Test public void coupePullsThroughSevenGearsAndDeploysUnderBraking() throws Exception {
        JsonValue spec=car(LaFerrariAero.ID);
        assumeNotNull(spec);
        VehicleConfig body=VehicleConfig.read(spec);
        SuperDriftController driver=new SuperDriftController(HandlingConfig.read(spec),body);
        DriveCommand cmd=new DriveCommand(body);
        LaFerrariAero aero=(LaFerrariAero)ActiveAero.create(LaFerrariAero.ID);
        int[] shifts={49,77,104,135,170,209};
        int gear=0;
        float peak=0,extension=0;
        try (VehiclePhysics physics=new VehiclePhysics(body)) {
            physics.addPlane(0);
            physics.reset(0,.69f,0,0);
            VehicleState s=physics.state();
            for (int tick=0;tick<4200;tick++) {
                boolean braking=tick>=3100;
                driver.setInput(0,tick>=150 && !braking?1:0,braking && s.vz>1?1:0,braking && s.vz<=1?1:0);
                for (int i=0;i<body.count;i++) driver.setSurface(i,1,false,s.grounded[i],false);
                driver.step(s,cmd);
                aero.step(cmd,s,driver.forwardSpeed(),driver.brake(),VehiclePhysics.STEP);
                physics.step(cmd);
                driver.update(VehiclePhysics.STEP);
                assertTrue(driver.rpm()>0 && driver.rpm()<=9250.1f);
                if (!braking && driver.gear()!=gear) {
                    assertEquals(gear+1,driver.gear());
                    if (gear!=0) assertEquals(shifts[gear-1],s.vz/.44704f,2.5f);
                    else assertEquals(2900,driver.rpm(),150);
                    gear++;
                }
                if (!braking && gear==1) assertTrue(driver.rpm()>2600);
                peak=Math.max(peak,s.vz);
                extension=Math.max(extension,aero.extension());
            }
            assertEquals(7,gear);
            assertEquals(350,peak*3.6f,2);
            assertEquals(1,extension,.001f);
            assertEquals(0,aero.extension(),.001f);
            assertEquals(0,s.vz,.25f);
        }
    }

    @Test public void airbrakeShortensStopOnDryStraight() throws Exception {
        compare("VeyronSS",18,55);
    }

    @Test public void rearFlapsShortenStopOnDryStraight() throws Exception {
        compare(HuayraAero.ID,13,35);
    }

    private static float rearAngle(ActiveAero wing) {
        if (wing instanceof ActiveWing) return ((ActiveWing)wing).wingDegrees();
        HuayraAero aero=(HuayraAero)wing;
        return (aero.degrees(2)+aero.degrees(3))*.5f;
    }

    private void compare(String id,float cruise,float brake) throws Exception {
        JsonValue car=car(id);
        assumeNotNull(car);
        Run normal=stop(car,false), active=stop(car,true);
        Log.i("AeroTest",id+" speed="+active.speed*3.6f+" km/h, handling="+normal.distance
                +" m, airbrake="+active.distance+" m");
        assertEquals(normal.speed,active.speed,.01f);
        assertEquals(normal.begin,active.begin,.05f);
        assertEquals(brake,active.maxAngle,.01f);
        assertEquals(cruise,normal.maxAngle,.01f);
        assertTrue(active.distance>0 && active.distance<normal.distance);
    }
}
