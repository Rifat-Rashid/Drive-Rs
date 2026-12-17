package com.genius.drivers.rendering;

import org.junit.Test;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.JsonReader;
import java.nio.ByteBuffer;
import static org.junit.Assert.*;

public final class HighlandsTest {
    @Test public void sharedBoundariesHaveIdenticalWorldPositions() {
        float[] p=Highlands.positions();
        int cells=Highlands.BLOCK,side=cells+1;
        assertEquals(7.8125f,Highlands.SIZE/cells,0);
        assertEquals(side*side*2,p.length);
        for (int i=0;i<side;i++) {
            int west=2*i*side,east=west+2*cells;
            assertEquals(p[west]+Highlands.SIZE,p[east],0);
            assertEquals(p[west+1],p[east+1],0);
            int south=2*i,north=south+2*side*cells;
            assertEquals(p[south],p[north],0);
            assertEquals(p[south+1]-Highlands.SIZE,p[north+1],0);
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
        assertEquals(125*125,area,0);
        assertEquals(500*500,16*area,0);
    }

    @Test public void batchesRecreateEveryOriginalVertexAndTexelAcrossTiles() {
        int width=5*64+1;
        ByteBuffer pixels=ByteBuffer.allocate(width*65*4);
        HighlandBlocks blocks=new HighlandBlocks(new JsonReader().parse(
                "[[-10,-6],[-9,-6],[-8,-6],[-7,-6],[-6,-6]]"),pixels,width);
        assertEquals(0,pixels.position());
        OrthographicCamera camera=new OrthographicCamera();
        camera.combined.setToScaling(.0001f,.0001f,.0001f);
        camera.position.set(-3750,20,1700);
        blocks.begin(camera);
        float[] pair=new float[2*Highlands.CAPACITY],p=Highlands.positions();
        int total=0;
        for (int count;(count=blocks.collect(pair))>0;) {
            assertEquals(Math.min(Highlands.CAPACITY,80-total),count);
            for (int i=0;i<count;i++,total++) {
                int tile=total/16,u=total%4,v=(total/4)%4;
                for (int j=0;j<p.length;j+=2) {
                    int col=u*16+j/2%17,row=v*16+j/2/17;
                    float x=pair[2*i]+p[j],z=pair[2*i+1]+p[j+1];
                    assertEquals((-10+tile+.5f)*500+500*(col/64f-.5f),x,0);
                    assertEquals(2750+500*(.5f-row/64f),z,0);
                    assertEquals(tile*64+col,Math.round((x+5000)*.128f));
                    assertEquals(row,Math.round((-z+3000)*.128f));
                }
            }
        }
        assertEquals(80,total);
        blocks.begin(camera);
        // Force repeated odd-sized batches with breaks inside a single tile.
        float[] small=new float[6];
        for (int left=80;left>0;left-=3) assertEquals(Math.min(3,left),blocks.collect(small));
        assertEquals(0,blocks.collect(small));
    }

    @Test public void reliefCullingRetainsSharedPeakAndDepressedVertices() {
        ByteBuffer pixels=ByteBuffer.allocate(65*65*4);
        for (int i=0;i<65*65;i++) pixels.putShort(4*i,(short)(16*128)); // 0 m
        pixels.putShort(4*(16*65+16),(short)(316*128)); // 300 m at a four-way seam
        HighlandBlocks blocks=new HighlandBlocks(new JsonReader().parse("[[-10,-6]]"),pixels,65);
        OrthographicCamera camera=new OrthographicCamera();
        camera.position.set(-4750,20,1750);
        float[] centers=new float[32];
        camera.combined.setToOrtho(-5100,-4400,299,301,-3100,-2400);
        blocks.begin(camera);
        assertEquals(4,blocks.collect(centers));
        camera.combined.setToOrtho(-5100,-4400,-12,-11,-3100,-2400);
        blocks.begin(camera);
        assertEquals(16,blocks.collect(centers));
        camera.combined.setToOrtho(-5100,-4400,-18,-13,-3100,-2400);
        blocks.begin(camera);
        assertEquals(0,blocks.collect(centers));
    }

    @Test public void cullOnlyWholeBlocksOutsideTheThreeDimensionalShell() {
        assertFalse(HighlandBlocks.inRange(400,0,0,62.5f,6));
        assertTrue(HighlandBlocks.inRange(400,180,0,62.5f,6));
        assertTrue(HighlandBlocks.inRange(0,484,0,62.5f,6));
        assertTrue(HighlandBlocks.inRange(0,2606,0,62.5f,6));
        assertFalse(HighlandBlocks.inRange(0,2607,0,62.5f,6));
    }

    @Test public void detailedBatchesAreCulledByTheirNearestPoint() {
        BoundingBox bounds=new BoundingBox(new Vector3(-4000,0,-3500),new Vector3(-3500,300,-3000));
        assertFalse(DriveRenderer.insideDetailRange(new Vector3(-3813,12,-2148),bounds));
        assertTrue(DriveRenderer.insideDetailRange(new Vector3(-3813,12,-2300),bounds));
        assertTrue(DriveRenderer.insideDetailRange(new Vector3(-3700,35,-3210),bounds));
    }

    @Test public void coastlineSeesTheBackRidgesWithoutExtendingTheSimulation() {
        // North coast preview and the tile containing the 300 m crest behind the beach.
        assertTrue(HighlandBlocks.inRange(-3750+3812.8f,150,-3250+2148,250,162));
        assertTrue(HighlandBlocks.inRange(Highlands.FAR+249,0,0,250,162));
        assertFalse(HighlandBlocks.inRange(0,0,-Highlands.FAR-251,250,162));
        assertFalse(HighlandBlocks.inRange(2200,0,-2200,250,162));
        assertTrue(Highlands.FAR>=2500);
        assertTrue(DriveRenderer.ENHANCED_FAR<710);
        assertEquals(610,DriveRenderer.WORLD_FAR,0);
    }
}
