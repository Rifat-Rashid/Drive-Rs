package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Plane;
import com.badlogic.gdx.math.Vector3;

/** Per-view and per-patch rejection. No allocations in the moving-camera loop. */
final class GrassVisibility {
    private final Plane[] edges=new Plane[6];
    private final Matrix4 stable=new Matrix4();
    private int count;
    private float guard;

    void begin(Camera camera) {
        stable.set(camera.projection).mul(camera.view);
        // TemporalView shifts by under one pixel. The short edge is capped
        // at 1080. Use the same conservative result for all cached samples.
        float pixels=Math.min(1080,Math.min(camera.viewportHeight,camera.viewportWidth));
        guard=1+1/Math.max(1,pixels);
    }

    void patch(Camera camera,float x,float y,float z,float halfHeight) {
        count=0;
        for (Plane p:camera.frustum.planes) {
            Vector3 n=p.normal;
            // Only test root centres against planes which cut this patch.
            // 10 cm covers root burial and world-coordinate roundoff.
            float extent=10*(Math.abs(n.x)+Math.abs(n.z))+halfHeight*Math.abs(n.y);
            if (n.dot(x,y,z)+p.d<extent+.10f) edges[count++]=p;
        }
    }

    boolean visible(float x,float y,float z,float height,boolean blades) {
        boolean edge=false;
        for (int i=0;i<count;i++) {
            Plane p=edges[i];
            float dot=p.normal.x*x+p.normal.y*y+p.normal.z*z;
            // Keep the original libGDX sphere test, including its rounding.
            if (dot < -1.3f-p.d) return false;
            if (dot < -p.d) edge=true;
        }
        return !edge || reachesView(x,y,z,height,blades);
    }

    private static float smooth(float t) {
        t=Math.min(t,1);
        return t*t*(3-2*t);
    }

    // Both meshes use the same height-driven width and wind in surface.vert.
    // Bound full yaw scale (1.13), slope (0.56), 2.06-strength gusts and
    // contact. Horizontal wind <= .23*w, attenuated by (1-.82*b) during
    // a push <= .44*b with b<=w. Their sum is at most .49 m.
    static float radius(float height,boolean blades) {
        float width=(blades?.74f:.62f)*smooth(height/.16f);
        float weight=smooth(height/.28f);
        float horizontal=width+Math.min(.49f,.67f*weight);
        float vertical=width*.56f+Math.max(.31f*weight,(blades?1.65f:1.16f)*height+.01f*weight);
        return (float)Math.sqrt(horizontal*horizontal+vertical*vertical);
    }

    private boolean reachesView(float x,float y,float z,float height,boolean blades) {
        // Test against the stable projection directly. Inverse frustum corners
        // can lose precision away from the origin. Add 10 cm before projection
        // to absorb float rounding across the 10 km map.
        float r=radius(height,blades)+.10f;
        float[] m=stable.val;
        float w=x*m[3]+y*m[7]+z*m[11]+m[15];
        if (w+r<=0) return false;
        for (int a=0;a<2;a++) {
            float c=x*m[a]+y*m[4+a]+z*m[8+a]+m[12+a];
            float sign=c<0?-1:1;
            float nx=guard*m[3]-sign*m[a],ny=guard*m[7]-sign*m[4+a],nz=guard*m[11]-sign*m[8+a];
            float gap=Math.abs(c)-guard*w;
            if (gap>0 && gap*gap>r*r*(nx*nx+ny*ny+nz*nz)) return false;
        }
        return true;
    }
}
