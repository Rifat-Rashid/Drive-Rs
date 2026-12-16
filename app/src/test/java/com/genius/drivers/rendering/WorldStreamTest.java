package com.genius.drivers.rendering;

import org.junit.Test;
import java.util.HashSet;
import static org.junit.Assert.*;

public final class WorldStreamTest {
    @Test public void floorAcrossSignedWorldBoundaries() {
        assertEquals(-1,WorldStream.cell(-0.0001f));
        assertEquals(0,WorldStream.cell(0));
        assertEquals(1,WorldStream.cell(500));
        assertEquals(-1,WorldStream.cell(-500));
        assertEquals(-2,WorldStream.cell(-500.001f));
        assertEquals(-7,WorldStream.cell(-3187.02f));
        assertEquals(3,WorldStream.cell(1587.1f));
    }

    @Test public void horizonCoversFarPlaneAcrossSignedEdgesAndKeepsSimulationLocal() {
        for (float x:new float[]{-1000f,-500.01f,-250f,-.01f,0,205,250,295,499.99f,500}) {
            int cx=WorldStream.cell(x);
            assertEquals(0,WorldStream.edge(x,cx,false));
            for (float z:new float[]{-500.01f,-250f,0,205,250,499.99f}) {
                int cz=WorldStream.cell(z),core=0,extra=0;
                int ex=WorldStream.edge(x,cx,true),ez=WorldStream.edge(z,cz,true);
                for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++) {
                    boolean near=WorldStream.near(i,j);
                    boolean far=WorldStream.horizon(i,j,ex,ez);
                    assertFalse(near && far);
                    assertFalse(WorldStream.horizon(i,j,0,0));
                    if (near) core++;
                    if (far) extra++;
                    float dx=Math.max(0,Math.abs(x-(cx+i+.5f)*500)-250);
                    float dz=Math.max(0,Math.abs(z-(cz+j+.5f)*500)-250);
                    if (Math.hypot(dx,dz)<=671) assertTrue(near || far);
                }
                assertEquals(9,core);
                assertEquals((Math.abs(ex)+Math.abs(ez))*3,extra);
            }
        }
    }

    @Test public void cellKeysAreUniqueAcrossAxes() {
        HashSet<Integer> keys=new HashSet<>();
        for (int x=-20;x<=20;x++) for (int z=-20;z<=20;z++)
            assertTrue(keys.add(WorldStream.id(x,z)));
    }
}
