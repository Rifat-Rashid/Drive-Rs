package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.physics.Waterline;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Local scattered wave in simulation XZ. The ocean supplies the incident wave.
 * Only the disturbance evolves here, so undisturbed water follows Shoreline
 * exactly. This is a visual shallow-water approximation, never tire feedback.
 */
final class SurfField {
    static final int SIZE=65;
    static final float CELL=.1875f, RANGE=.40f;
    private static final int MID=SIZE/2, AREA=SIZE*SIZE;
    private final float[] depth=new float[AREA], obstacle=new float[AREA], sponge=new float[AREA];
    // Elevation at cell centres, perturbation fluxes on their east and north faces.
    final float[] elevation=new float[AREA], east=new float[AREA], north=new float[AREA];
    private final float[] currentX=new float[AREA],currentZ=new float[AREA];
    private float[] foam=new float[AREA], next=new float[AREA];
    private final float[] row=new float[SIZE];
    private final Quaternion pose=new Quaternion();
    private final Vector3 up=new Vector3(), point=new Vector3(), last=new Vector3();
    private VehicleConfig model;
    private Waterline hull;
    private float[] outlineX,outlineZ;
    private float bedX,bedZ,bedY,previous,flowX,flowZ,release;
    private float relativeX,relativeZ;
    private boolean valid;
    boolean active;
    float x,z;

    SurfField() {
        for (int j=0;j<SIZE;j++) for (int i=0;i<SIZE;i++) {
            int edge=Math.min(Math.min(i,SIZE-1-i),Math.min(j,SIZE-1-j));
            float t=unit(1-edge/7f);
            sponge[j*SIZE+i]=1-t*t;
        }
    }

    private static float unit(float v) { return Math.min(1,Math.max(0,v)); }

    private void clear() {
        if (!active) return;
        Arrays.fill(elevation,0);
        Arrays.fill(east,0);
        Arrays.fill(north,0);
        Arrays.fill(foam,0);
        release=0;
        active=false;
    }

    void reset() {
        clear();
        flowX=flowZ=0;
        valid=false;
    }

    // Slide in whole cells. A disturbance left by a moving tire stays in the
    // sea's frame, even when the car reverses or turns on top of it.
    private static void shift(float[] a,int dx,int dz) {
        int from=Math.max(0,dx+dz*SIZE), to=Math.max(0,-dx-dz*SIZE);
        System.arraycopy(a,from,a,to,AREA-from-to);
        if (dz>0) Arrays.fill(a,AREA-dz*SIZE,AREA,0);
        if (dz<0) Arrays.fill(a,0,-dz*SIZE,0);
        int lo=dx>0 ? SIZE-dx : 0, hi=dx>0 ? SIZE : -dx;
        if (dx!=0) for (int j=0;j<AREA;j+=SIZE) Arrays.fill(a,j+lo,j+hi,0);
    }

    private static float level(Shoreline sea,float px,float pz) {
        float top=sea.height(px,pz);
        return Float.isFinite(top) ? top : sea.level;
    }

    private void incident(Shoreline sea,VehicleState car,float dt) {
        // On a moving depth contour, dH/dt + U.grad(H-bed) = 0. Estimate its
        // normal speed at a stationary world probe, never from vehicle travel.
        float wx=valid ? last.x : car.x, wz=valid ? last.z : car.z;
        // On a sloping beach bias the contour toward the bed normal. This
        // keeps short offshore ripples from reversing the whole shore rush.
        float slopeWeight=.5f/(1+100*(bedX*bedX+bedZ*bedZ));
        float sx=bedX-(level(sea,wx+1,wz)-level(sea,wx-1,wz))*slopeWeight;
        float sz=bedZ-(level(sea,wx,wz+1)-level(sea,wx,wz-1))*slopeWeight;
        float rate=valid ? (level(sea,wx,wz)-previous)/dt : 0;
        float scale=rate/(.008f+sx*sx+sz*sz);
        float u=sx*scale,v=sz*scale;
        float cap=1/(float)Math.sqrt(1+(u*u+v*v)/12.25f);
        float blend=dt/(dt+.085f);
        flowX+=blend*(u*cap-flowX);
        flowZ+=blend*(v*cap-flowZ);
        previous=level(sea,car.x,car.z);
        last.set(car.x,car.y,car.z);
        valid=true;
    }

    /** Sample the displaced triangles every eight cells. Fit the beach plane
     * to real ground contacts, independent of the coarser distant depth map. */
    private void depths(Shoreline sea,VehicleState s) {
        for (int j=0;j<SIZE;j+=8) {
            float pz=z+(j-MID)*CELL;
            for (int i=0;i<SIZE;i+=8) {
                float px=x+(i-MID)*CELL;
                row[i]=level(sea,px,pz)-bedY-(px-s.x)*bedX-(pz-s.z)*bedZ;
                if (i>0) for (int k=1;k<8;k++)
                    row[i-8+k]=row[i-8]+(row[i]-row[i-8])*(k*.125f);
            }
            int end=j*SIZE;
            System.arraycopy(row,0,depth,end,SIZE);
            if (j>0) for (int k=1;k<8;k++) for (int i=0;i<SIZE;i++) {
                int a=end-8*SIZE+i;
                depth[a+k*SIZE]=depth[a]+(row[i]-depth[a])*(k*.125f);
            }
        }
    }

    private void body(VehicleState s) {
        int n=outlineX.length;
        if (n==0) return;
        float bottom=s.y+hull.bottom/up.y;
        float top=s.y+hull.top/up.y;
        float minX=SIZE,maxX=0,minZ=SIZE,maxZ=0;
        for (int i=0;i<n;i++) {
            float u=outlineX[i],v=outlineZ[i];
            minX=Math.min(minX,u); maxX=Math.max(maxX,u);
            minZ=Math.min(minZ,v); maxZ=Math.max(maxZ,v);
        }
        int x0=Math.max(1,(int)minX),x1=Math.min(SIZE-2,(int)maxX+1);
        int z0=Math.max(1,(int)minZ),z1=Math.min(SIZE-2,(int)maxZ+1);
        // Convex lower outline. Integrate a one-cell soft edge to keep the
        // reflected flux continuous as the sill crosses a cell boundary.
        for (int j=z0;j<=z1;j++) for (int i=x0;i<=x1;i++) {
            int a=j*SIZE+i;
            float px=x-s.x+(i-MID)*CELL, pz=z-s.z+(j-MID)*CELL;
            float water=depth[a]+bedY+px*bedX+pz*bedZ+(px*up.x+pz*up.z)/up.y;
            obstacle[a]=unit((water-bottom)/.16f)*unit((top-water)/.22f);
        }
        for (int k=0;k<n;k++) {
            int b=(k+1)%n;
            float dx=outlineX[b]-outlineX[k],dz=outlineZ[b]-outlineZ[k];
            float inv=1/(float)Math.sqrt(dx*dx+dz*dz+.0001f);
            dx*=inv; dz*=inv;
            for (int j=z0;j<=z1;j++) for (int i=x0;i<=x1;i++) {
                int a=j*SIZE+i;
                float side=(j-outlineZ[k])*dx-(i-outlineX[k])*dz;
                obstacle[a]=Math.min(obstacle[a],unit(.5f+side));
            }
        }
    }

    private void tires(Shoreline sea,VehicleState s) {
        for (int k=0;k<model.count;k++) {
            if (!s.grounded[k] || s.hitLayer[k]!=9) continue;
            float r=model.radius[k], d=sea.height(s.hitX[k],s.hitZ[k])-s.hitY[k];
            if (!(d>0 && d<2*r)) continue;
            float wet=unit(d/.07f)*unit((2*r-d)/.12f);
            float u=MID+(s.hitX[k]-x)/CELL,v=MID+(s.hitZ[k]-z)/CELL;
            float radius=(.12f+.31f*r)/CELL;
            for (int j=Math.max(1,(int)v-2);j<=Math.min(SIZE-2,(int)v+3);j++)
                for (int i=Math.max(1,(int)u-2);i<=Math.min(SIZE-2,(int)u+3);i++) {
                    float side=radius+.5f-(float)Math.sqrt((u-i)*(u-i)+(v-j)*(v-j));
                    int a=j*SIZE+i;
                    obstacle[a]=Math.max(obstacle[a],wet*unit(side));
                }
        }
    }

    void step(Shoreline sea,VehicleState s,VehicleConfig car,float dt) {
        if (!(dt>0 && Float.isFinite(dt))) return;
        if (model!=car) {
            reset();
            model=car;
            hull=new Waterline(car);
            outlineX=new float[hull.count()];
            outlineZ=new float[hull.count()];
        }
        pose.set(s.qx,s.qy,s.qz,s.qw).transform(up.set(Vector3.Y));
        if (dt>.1f || up.y<.55f || !sea.nearby(s.x,s.z,0)) { reset(); return; }
        if (valid && last.dst2(s.x,s.y,s.z)>16) reset();
        int hits=0;
        boolean wet=false;
        bedX=bedZ=bedY=0;
        for (int i=0;i<car.count;i++) {
            if (!s.grounded[i] || s.hitLayer[i]!=9) continue;
            float inv=1/Math.max(.45f,s.normalY[i]);
            bedX-=s.normalX[i]*inv;
            bedZ-=s.normalZ[i]*inv;
            bedY+=s.hitY[i]+((s.hitX[i]-s.x)*s.normalX[i]+(s.hitZ[i]-s.z)*s.normalZ[i])*inv;
            hits++;
            float d=sea.height(s.hitX[i],s.hitZ[i])-s.hitY[i];
            if (d>0 && d<2*car.radius[i]) wet=true;
        }
        if (hits==0) { reset(); return; } // No undersea roads, tunnels or airborne wakes.
        bedX/=hits; bedZ/=hits; bedY/=hits;
        incident(sea,s,dt);
        float nx=CELL*Math.round(s.x/CELL), nz=CELL*Math.round(s.z/CELL);
        for (int i=0;i<outlineX.length;i++) {
            pose.transform(point.set(hull.x(i),hull.bottom,hull.z(i))).add(s.x,s.y,s.z);
            outlineX[i]=MID+(point.x-nx)/CELL;
            outlineZ[i]=MID+(point.z-nz)/CELL;
            float d=sea.height(point.x,point.z)-point.y;
            if (d>0 && d<(hull.top-hull.bottom)/up.y) wet=true;
        }
        // A crest can overtop the entire outline for a fraction of a second.
        // Remove the forcing then let the low side refill without a hard cut.
        if (wet) release=.8f;
        else if (!active || (release-=dt)<=0) { clear(); return; }
        if (active && (x!=nx || z!=nz)) {
            int dx=Math.round((nx-x)/CELL), dz=Math.round((nz-z)/CELL);
            shift(elevation,dx,dz); shift(east,dx,dz); shift(north,dx,dz); shift(foam,dx,dz);
        }
        x=nx; z=nz;
        active=true;
        depths(sea,s);
        Arrays.fill(obstacle,0);
        if (wet) {
            body(s);
            tires(sea,s);
        }
        // Limit displaced flux for a fast car. Unresolved energy goes to the
        // existing spray system. At .025 s the 2-D gravity CFL is below .55.
        float u=s.vx-flowX, v=s.vz-flowZ;
        float limit=1/(float)Math.sqrt(1+(u*u+v*v)/6.25f);
        relativeX=u*limit;
        relativeZ=v*limit;
        int steps=(int)Math.ceil(dt/.025f);
        float fade=wet ? 1 : 1/(1+dt*6/steps);
        for (int i=0;i<steps;i++) propagate(relativeX,relativeZ,dt/steps,fade);
    }

    private float flux(int i,int j,float old,float incident,float dt) {
        float wall=Math.max(obstacle[i],obstacle[j]);
        float h=Math.min(.70f,Math.max(0,(depth[i]+depth[j])*.5f));
        // Linear shallow-water momentum. A closed face cancels the incident
        // normal transport relative to the body, leaving tangential flow free.
        float open=old*(1-1.35f*dt)-h*(9.81f*dt/CELL)*(elevation[j]-elevation[i]);
        return sponge[i]*((1-wall)*open+wall*wall*h*incident);
    }

    private void propagate(float u,float v,float dt,float fade) {
        for (int i=SIZE+1;i<AREA-SIZE-1;i++) {
            east[i]=fade*flux(i,i+1,east[i],u,dt);
            north[i]=fade*flux(i,i+SIZE,north[i],v,dt);
        }
        float speed=(float)Math.sqrt(.10f+u*u+v*v);
        float crossX=v/speed,crossZ=-u/speed;
        for (int j=1;j<SIZE-1;j++) for (int k=1;k<SIZE-1;k++) {
            int i=j*SIZE+k;
            float balance=east[i-1]-east[i]+north[i-SIZE]-north[i];
            float keep=fade*sponge[i]*unit((depth[i]+.085f)/.10f);
            float h=(elevation[i]+balance*(dt/CELL))*keep*(1-dt*(.75f+5*obstacle[i]));
            elevation[i]=Math.max(-Math.min(.36f,Math.max(0,depth[i]+.03f)),Math.min(.34f,h));
            // Carry the breaking lip down both sides, back-tracing through
            // the total velocity (incident wave plus its scattered component).
            float inv=.5f/Math.max(.10f,depth[i]);
            // Part of the stagnation head spills sideways as a faster sheet
            // on top of the depth-averaged flow. Split at the streamline
            // passing through the car and limit by sqrt(2 g h).
            float side=(x-last.x+(k-MID)*CELL)*crossX+(z-last.z+(j-MID)*CELL)*crossZ;
            float spill=h>0 ? (float)Math.sqrt(19.62f*elevation[i])*side/(.32f+Math.abs(side)) : 0;
            currentX[i]=flowX+(east[i-1]+east[i])*inv+crossX*spill;
            currentZ[i]=flowZ+(north[i-SIZE]+north[i])*inv+crossZ*spill;
            float dx=currentX[i]*dt/CELL, dz=currentZ[i]*dt/CELL;
            int a=dx>0 ? -1 : 1,b=dz>0 ? -SIZE : SIZE;
            dx=unit(Math.abs(dx)); dz=unit(Math.abs(dz));
            float near=foam[i]+dx*(foam[i+a]-foam[i]);
            float far=foam[i+b]+dx*(foam[i+b+a]-foam[i+b]);
            float breaking=unit((elevation[i]-.012f)*6+.52f*Math.max(0,balance));
            next[i]=keep*Math.max(breaking,near+(far-near)*dz-dt*.48f);
        }
        float[] tmp=foam; foam=next; next=tmp;
    }

    /** Sample one newly breaking sheet, just outside the body. Horizontal
     * current is returned in XZ; Y carries the local free-surface offset. */
    float deflect(float px,float pz,Vector3 outward,Vector3 jet) {
        int i=MID+Math.round((px+.11f*outward.x-x)/CELL);
        int j=MID+Math.round((pz+.11f*outward.z-z)/CELL);
        if (i<=0 || i>=SIZE-1 || j<=0 || j>=SIZE-1) { jet.setZero(); return 1; }
        int a=j*SIZE+i;
        float along=currentZ[a]*outward.x-currentX[a]*outward.z;
        along=Math.max(-3.4f,Math.min(3.4f,along));
        jet.set(-outward.z*along,elevation[a],outward.x*along);
        float hit=relativeX*outward.x+relativeZ*outward.z;
        return .10f+.90f*unit(.3f+.44f*hit+2.1f*elevation[a]);
    }

    /** R elevation in metres, GB local current, A breaking and advected foam. */
    void pack(ByteBuffer pixels) {
        pixels.clear();
        for (int i=0;i<AREA;i++) {
            pixels.put((byte)Math.round(128+127*elevation[i]/RANGE));
            pixels.put((byte)Math.round(255*unit(.5f+currentX[i]*.125f)));
            pixels.put((byte)Math.round(255*unit(.5f+currentZ[i]*.125f)));
            pixels.put((byte)Math.round(255*foam[i]));
        }
        pixels.flip();
    }
}
