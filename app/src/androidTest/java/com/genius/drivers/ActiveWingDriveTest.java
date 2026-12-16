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
    private static JsonValue car() throws Exception {
        AssetManager pack=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        try (InputStream stream=pack.open("local/dealer/cars.json")) {
            for (JsonValue item:new JsonReader().parse(stream))
                if (ActiveWing.supports(item.getString("id"))) return item;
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
        ActiveWing wing=new ActiveWing();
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
                    assertEquals(18,wing.wingDegrees(),.01f);
                }
                driver.setInput(0,tick>=120 && !stopping?1:0,stopping?1:0,0);
                for (int i=0;i<body.count;i++) driver.setSurface(i,1,false,state.grounded[i],false);
                driver.step(state,command);
                wing.step(command,state,driver.forwardSpeed(),airbrake?driver.brake():0,VehiclePhysics.STEP);
                run.maxAngle=Math.max(run.maxAngle,wing.wingDegrees());
                physics.step(command);
                driver.update(VehiclePhysics.STEP);
                assertTrue(Float.isFinite(state.z));
                if (stopping && state.vz<.25f) {
                    run.distance=state.z-run.begin;
                    assertEquals(0,wing.rise(),.001f);
                    return run;
                }
            }
        }
        throw new AssertionError("Did not complete 300 km/h braking run");
    }

    @Test public void airbrakeShortensStopOnDryStraight() throws Exception {
        JsonValue car=car();
        assumeNotNull(car);
        Run normal=stop(car,false), active=stop(car,true);
        Log.i("AeroTest","speed="+active.speed*3.6f+" km/h, handling="+normal.distance
                +" m, airbrake="+active.distance+" m");
        assertEquals(normal.speed,active.speed,.01f);
        assertEquals(normal.begin,active.begin,.05f);
        assertEquals(55,active.maxAngle,.01f);
        assertEquals(18,normal.maxAngle,.01f);
        assertTrue(active.distance>0 && active.distance<normal.distance);
    }
}
