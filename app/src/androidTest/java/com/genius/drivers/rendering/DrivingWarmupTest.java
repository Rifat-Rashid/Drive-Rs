package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.genius.drivers.MainActivity;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNoException;

@RunWith(AndroidJUnit4.class)
public final class DrivingWarmupTest {
    private static Object get(Object object,String name) throws ReflectiveOperationException {
        Field field=object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    @Test public void enhancedTrafficAndCabinReadyBeforeFirstCameraSwitch() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (InputStream pack=app.getAssets().open("local/garage.json")) {
            assertTrue(pack.read()>=0);
        } catch (IOException e) { assumeNoException(e); }
        Intent intent=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","lamps").putExtra("weather",247f);
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(intent)) {
            FutureTask<Void> check=new FutureTask<>(()->{
                DriveRenderer renderer=(DriveRenderer)get(Gdx.app.getApplicationListener(),"renderer");
                assertTrue(renderer.enhanced);
                Geometry[] models=(Geometry[])get(renderer,"models");
                assertEquals(models.length,renderer.preparedTrafficModels);
                for (Geometry model:models) assertNotNull(model);
                assertFalse(renderer.cockpit.active);
                assertNotNull(get(renderer.cockpit,"cabin"));
                assertNotNull(get(get(renderer.cockpit,"gtao"),"field"));
                assertEquals(0,Gdx.gl.glGetError());
                return null;
            });
            // Let the first render propagate the selected graphics preset.
            activity.onActivity(host->host.postRunnable(()->host.postRunnable(check)));
            check.get(45,TimeUnit.SECONDS);
        }
    }
}
