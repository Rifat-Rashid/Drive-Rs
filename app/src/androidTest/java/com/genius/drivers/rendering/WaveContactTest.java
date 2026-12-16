package com.genius.drivers.rendering;

import android.content.res.AssetManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.physics.Waterline;
import java.io.InputStream;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public final class WaveContactTest {
    @Test public void parkedFleetDeflectsWaterAtTheBodyWithTheTiresBelowTheSurface() throws Exception {
        AssetManager assets=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        assumeTrue(Arrays.asList(assets.list("")).contains("local"));
        WaterSpray spray=new WaterSpray();
        int checked=0;
        for (String file:new String[]{"local/garage.json","local/dealer/cars.json"}) {
            try (InputStream in=assets.open(file)) {
                for (JsonValue item:new JsonReader().parse(in)) {
                    String id=item.getString("id");
                    VehicleConfig car=VehicleConfig.read(item);
                    Waterline outline=new Waterline(car);
                    assertTrue(id,outline.top>outline.bottom);
                    assertEquals(id,12,outline.count());
                    float area=0;
                    for (int i=0;i<outline.count();i++) {
                        int j=(i+1)%outline.count();
                        area+=outline.x(i)*outline.z(j)-outline.x(j)*outline.z(i);
                    }
                    assertTrue(id,area>0);
                    float[][] waves={{.42f,0,0,0},{1,0,0,1},{0,1,1,0},
                            {0,0,0,0},{(float)Math.PI,0,0,0},{0,0,0,0}};
                    Shoreline water=new Shoreline(new float[]{0,9,0},new float[]{100,100},new float[]{1,1,1},waves);
                    VehicleState state=new VehicleState(car.count);
                    state.y=9.1f-outline.bottom;
                    Arrays.fill(state.grounded,true);
                    Arrays.fill(state.hitLayer,9);
                    Arrays.fill(state.hitY,5f);
                    for (int i=0;i<24;i++) {
                        water.advance(null,.01f);
                        spray.step(water,state,car,.01f);
                        if (i==0) assertEquals(id,0,spray.live);
                    }
                    assertTrue(id,spray.live>0 && spray.live<=WaterSpray.CAPACITY);
                    checked++;
                }
            }
        }
        assertTrue(checked>0);
        android.util.Log.i("WaveContact","Parked body contacts verified for "+checked+" vehicles");
    }
}
