package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.genius.drivers.MainActivity;
import com.genius.drivers.traffic.TrafficSystem;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in real mesh/texture uploads, one stream update per bench frame. */
@RunWith(AndroidJUnit4.class)
public final class WorldPredictionTest {
    @Test public void stagedRowWaitsForActualWindow() throws Exception {
        assumeTrue("Set worldPrediction=1 with the world pack installed",
                "1".equals(InstrumentationRegistry.getArguments().getString("worldPrediction")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent bench=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> host=ActivityScenario.launch(bench)) {
            Probe probe=new Probe();
            host.onActivity(activity->activity.postRunnable(probe));
            probe.done.get(60,TimeUnit.SECONDS);
        }
    }

    private static final class Probe implements Runnable {
        final CompletableFuture<Void> done=new CompletableFuture<>();
        TrafficSystem traffic;
        WorldStream world;
        List<?> roads;
        int stage,visible,slices;

        private boolean frame() throws Exception {
            if (world==null) {
                traffic=new TrafficSystem();
                world=new WorldStream(traffic);
                Field tiles=TrafficSystem.class.getDeclaredField("tiles");
                tiles.setAccessible(true);
                roads=(List<?>)tiles.get(traffic);
            }
            switch (stage) {
                case 0:
                    assertTrue(world.update(250,250,true));
                    if (world.progress()<1) return false;
                    assertEquals(9,roads.size());
                    visible=world.visible.size();
                    break;
                case 1:
                    // 258 m still has a 3x3 window. The next 8 m sample
                    // forecasts the entire positive-X horizon row.
                    assertTrue(world.update(258,250,true));
                    assertEquals(visible,world.visible.size());
                    assertEquals(9,roads.size());
                    assertFalse(world.loaded(1001,250));
                    assertEquals(0,world.predictionHits);
                    if (world.predictedUploads<3) return false;
                    assertEquals(3,world.maxPending);
                    assertTrue(world.stagedSlices>=3);
                    break;
                case 2: case 3: case 4:
                    assertTrue(world.update(264,250,true));
                    assertEquals(stage-1,world.predictionReady);
                    assertEquals(9,roads.size());
                    assertTrue(world.loaded(1001,250));
                    assertEquals(stage>=3,world.loaded(1001,-250));
                    assertEquals(stage>=4,world.loaded(1001,750));
                    break;
                case 5:
                    assertTrue(world.update(510,250,true));
                    assertEquals(9,roads.size());
                    assertEquals(1,world.synchronousDecodes);
                    break;
                case 6:
                    assertTrue(world.update(264,250,true));
                    slices=world.stagedSlices;
                    break;
                case 7:
                    assertTrue(world.update(256,250,true));
                    if (world.stagedSlices==slices) return false;
                    break;
                case 8:
                    // Invalidate partial work, including shared textures.
                    assertTrue(world.update(256,250,false));
                    assertTrue(world.predictionDrops>0);
                    assertFalse(world.loaded(-750,250));
                    assertEquals(9,roads.size());
                    break;
                default:
                    assertTrue(world.update(1750,-1750,true));
                    assertTrue(world.loaded(1750,-1750));
                    assertFalse(world.loaded(250,250));
                    assertEquals(2,world.synchronousDecodes);
                    assertEquals(3,world.predictionHits);
                    Log.i("WorldPrediction","hits="+world.predictionHits+" staged="+world.predictionReady
                            +" drops="+world.predictionDrops+" slices="+world.stagedSlices
                            +" totalNs="+world.stagedNs+" peakNs="+world.maxStagedNs);
                    return true;
            }
            stage++;
            return false;
        }

        @Override public void run() {
            try {
                boolean finished=frame();
                assertEquals("GL error at stage "+stage,GL20.GL_NO_ERROR,Gdx.gl.glGetError());
                if (!finished) {
                    Gdx.app.postRunnable(this);
                    return;
                }
                world.dispose();
                world=null;
                assertTrue(roads.isEmpty());
                traffic.close();
                assertEquals(GL20.GL_NO_ERROR,Gdx.gl.glGetError());
                done.complete(null);
            } catch (Throwable error) {
                done.completeExceptionally(error);
                if (world!=null) world.dispose();
                if (traffic!=null) traffic.close();
            }
        }
    }
}
