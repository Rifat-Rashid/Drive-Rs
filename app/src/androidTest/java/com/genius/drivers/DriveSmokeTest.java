package com.genius.drivers;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.badlogic.gdx.Gdx;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DriveSmokeTest {
    private static long renderedFrame(ActivityScenario<MainActivity> activity) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        long[] frame = {-1};
        boolean[] gl3 = new boolean[1];
        activity.onActivity(host -> host.postRunnable(() -> {
            frame[0] = host.getGraphics().getFrameId();
            gl3[0] = host.getGraphics().isGL30Available() && Gdx.gl30 != null;
            done.countDown();
        }));
        assertTrue("Render thread did not answer", done.await(30, TimeUnit.SECONDS));
        assertTrue("ES 3 context missing", gl3[0]);
        return frame[0];
    }

    @Test public void runsOfflineAndResumesRendering() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals(PackageManager.PERMISSION_DENIED,
                app.checkSelfPermission(android.Manifest.permission.INTERNET));
        boolean local;
        try (InputStream pack = app.getAssets().open("local/garage.json")) {
            local = pack.read() >= 0;
        } catch (IOException absent) {
            local = false;
        }
        Intent launch = new Intent(app, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run", local ? "traffic" : "bench");
        try (ActivityScenario<MainActivity> activity = ActivityScenario.launch(launch)) {
            long start = renderedFrame(activity);
            Thread.sleep(1800);
            long next = renderedFrame(activity);
            assertTrue("No running simulation", next > start + 2);
            activity.moveToState(Lifecycle.State.CREATED);
            activity.moveToState(Lifecycle.State.RESUMED);
            long resumed = renderedFrame(activity);
            Thread.sleep(300);
            assertTrue("Render thread stopped at resume", renderedFrame(activity) > resumed);
        }
    }
}
