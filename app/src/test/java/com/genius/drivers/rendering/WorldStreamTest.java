package com.genius.drivers.rendering;

import org.junit.Test;
import java.util.HashSet;
import static org.junit.Assert.*;

public final class WorldStreamTest {
    @Test public void mirroredAndRegularRoofFacesBothPointDown() {
        float[] roof=new float[4*9];
        roof[9]=roof[27]=3;
        roof[20]=roof[29]=4;
        roof[10]=roof[28]=1;
        roof[3]=-1;
        short[] triangles={0,1,2, 1,2,3};
        Geometry.faceTunnelInterior(roof,triangles);
        assertArrayEquals(new short[]{0,1,2, 1,3,2},triangles);
        for (int i=0;i<roof.length;i+=9) {
            assertEquals(1/Math.sqrt(10),roof[i+3],1e-6);
            assertEquals(-3/Math.sqrt(10),roof[i+4],1e-6);
            assertEquals(0,roof[i+5],0);
        }
    }

    @Test public void recoveryFloorIncludesLowerTunnelDeck() {
        float[] hills={-500,144,150, 20,300,40, -320,180,20};
        float[] tunnel={-10,53,50, 12,40,30, 11,42,0};
        assertEquals(144,WorldStream.lowestSurface(hills,null),0);
        assertEquals(40,WorldStream.lowestSurface(hills,tunnel),0);
        assertEquals(40,WorldStream.lowestSurface(tunnel,hills),0);
    }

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
        assertEquals(610,DriveRenderer.WORLD_FAR,0);
        assertEquals(671*1.05f,DriveRenderer.ENHANCED_FAR,.001f);
        assertEquals(632.5f*1.05f,575*DriveRenderer.WORLD_SCALE,.001f);
        assertEquals(35,WorldStream.MARGIN+500-DriveRenderer.ENHANCED_FAR,.001f);
        assertTrue(WorldStream.MARGIN<250);
        assertTrue(DriveRenderer.ENHANCED_FAR<Math.hypot(500,500));
        float[] positions={-1000,-500.01f,-296,-250,-204,-.01f,0,204,205,239,240,250,260,261,295,296,499.99f,500};
        for (float x:positions) {
            int cx=WorldStream.cell(x);
            assertEquals(0,WorldStream.edge(x,cx,false));
            for (float z:positions) {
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
                    if (Math.hypot(dx,dz)<=DriveRenderer.ENHANCED_FAR) assertTrue(near || far);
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
