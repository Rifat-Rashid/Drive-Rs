package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.utils.JsonReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpinePackTest {
    @Test public void seamAppendsWithoutMutatingFilteredOriginal() {
        AlpinePack.Cell cell=new AlpinePack.Cell(new JsonReader().parse("[9,-6,1,1,1]"));
        assertEquals("alpine/9_-6",cell.stem);
        assertTrue(cell.overlay && cell.road && cell.solids);
        float[] original={1,2,3},extra={4,5,6};
        assertSame(original,AlpinePack.join(original,null));
        assertSame(extra,AlpinePack.join(null,extra));
        float[] combined=AlpinePack.join(original,extra);
        assertArrayEquals(new float[]{1,2,3,4,5,6},combined,0);
        combined[0]=0;
        assertEquals(1,original[0],0);
    }

    @Test public void supplementalTexturesShareExistingMaterialsByReference() {
        assertEquals("alpine/alpine_10_-6.png",Geometry.path("local/splat/","alpine_10_-6.png"));
        assertEquals("local/chunks/road.png",Geometry.path("local/chunks/","road.png"));
        assertEquals("local/splat/de8416392e72c5b390292.png",
                Geometry.path("local/chunks/","alpine_rock.png"));
        WorldDrawList.Pass queue=new WorldDrawList.Pass();
        for (int flags:new int[]{0,AlpinePack.LAKE,AlpinePack.LIGHTS}) {
            Geometry.Part part=new Geometry.Part();
            part.flags=flags;
            queue.add(part,new WorldRange());
        }
        assertEquals(SurfacePrograms.Pass.ROADS,SurfacePrograms.world(0,queue));
        queue.clear();
        Geometry.Part wall=new Geometry.Part();
        wall.flags=1|AlpinePack.TWO_SIDED;
        queue.add(wall,new WorldRange());
        assertEquals(SurfacePrograms.Pass.VEGETATION,SurfacePrograms.world(2,queue));
    }

    @Test public void distantPageUsesOwnOriginAndHeightScale() {
        ByteBuffer relief=ByteBuffer.allocate(65*65*4);
        for (int i=0;i<65*65;i++) relief.putShort(i*4,(short)32000);
        HighlandBlocks blocks=new HighlandBlocks(new JsonReader().parse("[[11,-3]]"),
                relief,65,11,-3,.03125f,8);
        OrthographicCamera camera=new OrthographicCamera();
        camera.position.set(5250,10,1250);
        camera.combined.setToOrtho(5400,6100,1007,1009,-1600,-900);
        blocks.begin(camera);
        float[] positions=new float[32];
        assertEquals(16,blocks.collect(positions));
        assertEquals(5562.5f,positions[0],0);
        assertEquals(1437.5f,positions[1],0);
        camera.combined.setToOrtho(5400,6100,990,995,-1600,-900);
        blocks.begin(camera);
        assertEquals(0,blocks.collect(positions));
    }

    @Test public void nearbyTreesSharePrototypesAndSpatialIndex() {
        ByteBuffer a=ByteBuffer.allocate(45).order(ByteOrder.LITTLE_ENDIAN);
        a.putInt(1).putInt(5).put(new byte[]{'a','.','d','r','z'}).putInt(1);
        ByteBuffer b=ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(1);
        for (ByteBuffer page:new ByteBuffer[]{a,b}) {
            page.putInt(0).putFloat(page==a ? -26 : 5389).putFloat(47).putFloat(82);
            page.putFloat(.1f).putFloat(.83f).putFloat(.62f).flip();
        }
        CloseFoliage.Grove grove=new CloseFoliage.Grove(a,b);
        assertEquals(1,grove.files.length);
        assertEquals(2,grove.entries.length);
        assertEquals(1,grove.start(5000));
        assertEquals(-82,grove.entries[1].z,0);
    }

    @Test public void scenicRimHasNoNearSurfaceToHideIt() {
        ByteBuffer relief=ByteBuffer.allocate(65*65*4);
        OrthographicCamera camera=new OrthographicCamera();
        float[] positions=new float[32];
        for (int x:new int[]{9,10,24}) {
            float west=x*500f;
            camera.position.set(west+250,4,-250);
            camera.combined.setToOrtho(west,west+500,-20,20,0,500);
            HighlandBlocks blocks=new HighlandBlocks(new JsonReader().parse("[["+x+",0]]"),
                    relief,65,x,0,.01f,0);
            blocks.begin(camera);
            assertEquals(x==24?16:0,blocks.collect(positions));
        }
    }

    @Test public void onlyAlpineCellsClassifySharedWinterSurfaces() {
        String[] textures={"1c95b697099be618b47c.png","480e39a6e86cd0ba6282.png",
                "510d4709b1165ba67eca.png","c5764a2d8420d1e1f57c.png","alpine_masonry.png",
                "alpine_portals.png","alpine_water.png"};
        int[] expected={AlpinePack.ROAD,AlpinePack.SHOULDER,AlpinePack.CONIFER,
                AlpinePack.CONIFER,AlpinePack.STONE,0,0};
        for (int x:new int[]{4000,5000}) {
            TerrainMaterial material=new TerrainMaterial(new JsonReader().parse(
                    "{x:"+x+",z:0,base:ground,mask:weights,layers:[a,b,c,d],scale:[1,1,1,1]}"));
            for (int i=0;i<textures.length;i++) {
                int raw=expected[i]==AlpinePack.CONIFER?1:0;
                byte[] name=textures[i].getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                ByteBuffer data=ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
                data.putInt(1).putInt(0).putFloat(0).putFloat(0).putFloat(0);
                data.putInt(raw).putInt(name.length).put(name).putInt(3).putInt(3);
                for (int j=0;j<3;j++) {
                    data.putFloat(x+(j==1?1:0)).putFloat(300).putFloat(j==2?1:0);
                    data.putFloat(0).putFloat(1).putFloat(0).putFloat(0).putFloat(0).putInt(-1);
                }
                data.putShort((short)0).putShort((short)1).putShort((short)2).flip();
                try (Geometry.Upload upload=Geometry.prepare("local/chunks/",data,null,material)) {
                    Geometry.Part part=upload.parts.get(0);
                    assertEquals(raw | (x==5000?expected[i]:0),part.flags);
                    assertNotNull(part.ranges);
                    WorldDrawList.Pass queue=new WorldDrawList.Pass();
                    queue.add(part,new WorldRange());
                    assertEquals(raw==1?SurfacePrograms.Pass.VEGETATION:SurfacePrograms.Pass.ROADS,
                            SurfacePrograms.world(raw==1?2:0,queue));
                }
            }
        }
    }
}
