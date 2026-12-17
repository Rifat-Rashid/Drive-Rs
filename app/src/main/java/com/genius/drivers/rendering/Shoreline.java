package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.surfaces.SurfaceSystem;

/** Simulation coordinates throughout. The ocean, tire forces and spray share one fixed clock. */
public final class Shoreline implements SurfaceSystem.Coast {
    final float level, minX, maxX, minZ, maxZ;
    private final float[] amplitude, frequency, speed, steepness, intensity;
    private final float[] dx=new float[4], dz=new float[4];
    private final float reachX, reachZ;
    private final AlpineLakes.Basin basin;
    private WorldStream world;
    private double seconds;
    boolean inRange=true;

    // The four tires usually touch the same few displaced cells. Reuse the vertices
    // between tires, including the second queries from the contact effects.
    private final Vector3[] points=new Vector3[16*16];
    private final long[] tags=new long[points.length];
    private int step=1;

    Shoreline(float[] center,float[] extent,float[] intensity,float[][] waves) {
        basin=null;
        level=center[1];
        minX=center[0]-extent[0];
        maxX=center[0]+extent[0];
        minZ=center[2]-extent[1];
        maxZ=center[2]+extent[1];
        this.intensity=intensity;
        amplitude=waves[0];
        frequency=waves[3];
        speed=waves[4];
        steepness=waves[5];
        float rx=0, rz=0;
        for (int i=0;i<4;i++) {
            float[] direction=waves[1+i/2];
            dx[i]=direction[(i%2)*2];
            dz[i]=direction[(i%2)*2+1];
            rx+=Math.abs(intensity[0]*amplitude[i]*steepness[i]*dx[i]);
            rz+=Math.abs(intensity[2]*amplitude[i]*steepness[i]*dz[i]);
        }
        reachX=rx;
        reachZ=rz;
        for (int i=0;i<points.length;i++) points[i]=new Vector3();
    }

    Shoreline(AlpineLakes.Basin lake) {
        basin=lake;
        level=lake.level;
        minX=lake.x0-5; maxX=lake.x1+5;
        minZ=lake.z0-5; maxZ=lake.z1+5;
        amplitude=frequency=speed=steepness=intensity=null;
        reachX=reachZ=0;
    }

    float time() { return (float)seconds; }

    void advance(WorldStream world,float dt) {
        this.world=world;
        if (dt>0 && Float.isFinite(dt)) {
            seconds+=dt;
            step++;
        }
    }

    @Override public float sand(float x,float z) { return world==null ? 0 : world.sand(x,z); }
    @Override public boolean nearWater(float y) { return inRange && y<level+1.8f; }

    boolean nearby(float x,float z,float margin) {
        return x>=minX-margin && x<=maxX+margin && z>=minZ-margin && z<=maxZ+margin;
    }

    /** Keep the exterior near plane over the sea until the player backs out
     * or recovers. Roads and tunnels below sea level keep their normal view. */
    float chaseHeight(VehicleState s,float x,float y,float z) {
        if (y>level+2 || !nearWater(s.y) || !nearby(x,z,0)) return y;
        for (int i=0;i<s.grounded.length;i++) if (s.grounded[i] && s.hitLayer[i]==9) {
            if (s.y>height(s.x,s.z)+.25f) return y;
            return Math.max(y,height(x,z)+.48f);
        }
        return y;
    }

    private Vector3 vertex(int i,int j) {
        int slot=(i&15)+16*(j&15);
        long key=((long)step<<32)|((i&65535L)<<16)|(j&65535L);
        Vector3 p=points[slot];
        if (tags[slot]==key) return p;
        tags[slot]=key;
        float x=Math.max(minX,Math.min(maxX,2*i)), z=Math.max(minZ,Math.min(maxZ,2*j));
        float xx=0, yy=0, zz=0;
        for (int k=0;k<4;k++) {
            float phase=(x*dx[k]+z*dz[k])*frequency[k]+time()*speed[k];
            float drift=steepness[k]*((float)Math.cos(phase)*amplitude[k]);
            xx+=drift*dx[k];
            yy+=(float)Math.sin(phase)*amplitude[k];
            zz+=drift*dz[k];
        }
        return p.set(x+xx*intensity[0],level+yy*intensity[1],z+zz*intensity[2]);
    }

    private static float intersection(Vector3 a,Vector3 b,Vector3 c,float x,float z,float best) {
        float bx=b.x-a.x, bz=b.z-a.z, cx=c.x-a.x, cz=c.z-a.z;
        float det=bx*cz-bz*cx;
        if (Math.abs(det)<1e-7f) return best;
        float u=((x-a.x)*cz-(z-a.z)*cx)/det;
        float v=(bx*(z-a.z)-bz*(x-a.x))/det;
        if (u<-.00001f || v<-.00001f || u+v>1.00001f) return best;
        return Math.max(best,a.y+u*(b.y-a.y)+v*(c.y-a.y));
    }

    /** Match the near grid in ocean.vert, including horizontal displacement,
     * the triangle diagonal and the top visible surface of a folding crest. */
    @Override public float height(float x,float z) {
        if (basin!=null) {
            if (!basin.contains(x,z)) return Float.NEGATIVE_INFINITY;
            // Short wind fetch. Low-amplitude gravity waves, not the coastal breaker profile.
            return level+.021f*(float)Math.sin(.91*x+.34*z-3.09*seconds)
                    +.012f*(float)Math.sin(1.54*z-.68*x-4.06*seconds);
        }
        if (!nearby(x,z,0)) return Float.NEGATIVE_INFINITY;
        int x0=(int)Math.floor(.5f*(x-reachX)), x1=(int)Math.floor(.5f*(x+reachX));
        int z0=(int)Math.floor(.5f*(z-reachZ)), z1=(int)Math.floor(.5f*(z+reachZ));
        float best=Float.NEGATIVE_INFINITY;
        for (int j=z0;j<=z1;j++) {
            Vector3 a=vertex(x0,j), c=vertex(x0,j+1);
            for (int i=x0;i<=x1;i++) {
                Vector3 b=vertex(i+1,j), d=vertex(i+1,j+1);
                best=intersection(a,b,c,x,z,best);
                best=intersection(d,c,b,x,z,best);
                a=b;
                c=d;
            }
        }
        return best;
    }

    private static float fade(float low,float high,float y) {
        float f=Math.min(1,Math.max(0,(y-low)/(high-low)));
        return 1-f*f*(3-2*f);
    }

    /** Compact tidal sand under a short swash zone. The visible residual
     * film dries separately and does not count as standing water. */
    @Override public float wetness(float x,float y,float z) {
        if (!nearby(x,z,0) || y>=level+1.8f) return 0;
        float top=height(x,z);
        if (!Float.isFinite(top)) return 0;
        return Math.max(.78f*fade(.32f,1.58f,y-level),fade(0,.38f,y-top));
    }
}
