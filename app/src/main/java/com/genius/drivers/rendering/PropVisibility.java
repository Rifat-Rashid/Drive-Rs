package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.progression.PickupEvent;

/** Consecutive sections of a rail or barrier usually follow the same stretch
 * of road. Reject whole sections conservatively, then use the original per-prop
 * tests in source order so the packed instances match even at view boundaries. */
final class PropVisibility {
    private static final int STRIDE=9, BLOCK=16;
    private static final float RADIUS=10;
    private final float[] poses, spheres;
    private final int[] slots;
    final float[] packed;
    boolean changed;
    private int previous;

    PropVisibility(float[] poses) {
        this.poses=poses;
        packed=new float[poses.length];
        slots=new int[poses.length/STRIDE];
        spheres=new float[4*((slots.length+BLOCK-1)/BLOCK)];
    }

    void moved(int slot) {
        spheres[(slot/BLOCK)*4+3]=0;
    }

    private void rebuild(int at,int first,int end) {
        float x0=Float.POSITIVE_INFINITY,y0=x0,z0=x0,x1=-x0,y1=x1,z1=x1;
        for (int slot=first;slot<end;slot++) {
            int i=slot*STRIDE;
            float x=poses[i],y=poses[i+1],z=-poses[i+2];
            if (x==Float.POSITIVE_INFINITY) continue; // expired fence
            x0=Math.min(x0,x); y0=Math.min(y0,y); z0=Math.min(z0,z);
            x1=Math.max(x1,x); y1=Math.max(y1,y); z1=Math.max(z1,z);
        }
        if (x1<x0) { spheres[at+3]=-1; return; }
        spheres[at]=(x0+x1)*.5f;
        spheres[at+1]=(y0+y1)*.5f;
        spheres[at+2]=(z0+z1)*.5f;
        // Pad for floating point error at the furthest world coordinates.
        spheres[at+3]=.5f*Vector3.len(x1-x0,y1-y0,z1-z0)+RADIUS+.1f;
    }

    int select(Camera camera,PickupEvent items) {
        changed=false;
        int count=0;
        float far2=camera.far*camera.far;
        for (int first=0,b=0;first<slots.length;first+=BLOCK,b+=4) {
            int end=Math.min(first+BLOCK,slots.length);
            boolean dirty=spheres[b+3]==0;
            if (dirty) rebuild(b,first,end);
            float cx=spheres[b],cy=spheres[b+1],cz=spheres[b+2],r=spheres[b+3];
            float range=camera.far+r;
            if (r<0 || camera.position.dst2(cx,cy,cz)>range*range ||
                    !camera.frustum.sphereInFrustum(cx,cy,cz,r)) continue;
            for (int slot=first;slot<end;slot++) {
                if (items!=null && !items.visible(slot)) continue;
                int i=slot*STRIDE;
                float x=poses[i],y=poses[i+1],z=-poses[i+2];
                if (camera.position.dst2(x,y,z)>far2 || !camera.frustum.sphereInFrustum(x,y,z,RADIUS)) continue;
                if (dirty || count>=previous || slots[count]!=slot) {
                    slots[count]=slot;
                    System.arraycopy(poses,i,packed,count*STRIDE,STRIDE);
                    changed=true;
                }
                count++;
            }
        }
        if (previous!=count) changed=true;
        previous=count;
        return count;
    }
}
