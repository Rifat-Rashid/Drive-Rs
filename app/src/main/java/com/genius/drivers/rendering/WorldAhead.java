package com.genius.drivers.rendering;

/** Estimate the next streaming window from travel in world space, including
 * reverse and sideways motion. This position is never used for activation. */
final class WorldAhead {
    private static final float SAMPLE=8, LEAD=96;
    private float lastX=Float.NaN, lastZ;
    float x,z;

    boolean advance(float px,float pz) {
        float dx=px-lastX, dz=pz-lastZ;
        float distance2=dx*dx+dz*dz;
        // Sample by distance so stationary jitter and frame rate do not
        // continually replace the next decode. Discard first pose and jumps.
        if (distance2<SAMPLE*SAMPLE) return false;
        lastX=px;
        lastZ=pz;
        if (!(distance2<=LEAD*LEAD)) return false;
        float scale=LEAD/(float)Math.sqrt(distance2);
        x=px+dx*scale;
        z=pz+dz*scale;
        return true;
    }
}
