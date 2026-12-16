package com.genius.drivers.physics;

import com.badlogic.gdx.math.ConvexHull;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.FloatArray;

/** Samples around the lower outline of the same convex body used by PhysX.
 * Compute once per vehicle, in its local frame. No tire or suspension shapes. */
public final class Waterline {
    private static final int SAMPLES=12;
    public final float bottom,top;
    private final float[] points;

    public Waterline(VehicleConfig car) {
        float[] data=car.shapes;
        float low=Float.POSITIVE_INFINITY, high=Float.NEGATIVE_INFINITY;
        FloatArray vertices=new FloatArray();
        for (int i=0;i<data.length;) {
            if (data[i]!=2) {
                i+=8; // Capsule and box records have fixed length.
                continue;
            }
            int end=i+3+3*(int)data[i+2];
            for (i+=3;i<end;i+=3) {
                low=Math.min(low,data[i+1]);
                high=Math.max(high,data[i+1]);
                vertices.add(data[i],data[i+1],data[i+2]);
            }
        }
        bottom=low;
        top=high;
        FloatArray xz=new FloatArray();
        for (int i=0;i<vertices.size;i+=3) {
            if (vertices.items[i+1]<=low+.55f*(high-low))
                xz.add(vertices.items[i],vertices.items[i+2]);
        }
        points=xz.size<6 ? new float[0] : sample(new ConvexHull().computePolygon(xz,false));
    }

    private static float edge(float[] p,int i) {
        return Vector2.dst(p[i],p[i+1],p[i+2],p[i+3]);
    }

    private static float[] sample(FloatArray outline) {
        float[] p=outline.items;
        float length=0;
        // ConvexHull closes the polygon by repeating the first point.
        for (int i=0;i<outline.size-2;i+=2) length+=edge(p,i);
        if (length<.05f) return new float[0];
        float[] samples=new float[SAMPLES*2];
        int i=0;
        float start=0;
        for (int j=0;j<SAMPLES;j++) {
            float distance=length*(j+.5f)/SAMPLES;
            while (i+4<outline.size && start+edge(p,i)<=distance) {
                start+=edge(p,i);
                i+=2;
            }
            float t=(distance-start)/Math.max(.00001f,edge(p,i));
            samples[2*j]=p[i]+t*(p[i+2]-p[i]);
            samples[2*j+1]=p[i+1]+t*(p[i+3]-p[i+1]);
        }
        return samples;
    }

    public int count() { return points.length/2; }
    public float x(int i) { return points[2*i]; }
    public float z(int i) { return points[2*i+1]; }
}
