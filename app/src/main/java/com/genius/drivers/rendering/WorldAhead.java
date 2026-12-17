package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;

/** Estimate the next streaming window from travel in world space, including
 * reverse and sideways motion. This position is never used for activation. */
final class WorldAhead {
    private static final float SAMPLE=8, LEAD=96;
    private static final int STEP=48, MAX_STEPS=8;
    private float lastX=Float.NaN, lastZ;
    private float ux,uz;
    float x,z;
    final float[] pathX=new float[MAX_STEPS],pathZ=new float[MAX_STEPS];
    int count;
    boolean jumped;

    void reset() { lastX=Float.NaN; }

    /** Reject whole lanes before measuring individual line segments. */
    static final class Roads {
        final float[][] lines;
        private final float[] bounds;

        Roads(float[][] lines) {
            this.lines=lines;
            bounds=new float[lines.length*4];
            for (int i=0;i<lines.length;i++) {
                float[] line=lines[i];
                int k=i*4;
                bounds[k]=bounds[k+1]=Float.POSITIVE_INFINITY;
                bounds[k+2]=bounds[k+3]=Float.NEGATIVE_INFINITY;
                for (int j=0;j<line.length;j+=3) {
                    bounds[k]=Math.min(bounds[k],line[j]-14);
                    bounds[k+1]=Math.min(bounds[k+1],line[j+2]-14);
                    bounds[k+2]=Math.max(bounds[k+2],line[j]+14);
                    bounds[k+3]=Math.max(bounds[k+3],line[j+2]+14);
                }
            }
        }

        boolean near(int i,float x,float z) {
            int k=i*4;
            return x>=bounds[k] && z>=bounds[k+1] && x<=bounds[k+2] && z<=bounds[k+3];
        }
    }

    boolean advance(float px,float pz) {
        float dx=px-lastX, dz=pz-lastZ;
        float distance2=dx*dx+dz*dz;
        jumped=false;
        // Sample by distance so stationary jitter and frame rate do not
        // continually replace the next decode. Discard first pose and jumps.
        if (distance2<SAMPLE*SAMPLE) return false;
        lastX=px;
        lastZ=pz;
        if (!(distance2<=LEAD*LEAD)) {
            jumped=true;
            return false;
        }
        float length=(float)Math.sqrt(distance2);
        ux=dx/length;
        uz=dz/length;
        float scale=LEAD/length;
        x=px+dx*scale;
        z=pz+dz*scale;
        return true;
    }

    /** Sample the path in order so crossing a nearer window takes priority
     * over the final position. A mismatched spawn/inspection pose has no car. */
    boolean forecast(float px,float pz,VehicleState car,Roads roads) {
        boolean matched=car!=null && car.x==px && car.z==pz;
        float speed=matched ? (float)Math.sqrt(car.vx*car.vx+car.vz*car.vz) : 0;
        if (!Float.isFinite(speed)) speed=0;
        float dx=speed>2 ? car.vx/speed : ux;
        float dz=speed>2 ? car.vz/speed : uz;
        float reach=Math.min(STEP*MAX_STEPS,LEAD+speed*3);
        count=(int)Math.ceil(reach/STEP);
        for (int i=0;i<count;i++) {
            float distance=Math.min(reach,(i+1)*STEP);
            pathX[i]=px+dx*distance;
            pathZ[i]=pz+dz*distance;
        }
        if (!matched || roads==null || speed<=2) return false;

        // Only follow a nearby lane at the same elevation and within 45
        // degrees of motion. Reject bridges, oncoming lanes and side streets.
        float best=14*14, startX=0,startZ=0;
        float[] lane=null;
        int next=0;
        for (int j=0;j<roads.lines.length;j++) {
            if (!roads.near(j,px,pz)) continue;
            float[] line=roads.lines[j];
            for (int i=3;i<line.length;i+=3) {
                float a=line[i-3],b=line[i-1];
                float vx=line[i]-a,vz=line[i+2]-b;
                float length2=vx*vx+vz*vz, dot=vx*dx+vz*dz;
                if (dot<=0 || dot*dot<.5f*length2) continue;
                float t=Math.max(0,Math.min(1,((px-a)*vx+(pz-b)*vz)/length2));
                float dy=line[i-2]+(line[i+1]-line[i-2])*t-car.y;
                if (Math.abs(dy)>4) continue;
                float sx=a+vx*t,sz=b+vz*t;
                float d2=(sx-px)*(sx-px)+(sz-pz)*(sz-pz)+dy*dy;
                if (d2>=best) continue;
                best=d2;
                lane=line;
                next=i;
                startX=sx;
                startZ=sz;
            }
        }
        if (lane==null) return false;

        // Keep the actual lateral offset. At a junction with unknown exit
        // continue along the last tangent, never choose an AI branch.
        float along=0,ax=startX,az=startZ;
        for (int i=0;i<count;i++) {
            float distance=Math.min(reach,(i+1)*STEP);
            while (next<lane.length) {
                float vx=lane[next]-ax,vz=lane[next+2]-az;
                float length=(float)Math.sqrt(vx*vx+vz*vz);
                if (length>0) {
                    dx=vx/length;
                    dz=vz/length;
                }
                if (along+length>=distance) break;
                along+=length;
                ax=lane[next];
                az=lane[next+2];
                next+=3;
            }
            pathX[i]=px+(ax-startX)+dx*(distance-along);
            pathZ[i]=pz+(az-startZ)+dz*(distance-along);
        }
        return true;
    }
}
