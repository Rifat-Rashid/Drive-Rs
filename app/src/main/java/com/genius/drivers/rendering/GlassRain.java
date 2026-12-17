package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import java.util.Random;

/** Water on an inclined pane, in millimetres from the lower center of the glass.
 * X points toward the passenger, Y toward the roof. The wipers use the same plane. */
final class GlassRain {
    static final int LIMIT=1280;
    static final float EDGE=525, TOP=696;
    private static final float STEP=1f/120, PARK=.058f, TURN=1.88f;
    static final class Bead {
        float x,y,vx,vy,radius,age,life,ice;
    }
    static final class Blade {
        final float x,y,inner,outer;

        Blade(float x,float y,float inner,float outer) {
            this.x=x;
            this.y=y;
            this.inner=inner;
            this.outer=outer;
        }

        // Test the whole swept sector between poses, even if a bead is
        // narrow enough to pass entirely between two blade positions.
        boolean crosses(float px,float py,float oldX,float oldY,float dirX,float dirY) {
            float dx=px-x,dy=py-y;
            float d2=dx*dx+dy*dy;
            if (d2<inner*inner || d2>outer*outer || dx*dirX+dy*dirY<=0) return false;
            float before=oldX*dy-oldY*dx, after=dirX*dy-dirY*dx;
            return Math.abs(after)<6 || before*after<=0;
        }
    }

    final Blade driver=new Blade(-324,-47,90,580), passenger=new Blade(39,-73,79,475);
    final Bead[] beads=new Bead[LIMIT];
    private final Random random=new Random(419);
    private final Vector3 velocity=new Vector3(), gravity=new Vector3();
    private final Quaternion inverse=new Quaternion();
    private int tick,half,wait;
    private float emit,oldX,oldY,dirX,dirY;
    private double pending;
    int count;
    float angle,wake;
    boolean wiping;

    GlassRain() {
        for (int i=0;i<LIMIT;i++) beads[i]=new Bead();
        clear();
    }

    void clear() {
        pending=emit=count=tick=0;
        wait=52;
        wiping=false;
        angle=wake=PARK;
        dirX=(float)Math.cos(PARK);
        dirY=(float)Math.sin(PARK);
    }

    private float angleAt(int step) {
        return PARK+(TURN-PARK)*.5f*(1-(float)Math.cos(Math.PI*step/half));
    }

    private void sweep(float rain) {
        if (tick==0) {
            if (rain<.05f || wait-->0) {
                wiping=false;
                return;
            }
            half=Math.round(48+22*(1-rain));
        }
        wiping=true;
        oldX=dirX;
        oldY=dirY;
        angle=angleAt(++tick);
        dirX=(float)Math.cos(angle);
        dirY=(float)Math.sin(angle);
        wake=angleAt(Math.max(tick-9,tick>half?half:0));
        if (tick==2*half) {
            tick=0;
            wait=Math.round(6+325*(1-rain)*(1-rain));
        }
    }

    private void spawn(boolean frozen) {
        Bead b=beads[count++];
        b.x=EDGE*(2*random.nextFloat()-1);
        b.y=TOP*random.nextFloat();
        float size=random.nextFloat();
        b.radius=1.18f+4.3f*size*size*size*size;
        b.vx=b.vy=b.age=0;
        b.life=2.1f+3.7f*random.nextFloat();
        // Sparse, damp snow sticks to the warm screen, then melts into the
        // ordinary bead simulation. Reusing a bead must always clear its ice.
        b.ice=frozen ? .78f+.32f*size : 0;
        if (frozen) {
            b.radius=1.72f+2.68f*size*size;
            b.life*=.69f;
        }
    }

    void advance(float dt,float rain,VehicleState state,float side) {
        advance(dt,rain,0,state,side);
    }

    void advance(float dt,float rain,float snow,VehicleState state,float side) {
        if (rain<=0 && snow<=0) { clear(); return; }
        if (dt<=0 || !Float.isFinite(dt)) return;
        // Resolve speed, sideslip and gravity in the moving car, then project
        // down onto the glass. Forward airflow climbs the screen at speed.
        Coordinates.rotation(inverse,state.qx,state.qy,state.qz,state.qw).conjugate();
        velocity.set(state.vx,state.vy,-state.vz).mul(inverse);
        gravity.set(0,-1,0).mul(inverse);
        float forward=Math.min(42,Math.max(-12,-velocity.z));
        float air=forward*Math.abs(forward)/400;
        float fx=side*(120*gravity.x-10*Math.max(-24,Math.min(24,velocity.x)));
        float fy=136*(.83f*gravity.y+.56f*gravity.z)+119*air;
        float snowRate=snow*(71+3.8f*Math.max(0,forward));
        float rate=rain*(510+9*Math.max(0,forward))+snowRate;
        float wipe=Math.min(1,rain+.61f*snow);
        pending+=Math.min(.1f,dt);
        while (pending>=STEP) {
            pending-=STEP;
            sweep(wipe);
            emit+=STEP*rate;
            while (emit>=1) {
                emit--;
                if (count<LIMIT) spawn(snowRate>0 && (rain<=0 || random.nextFloat()*rate<snowRate));
            }
            for (int i=count-1;i>=0;i--) {
                Bead b=beads[i];
                b.age+=STEP;
                // Surface tension pins tiny beads. Large drops release first,
                // and airflow spreads streams as they approach the pillars.
                float slide=Math.min(1,Math.max(0,(b.radius-2.25f+.38f*air+.10f*b.age)*.41f));
                if (b.ice>0) {
                    b.ice=Math.max(0,b.ice-.93f*STEP);
                    slide*=Math.max(0,1-2*b.ice);
                }
                b.vx+=STEP*9*(slide*(fx+.09f*b.x*air)-b.vx);
                b.vy+=STEP*9*(slide*fy-b.vy);
                b.x+=b.vx*STEP;
                b.y+=b.vy*STEP;
                if (b.age>=b.life || Math.abs(b.x)>EDGE || b.y<0 || b.y>TOP
                        || wiping && (driver.crosses(b.x,b.y,oldX,oldY,dirX,dirY)
                        || passenger.crosses(b.x,b.y,oldX,oldY,dirX,dirY))) {
                    beads[i]=beads[--count];
                    beads[count]=b;
                }
            }
        }
    }
}
