package com.genius.drivers.rendering;

import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPOutputStream;

import static com.genius.drivers.rendering.MeadowLattice.*;
import static org.junit.Assert.*;

public final class MeadowFieldTest {
    private static final short[] INDICES={0,1,2,2,1,3};

    private static float[] surface(int tx,float slope) {
        float[] v=new float[4*9];
        for (int i=0;i<4;i++) {
            float x=(tx+(i&1))*TILE,z=(i>>>1)*TILE;
            v[i*9]=x;
            v[i*9+1]=80+x*slope-.08f*z;
            v[i*9+2]=-z;
            v[i*9+8]=Float.intBitsToFloat(0xfe567812);
        }
        return v;
    }

    private static byte[] mask(int tx,int material,int clearance) throws IOException {
        ByteBuffer b=ByteBuffer.allocate(17+MASK*MASK+DIM*DIM).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(MeadowField.MAGIC).putInt(tx).putInt(0).putInt(4).put((byte)1);
        Arrays.fill(b.array(),17,17+MASK*MASK,(byte)material);
        Arrays.fill(b.array(),17+MASK*MASK,b.capacity(),(byte)clearance);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try (GZIPOutputStream stream=new GZIPOutputStream(out)) {
            stream.write(b.array());
        }
        return out.toByteArray();
    }

    private static MeadowField tile(int tx,int material,int clearance) throws IOException {
        return new MeadowField(tx,0,surface(tx,.12f),INDICES,mask(tx,material,clearance));
    }

    private static List<Integer> sample(MeadowField field,int patchX,int patchZ) {
        List<Integer> result=new ArrayList<>();
        field.visit(patchX,patchZ,(x,y,z,nx,nz,density,dry,light,height,seed)->{
            assertTrue(x>=patchX*20 && x<(patchX+1)*20);
            assertTrue(z>=patchZ*20 && z<(patchZ+1)*20);
            assertEquals(80+.12f*x-.08f*z,y,.00002f);
            float ny=1f/(float)Math.sqrt(1+.12f*.12f+.08f*.08f);
            assertEquals(-.12f*ny,nx,1e-6f);
            assertEquals(.08f*ny,nz,1e-6f);
            assertTrue(density>0 && density<=1 && height>0 && height<=.41f);
            assertEquals(GroundCover.dry(x,z),dry,0);
            assertTrue(light>=0 && light<=1);
            result.add(seed);
            result.add(Float.floatToIntBits(x));
            result.add(Float.floatToIntBits(z));
            result.add(Float.floatToIntBits(height));
        });
        return result;
    }

    @Test public void reloadAndNegativeTileSeamsPreserveLocations() throws IOException {
        MeadowField west=tile(-1,0xf9,255),east=tile(0,0xf9,255);
        List<Integer> first=sample(west,-1,0);
        assertTrue(first.size()>120);
        assertFalse(sample(east,0,0).isEmpty());
        assertTrue(sample(west,0,0).isEmpty());
        assertTrue(sample(east,-1,0).isEmpty());
        assertEquals(first,sample(tile(-1,0xf9,255),-1,0));
        assertFalse(sample(west,-25,24).isEmpty());
    }

    @Test public void excludesIncompatibleTerrainAndRespectsRealTriangles() throws IOException {
        assertTrue(sample(tile(0,0x0f,255),0,0).isEmpty());
        assertTrue(sample(tile(0,0xff,0),0,0).isEmpty());
        assertTrue(sample(new MeadowField(0,0,surface(0,.6f),INDICES,mask(0,255,255)),0,0).isEmpty());
        MeadowField half=new MeadowField(0,0,surface(0,.12f),new short[]{0,1,2},mask(0,255,255));
        assertFalse(sample(half,0,0).isEmpty());
        assertTrue(sample(half,24,24).isEmpty());
        assertTrue(sample(tile(0,255,13),0,0).size()<sample(tile(0,255,255),0,0).size());
    }

    @Test public void edgeFlagsOnlyChangeReservedAlpha() throws IOException {
        float[] v=surface(0,.12f),copy=v.clone();
        new MeadowField(0,0,v,INDICES,mask(0,255,255));
        for (int k=0;k<v.length;k++) {
            if (k==8) assertEquals(0x00567812,Float.floatToRawIntBits(v[k]));
            else assertEquals(Float.floatToRawIntBits(copy[k]),Float.floatToRawIntBits(v[k]));
        }
    }

    @Test public void concurrentFirstVisitsPublishTheSameSnapshot() throws Exception {
        MeadowField a=tile(0,0xf3,255);
        ExecutorService worker=Executors.newFixedThreadPool(2);
        try {
            Future<List<Integer>> x=worker.submit(()->sample(a,3,6));
            Future<List<Integer>> y=worker.submit(()->sample(a,3,6));
            assertEquals(x.get(),y.get());
            assertEquals(x.get(),sample(a,3,6));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void rejectsMismatchedCoordinatesAndTruncatedAsset() throws IOException {
        byte[] packed=mask(0,255,255);
        assertThrows(IllegalArgumentException.class,()->
                new MeadowField(-1,0,surface(-1,.12f),INDICES,packed));
        assertThrows(IllegalArgumentException.class,()->
                new MeadowField(0,0,surface(0,.12f),INDICES,Arrays.copyOf(packed,10)));
    }
}
