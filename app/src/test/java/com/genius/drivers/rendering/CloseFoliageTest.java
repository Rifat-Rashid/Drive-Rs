package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.*;

public final class CloseFoliageTest {
    private static ByteBuffer buffer() {
        return ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static ByteBuffer grove(String file,int species) {
        ByteBuffer b=buffer();
        byte[] name=file.getBytes(StandardCharsets.US_ASCII);
        b.putInt(1).putInt(name.length).put(name).putInt(3);
        for (float x:new float[]{25,-10,-10}) {
            b.putInt(species).putFloat(x).putFloat(5).putFloat(130);
            b.putFloat((float)Math.PI/2).putFloat(2).putFloat(3);
        }
        b.flip();
        return b;
    }

    @Test public void handlesReflectedYawAndDifferentTrunkAndCanopyScales() {
        CloseFoliage.Grove g=new CloseFoliage.Grove(grove("oak.drz",0));
        assertEquals(0,g.start(-10));
        assertEquals(2,g.start(-9.99f));
        assertEquals(2,g.start(25));
        assertEquals(3,g.start(25.01f));
        Matrix4 transform=g.entries[0].transform(new Matrix4());
        Vector3 v=new Vector3(1,2,-4).mul(transform);
        assertEquals(-2,v.x,.0001f);
        assertEquals(11,v.y,.0001f);
        assertEquals(-128,v.z,.0001f);
    }

    @Test public void rejectsInvalidMeshReferencesSpeciesAndCounts() {
        assertThrows(IllegalArgumentException.class,()->new CloseFoliage.Grove(grove("../oak.drz",0)));
        assertThrows(IllegalArgumentException.class,()->new CloseFoliage.Grove(grove("oak.drz",1)));
        assertThrows(IllegalArgumentException.class,
                ()->new CloseFoliage.Grove(grove("oak.drz",0).putInt(15,9999)));
    }

    @Test public void instanceMatricesRetainTreeOrderScaleAndReflectedYaw() {
        CloseFoliage.Grove grove=new CloseFoliage.Grove(grove("oak.drz",0));
        CloseFoliage.Batch batch=new CloseFoliage.Batch();
        Matrix4 scratch=new Matrix4();
        for (int i=0;i<ConeBatch.CAPACITY;i++)
            assertEquals(i==ConeBatch.CAPACITY-1,batch.append(grove.entries[i%3],scratch));
        scratch.idt();
        assertEquals(ConeBatch.CAPACITY,batch.count);
        for (int i=0;i<batch.count;i++)
            assertArrayEquals(grove.entries[i%3].transform(scratch).val,
                    Arrays.copyOfRange(batch.transforms,16*i,16*i+16),0);
        int mode=CloseFoliage.Batch.INSTANCED|FoliageWind.NEAR|FoliageWind.LEAVES;
        assertEquals(1,(mode>>>24)&3);
        assertEquals(1,(mode>>>21)&7);
    }

    @Test public void onlyExactCopiesAreSkippedWithoutMovingDrawBoundaries() {
        CloseFoliage.Grove g=new CloseFoliage.Grove(grove("oak.drz",0));
        assertFalse(g.entries[0].repeated);
        assertTrue(g.entries[1].repeated);
        assertFalse(g.entries[2].repeated);
        ByteBuffer data=grove("oak.drz",0);
        data.putFloat(data.limit()-4,Math.nextUp(3f));
        assertFalse(new CloseFoliage.Grove(data).entries[1].repeated);
        CloseFoliage.Batch batch=new CloseFoliage.Batch();
        Matrix4 model=new Matrix4();
        for (int i=0;i<ConeBatch.CAPACITY;i++) {
            CloseFoliage.Tree t=g.entries[i==0?0:i==ConeBatch.CAPACITY-1?2:1];
            assertEquals(i==ConeBatch.CAPACITY-1,batch.submit(t,model,t.repeated));
        }
        assertEquals(2,batch.count);
        assertEquals(-10,batch.transforms[Matrix4.M03],0);
        assertEquals(25,batch.transforms[16+Matrix4.M03],0);
    }

    @Test public void agreesWithBakedJitterOnBothSidesOfTheOrigin() {
        assertEquals(0xc585b297,VergeGrass.seed(-3796,1904));
        assertEquals(0x1397d8ff,VergeGrass.seed(-6000,-3600));
        assertEquals(0x38cf3137,VergeGrass.seed(5980,4770));
        int hash=VergeGrass.seed(-3796,1904);
        assertEquals(-3162.84601f,VergeGrass.sample(-3796,hash),.0005f);
        assertEquals(1587.23516f,VergeGrass.sample(1904,hash>>>8),.0005f);
    }

    private static ByteBuffer field() {
        ByteBuffer b=buffer();
        b.putInt(1).putShort((short)-10).putShort((short)2).putShort((short)2);
        b.put((byte)1).put(new byte[VergeGrass.MASK-2]).put((byte)128);
        b.putShort((short)1520).putShort((short)(1875|32768)).flip();
        return b;
    }

    @Test public void sparsePatchReadsBothEndBitsAndUnpacksHeightSeparatelyFromTint() {
        VergeGrass.Field f=new VergeGrass.Field(field());
        int offset=f.offset(-10,2);
        assertNotEquals(0,offset);
        assertEquals(0,f.offset(-10,1));
        assertEquals(0,f.offset(490,1));
        VergeGrass.Patch patch=new VergeGrass.Patch();
        float[] v=new float[VergeGrass.MAX_VERTICES*VergeGrass.STRIDE];
        int n=VergeGrass.populate(f,patch,v,offset,-10,2);
        assertEquals(2*VergeGrass.PLANES*4*VergeGrass.STRIDE,n);
        assertEquals((15.20f+18.75f)/2,patch.y,.001f);
        assertEquals(15.06f,v[1],.001f);
        assertEquals(18.61f,v[n/2+1],.001f);
        assertTrue(v[0]<-198 && v[2]<-39 && v[n/2]>-182 && v[n/2+2]<-58);
        for (int k=0;k<n;k+=VergeGrass.STRIDE) {
            assertTrue(v[k+6]>=0 && v[k+6]<=1);
            boolean root=k%(VergeGrass.STRIDE*4)/VergeGrass.STRIDE<2;
            assertEquals(root ? 1 : 0,v[k+7],0);
            if (!root) assertTrue(v[k+1]>(k<n/2 ? 15.20f : 18.75f));
        }
        float[] repeat=new float[n];
        VergeGrass.populate(f,patch,repeat,offset,-10,2);
        assertArrayEquals(Arrays.copyOf(v,n),repeat,0);
    }

    @Test public void indexedGrassRetainsEveryCornerAndWindSeedForBothInstances() {
        short[] indices=VergeGrass.triangles();
        int[] corners={0,1,2,2,3,0};
        assertEquals(VergeGrass.N*VergeGrass.N*18,indices.length);
        for (int i=0;i<indices.length;i++) {
            int vertex=indices[i]&65535;
            assertTrue(vertex<VergeGrass.MAX_VERTICES);
            assertEquals(i/6*4+corners[i%6],vertex);
            assertEquals(i/18,vertex/12);
        }
    }

    @Test public void trimsOnlyInvisibleGrassRowsWithoutRenumberingTheRemainingTufts() {
        VergeGrass.Field f=new VergeGrass.Field(field());
        VergeGrass.Patch p=new VergeGrass.Patch();
        p.measure(f,f.offset(-10,2));
        assertNull(p.mesh);
        OrthographicCamera camera=new OrthographicCamera();
        assertTrue(p.visible(camera,-190,50));
        assertEquals(0,p.first);
        assertEquals(36,p.count);
        camera.frustum.planes[0].set(0,0,-1,-50);
        assertTrue(p.visible(camera,-190,50));
        assertEquals(18,p.first);
        assertEquals(18,p.count);
        assertEquals(1,VergeGrass.triangles()[p.first]/12);
        camera.frustum.planes[0].set(0,0,1,50);
        assertTrue(p.visible(camera,-190,50));
        assertEquals(0,p.first);
        assertEquals(18,p.count);
        camera.frustum.planes[0].set(0,0,-1,-44);
        assertTrue(p.visible(camera,-190,50));
        assertEquals("Wind can carry the first strip across the plane",0,p.first);
        camera.frustum.planes[0].set(0,0,-1,-62);
        assertFalse(p.visible(camera,-190,50));
    }

    @Test public void corruptOccupancyCannotReadTheNextPatch() {
        VergeGrass.Field f=new VergeGrass.Field(field().put(10,(byte)3));
        assertThrows(IllegalArgumentException.class,()->VergeGrass.populate(f,new VergeGrass.Patch(),
                new float[VergeGrass.MAX_VERTICES*VergeGrass.STRIDE],f.offset(-10,2),-10,2));
    }

    @Test public void enhancedRangesCoverBothSidesOfEveryPatchBoundary() {
        assertEquals(2,VergeGrass.CLUMPS_PER_ROOT);
        assertEquals(18,VergeGrass.PLANES*6);
        assertEquals(31.9f,VergeGrass.FADE_END,.0001f);
        assertEquals(68.2f,CloseFoliage.FADE_END,.0001f);
        assertEquals(1.10f,DriveRenderer.DETAIL_SCALE,0);
        assertTrue(VergeGrass.REACH>VergeGrass.FADE_END);
        assertTrue(VergeGrass.RADIUS*VergeGrass.SIDE>=VergeGrass.REACH);
        for (int cx:new int[]{-249,-1,0,1,249}) for (int cz:new int[]{-149,0,199}) {
            boolean[] slots=new boolean[VergeGrass.SPAN*VergeGrass.SPAN];
            int r=VergeGrass.RADIUS;
            for (int x=cx-r;x<=cx+r;x++) for (int z=cz-r;z<=cz+r;z++) {
                int index=VergeGrass.patchIndex(x,z);
                assertFalse("Visible patches alias each other",slots[index]);
                slots[index]=true;
            }
            for (boolean visited:slots) assertTrue(visited);
        }
    }

    @Test public void clumpsHaveDistinctCutoutsAndTransparentTileEdges() {
        int[] rgba=VergeGrass.atlas();
        assertArrayEquals(rgba,VergeGrass.atlas());
        for (int variant=0;variant<VergeGrass.VARIANTS;variant++) {
            int visible=0, differences=0;
            for (int y=0;y<VergeGrass.TILE;y++) for (int x=0;x<VergeGrass.TILE;x++) {
                int i=y*VergeGrass.WIDTH+variant*VergeGrass.TILE+x;
                if (x==0 || x==VergeGrass.TILE-1 || y==0) assertEquals(0,rgba[i]&255);
                if ((rgba[i]&255)>=115) visible++;
                if (variant>0 && rgba[i]!=rgba[i-VergeGrass.TILE]) differences++;
            }
            assertTrue(visible>1500 && visible<8500);
            if (variant>0) assertTrue(differences>1000);
        }
    }
}
