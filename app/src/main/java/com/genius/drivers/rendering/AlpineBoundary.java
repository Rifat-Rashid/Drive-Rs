package com.genius.drivers.rendering;

import java.util.Arrays;

/** Two tunnel entrances through the original eastern border. Only decoded copies change. */
final class AlpineBoundary {
    static final float EAST=12000, SOUTH=-3000, NORTH=2000;
    private AlpineBoundary() {}

    static float[] adapt(float[] original) {
        int row=-1;
        for (int i=0;i<original.length;i+=9) {
            if (original[i]==5004 && original[i+2]==-500 && original[i+3]==5 && original[i+5]==2500) {
                row=i;
                break;
            }
        }
        if (row<0) throw new IllegalArgumentException("Unrecognized eastern border");
        float[] copy=Arrays.copyOf(original,original.length+5*9);
        int at=original.length;
        // Keep the ridge closed outside each entry. The original north and south walls stay put.
        box(copy,row,4999,SOUTH,5009,-2638);
        box(copy,at,4999,-2622,5009,327);
        box(copy,at+9,4999,343,5009,NORTH);
        box(copy,at+18,5000,SOUTH-10,EAST,SOUTH+1);
        box(copy,at+27,5000,NORTH-1,EAST,NORTH+10);
        box(copy,at+36,EAST-1,SOUTH,EAST+10,NORTH);
        return copy;
    }

    private static void box(float[] values,int i,float x0,float z0,float x1,float z1) {
        values[i]=(x0+x1)*.5f;
        values[i+1]=680;
        values[i+2]=(z0+z1)*.5f;
        values[i+3]=(x1-x0)*.5f;
        values[i+4]=800;
        values[i+5]=(z1-z0)*.5f;
        values[i+6]=values[i+7]=values[i+8]=0;
    }

    /** Called in simulation space for both display vertices and collision triangle soup. */
    static void carve(float[] points,int stride,boolean pavement) {
        for (int i=0;i<points.length;i+=stride) {
            float x=points[i],z=points[i+2];
            if (x<4839) continue;
            boolean north=z>0;
            float lateral=Math.abs(z-(north?335:-2630));
            if (lateral>=24) continue;
            if (pavement) {
                // Lower only the red-and-white kerb at the northern junction.
                if (north && x>=4867 && x<4870 && lateral<12 && points[i+1]>55.41f)
                    points[i+1]=55.41f;
                continue;
            }
            float start=north?4863:4839;
            if (x<start) continue;
            float target=north?55.40f:143.22f;
            float weight=Math.min(1,(24-lateral)*.1f)*Math.min(1,(x-start)*.2f);
            points[i+1]+=weight*(Math.min(target,points[i+1])-points[i+1]);
        }
    }
}
