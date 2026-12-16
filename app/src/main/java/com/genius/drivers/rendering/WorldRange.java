package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Matrix4;

/** Trim fully clipped ends of streamed world batches. Retain a single
 * contiguous draw in the original triangle order, including any gaps. */
final class WorldRange {
    static final int BLOCK=384*3;
    private static final int STRIDE=7;
    private final float[] planes=new float[6*5];
    int offset, count;

    // Built once on the tile decoder, after road filtering. The seventh lane
    // bounds the magnitude of all coordinates for the clip-space roundoff guard.
    static float[] bounds(float[] vertices,short[] indices,boolean treeCards) {
        float[] boxes=new float[STRIDE*((indices.length+BLOCK-1)/BLOCK)];
        for (int start=0,b=0;start<indices.length;start+=BLOCK,b+=STRIDE) {
            int end=Math.min(start+BLOCK,indices.length);
            int first=9*(indices[start]&65535);
            for (int axis=0;axis<3;axis++) boxes[b+axis]=boxes[b+axis+3]=vertices[first+axis];
            for (int i=start+1;i<end;i++) {
                int v=9*(indices[i]&65535);
                for (int axis=0;axis<3;axis++) {
                    float value=vertices[v+axis];
                    boxes[b+axis]=Math.min(boxes[b+axis],value);
                    boxes[b+axis+3]=Math.max(boxes[b+axis+3],value);
                }
            }
            // Cards are never brushed. Their largest displacement in any
            // axis is bounded by 2.06 * .26 * (1.19 + .15 * .26) < .66 m.
            if (treeCards) for (int i=0;i<3;i++) {
                boxes[b+i]-=1;
                boxes[b+3+i]+=1;
            }
            for (int i=0;i<6;i++) boxes[b+6]=Math.max(boxes[b+6],Math.abs(boxes[b+i]));
        }
        return boxes;
    }

    // The main camera frustum is unjittered. Use the exact matrix sent to this
    // pass, including the current temporal sample. Clip inside w +/- x,y,z >= 0.
    void set(Matrix4 combined) {
        float[] m=combined.val;
        for (int axis=0;axis<3;axis++) {
            int p=axis*10;
            float scale=0;
            for (int i=0;i<4;i++) {
                float w=m[4*i+3], a=m[4*i+axis];
                planes[p+i]=w+a;
                planes[p+5+i]=w-a;
                if (i<3) scale+=Math.abs(w)+Math.abs(a);
                else {
                    float pad=(Math.abs(w)+Math.abs(a)+1)*0x1p-16f;
                    planes[p+3]+=pad;
                    planes[p+8]+=pad;
                }
            }
            // Allow for highp multiply/add rounding on both CPU and GPU, even
            // when subtracting large, almost equal clip coordinates.
            planes[p+4]=planes[p+9]=scale*0x1p-16f;
        }
    }

    private boolean outside(float[] boxes,int b) {
        for (int p=0;p<planes.length;p+=5) {
            float x=planes[p], y=planes[p+1], z=planes[p+2];
            float farthest=x*boxes[b+(x<0?0:3)]+y*boxes[b+(y<0?1:4)]+z*boxes[b+(z<0?2:5)];
            if (farthest+planes[p+3] < -planes[p+4]*boxes[b+6]) return true;
        }
        return false;
    }

    void select(float[] boxes,int total) {
        if (boxes==null) {
            offset=0;
            count=total;
            return;
        }
        int first=0,last=boxes.length/STRIDE;
        while (first<last && outside(boxes,first*STRIDE)) first++;
        while (last>first+1 && outside(boxes,(last-1)*STRIDE)) last--;
        offset=Math.min(first*BLOCK,total);
        count=Math.min(last*BLOCK,total)-offset;
    }
}
