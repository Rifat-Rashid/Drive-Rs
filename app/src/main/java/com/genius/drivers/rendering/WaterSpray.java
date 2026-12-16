package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

/** Enhanced sea spray in simulation metres. One batch for the broken sheets and
 * individual drops, plus short tire sweeps stamped directly into the water. */
final class WaterSpray implements Disposable {
    static final int CAPACITY=640;
    private static final int STRIDE=10;
    private final RandomXS128 random=new RandomXS128(0x57415645);
    private final Quaternion pose=new Quaternion();
    private final Vector3 point=new Vector3(), right=new Vector3(), center=new Vector3();
    private final Vector3 velocity=new Vector3(), previous=new Vector3();
    private boolean valid;
    private static final class Wheel {
        boolean armed, sheltered;
        float carry, burst, strength, startX, startZ, endX, endZ;
    }
    private Wheel[] wheels;
    // One sweep per wheel from the first to the last wet sample of a display frame.
    private final float[] sweeps=new float[20*4], strengths=new float[20];

    static final class Drop {
        float x,y,z, vx,vy,vz, surface, life, age, size, opacity, seed;
    }
    final Drop[] drops=new Drop[CAPACITY];
    int live;
    float impact;
    private Mesh mesh;
    private ShaderProgram program;
    private float[] vertices;

    WaterSpray() {
        for (int i=0;i<drops.length;i++) drops[i]=new Drop();
    }

    void reset() {
        live=0;
        impact=0;
        valid=false;
        if (wheels!=null) for (Wheel w:wheels) {
            w.armed=w.sheltered=false;
            w.burst=w.carry=w.strength=0;
        }
    }

    private static float unit(float f) { return Math.max(0,Math.min(1,f)); }

    void step(Shoreline sea,VehicleState s,VehicleConfig car,float dt) {
        impact=0;
        if (!(dt>0) || !Float.isFinite(dt)) return;
        if (wheels==null || wheels.length!=car.count) {
            wheels=new Wheel[car.count];
            for (int i=0;i<wheels.length;i++) wheels[i]=new Wheel();
            reset();
        }
        if (valid && previous.dst2(s.x,s.y,s.z)>16) reset();
        previous.set(s.x,s.y,s.z);
        advance(dt);
        pose.set(s.qx,s.qy,s.qz,s.qw);
        pose.transform(right.set(Vector3.X));
        pose.transform(center.set(car.comX,car.comY,car.comZ)).add(previous);
        for (int i=0;i<wheels.length;i++) {
            Wheel w=wheels[i];
            if (s.grounded[i]) {
                w.sheltered=s.hitLayer[i]!=9;
                if (w.sheltered) {
                    w.armed=false;
                    w.carry=w.burst=0;
                    continue;
                }
                point.set(s.hitX[i],s.hitY[i],s.hitZ[i]);
            } else {
                // Wheel bottom during free fall. Match the suspension pose in DriveRenderer.
                float y=car.wheelY[i]-car.suspensionDistance[i]*(1-car.target[i])+s.jounce[i];
                pose.transform(point.set(car.wheelX[i],y,car.wheelZ[i])).add(previous);
                point.y-=car.radius[i]*(float)Math.sqrt(Math.max(0,1-right.y*right.y));
                // A wheel bouncing off an undersea road stays sheltered until
                // it clears the highest crests or touches actual terrain again.
                if (w.sheltered && sea.nearWater(point.y)) continue;
                w.sheltered=false;
            }
            velocity.set(s.wx,s.wy,s.wz).crs(point.x-center.x,point.y-center.y,point.z-center.z)
                    .add(s.vx,s.vy,s.vz);
            float surface=sea.nearWater(point.y) ? sea.height(point.x,point.z) : Float.NEGATIVE_INFINITY;
            contact(w,surface,car.radius[i],Math.signum(car.wheelX[i]),dt);
        }
        valid=true;
    }

    private void contact(Wheel wheel,float surface,float radius,float side,float dt) {
        float depth=surface-point.y;
        float speed=(float)Math.sqrt(velocity.x*velocity.x+velocity.z*velocity.z);
        float plunge=Math.max(0,-velocity.y);
        wheel.burst=Math.max(0,wheel.burst-4.1f*dt);
        if (depth<-.025f) wheel.armed=true;
        if (depth<.012f) {
            wheel.carry=0;
            return;
        }
        boolean entry=wheel.armed;
        wheel.armed=false;
        float moving=unit((speed-.55f)/2.4f);
        if (!valid || (moving==0 && (!entry || plunge<1.6f))) return;
        // Water reaches the sill before it reaches the roof. Once fully submerged
        // the wheels no longer throw a pair of fans out of the free surface.
        float contact=1-unit((depth-2.15f*radius)/.42f);
        if (contact<=0) return;
        float energy=unit(speed/23f+plunge/7f);
        float wet=(float)Math.sqrt(unit(depth/radius));
        int count=0;
        if (entry) {
            wheel.burst=energy;
            impact=Math.max(impact,energy);
            count=(int)(contact*(6+29*energy));
        }
        float drive=moving*contact*(.23f+.77f*wet);
        wheel.carry+=dt*drive*(55+185*energy+80*wheel.burst);
        count+=(int)wheel.carry;
        wheel.carry-=(int)wheel.carry;
        float power=contact*unit(.10f+energy*(.30f+.40f*wet)+.65f*wheel.burst);
        float strength=unit(.9f*drive+.7f*wheel.burst);
        if (wheel.strength==0) {
            wheel.startX=point.x;
            wheel.startZ=point.z;
        }
        wheel.strength=Math.max(wheel.strength,strength);
        wheel.endX=point.x;
        wheel.endZ=point.z;
        for (int i=0;i<count && live<CAPACITY;i++) emit(surface,radius,side,power);
    }

    private void emit(float surface,float radius,float side,float power) {
        Drop d=drops[live++];
        boolean mist=random.nextFloat()<.38f;
        float fan=.18f+.82f*random.nextFloat();
        float lateral=side*(.55f+power*(1.6f+4.7f*fan));
        float carry=.12f+.59f*random.nextFloat();
        float offset=radius*side*(.25f+.52f*random.nextFloat());
        d.x=point.x+offset*right.x;
        d.z=point.z+offset*right.z;
        d.surface=surface;
        d.y=surface+.035f;
        d.vx=velocity.x*carry+right.x*lateral;
        d.vz=velocity.z*carry+right.z*lateral;
        d.vy=.7f+power*(2.8f+random.nextFloat()*5.1f-1.5f*fan);
        d.size=mist ? (.075f+.085f*random.nextFloat())*(.78f+power)
                    : .005f+.016f*random.nextFloat();
        d.opacity=mist ? .24f+.22f*power : .57f+.37f*random.nextFloat();
        d.seed=(mist ? 1 : -1)*(.01f+.98f*random.nextFloat());
        d.age=0;
        d.life=(mist ? .24f : .34f)+power*(.18f+.44f*random.nextFloat());
    }

    private void advance(float dt) {
        for (int i=live-1;i>=0;i--) {
            Drop d=drops[i];
            float drag=1/(1+dt*(d.seed>0 ? 2.8f : .78f));
            d.age+=dt;
            d.vx*=drag;
            d.vy=d.vy*drag-9.81f*dt;
            d.vz*=drag;
            d.x+=d.vx*dt;
            d.y+=d.vy*dt;
            d.z+=d.vz*dt;
            if (d.age>=d.life || d.y<d.surface-.045f) {
                drops[i]=drops[--live];
                drops[live]=d;
            }
        }
    }

    void stamp(ShaderProgram shader) {
        int count=0;
        if (wheels!=null) for (Wheel w:wheels) {
            if (w.strength<=0) continue;
            int offset=4*count;
            sweeps[offset]=w.startX;
            sweeps[offset+1]=w.startZ;
            sweeps[offset+2]=w.endX;
            sweeps[offset+3]=w.endZ;
            strengths[count++]=w.strength;
            w.strength=0;
        }
        shader.setUniformi("u_wheelCount",count);
        if (count>0) {
            shader.setUniform4fv("u_sweep[0]",sweeps,0,count*4);
            shader.setUniform1fv("u_strength[0]",strengths,0,count);
        }
    }

    private void prepare() {
        program=new ShaderProgram(Gdx.files.internal("shaders/spray.vert"),Gdx.files.internal("shaders/spray.frag"));
        if (!program.isCompiled()) throw new IllegalStateException(program.getLog());
        vertices=new float[CAPACITY*4*STRIDE];
        mesh=new Mesh(false,CAPACITY*4,CAPACITY*6,VertexAttribute.Position(),
                new VertexAttribute(VertexAttributes.Usage.Generic,3,"a_velocity"),
                new VertexAttribute(VertexAttributes.Usage.Generic,4,"a_spray"));
        short[] indices=new short[CAPACITY*6];
        int k=0;
        for (int i=0;i<CAPACITY;i++) {
            int first=i*4;
            indices[k++]=(short)first;
            indices[k++]=(short)(first+1);
            indices[k++]=(short)(first+2);
            indices[k++]=(short)(first+2);
            indices[k++]=(short)(first+1);
            indices[k++]=(short)(first+3);
        }
        mesh.setIndices(indices);
    }

    void draw(Camera camera,Texture noise,WeatherCycle weather) {
        if (live==0 || noise==null) return;
        if (mesh==null) prepare();
        int count=0;
        for (int i=0;i<live;i++) {
            Drop d=drops[i];
            if (!camera.frustum.sphereInFrustum(d.x,d.y,-d.z,.85f)) continue;
            float age=d.age/d.life;
            float size=d.size*(d.seed>0 ? 1+age : 1);
            float opacity=d.opacity*(1-age*age);
            for (int j=0;j<4;j++) {
                vertices[count++]=d.x;
                vertices[count++]=d.y;
                vertices[count++]=-d.z;
                vertices[count++]=d.vx;
                vertices[count++]=d.vy;
                vertices[count++]=-d.vz;
                vertices[count++]=size;
                vertices[count++]=opacity;
                vertices[count++]=d.seed;
                vertices[count++]=age;
            }
        }
        if (count==0) return;
        mesh.setVertices(vertices,0,count);
        program.bind();
        program.setUniformMatrix("u_viewProjection",camera.combined);
        program.setUniformf("u_right",right.set(camera.direction).crs(camera.up).nor());
        program.setUniformf("u_up",camera.up);
        program.setUniformf("u_light",1-.74f*weather.night-.29f*weather.storm*(1-weather.night));
        program.setUniformi("u_detail",0);
        noise.bind(0);
        GL20 gl=Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ZERO,GL20.GL_ONE);
        mesh.render(program,GL20.GL_TRIANGLES,0,count/(4*STRIDE)*6);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    @Override public void dispose() {
        if (mesh!=null) mesh.dispose();
        if (program!=null) program.dispose();
    }
}
