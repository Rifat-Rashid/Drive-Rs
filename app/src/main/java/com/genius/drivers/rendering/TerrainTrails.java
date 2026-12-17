package com.genius.drivers.rendering;

import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.surfaces.SurfaceSystem;
import java.nio.IntBuffer;
import java.util.Arrays;

/** World-locked 32 m rolling field, in simulation XZ. Each 4 m page is
 * invalidated before its texture coordinates can alias another location. */
final class TerrainTrails {
    static final int PPM=24, METRES=4, PAGE=METRES*PPM, GRID=8, SPAN=GRID*METRES, SIZE=SPAN*PPM;
    static final int LIFE=16, PERIOD=64;
    static final float MIN_WET=.08f;
    static final class Page {
        int x,z,x0=SIZE,z0=SIZE,x1,z1;
        boolean live;
        // Keep a second rectangle across uploads. Clearing a tyre-width
        // strip should never require an entire four-metre page transfer.
        int left=SIZE,top=SIZE,right,bottom;
        double checkAfter;
        void dirty(int u,int v) {
            x0=Math.min(x0,u); z0=Math.min(z0,v);
            x1=Math.max(x1,u+1); z1=Math.max(z1,v+1);
        }
        void includePending() {
            left=Math.min(left,x0); top=Math.min(top,z0);
            right=Math.max(right,x1); bottom=Math.max(bottom,z1);
        }
        void clean() {
            if (live) includePending();
            x0=z0=SIZE; x1=z1=0;
        }
        void retire() {
            live=false;
            left=top=SIZE; right=bottom=0;
        }
    }

    final Page[] pages=new Page[GRID*GRID];
    final IntBuffer pixels;
    private final float[] x=new float[20],z=new float[20],phase=new float[20];
    private final int[] layer=new int[20];
    private int sweep;
    private double seconds,last=-PERIOD;
    private int anchorX,anchorZ;
    float centerX,centerZ;

    TerrainTrails(IntBuffer pixels) {
        this.pixels=pixels;
        for (int i=0;i<pages.length;i++) pages[i]=new Page();
    }

    void reset() {
        Arrays.fill(layer,0);
        for (Page page:pages) if (page.live) clear(page);
        last=-PERIOD;
    }

    private static int offset(int page) { return (page&(GRID-1))*PAGE; }

    private void clear(Page p) {
        p.includePending();
        for (int j=p.top;j<p.bottom;j++) for (int i=p.left;i<p.right;i++) pixels.put(j*SIZE+i,0);
        p.dirty(p.left,p.top);
        p.dirty(p.right-1,p.bottom-1);
        p.retire();
    }

    boolean visible() { return seconds-last<LIFE; }
    float clock() { return (float)(seconds%PERIOD); }

    void advance(float dt,float px,float pz) {
        if (!(dt>0 && Float.isFinite(dt))) return;
        seconds+=dt;
        // The fade moves continuously with the player. Round the storage
        // anchor to keep at least 14 m of valid stamps on all four sides.
        centerX=px;
        centerZ=pz;
        int cx=Math.round(px/METRES)*METRES,cz=Math.round(pz/METRES)*METRES;
        if (cx!=anchorX || cz!=anchorZ) {
            anchorX=cx;
            anchorZ=cz;
            for (Page p:pages) if (p.live && (p.x*METRES<cx-SPAN/2 || p.x*METRES>=cx+SPAN/2 ||
                    p.z*METRES<cz-SPAN/2 || p.z*METRES>=cz+SPAN/2)) clear(p);
        }
        // The shader fades by age. Retire old stamps well before the six-bit
        // seconds clock wraps, scanning just one page per physics tick.
        Page p=pages[sweep++&(pages.length-1)];
        if (!p.live || seconds<p.checkAfter) return;
        p.includePending();
        int tick=(int)(clock()*4),oldest=-1;
        for (int j=p.top;j<p.bottom;j++) for (int i=p.left;i<p.right;i++) {
            int at=j*SIZE+i,value=pixels.get(at);
            if (value==0) continue;
            int age=(tick-value)&255;
            if (age>4*(LIFE+1)) {
                pixels.put(at,0);
                p.dirty(i,j);
            } else oldest=Math.max(oldest,age);
        }
        if (oldest<0) p.retire();
        else p.checkAfter=seconds+LIFE+1-.25*oldest;
    }

    void contact(VehicleState s,int i,float width,float nominalLoad,float wet,SurfaceSystem.Coast coast) {
        float px=s.hitX[i],pz=s.hitZ[i],py=s.hitY[i];
        int surface=s.hitLayer[i];
        boolean soil=surface==9;
        // Mesh hits appear on wet dirt or packed Alpine snow.
        if (!s.grounded[i] || (!soil && surface!=15) || !(s.load[i]>0) || s.normalY[i]<.53f
                || Math.abs(px-anchorX)>SPAN/2-1 || Math.abs(pz-anchorZ)>SPAN/2-1) {
            layer[i]=0;
            return;
        }
        float sand=soil && coast!=null ? coast.sandWeight(px,pz) : 0;
        if ((!SurfaceSystem.Coast.isSand(sand) && wet<MIN_WET) ||
                (soil && coast!=null && coast.nearWater(py) && coast.height(px,pz)>py)) {
            layer[i]=0;
            return;
        }
        float dx=px-x[i],dz=pz-z[i],distance=(float)Math.sqrt(dx*dx+dz*dz);
        if (surface==layer[i] && distance<.035f) return;
        if (surface==layer[i] && distance<3.5f) {
            float slip=Math.min(1,Math.abs(s.sidewaysSlip[i])+Math.abs(s.forwardSlip[i]));
            float force=Math.min(1,s.load[i]/nominalLoad);
            float soft=Math.max(Math.min(1,sand*1.6f),wet);
            float depth=(.42f+.36f*force+.22f*slip)*Math.min(1,soft*1.9f);
            stamp(x[i],z[i],px,pz,distance,width,depth,phase[i],soil);
            phase[i]=(phase[i]+distance)%.16f;
            last=seconds;
        } else phase[i]=0;
        x[i]=px; z[i]=pz; layer[i]=surface;
    }

    private void stamp(float ax,float az,float bx,float bz,float length,float width,float depth,float start,boolean soil) {
        float fx=(bx-ax)/length,fz=(bz-az)/length;
        float radius=Math.max(.105f,Math.min(.205f,width*.47f));
        float reach=radius+1f/PPM;
        int x0=(int)Math.floor((Math.min(ax,bx)-reach)*PPM),x1=(int)Math.ceil((Math.max(ax,bx)+reach)*PPM);
        int z0=(int)Math.floor((Math.min(az,bz)-reach)*PPM),z1=(int)Math.ceil((Math.max(az,bz)+reach)*PPM);
        int birth=(int)(clock()*4)&255;
        for (int j=z0;j<z1;j++) for (int i=x0;i<x1;i++) {
            float dx=(i+.5f)/PPM-ax,dz=(j+.5f)/PPM-az;
            float t=dx*fx+dz*fz;
            if (t<-.012f || t>length+.012f) continue;
            float side=(dx*fz-dz*fx)/radius,a=Math.abs(side);
            if (a*radius>=reach) continue;
            // A one-texel apron extends the surface tag and birth time. The
            // filtered pressure tap resolves the actual edge within this apron.
            float coverage=Math.max(0,Math.min(1,.5f+(1-a)*radius*PPM));
            // Two longitudinal grooves and staggered shoulder blocks.
            float block=(start+Math.max(0,t)+.076f*a+(side<0 ? .05f : 0))%.16f;
            float pressure=coverage*depth*(a>.23f && a<.43f ? .56f : block<.047f ? .72f : 1);
            float lip=coverage*side*(a>.62f ? -1 : .14f);
            int r=(int)(128+121*lip*fz),g=(int)(128-121*lip*fx);
            int b=Math.max(1,(int)(pressure*127))+(soil ? 0 : 128);
            int tx=Math.floorDiv(i,PAGE),tz=Math.floorDiv(j,PAGE);
            Page p=pages[(tz&(GRID-1))*GRID+(tx&(GRID-1))];
            if (!p.live) {
                // The low byte holds a quarter-second birth tick. Nothing
                // here can expire before this page's first stamp ages out.
                p.checkAfter=seconds+LIFE+1;
                p.x=tx; p.z=tz; p.live=true;
            }
            int u=offset(tx)+i-tx*PAGE,v=offset(tz)+j-tz*PAGE;
            pixels.put(v*SIZE+u,(r<<24)|(g<<16)|(b<<8)|birth);
            p.dirty(u,v);
        }
    }
}
