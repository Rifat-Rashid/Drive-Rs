package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import java.nio.ByteBuffer;

import static com.genius.drivers.rendering.Highlands.*;

/** Each 500 m tile bounds its own 4 x 4 patches. All positions are in render space. */
final class HighlandBlocks {
    private static final int ACROSS=CELLS/BLOCK;
    // Each record is center X, Z, Y and vertical half extent. Parent first, then children.
    private static final int STRIDE=4*(1+ACROSS*ACROSS);
    private static final float NEAR=490, DROP=12, PAD=.125f;
    private final float[] bounds;
    private final float[] planes=new float[6*6];
    private final Vector3 eye=new Vector3();
    private final float unit,bias;
    private final boolean rim;
    private int cursor;

    HighlandBlocks(JsonValue tiles,ByteBuffer pixels,int width) {
        this(tiles,pixels,width,-10,-6,1f/128,-16);
    }

    HighlandBlocks(JsonValue tiles,ByteBuffer pixels,int width,int west,int south,float unit,float bias) {
        this.unit=unit;
        rim=west>=10;
        this.bias=bias;
        bounds=new float[tiles.size*STRIDE];
        ByteBuffer source=pixels.duplicate();
        // Copy one tile at a time so the min/max scan works on ordinary Java bytes.
        int row=4*(CELLS+1);
        byte[] tile=new byte[row*(CELLS+1)];
        int start=0;
        for (JsonValue cell:tiles) {
            int x=cell.getInt(0),z=cell.getInt(1);
            int first=((z-south)*width+x-west)*CELLS;
            for (int j=0;j<=CELLS;j++) {
                source.position(4*(first+j*width));
                source.get(tile,j*row,row);
            }
            int low=65535,high=0,index=start+4;
            for (int v=0;v<ACROSS;v++) for (int u=0;u<ACROSS;u++) {
                int min=65535,max=0;
                // Include the extra row and column shared with the next patch.
                for (int j=v*BLOCK;j<=(v+1)*BLOCK;j++) {
                    int a=j*row+4*u*BLOCK;
                    for (int k=a;k<=a+4*BLOCK;k+=4) {
                        int h=((tile[k]&255)<<8)|(tile[k+1]&255);
                        min=Math.min(min,h);
                        max=Math.max(max,h);
                    }
                }
                put(index,x*TILE+(u+.5f)*SIZE,-z*TILE-(v+.5f)*SIZE,min,max);
                index+=4;
                low=Math.min(low,min);
                high=Math.max(high,max);
            }
            put(start,(x+.5f)*TILE,-(z+.5f)*TILE,low,high);
            start+=STRIDE;
        }
    }

    private void put(int i,float x,float z,int min,int max) {
        // RG decode in surface.vert, including the largest depression under the near mesh.
        float bottom=min*unit+bias-DROP,top=max*unit+bias;
        bounds[i]=x;
        bounds[i+1]=z;
        bounds[i+2]=(bottom+top)*.5f;
        bounds[i+3]=(top-bottom)*.5f;
    }

    void begin(Camera camera) {
        cursor=0;
        eye.set(camera.position);
        // Test the same six clip inequalities as the GPU (w +/- x, y, z).
        // Avoid unprojecting the kilometre-distant far corners through a float inverse.
        float[] m=camera.combined.val;
        int i=0;
        for (int axis=0;axis<3;axis++) for (int sign=-1;sign<=1;sign+=2) {
            float x=m[3]+sign*m[axis],y=m[7]+sign*m[4+axis],z=m[11]+sign*m[8+axis];
            planes[i++]=x;
            planes[i++]=y;
            planes[i++]=z;
            planes[i++]=m[15]+sign*m[12+axis];
            planes[i++]=Math.abs(x)+Math.abs(z);
            planes[i++]=Math.abs(y);
        }
    }

    /** Continue after the preceding batch, including when it ended mid-tile. */
    int collect(float[] centers) {
        int n=0;
        while (cursor<bounds.length && n<centers.length) {
            int i=cursor;
            if (i%STRIDE==0) {
                cursor+=visible(i,TILE*.5f) ? 4 : STRIDE;
                continue;
            }
            cursor+=4;
            if (!visible(i,SIZE*.5f)) continue;
            centers[n++]=bounds[i];
            centers[n++]=bounds[i+1];
        }
        return n/2;
    }

    private boolean visible(int i,float half) {
        float x=bounds[i],z=bounds[i+1],y=bounds[i+2],height=bounds[i+3];
        boolean scenic=rim && (x>12000 || z>3000 || z< -2000);
        if (!inRange(x-eye.x,y-eye.y,z-eye.z,half,height,scenic?0:NEAR)) return false;
        for (int p=0;p<planes.length;p+=6) {
            float center=planes[p]*x+planes[p+1]*y+planes[p+2]*z+planes[p+3];
            float extent=planes[p+4]*half+planes[p+5]*height;
            // Retain grazing patches, including when clip-space subtraction loses precision.
            if (center+extent < -PAD) return false;
        }
        return true;
    }

    /** The fragment shader measures the full 3D ray after vertex displacement. */
    static boolean inRange(float dx,float dy,float dz,float half,float height) {
        return inRange(dx,dy,dz,half,height,NEAR);
    }

    private static boolean inRange(float dx,float dy,float dz,float half,float height,float near) {
        dx=Math.abs(dx);
        dy=Math.abs(dy);
        dz=Math.abs(dz);
        float x=Math.max(0,dx-half),y=Math.max(0,dy-height),z=Math.max(0,dz-half);
        if (x*x+y*y+z*z>(FAR+PAD)*(FAR+PAD)) return false;
        x=dx+half;
        y=dy+height;
        z=dz+half;
        return near==0 || x*x+y*y+z*z>=(near-PAD)*(near-PAD);
    }
}
