package com.genius.drivers.rendering;

import org.junit.Test;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import static org.junit.Assert.*;

public final class HighlandsTest {
    @Test public void sharedBoundariesHaveIdenticalWorldPositions() {
        float[] p=Highlands.positions();
        int cells=Highlands.CELLS,side=cells+1;
        assertEquals(7.8125f,Highlands.TILE/cells,0);
        assertEquals(side*side*2,p.length);
        for (int i=0;i<side;i++) {
            int west=2*i*side,east=west+2*cells;
            assertEquals(p[west]+500,p[east],0);
            assertEquals(p[west+1],p[east+1],0);
            int south=2*i,north=south+2*side*cells;
            assertEquals(p[south],p[north],0);
            assertEquals(p[south+1]-500,p[north+1],0);
        }
    }

    @Test public void trianglesFaceUpInRenderSpaceAndCoverOneCell() {
        float[] p=Highlands.positions();
        short[] indices=Highlands.triangles();
        double area=0;
        for (int i=0;i<indices.length;i+=3) {
            int a=2*indices[i],b=2*indices[i+1],c=2*indices[i+2];
            float up=(p[b+1]-p[a+1])*(p[c]-p[a])-(p[c+1]-p[a+1])*(p[b]-p[a]);
            assertTrue(up>0);
            area+=up*.5;
        }
        assertEquals(500*500,area,0);
    }

    @Test public void detailedBatchesAreCulledByTheirNearestPoint() {
        BoundingBox bounds=new BoundingBox(new Vector3(-4000,0,-3500),new Vector3(-3500,300,-3000));
        assertFalse(DriveRenderer.insideDetailRange(new Vector3(-3813,12,-2148),bounds));
        assertTrue(DriveRenderer.insideDetailRange(new Vector3(-3813,12,-2300),bounds));
        assertTrue(DriveRenderer.insideDetailRange(new Vector3(-3700,35,-3210),bounds));
    }

    @Test public void coastlineSeesTheBackRidgesWithoutExtendingTheSimulation() {
        // North coast preview and the tile containing the 300 m crest behind the beach.
        assertTrue(Highlands.inRange(-3750+3812.8f,-3250+2148));
        assertTrue(Highlands.inRange(Highlands.FAR+249,0));
        assertFalse(Highlands.inRange(0,-Highlands.FAR-251));
        assertFalse(Highlands.inRange(2200,-2200));
        assertTrue(Highlands.FAR>=2500);
        assertTrue(DriveRenderer.ENHANCED_FAR<710);
        assertEquals(610,DriveRenderer.WORLD_FAR,0);
    }
}
