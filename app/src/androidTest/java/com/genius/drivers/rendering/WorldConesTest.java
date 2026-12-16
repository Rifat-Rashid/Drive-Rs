package com.genius.drivers.rendering;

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
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.GZIPInputStream;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNoException;

@RunWith(AndroidJUnit4.class)
public final class WorldConesTest {
    private static JsonValue json(AssetManager assets,String path) throws Exception {
        try (InputStream in=assets.open("local/"+path+".json")) {
            return new JsonReader().parse(in);
        }
    }

    private static float[] surface(AssetManager assets,String cell,String kind) throws Exception {
        try (InputStream in=new GZIPInputStream(assets.open("local/chunks/"+cell+"."+kind+".drz"))) {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] block=new byte[8192];
            for (int n;(n=in.read(block))!=-1;) bytes.write(block,0,n);
            ByteBuffer data=MeshPacking.terrain(ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN));
            assertEquals(0x43535244,data.getInt());
            float[] xyz=new float[9*data.getInt()];
            data.asFloatBuffer().get(xyz);
            return xyz;
        }
    }

    @Test public void worldConesSettleOnTheirRoadTiles() throws Exception {
        AssetManager assets=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        JsonValue spec;
        try { spec=json(assets,"chunks/cones"); }
        catch (FileNotFoundException noPack) { assumeNoException(noPack); return; }
        VehicleConfig model=VehicleConfig.read(json(assets,"garage").get(0));
        int count=0, fallen=0;
        for (JsonValue group:spec.require("groups")) {
            try (VehiclePhysics scene=new VehiclePhysics(model)) {
                scene.addRoad(surface(assets,group.name,"col"),15);
                scene.addRoad(surface(assets,group.name,"ter"),9);
                VehiclePhysics.Cones cones=scene.addCones(spec,group.name,true);
                if (cones==null) {
                    String[] coords=group.name.split("_");
                    int x=Integer.parseInt(coords[0]), z=Integer.parseInt(coords[1]);
                    for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                        if (dx==0 && dz==0) continue;
                        String adjacent=(x+dx)+"_"+(z+dz);
                        try { scene.addRoad(surface(assets,adjacent,"col"),15); }
                        catch (FileNotFoundException noRoad) { /* terrain only */ }
                    }
                    cones=scene.addCones(spec,group.name,true);
                }
                assertNotNull("No ground under "+group.name,cones);
                scene.reset(0,200,0,0);
                DriveCommand command=new DriveCommand(model);
                for (int i=0;i<240;i++) scene.step(command);
                float[] result=cones.interpolate(1);
                int index=0;
                for (JsonValue initial:group) {
                    float y=result[index*VehiclePhysics.Props.STRIDE+1];
                    assertTrue(Float.isFinite(y));
                    if (y<initial.getFloat(1)-20) {
                        fallen++;
                        Log.w("ConeTest","fell through "+group.name+" #"+index+" at "+y);
                    }
                    index++;
                    count++;
                }
            }
        }
        Log.i("ConeTest","tested="+count+" fallen="+fallen);
        assertEquals(1101,count);
        assertEquals(0,fallen);
    }

    @Test public void airportConesMoveAndUnloadIndependently() throws Exception {
        AssetManager assets=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        JsonValue spec;
        try { spec=json(assets,"chunks/cones"); }
        catch (FileNotFoundException noPack) { assumeNoException(noPack); return; }
        VehicleConfig model=VehicleConfig.read(json(assets,"garage").get(0));
        try (VehiclePhysics scene=new VehiclePhysics(model)) {
            scene.addRoad(surface(assets,"-1_6","col"),15);
            scene.addRoad(surface(assets,"-2_6","col"),15);
            scene.addRoad(surface(assets,"-1_6","ter"),9);
            scene.addRoad(surface(assets,"-2_6","ter"),9);
            VehiclePhysics.Cones row=scene.addCones(spec,"-1_6",true);
            VehiclePhysics.Cones nearby=scene.addCones(spec,"-2_6",true);
            assertNotNull(row);
            assertNotNull(nearby);
            scene.reset(-494.006f,26.45f,3342.466f,90);
            DriveCommand input=new DriveCommand(model);
            for (int i=0;i<150;i++) scene.step(input);
            float[] initial=row.interpolate(1).clone();
            // Give the car one initial velocity. All subsequent changes come from the simulation.
            input.vx=25;
            input.replaceVelocity=true;
            VehicleState s=scene.state();
            int contacts=0;
            for (int i=0;i<200;i++) {
                scene.step(input);
                input.replaceVelocity=false;
                for (int k=0;k<s.impactCount;k++) if (s.impactLayer[k]==19) contacts++;
            }
            int moved=0;
            float[] current=row.interpolate(.5f);
            for (int i=0;i<current.length;i+=VehiclePhysics.Props.STRIDE) {
                if (Math.abs(initial[i+2]-3342.466f)>.55f || initial[i]<-483 || initial[i]>-460) continue;
                if (Math.hypot(current[i]-initial[i],current[i+2]-initial[i+2])>.5) moved++;
            }
            Log.i("ConeTest","contacts="+contacts+" moved="+moved+" speed="+s.vx+" x="+s.x);
            assertTrue("No impact on cone layer",contacts>0);
            assertEquals("All six should scatter",6,moved);
            assertTrue("Car stopped in cone row",s.x>-459 && s.vx>12);
            row.close();
            row.close();
            scene.step(input);
            assertTrue(Float.isFinite(nearby.interpolate(1)[0]));
            VehiclePhysics.Cones reload=scene.addCones(spec,"-1_6",true);
            row.close();
            assertEquals(row.count,reload.count);
            try {
                row.interpolate(.5f);
                fail("Removed group still bound");
            } catch (IllegalStateException expected) {
                assertTrue(Float.isFinite(reload.interpolate(1)[0]));
            }
        }
    }
}
