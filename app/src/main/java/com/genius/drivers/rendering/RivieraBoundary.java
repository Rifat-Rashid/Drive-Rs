package com.genius.drivers.rendering;

import java.util.Arrays;

/** Southern crossings. Coordinates and longitudinal profiles match the four decks. */
final class RivieraBoundary {
    static final float WEST=-8000, EAST=12000, SOUTH=-12000;
    private static final float[] X={-3456,843,3653,8420};
    private static final float[] START={-2721.96f,-2889.49f,-2811.49f,-2098.96f};
    private static final float[] HEIGHT={97.705f,109.952f,163.709f,102.67f};
    private static final float[] GRADE={-.06f,.028f,-.025f,.005f};
    private RivieraBoundary() {}

    static float[] adapt(float[] boxes) {
        int west=-1,east=-1;
        for (int i=0;i<boxes.length;i+=9) {
            if (boxes[i]==0 && boxes[i+3]==5000 && Math.abs(boxes[i+2]+3004)<1) west=i;
            if (boxes[i]==8500 && boxes[i+3]==3500 && boxes[i+2]==-3004.5f) east=i;
        }
        if (west<0 || east<0) throw new IllegalArgumentException("Missing southern borders");
        float[] result=Arrays.copyOf(boxes,boxes.length+7*9);
        int at=boxes.length;
        // Keep the old barriers between crossings. The sides are continuous
        // with the last original cells, including the Livigno reservoir.
        wall(result,west,WEST,X[0]-7);
        wall(result,east,5000,X[3]-7);
        wall(result,at,X[0]+7,X[1]-7);
        wall(result,at+9,X[1]+7,X[2]-7);
        wall(result,at+18,X[2]+7,5000);
        wall(result,at+27,X[3]+7,EAST);
        AlpineBoundary.box(result,at+36,WEST-10,SOUTH,WEST+1,-3000);
        AlpineBoundary.box(result,at+45,EAST-1,SOUTH,EAST+10,-3000);
        AlpineBoundary.box(result,at+54,WEST,SOUTH-10,EAST,SOUTH+1);
        return result;
    }

    private static void wall(float[] a,int i,float lo,float hi) {
        AlpineBoundary.box(a,i,lo,-3010,hi,-2999);
    }

    static boolean bridgeTree(float x,float z) {
        return Math.abs(x-X[3])<6.5f && z>=-3000 && z<=-2115;
    }

    /** One conifer stands on the old lake bank under the southern abutment.
     * Its crown projected through the bridge. Filter the crossed quads by
     * their shared root position, independently of their atlas scale. */
    static int clearCards(float[] vertices,short[] indices) {
        int count=0;
        for (int i=0;i<indices.length;i+=6) {
            int p=(indices[i]&65535)*9,q=(indices[i+2]&65535)*9;
            // The first triangle of each packed quad begins and ends on
            // opposite corners. Z was already reflected for rendering.
            float x=(vertices[p]+vertices[q])*.5f,z=-(vertices[p+2]+vertices[q+2])*.5f;
            if (bridgeTree(x,z)) continue;
            if (count!=i) System.arraycopy(indices,i,indices,count,6);
            count+=6;
        }
        return count;
    }

    static float[] clearTrunks(float[] obstacles) {
        if (obstacles==null) return null;
        int used=0;
        for (int i=0;i<obstacles.length;i+=9) {
            if (obstacles[i+4]==1 && bridgeTree(obstacles[i],obstacles[i+2])) continue;
            if (i!=used) System.arraycopy(obstacles,i,obstacles,used,9);
            used+=9;
        }
        return used==0 ? null : used==obstacles.length ? obstacles : Arrays.copyOf(obstacles,used);
    }

    static void carve(float[] xyz,int stride) {
        for (int i=0;i<xyz.length;i+=stride) {
            float x=xyz[i],z=xyz[i+2];
            int k=x<0?0:x<2100?1:x<5000?2:3;
            float lateral=Math.abs(x-X[k]),s=START[k]-z;
            if (lateral>24 || s< -5 || (k==3 && s>42 && z> -2984)) continue;
            float t=Math.max(0,Math.min(1,s/16));
            float deck=HEIGHT[k]+GRADE[k]*(s-8*t*(2-t));
            if (k==3) {
                float u=Math.max(0,Math.min(1,s/20));
                deck+=.7f*u*u*(3-2*u);
            }
            float weight=Math.min(1,(24-lateral)/10)*Math.min(1,(s+5)/3);
            xyz[i+1]+=weight*Math.min(0,deck-.29f-xyz[i+1]);
        }
    }
}
