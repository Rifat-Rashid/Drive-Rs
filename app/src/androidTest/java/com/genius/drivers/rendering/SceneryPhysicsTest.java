package com.genius.drivers.rendering;

import android.content.res.AssetManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehiclePhysics;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.FileNotFoundException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNoException;

@RunWith(AndroidJUnit4.class)
public final class SceneryPhysicsTest {
    private static AssetManager assets() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
    }

    private static VehicleConfig car() throws Exception {
        try (InputStream in=assets().open("local/garage.json")) {
            return VehicleConfig.read(new JsonReader().parse(in).get(0));
        }
    }

    @Test public void primitiveDirectionsLayersAndUnload() throws Exception {
        try (VehiclePhysics scene=new VehiclePhysics(car())) {
            int h=scene.addScenery(new float[]{
                    0,0,15, 0,1,0, .5f,3,11,
                    0,0,25, 0,0,0, 2,0,12,
                    0,0,40, 4,3,1, 0,0,0,
                    0,0,50, -1,0,0, .25f,2,11
            });
            assertEquals(14.5,scene.linecastDistance(0,2,0,0,2,60,1<<11),.001);
            assertEquals(23,scene.linecastDistance(0,0,0,0,0,60,1<<12),.001);
            assertEquals(39,scene.linecastDistance(0,0,0,0,0,60,1),.001);
            assertEquals(49.75,scene.linecastDistance(1.8f,0,0,1.8f,0,60,1<<11),.001);
            assertTrue(Float.isNaN(scene.roadHeight(0,5,15)));
            assertTrue(scene.removeRoad(h));
            assertFalse(scene.removeRoad(h));
            assertTrue(Float.isNaN(scene.linecastDistance(0,0,0,0,0,60,-1)));
            for (float[] bad:new float[][]{ {},{1},{0,0,0,0,0,0,1,2,11},
                    {0,0,0,0,0,0,1,0,32},{0,0,0,1,1,1,Float.NaN,0,0} }) {
                try { scene.addScenery(bad); fail("Accepted invalid group"); }
                catch (IllegalArgumentException expected) { /* no actor added */ }
            }
        } catch (FileNotFoundException noPack) { assumeNoException(noPack); }
    }

    @Test public void everyPackedGroupAttachesAndDetaches() throws Exception {
        try (InputStream in=assets().open("local/world34/shapes.bin");
             VehiclePhysics scene=new VehiclePhysics(car())) {
            ByteArrayOutputStream file=new ByteArrayOutputStream();
            byte[] buf=new byte[8192];
            for (int n;(n=in.read(buf))!=-1;) file.write(buf,0,n);
            AtomicInteger checked=new AtomicInteger();
            SceneryShapes.read(file.toByteArray(),(x,z,rows)->{
                int handle=scene.addScenery(rows);
                for (int i=0;i<rows.length;i+=9) {
                    float cx=rows[i],cy=rows[i+1],cz=rows[i+2];
                    int mask=1<<(int)rows[i+8];
                    float span=rows[i+6]==0?rows[i+3]+2:rows[i+6]+rows[i+7]+2;
                    assertTrue("Missing collider "+x+","+z+" #"+i/9,Float.isFinite(
                            scene.linecastDistance(cx-span,cy,cz,cx+span,cy,cz,mask)));
                    checked.incrementAndGet();
                }
                assertTrue(scene.removeRoad(handle));
                assertTrue(Float.isNaN(scene.linecastDistance(rows[0]-20,rows[1],rows[2],
                        rows[0]+20,rows[1],rows[2],-1)));
            });
            assertTrue(checked.get()>0);
            android.util.Log.i("WorldAudit","Scenery queries="+checked);
        } catch (FileNotFoundException noPack) { assumeNoException(noPack); }
    }

    @Test public void rainStopsBelowEitherWindingButContinuesAboveTheDeck() throws Exception {
        try (VehiclePhysics scene=new VehiclePhysics(car())) {
            float[] deck={-5,7,-5, 5,7,-5, 0,7,5};
            for (int[] winding:new int[][]{{0,1,2},{1,0,2}}) {
                int roof=scene.addRoad(deck,winding,15);
                assertTrue(WorldStream.sheltered(scene,0,2,0));
                assertFalse(WorldStream.sheltered(scene,0,9,0));
                assertFalse(WorldStream.sheltered(scene,6,2,0));
                assertTrue(scene.removeRoad(roof));
                assertFalse(WorldStream.sheltered(scene,0,2,0));
            }
            scene.addScenery(new float[]{0,5,0,0,1,0,1,2,11});
            assertFalse(WorldStream.sheltered(scene,0,1,0));
        } catch (FileNotFoundException noPack) { assumeNoException(noPack); }
    }
}
