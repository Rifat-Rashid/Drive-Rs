package com.genius.drivers;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.backends.android.AndroidPreferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.world.SpeedCameras;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public final class SpeedCameraTest {
    private JsonValue json(AssetManager assets,String path) throws IOException {
        try (InputStream in=assets.open("local/"+path)) {
            return new JsonReader().parse(in);
        }
    }

    @Test public void allRoadsideBestsSurviveReloadInAnIsolatedProfile() throws IOException {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AssetManager assets=app.getAssets();
        assumeTrue(Arrays.asList(assets.list("")).contains("local"));
        assumeTrue(Arrays.asList(assets.list("local")).contains("radar"));
        JsonValue data=json(assets,"radar/speed-cameras.json");
        JsonValue triggers=json(assets,"circuits/city/trigger.json");
        String session="sensor-test-"+java.util.UUID.randomUUID();
        SharedPreferences file=app.getSharedPreferences(session,Context.MODE_PRIVATE);
        try {
            SpeedCameras cameras=new SpeedCameras(data,triggers,new AndroidPreferences(file));
            assertEquals(29,cameras.size());
            VehicleState player=new VehicleState(4);
            String vehicle=triggers.require("cars").child.name();
            float[] shape=triggers.require("cars").child.asFloatArray();
            for (int i=0;i<cameras.size();i++) {
                cameras.beginDrive(vehicle);
                float[] center=data.require("cameras").get(i).require("center").asFloatArray();
                player.x=center[0]-shape[0];
                player.y=center[1]-shape[1];
                player.z=center[2]-shape[2];
                player.vx=45+i;
                cameras.step(player);
                assertSame(cameras.camera(i),cameras.notice());
                assertSame(cameras.notice(),cameras.flash());
                assertTrue(cameras.notice().newRecord());
            }
            SpeedCameras next=new SpeedCameras(data,triggers,new AndroidPreferences(
                    app.getSharedPreferences(session,Context.MODE_PRIVATE)));
            for (int i=0;i<next.size();i++) {
                int mph=(int)((45+i)*data.getFloat("mphPerMps"));
                assertEquals(mph,next.camera(i).bestMph());
                assertEquals(mph>=150?2:1,next.camera(i).stars());
                assertEquals(i!=0,next.camera(i).locked);
            }
            assertEquals(58,file.getAll().size());
        } finally {
            app.deleteSharedPreferences(session);
        }
    }
}
