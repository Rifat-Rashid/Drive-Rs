package com.genius.drivers.rendering;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.util.Random;

/** A single burst or looping emitter. Simulation and input are in world coordinates. */
final class CityEmitter {
    static final class Particle {
        final Vector3 base=new Vector3(), radial=new Vector3(), velocity=new Vector3(), position=new Vector3();
        float age, life, angle, spin, gravity, size, start, color, growth, frame, limit, depth;
        final float[] motion=new float[4];
    }

    final String material;
    final Particle[] particles;
    final int cols, rows;
    final boolean sort;
    final float stretch, screen;
    final float[] rgb, alpha, color, growth, frame;
    private final float[] life, size, speed, gravity, rotation, spin, start, burst, limit;
    private final float[][] motion;
    private final float radius, thickness, slope, scale, first, interval, dampen, local;
    private final int shape, cycles;
    private final boolean attached, follow;
    private final Random random;
    private final Vector3 origin=new Vector3(), delta=new Vector3();
    private final Quaternion orientation=new Quaternion();
    private double time;
    private int emitted;
    private boolean placed;
    int count;

    CityEmitter(JsonValue src,Random random) {
        this.random=random;
        material=src.getString("material");
        sort=src.getBoolean("sort");
        stretch=src.getFloat("stretch");
        screen=src.getFloat("screen");
        attached=src.getBoolean("attached");
        follow=attached && src.getInt("space")==0;
        local=src.getFloat("local");
        scale=src.getFloat("scale");
        shape=src.getInt("shape");
        radius=src.getFloat("radius")*scale;
        slope=(float)Math.tan(src.getFloat("angle")*MathUtils.degreesToRadians);
        thickness=src.getFloat("thickness");
        life=src.require("life").asFloatArray();
        speed=src.require("speed").asFloatArray();
        gravity=src.require("gravity").asFloatArray();
        size=src.require("size").asFloatArray();
        rotation=src.require("rotation").asFloatArray();
        color=src.require("color").asFloatArray();
        rgb=src.require("rgb").asFloatArray();
        alpha=src.require("alpha").asFloatArray();
        growth=optional(src,"growth");
        spin=optional(src,"spin");
        limit=optional(src,"limit");
        dampen=src.getFloat("dampen",0);
        motion=src.has("velocity") ? new float[4][] : null;
        if (motion!=null) for (int i=0;i<4;i++) motion[i]=src.require("velocity").get(i).asFloatArray();
        frame=optional(src,"frame");
        start=optional(src,"start");
        cols=frame==null ? 1 : src.require("tiles").getInt(0);
        rows=frame==null ? 1 : src.require("tiles").getInt(1);
        burst=optional(src,"burst");
        float rate=src.getFloat("rate");
        cycles=src.getInt("cycles",Integer.MAX_VALUE);
        interval=burst==null ? 1/rate : src.getFloat("interval");
        first=src.getFloat("delay")+src.getFloat("first",interval);
        int max=burst==null ? 2+(int)Math.ceil(rate*Math.max(life[0],life[1]))
                : cycles*(int)Math.max(burst[0],burst[1]);
        if (max<1 || max>16383 || interval<=0) throw new IllegalArgumentException("Invalid emitter");
        particles=new Particle[max];
        for (int i=0;i<max;i++) particles[i]=new Particle();
    }

    private static float[] optional(JsonValue src,String key) {
        return src.has(key) ? src.get(key).asFloatArray() : null;
    }

    private float sample(float[] range) {
        return range==null ? 0 : MathUtils.lerp(range[0],range[1],random.nextFloat());
    }

    /** Two constants, or a length-prefixed lower spline followed by an upper spline. */
    static float evaluate(float[] data,float t,float factor) {
        if (data.length==2) return MathUtils.lerp(data[0],data[1],factor);
        int split=1+(int)data[0];
        float hi=spline(data,split,data.length,t);
        return split==1 ? hi : MathUtils.lerp(spline(data,1,split,t),hi,factor);
    }

    private static float spline(float[] keys,int from,int until,float t) {
        if (t<=keys[from]) return keys[from+1];
        for (int i=from+4;i<until;i+=4) if (t<keys[i]) {
            float dt=keys[i]-keys[i-4], u=(t-keys[i-4])/dt;
            float a=keys[i-3], diff=keys[i+1]-a, m=keys[i-1]*dt, n=keys[i+2]*dt;
            return a+u*(m+u*(3*diff-2*m-n+u*(m+n-2*diff)));
        }
        return keys[until-3];
    }

    static float gradient(float[] keys,int step,int channel,float t) {
        if (t<=keys[0]) return keys[channel];
        for (int i=step;i<keys.length;i+=step) if (t<keys[i])
            return MathUtils.lerp(keys[i+channel-step],keys[i+channel],(t-keys[i-step])/(keys[i]-keys[i-step]));
        return keys[keys.length-step+channel];
    }

    private void emit(float age) {
        float lifetime=sample(life);
        if (age>=lifetime || count==particles.length) return;
        Particle p=particles[count++];
        p.life=lifetime;
        p.age=0;
        p.size=scale*sample(size);
        p.angle=sample(rotation);
        p.spin=sample(spin);
        p.gravity=-9.81f*sample(gravity);
        p.start=sample(start);
        p.color=random.nextFloat();
        p.growth=random.nextFloat();
        p.frame=random.nextFloat();
        p.limit=random.nextFloat();
        for (int i=0;i<4;i++) p.motion[i]=random.nextFloat();
        float azimuth=random.nextFloat()*MathUtils.PI2;
        float inner=1-thickness;
        if (shape==4) {
            float r=(float)Math.sqrt(MathUtils.lerp(inner*inner,1,random.nextFloat()));
            p.radial.set(r*MathUtils.cos(azimuth),r*MathUtils.sin(azimuth),0);
            p.position.set(origin).mulAdd(p.radial,radius);
            p.radial.scl(slope).add(0,0,1).nor();
        } else {
            float z=shape==2 ? random.nextFloat() : random.nextFloat()*2-1;
            float h=(float)Math.sqrt(1-z*z);
            p.radial.set(MathUtils.cos(azimuth)*h,MathUtils.sin(azimuth)*h,z);
            float r=(float)Math.cbrt(MathUtils.lerp(inner*inner*inner,1,random.nextFloat()));
            p.position.set(origin).mulAdd(p.radial,r*radius);
        }
        p.base.set(p.radial).scl(scale*sample(speed));
        move(p,age);
    }

    private void move(Particle p,float dt) {
        p.age+=dt;
        float t=p.age/p.life;
        p.angle+=dt*p.spin;
        p.base.y+=dt*p.gravity;
        Vector3 v=p.velocity.set(p.base);
        if (motion!=null) {
            v.add(evaluate(motion[0],t,p.motion[0]),evaluate(motion[1],t,p.motion[1]),
                    evaluate(motion[2],t,p.motion[2])).mulAdd(p.radial,evaluate(motion[3],t,p.motion[3]));
        }
        if (limit!=null) {
            float cap=evaluate(limit,t,p.limit), speed=v.len();
            if (speed>cap) v.scl(1-dampen*(1-cap/speed));
        }
        p.position.mulAdd(v,dt);
    }

    void advance(VehicleState car,float dt) { advance(car,dt,null); }

    void advance(VehicleState car,float dt,Vector3 impact) {
        if (!placed || attached) {
            delta.set(origin);
            if (attached) {
                orientation.set(car.qx,car.qy,car.qz,car.qw);
                orientation.transform(origin.set(0,.25f,1));
            } else {
                origin.set(0,.1f,0);
            }
            if (!attached && impact!=null) origin.add(impact).add(0,0,local);
            else origin.add(car.x,car.y,car.z+local);
            delta.scl(-1).add(origin);
            placed=true;
        }
        for (int i=count-1;i>=0;i--) {
            Particle p=particles[i];
            if (p.age+dt>=p.life) {
                particles[i]=particles[--count];
                particles[count]=p;
            } else {
                if (follow) p.position.add(delta);
                move(p,dt);
            }
        }
        time+=dt;
        while (emitted<cycles && first+emitted*(double)interval<=time) {
            float age=(float)(time-first-emitted*(double)interval);
            int n=burst==null ? 1 : Math.round(sample(burst));
            for (int i=0;i<n;i++) emit(age);
            emitted++;
        }
    }
}
