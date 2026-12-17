package com.genius.drivers.traffic;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Exercise the same asset constructor used by Android, without loading native physics. */
public final class TrafficLoadingTest {
    private final File root=new File("src/main/assets").isDirectory()
            ? new File("src/main/assets") : new File("app/src/main/assets");
    private int reads;

    private FileHandle asset(String name) {
        return new FileHandle(new File(root,name));
    }

    private Files files() {
        return (Files)Proxy.newProxyInstance(Files.class.getClassLoader(),new Class<?>[]{Files.class},
                (proxy,method,args)->{
                    if (!method.getName().equals("internal")) throw new AssertionError(method);
                    String name=(String)args[0];
                    if (!name.equals("riviera/lanes.bin")) return asset(name);
                    return new FileHandle(new File(root,name)) {
                        @Override public byte[] readBytes() {
                            reads++;
                            return super.readBytes();
                        }
                    };
                });
    }

    @Test public void southIsReadOnlyOnDemandAndSharedByTrafficAndPrediction() {
        assumeTrue(asset("local/traffic/models.json").exists());
        Files original=Gdx.files;
        try {
            Gdx.files=files();
            for (boolean predictFirst:new boolean[]{false,true}) {
                reads=0;
                try (TrafficSystem system=new TrafficSystem()) {
                    TrafficNetwork base=system.activeNetwork(0,0);
                    TrafficNetwork east=system.activeNetwork(8420,-2095);
                    assertNotSame(base,east);
                    assertSame(base,system.activeNetwork(-3456,-3000));
                    int lines=base.lanes.length+east.lanes.length;
                    assertEquals(lines,system.roadLanes().length);
                    system.reset();
                    assertEquals(0,reads);
                    float[][] south=predictFirst ? system.rivieraRoadLanes() : null;
                    assertEquals(predictFirst ? 1 : 0,reads);
                    TrafficNetwork graph=system.activeNetwork(8420,-3001);
                    assertNotSame(east,graph);
                    assertEquals(1,reads);
                    if (south==null) south=system.rivieraRoadLanes();
                    assertEquals(graph.lanes.length,south.length);
                    assertEquals(graph.points[0].z,south[0][2],0);
                    system.reset();
                    assertSame(base,system.activeNetwork(0,-2999));
                    assertSame(graph,system.activeNetwork(-6000,-5000));
                    assertEquals(lines,system.roadLanes().length);
                    assertEquals(1,reads);
                }
            }
            reads=0;
            try (TrafficSystem unused=new TrafficSystem()) {
                unused.reset();
            }
            assertEquals(0,reads);
        } finally {
            Gdx.files=original;
        }
    }

    @Test public void suppliedGraphsRemainAvailableWithoutGdx() {
        assumeTrue(asset("local/traffic/models.json").exists());
        try (TrafficSystem system=new TrafficSystem(16,new Random(1),
                asset("local/traffic/lanes.bin").readBytes(),
                new JsonReader().parse(asset("local/traffic/models.json")),
                asset("alpine/lanes.bin").readBytes(),asset("riviera/lanes.bin").readBytes())) {
            int lines=system.activeNetwork(0,0).lanes.length
                    + system.activeNetwork(8400,0).lanes.length
                    + system.activeNetwork(8400,-5000).lanes.length;
            assertEquals(lines,system.roadLanes().length);
        }
    }
}
