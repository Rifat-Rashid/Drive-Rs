package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;

/** Current chassis footprint and a short, world-space trail through flexible vegetation.
 * The render clock follows driving time, so pausing also pauses recovery. */
final class FoliageBend {
    private static final int TRAIL=6;
    private static final float SEGMENT=.09f, RECOVERY=.52f;
    private static final class Sweep {
        float x,y,z,dx,dy,dz,age,duration,radius,pressure;
    }

    private final Sweep[] trail=new Sweep[TRAIL];
    private final PuddlePlane ground=new PuddlePlane();
    private final Vector3 center=new Vector3();
    private float elapsed, lastX,lastY,lastZ, lastSpeed;
    private boolean touching,breakTrail;
    private int used,count;
    private float minX,minZ,maxX,maxZ;
    final float[] path=new float[(TRAIL+1)*4], shape=new float[path.length], force=new float[path.length];

    FoliageBend() {
        for (int i=0;i<trail.length;i++) trail[i]=new Sweep();
    }

    void reset() {
        elapsed=0;
        used=0;
        touching=false;
    }

    void advance(float dt) {
        if (dt>0 && Float.isFinite(dt)) elapsed+=dt;
    }

    static float recovery(float age) {
        float t=Math.min(1,age/RECOVERY);
        return 1-t*t*(3-2*t);
    }

    /** Group successive samples into short segments. Never bridge jumps or a reversal. */
    private void sweep(float x,float y,float z,float dt,float radius,float pressure) {
        Sweep s=trail[0];
        // At 120 Hz some consecutive frames share a 100 Hz physics pose.
        // Include the repeated interval, without creating another short sweep.
        if (used==0 || breakTrail || s.duration>=SEGMENT || s.age>dt+.018f
                || s.dx*(x-lastX)+s.dz*(z-lastZ)<=0) {
            s=trail[TRAIL-1];
            System.arraycopy(trail,0,trail,1,TRAIL-1);
            trail[0]=s;
            used=Math.min(used+1,TRAIL);
            s.x=lastX;
            s.y=lastY;
            s.z=lastZ;
            s.duration=dt;
            breakTrail=false;
        } else s.duration+=s.age;
        s.dx=x-s.x;
        s.dy=y-s.y;
        s.dz=z-s.z;
        s.age=0;
        s.radius=radius;
        s.pressure=pressure;
    }

    private void add(float x,float y,float z,float dx,float dy,float dz,float radius,
                     float vx,float vz,float start,float end) {
        int k=count++*4;
        path[k]=x;
        path[k+1]=z;
        path[k+2]=dx;
        path[k+3]=dz;
        shape[k]=y;
        shape[k+1]=dy;
        shape[k+2]=1/radius;
        shape[k+3]=1/Math.max(.000001f,dx*dx+dz*dz);
        force[k]=vx;
        force[k+1]=vz;
        force[k+2]=start;
        force[k+3]=end;
        minX=Math.min(minX,x+Math.min(0,dx)-radius);
        minZ=Math.min(minZ,z+Math.min(0,dz)-radius);
        maxX=Math.max(maxX,x+Math.max(0,dx)+radius);
        maxZ=Math.max(maxZ,z+Math.max(0,dz)+radius);
    }

    int update(VehicleState state,Vector2 halfSize,Vector3 front) {
        float dt=elapsed;
        elapsed=0;
        float x=state.x,z=-state.z, dx=x-lastX,dz=z-lastZ;
        float distance2=dx*dx+dz*dz, speed=Vector2.len(state.vx,state.vz);
        float travel=1+1.5f*dt*Math.max(speed,lastSpeed);
        if (dt>=RECOVERY || distance2>travel*travel) reset();
        for (int i=0;i<used;i++) trail[i].age+=dt;
        while (used>0 && trail[used-1].age>=RECOVERY) used--;

        minX=minZ=Float.POSITIVE_INFINITY;
        maxX=maxZ=Float.NEGATIVE_INFINITY;
        count=0;
        boolean contact=ground.fit(state);
        if (contact) {
            // Estimate ground under the center and bumper line from the wheel hits.
            Vector3 n=ground.normal;
            float y=state.y-ground.height(center.set(x,state.y,z))/n.y;
            float extent=Math.max(0,halfSize.y-halfSize.x);
            float fx=extent*front.x, fz=extent*front.z, fy=-(n.x*fx+n.z*fz)/n.y;
            float flow=speed/(speed+5);
            float radius=halfSize.x+.12f+.16f*flow;
            float pressure=.46f+.54f*flow;
            float scale=1/Math.max(speed,.6f);
            add(x-fx,y-fy,z-fz,2*fx,2*fy,2*fz,radius,state.vx*scale,-state.vz*scale,pressure,pressure);
            if (!touching || Math.abs(y-lastY)>=1+dt*speed) breakTrail=true;
            else if (dt>0 && distance2>.000001f) {
                // Sideways slip sweeps more of the car's length across the verge.
                float side=Math.abs(dx*fz-dz*fx)/(float)Math.sqrt(distance2);
                sweep(x,y,z,dt,radius+side,pressure);
            }
            lastY=y;
        }
        touching=contact;
        lastX=x;
        lastZ=z;
        lastSpeed=speed;
        for (int i=0;i<used;i++) {
            Sweep s=trail[i];
            float inv=1/Vector2.len(s.dx,s.dz);
            add(s.x,s.y,s.z,s.dx,s.dy,s.dz,s.radius,s.dx*inv,s.dz*inv,
                    s.pressure*recovery(s.age+s.duration),s.pressure*recovery(s.age));
        }
        return count;
    }

    void bind(ShaderProgram shader,VehicleState state,Vector2 halfSize,Vector3 front) {
        int n=update(state,halfSize,front);
        shader.setUniformi("u_bendCount",n);
        if (n==0) return;
        shader.setUniformf("u_bendBounds",minX,minZ,maxX,maxZ);
        shader.setUniform4fv("u_bendPath[0]",path,0,n*4);
        shader.setUniform4fv("u_bendShape[0]",shape,0,n*4);
        shader.setUniform4fv("u_bendForce[0]",force,0,n*4);
    }
}
