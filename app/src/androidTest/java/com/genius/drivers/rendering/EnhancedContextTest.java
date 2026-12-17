package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import android.opengl.GLSurfaceView;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.AndroidGraphics;
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer;
import com.badlogic.gdx.utils.Array;
import com.genius.drivers.MainActivity;
import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNoException;

@RunWith(AndroidJUnit4.class)
public final class EnhancedContextTest {
    private static final class Registry extends RenderTarget {
        private Registry() { super(1,1,false); }

        static Map<GLFrameBuffer<?>,Object> snapshot() {
            Map<GLFrameBuffer<?>,Object> attachments=new IdentityHashMap<>();
            Array<?> list=buffers.get(Gdx.app);
            if (list!=null) for (Object item:list) {
                GLFrameBuffer<?> target=(GLFrameBuffer<?>)item;
                int count=target.getTextureAttachments().size;
                assertTrue("Unexpected attachment count "+count,count==1 || count==2);
                assertNull("Repeated target",attachments.put(target,target.getColorBufferTexture()));
            }
            return attachments;
        }
    }

    private static Map<GLFrameBuffer<?>,Object> targets(ActivityScenario<MainActivity> activity) throws Exception {
        for (int tries=0;tries<60;tries++) {
            FutureTask<Map<GLFrameBuffer<?>,Object>> read=new FutureTask<>(Registry::snapshot);
            // Cockpit preloading now creates the scene targets before the first
            // outdoor draw. Wait across a render so the snapshot includes the
            // actual driving targets, including the mirror and sun shafts.
            activity.onActivity(host->host.postRunnable(()->host.postRunnable(read)));
            Map<GLFrameBuffer<?>,Object> targets=read.get(30,TimeUnit.SECONDS);
            if (targets.size()>=11) {
                int scene=0;
                for (GLFrameBuffer<?> target:targets.keySet())
                    if (target.getTextureAttachments().size==2) scene++;
                assertEquals("Expected one color + depth scene",1,scene);
                return targets;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No Enhanced lighting targets");
    }

    @Test public void recreatesOutdoorTargetsOnceOnContextLoss() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (InputStream pack=app.getAssets().open("local/garage.json")) {
            assertTrue(pack.read()>=0);
        } catch (IOException e) { assumeNoException(e); }
        Intent launch=new Intent(app,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","grove").putExtra("weather",6f);
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(launch)) {
            Map<GLFrameBuffer<?>,Object> before=targets(activity);
            activity.onActivity(host->{
                AndroidGraphics graphics=(AndroidGraphics)host.getGraphics();
                ((GLSurfaceView)graphics.getView()).setPreserveEGLContextOnPause(false);
            });
            activity.moveToState(Lifecycle.State.CREATED);
            activity.moveToState(Lifecycle.State.RESUMED);
            Map<GLFrameBuffer<?>,Object> after=targets(activity);
            assertEquals(before.keySet(),after.keySet());
            for (GLFrameBuffer<?> target:before.keySet()) {
                assertNotSame(before.get(target),after.get(target));
            }
        }
    }
}
