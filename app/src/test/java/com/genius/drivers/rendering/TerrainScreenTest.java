package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class TerrainScreenTest {
    private final Vector3 eye=new Vector3(1020,8,240);
    private final Vector3 forward=new Vector3(1,0,0);
    private final BoundingBox tile=new BoundingBox(new Vector3(1000,0,0),new Vector3(1500,45,500));
    private final float[] vertices=new float[9*18];
    private final short[] triangles=new short[8*6];

    public TerrainScreenTest() {
        for (int i=0;i<=8;i++) {
            for (int row=0;row<2;row++) {
                int p=(2*i+row)*9;
                vertices[p]=1000+62.5f*i;
                vertices[p+1]=i>=3 && i<=5 ? 45:0;
                vertices[p+2]=row*500;
            }
            if (i==8) continue;
            int j=6*i;
            for (int k:new int[]{0,1,2,1,3,2}) triangles[j++]=(short)(i*2+k);
        }
    }

    private static BoundingBox target(float x,float y,float z) {
        return new BoundingBox(new Vector3(x,y,z),new Vector3(x+4,y+4,z+4));
    }

    @Test public void boundsStartAtFirstPointEvenFarFromOrigin() {
        BoundingBox b=new Geometry.Part().bounds;
        b.ext(3200,10,-1300);
        b.ext(3270,15,-1200);
        assertEquals(70,b.getWidth(),0);
        assertEquals(100,b.getDepth(),0);
        assertEquals(5,b.getHeight(),0);
    }

    @Test public void ridgeHidesOnlyObjectsEntirelyBehindTheOpaqueSlope() {
        TerrainScreen field=TerrainScreen.build(vertices,triangles,tile);
        assertNotNull(field);
        assertTrue(field.hides(eye,forward,target(1450,4,240),1));
        assertFalse(field.hides(eye,forward,target(1125,4,240),1));
        assertFalse(field.hides(eye,forward,target(1450,120,240),1));
        assertFalse(field.hides(eye,forward,target(1450,4,-650),1));
        assertFalse(field.hides(eye,new Vector3(-1,0,0),target(1450,4,240),1));
        assertFalse(field.hides(new Vector3(1020,-4,240),forward,target(1450,-5,240),1));
    }

    @Test public void holesBackfacesAndPartialTilesDisableRejection() {
        assertNull(TerrainScreen.build(vertices,Arrays.copyOf(triangles,triangles.length-3),tile));
        assertNull(TerrainScreen.build(vertices,triangles,target(0,0,0)));
        triangles[0]=1; triangles[1]=0;
        assertNull(TerrainScreen.build(vertices,triangles,tile));
    }
}
