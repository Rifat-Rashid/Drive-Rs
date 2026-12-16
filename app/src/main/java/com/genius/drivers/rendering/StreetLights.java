package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.traffic.TrafficSystem;
import java.util.List;

/** Small per-view light lists. Positions are extracted while the streamed triangles are still resident. */
final class StreetLights {
    static final int RECT=1<<26, CITY=2<<26, MOTORWAY=3<<26;
    private static final int POOLS=10, CARS=3;
    private final float[] lamps=new float[4*POOLS], lamps2=new float[POOLS];
    private final float[] cars=new float[4*CARS], axes=new float[4*CARS], cars2=new float[CARS];
    private final Vector3 front=new Vector3();
    private final Quaternion pose=new Quaternion();
    private int count, beams;

    static int kind(String texture) {
        switch (texture) {
            case "86d4c311773249be87db.png": return RECT;
            case "eb7840f0d259441000c7.png": return CITY;
            case "3fee83bf88fe56f548a6.png": return MOTORWAY;
            default: return 0;
        }
    }

    static float[] extract(int type,float[] v,short[] indices) {
        if (type==0) return null;
        FloatArray found=new FloatArray();
        for (int i=0;i<indices.length;i+=3) {
            int a=9*(indices[i]&65535), b=9*(indices[i+1]&65535), c=9*(indices[i+2]&65535);
            if (v[a+4]+v[b+4]+v[c+4]>-1.95f) continue;
            float u=(v[a+6]+v[b+6]+v[c+6])/3, t=(v[a+7]+v[b+7]+v[c+7])/3;
            // One downward triangle of each strip diffuser. The second pair belongs to its housing.
            if (type==RECT && !(u<.4f && t<.6f)) continue;
            // The city atlas includes signs and signals. Select the curved head casing only.
            if (type==CITY && !(Math.abs(u-.54f)<.008f && Math.abs(t-.475f)<.011f)) continue;
            if (type==MOTORWAY && !(Math.abs(u-.64f)<.005f && Math.abs(t-.06f)<.005f)) continue;
            float x=mid(v[a],v[b],v[c]), y=mid(v[a+1],v[b+1],v[c+1]), z=mid(v[a+2],v[b+2],v[c+2]);
            if (type==CITY) {
                boolean duplicate=false;
                for (int j=0;j<found.size;j+=3)
                    if (Vector3.dst2(x,y,z,found.items[j],found.items[j+1],found.items[j+2])<6.25f) {
                        duplicate=true;
                        break;
                    }
                if (duplicate) continue;
            }
            found.add(x,y,z);
        }
        return found.size==0 ? null : found.toArray();
    }

    static float mid(float a,float b,float c) {
        return .5f*(Math.min(a,Math.min(b,c))+Math.max(a,Math.max(b,c)));
    }

    private static int slot(float[] distance,int used,float d) {
        if (used<distance.length) return used;
        int far=0;
        for (int i=1;i<used;i++) if (distance[i]>distance[far]) far=i;
        return d<distance[far] ? far : -1;
    }

    private void actor(Camera camera,VehicleState s) {
        float d=camera.position.dst2(s.x,s.y,-s.z);
        if (d>=70*70 || !camera.frustum.sphereInFrustum(s.x,s.y,-s.z,22)) return;
        int index=slot(cars2,beams,d);
        if (index<0) return;
        beams=Math.min(CARS,beams+1);
        cars2[index]=d;
        front.set(0,0,-1).mul(Coordinates.rotation(pose,s.qx,s.qy,s.qz,s.qw));
        int j=index*4;
        cars[j]=s.x; cars[j+1]=s.y; cars[j+2]=-s.z; cars[j+3]=Math.min(1,(4900-d)/1750);
        axes[j]=front.x; axes[j+1]=front.y; axes[j+2]=front.z; axes[j+3]=0;
    }

    void bind(ShaderProgram shader,Camera camera,List<Geometry> tiles,float night,float power,
              TrafficSystem traffic,RaceField field) {
        count=beams=0;
        if (night>0) for (int ti=0;ti<tiles.size();ti++) {
            List<Geometry.Part> parts=tiles.get(ti).parts;
            for (int i=0;i<parts.size();i++) {
                float[] xyz=parts.get(i).emitters;
                if (xyz==null) continue;
                for (int k=0;k<xyz.length;k+=3) {
                    float x=xyz[k],y=xyz[k+1],z=xyz[k+2],d=camera.position.dst2(x,y,z);
                    if (d>120*120 || !camera.frustum.sphereInFrustum(x,y-7,z,18)) continue;
                    int index=slot(lamps2,count,d);
                    if (index<0) continue;
                    count=Math.min(POOLS,count+1);
                    lamps2[index]=d;
                    int j=index*4;
                    lamps[j]=x; lamps[j+1]=y; lamps[j+2]=z;
                    lamps[j+3]=Math.min(1,(14400-d)/5600);
                }
            }
        }
        if (power>0) {
            if (traffic!=null) for (TrafficSystem.Car car:traffic.cars)
                if (car.active) actor(camera,car.state);
            if (field!=null) for (RaceField.Actor actor:field.actors) actor(camera,actor.state);
        }
        shader.setUniformf("u_night",night);
        shader.setUniformi("u_poolCount",count);
        shader.setUniformi("u_trafficCount",beams);
        if (count>0) shader.setUniform4fv("u_street[0]",lamps,0,4*count);
        if (beams>0) {
            shader.setUniform4fv("u_autoLamp[0]",cars,0,4*beams);
            shader.setUniform4fv("u_autoDir[0]",axes,0,4*beams);
        }
    }
}
