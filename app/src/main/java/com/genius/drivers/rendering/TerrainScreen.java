package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import java.util.Arrays;

/** Conservative line-of-sight tests against a complete opaque height field.
 * Each bin encloses the height of every triangle crossing it. No depth readback,
 * previous frame, approximate horizon or collision geometry is used. */
final class TerrainScreen {
    static final int N=32;
    private static final float SIZE=500, SCALE=N/SIZE;
    private final float[] low=new float[N*N], high=new float[N*N];
    private final float x,z;

    private TerrainScreen(float x,float z) {
        this.x=x;
        this.z=z;
        Arrays.fill(low,Float.POSITIVE_INFINITY);
        Arrays.fill(high,Float.NEGATIVE_INFINITY);
    }

    // The pack contains disjoint triangulations on the native lattice. Reject
    // partial batches, holes, filtered triangles and any clockwise/folded faces.
    static TerrainScreen build(float[] v,short[] t,BoundingBox b) {
        if (b.getWidth()!=SIZE || b.getDepth()!=SIZE) return null;
        TerrainScreen field=new TerrainScreen(b.min.x,b.min.z);
        double area=0;
        for (int i=0;i<t.length;i+=3) {
            int a=(t[i]&65535)*9,c=(t[i+1]&65535)*9,d=(t[i+2]&65535)*9;
            float ax=v[a],az=v[a+2],cx=v[c],cz=v[c+2],dx=v[d],dz=v[d+2];
            double twice=(double)(cz-az)*(dx-ax)-(double)(cx-ax)*(dz-az);
            if (!(twice>0)) return null;
            area+=twice;
            int left=bin(Math.min(ax,Math.min(cx,dx))-field.x);
            int right=bin(Math.max(ax,Math.max(cx,dx))-field.x);
            int top=bin(Math.min(az,Math.min(cz,dz))-field.z);
            int bottom=bin(Math.max(az,Math.max(cz,dz))-field.z);
            float lo=Math.min(v[a+1],Math.min(v[c+1],v[d+1]));
            float hi=Math.max(v[a+1],Math.max(v[c+1],v[d+1]));
            for (int row=top;row<=bottom;row++) for (int col=left;col<=right;col++) {
                int j=row*N+col;
                field.low[j]=Math.min(field.low[j],lo);
                field.high[j]=Math.max(field.high[j],hi);
            }
        }
        if (Math.abs(area-2*SIZE*SIZE)>.001) return null;
        for (int j=0;j<N*N;j++) if (field.low[j]>field.high[j]) return null;
        return field;
    }

    private static int bin(float value) {return Math.min(N-1,Math.max(0,(int)(value*SCALE)));}

    // Prove the entire ray bundle goes from above to below one continuous
    // surface. Convexity keeps the intervening segments inside the same tile.
    boolean hides(Vector3 eye,Vector3 forward,BoundingBox box,float pad) {
        float x0=box.min.x-pad-eye.x,x1=box.max.x+pad-eye.x;
        float y0=box.min.y-pad-eye.y,y1=box.max.y+pad-eye.y;
        float z0=box.min.z-pad-eye.z,z1=box.max.z+pad-eye.z;
        float nearest=forward.x*(forward.x>0?x0:x1)+forward.y*(forward.y>0?y0:y1)
                +forward.z*(forward.z>0?z0:z1);
        if (nearest<48 || x1-x0>128 || z1-z0>128) return false;
        float ex=eye.x-x,ez=eye.z-z;
        if (Math.max(x1+ex,ex)<0 || Math.min(x0+ex,ex)>SIZE ||
                Math.max(z1+ez,ez)<0 || Math.min(z0+ez,ez)>SIZE) return false;
        float fx=Math.max(Math.abs(x0),Math.abs(x1)),fy=Math.max(Math.abs(y0),Math.abs(y1));
        float fz=Math.max(Math.abs(z0),Math.abs(z1));
        float extent=fx*fx+fy*fy+fz*fz;
        boolean above=false;
        for (int j=1;j<8;j++) {
            float t=j*.125f;
            // Stay well inside the full-detail surface and the near plane.
            if (t*t*extent>480*480) break;
            float l=ex+t*x0,r=ex+t*x1,a=ez+t*z0,b=ez+t*z1;
            if (l<.1f || r>SIZE-.1f || a<.1f || b>SIZE-.1f) continue;
            float limit=above ? eye.y+t*y1+.5f : eye.y+t*y0-.5f;
            if (outside(l,r,a,b,limit,above)) {
                if (above) return true;
                above=true;
            }
        }
        return false;
    }

    private boolean outside(float l,float r,float a,float b,float limit,boolean below) {
        int first=bin(l),last=bin(r),bottom=bin(b);
        for (int row=bin(a);row<=bottom;row++) for (int i=first;i<=last;i++) {
            if (below ? low[row*N+i]<=limit : high[row*N+i]>=limit) return false;
        }
        return true;
    }
}
