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
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.physics.Waterline;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.traffic.TrafficSystem;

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
    private static class Contact {
        float last=Float.NaN,rate,rise,foamCarry,strength,startX,startZ,endX,endZ;
        boolean struck;

        void clear() {
            last=Float.NaN;
            rate=rise=foamCarry=strength=0;
            struck=false;
        }
        void foam(float x,float z,float power) {
            if (strength==0) {
                startX=x;
                startZ=z;
            }
            strength=Math.max(strength,power);
            endX=x;
            endZ=z;
        }
    }
    private static final class Wheel extends Contact {
        boolean armed, sheltered;
        float carry,burst;

        @Override void clear() {
            super.clear();
            carry=burst=0;
        }
    }
    private VehicleConfig model;
    private Waterline hull;
    private Contact[] outline;
    private final Vector3 outward=new Vector3();
    private final Vector3 jet=new Vector3();
    private final SurfField surf;
    private Wheel[] wheels;
    // Wheel sweeps take precedence, then the wet sections of the car perimeter.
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
        this(null);
    }

    WaterSpray(SurfField surf) {
        this.surf=surf;
        for (int i=0;i<drops.length;i++) drops[i]=new Drop();
    }

    void reset() {
        live=0;
        impact=0;
        valid=false;
        if (wheels!=null) for (Wheel w:wheels) {
            w.armed=w.sheltered=false;
            w.clear();
        }
        if (outline!=null) for (Contact c:outline) c.clear();
    }

    private static float unit(float f) { return Math.max(0,Math.min(1,f)); }

    // A separate pool keeps damp asphalt mist independent of wave splashes,
    // including the impulses that drive splash audio and the foam history.
    void stepRoad(WorldStream world,VehicleState player,TrafficSystem traffic,RaceField field,float wet,float dt,
                  boolean covered) {
        stepRoad(world,player,traffic,field,wet,dt,covered,null,null);
    }

    void stepRoad(WorldStream world,VehicleState player,TrafficSystem traffic,RaceField field,float wet,float dt,
                  boolean covered,AlpineWinter winter,Shoreline lake) {
        if (!(dt>0) || !Float.isFinite(dt)) return;
        if (valid && previous.dst2(player.x,player.y,player.z)>16) reset();
        valid=true;
        previous.set(player.x,player.y,player.z);
        advance(dt);
        if (wet<=.15f && winter==null) return;
        // The player already queried overhead cover for the automatic lights.
        if (!covered) pavement(null,player,wet,dt,winter,lake);
        if (traffic!=null) for (TrafficSystem.Car car:traffic.cars)
            if (car.active) pavement(world,car.state,wet,dt,winter,lake);
        if (field!=null) for (int i=0;i<field.actors.size();i++)
            pavement(world,field.actors.get(i).state,wet,dt,winter,lake);
    }

    private void pavement(WorldStream world,VehicleState car,float wet,float dt,AlpineWinter winter,Shoreline lake) {
        float speed2=car.vx*car.vx+car.vz*car.vz;
        float distance2=previous.dst2(car.x,car.y,car.z);
        if (speed2<=9 || distance2>=48*48 || live==CAPACITY) return;
        float speed=(float)Math.sqrt(speed2);
        float proximity=unit((48*48-distance2)/(48*48-24*24));
        boolean checked=false;
        for (int i=0;i<car.grounded.length;i++) {
            if (!car.grounded[i] || car.normalY[i]<.45f) continue;
            float pack=winter==null ? 0 : winter.coverage(car.hitLayer[i],car.hitX[i],car.hitY[i],car.hitZ[i]);
            boolean powder=pack>.1f && car.load[i]>0;
            if (powder) {
                if (lake!=null && lake.nearWater(car.hitY[i]) && lake.height(car.hitX[i],car.hitZ[i])>car.hitY[i]) continue;
            } else if (car.hitLayer[i]!=15 || wet<=.15f) continue;
            float drive=unit((wet-.15f)/.85f)*unit((speed-3)/18f);
            if (powder) {
                float slip=unit(Math.abs(car.forwardSlip[i])+Math.abs(car.sidewaysSlip[i]));
                drive=unit((speed-3)/15f+.62f*slip)*unit(1.28f*pack);
            }
            float rate=dt*drive*(powder ? 133 : 76)*proximity;
            int count=(int)(rate+random.nextFloat());
            if (count==0) continue;
            if (!checked && world!=null && world.sheltered(car.x,car.y+.45f,car.z)) return;
            checked=true;
            float side=Math.signum((car.hitX[i]-car.x)*car.vz-(car.hitZ[i]-car.z)*car.vx);
            for (int k=0;k<count && live<CAPACITY;k++) {
                Drop d=drops[live++];
                float offset=dt*random.nextFloat();
                float lateral=side*(.35f+random.nextFloat()*2.25f)/speed;
                float carry=.07f+random.nextFloat()*.27f;
                boolean mist=random.nextFloat()<.72f;
                d.x=car.hitX[i]-car.vx*offset;
                d.y=car.hitY[i]+.055f;
                d.z=car.hitZ[i]-car.vz*offset;
                d.surface=car.hitY[i];
                d.vx=car.vx*carry+car.vz*lateral;
                d.vz=car.vz*carry-car.vx*lateral;
                d.vy=.85f+drive*(1.2f+2.25f*random.nextFloat());
                d.size=mist ? .095f+random.nextFloat()*.13f : .006f+.008f*random.nextFloat();
                d.opacity=(mist ? .135f : .47f)*(.5f+.5f*drive);
                d.seed=(mist ? 1 : -1)*(.01f+.98f*random.nextFloat());
                d.age=0;
                d.life=.18f+drive*(.15f+.21f*random.nextFloat());
                if (powder) {
                    // A low, widening wake and a few bright ballistic grains.
                    // The sign selects the shape. Magnitudes above two tag snow.
                    d.seed+=mist ? 2 : -2;
                    d.vx+=car.vz*lateral*.88f;
                    d.vz-=car.vx*lateral*.88f;
                    d.vy*=mist ? .78f : 1.3f;
                    d.size*=mist ? 1.65f : 1.33f;
                    d.opacity*=mist ? 2.1f : 1.5f;
                    d.life*=1.35f;
                }
            }
        }
    }

    void step(Shoreline sea,VehicleState s,VehicleConfig car,float dt) {
        impact=0;
        if (!(dt>0) || !Float.isFinite(dt)) return;
        if (model!=car) {
            model=car;
            hull=new Waterline(car);
            outline=new Contact[hull.count()];
            for (int i=0;i<outline.length;i++) outline[i]=new Contact();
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
        boolean beach=false;
        float waveWeight=unit((9f-(float)Math.sqrt(s.vx*s.vx+s.vz*s.vz))/6f);
        for (int i=0;i<wheels.length;i++) {
            Wheel w=wheels[i];
            if (s.grounded[i]) {
                w.sheltered=s.hitLayer[i]!=9;
                if (w.sheltered) {
                    w.armed=false;
                    w.clear();
                    continue;
                }
                beach=true;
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
            float side=Math.signum(car.wheelX[i]);
            contact(w,surface,car.radius[i],side,dt);
            if (s.grounded[i] && waveWeight>0) {
                outward.set(right).scl(side);
                wave(w,surface,2*car.radius[i],waveWeight*.68f,dt);
            } else w.last=Float.NaN;
        }
        // Sample the sills and bumpers even when the wheels are already underwater.
        // At speed the existing wheel fans take over. Never hit an undersea road.
        if (beach && waveWeight>0 && 1-2*(s.qx*s.qx+s.qz*s.qz)>.35f) {
            int count=outline.length;
            for (int i=0;i<count;i++) {
                int a=(i+count-1)%count,b=(i+1)%count;
                pose.transform(point.set(hull.x(i),hull.bottom,hull.z(i))).add(previous);
                float surface=sea.nearWater(point.y) ? sea.height(point.x,point.z) : Float.NEGATIVE_INFINITY;
                pose.transform(outward.set(hull.z(b)-hull.z(a),0,hull.x(a)-hull.x(b)));
                outward.y=0;
                outward.nor();
                wave(outline[i],surface,hull.top-hull.bottom,waveWeight,dt);
            }
        } else for (Contact c:outline) c.clear();
        valid=true;
    }

    // The moving surface supplies the impulse, even with zero wheel speed. Track
    // rise in metres rather than a depth threshold that could fire every frame.
    private void wave(Contact c,float surface,float height,float weight,float dt) {
        float last=c.last;
        c.last=surface;
        if (!valid || !Float.isFinite(surface) || !Float.isFinite(last)) {
            c.rate=c.rise=0;
            c.struck=false;
            return;
        }
        float change=surface-last;
        c.rate+=(Math.max(-3,Math.min(3,change/dt))-c.rate)*unit(dt/.055f);
        c.rise=Math.max(0,c.rise+change);
        if (c.rate<-.075f) {
            c.struck=false;
            c.rise=0;
        }
        float depth=surface-point.y;
        if (depth<=.012f || depth>=height) return;
        float exposure=unit((height-depth)/.23f);
        float x=point.x+.12f*outward.x,z=point.z+.12f*outward.z;
        // Keep the splash impulse but throw most of the visible water along
        // the obstructed face. The sheltered side gets only scattered drops.
        boolean driven=surf!=null && surf.active;
        float face=driven ? surf.deflect(x,z,outward,jet) : 1;
        if (!driven) jet.setZero();
        // A receding wave leaves turbulent foam against the panels without
        // throwing a second burst. Do not build a ring in motionless water.
        float wash=unit(Math.abs(c.rate)*2.5f)*weight*exposure;
        if (wash>.06f) c.foam(x,z,.74f*wash*face);
        if (c.rate<.065f || c.rise<.022f) return;
        float power=weight*exposure*(float)Math.sqrt(unit((c.rate-.045f)/1.05f));
        if (power<.045f) return;
        int count=0;
        if (!c.struck) {
            c.struck=true;
            count=(int)((4+9*power)*face);
            impact=Math.max(impact,.74f*power);
        }
        c.foamCarry+=dt*power*52f*face;
        count+=(int)c.foamCarry;
        c.foamCarry-=(int)c.foamCarry;
        c.foam(x,z,unit(1.6f*power)*face);
        for (int i=0;i<count && live<CAPACITY;i++) {
            Drop d=drops[live++];
            boolean mist=random.nextFloat()<.38f;
            float along=(random.nextFloat()-.5f)*.78f;
            float kick=.25f+power*(.75f+1.65f*random.nextFloat());
            d.x=x-outward.z*along;
            d.z=z+outward.x*along;
            d.surface=surface+jet.y;
            d.y=d.surface+.045f;
            d.vx=kick*outward.x-1.65f*along*outward.z+jet.x;
            d.vz=kick*outward.z+1.65f*along*outward.x+jet.z;
            d.vy=(1.05f+power*(2.3f+random.nextFloat()*3.05f))*(.55f+.45f*face);
            d.size=mist ? (.085f+.105f*random.nextFloat())*(.9f+.67f*power) : .008f+.015f*random.nextFloat();
            d.opacity=mist ? .29f+.125f*power : .76f;
            if (driven) d.opacity*=mist ? .48f*face : .5f+.36f*face;
            d.seed=(mist ? 1 : -1)*(.01f+.98f*random.nextFloat());
            d.age=0;
            d.life=(mist ? .27f : .37f)+power*(.12f+.30f*random.nextFloat());
        }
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
        wheel.foam(point.x,point.z,strength);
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
            boolean plume=d.seed>2;
            float drag=1/(1+dt*(plume ? 3.9f : d.seed>0 ? 2.8f : .78f));
            d.age+=dt;
            d.vx*=drag;
            d.vy=d.vy*drag-(plume ? 3.8f : 9.81f)*dt;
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

    private int collect(Contact[] points,int count) {
        if (points!=null) for (Contact w:points) {
            if (w.strength<=0) continue;
            if (count==strengths.length) {
                w.strength=0;
                continue;
            }
            int offset=4*count;
            sweeps[offset]=w.startX;
            sweeps[offset+1]=w.startZ;
            sweeps[offset+2]=w.endX;
            sweeps[offset+3]=w.endZ;
            strengths[count++]=w.strength;
            w.strength=0;
        }
        return count;
    }

    void stamp(ShaderProgram shader) {
        int count=collect(outline,collect(wheels,0));
        shader.setUniformi("u_wheelCount",count);
        if (count>0) {
            shader.setUniform4fv("u_sweep[0]",sweeps,0,count*4);
            shader.setUniform1fv("u_strength[0]",strengths,0,count);
        }
    }

    private void prepare() {
        program=Headlamps.program("spray");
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

    void draw(Camera camera,Texture noise,WeatherCycle weather,Headlamps lights) {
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
        lights.bind(program);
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
