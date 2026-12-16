package com.genius.drivers.traffic;

import android.content.res.AssetManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public final class TrafficDensityTest {
    // Sixteen parallel lanes with two separated, in-range spawn options per lane.
    private static byte[] roadGrid() {
        ByteBuffer bytes=ByteBuffer.allocate(12+16*8+48*13);
        bytes.putInt(0x44525431).putInt(16).putInt(48);
        for (int i=0;i<16;i++) bytes.putInt(1).putInt(3);
        for (int i=0;i<16;i++) for (int j=0;j<3;j++)
            bytes.putFloat((i-7.5f)*13).putFloat(0).putFloat(208+j*32).put((byte)0);
        return bytes.array();
    }

    @Test public void changeDensityInTheRunningScene() throws Exception {
        AssetManager assets=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        assumeTrue(Arrays.asList(assets.list("")).contains("local"));
        JsonValue settings;
        try (InputStream in=assets.open("local/traffic/models.json")) {
            settings=new JsonReader().parse(in);
        }
        Random selectAll=new Random(1) {
            @Override public int nextInt(int bound) { return bound==3 ? 1 : super.nextInt(bound); }
        };
        VehicleConfig model=VehicleConfig.read(settings.require("models").get(0));
        PerspectiveCamera camera=new PerspectiveCamera();
        DriveCommand input=new DriveCommand(model);
        try (VehiclePhysics.Road tile=VehiclePhysics.cookRoad(new float[]{
                     -400,0,-400, -400,0,400, 400,0,400, 400,0,400, 400,0,-400, -400,0,-400});
             VehiclePhysics scene=new VehiclePhysics(model);
             TrafficSystem traffic=new TrafficSystem(32,selectAll,roadGrid(),settings)) {
            scene.addRoad(tile,9);
            scene.reset(0,1,0,0);
            traffic.bind(scene);
            traffic.addRoad(tile,9);
            for (int expected:new int[]{16,32,16,32}) {
                traffic.setEnhanced(expected==32,scene.state());
                assertEquals(expected,traffic.limit());
                for (int i=0;i<16;i++) {
                    traffic.step(scene.state(),camera);
                    scene.step(input);
                }
                assertEquals(expected,traffic.activeCount());
                int[] occupancy=new int[16];
                for (TrafficSystem.Car actor:traffic.cars) if (actor.active) {
                    assertTrue(Float.isFinite(actor.state.x+actor.state.y+actor.state.z));
                    occupancy[Math.round(actor.state.x/13+7.5f)]++;
                }
                for (int n:occupancy) assertEquals(expected/16,n);
            }
            traffic.removeRoad(tile);
            traffic.step(scene.state(),camera);
            assertEquals(0,traffic.activeCount());
            scene.step(input);
        }
    }
}
