package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Cosmetic vegetation only. The world supplies immutable terrain and mask data.
 * One worker samples each patch on entry. Only draw() touches GL resources. */
final class MeadowGrass implements Disposable {
    static final int SIDE=20, RADIUS=5, SPAN=RADIUS*2+1, SLOTS=SPAN*SPAN;
    static final int ROOTS=24*24;
    private static final int STRIDE=GrassMesh.WORDS;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(SLOTS),job->new Thread(job,"Meadow patches"));
    private final Patch[] slots=new Patch[SLOTS], ready=new Patch[SLOTS];
    private final GrassMesh blades=new GrassMesh(GrassShapes.blades(),3072);
    private final GrassMesh cards=new GrassMesh(GrassShapes.cards(),12288);
    private final Pixmap white=new Pixmap(1,1,Pixmap.Format.RGBA8888);
    private final Texture neutral,tufts;
    private final Vector3 eye=new Vector3(),forward=new Vector3(),up=new Vector3();
    private final GrassVisibility visibility=new GrassVisibility();
    private int quality=-1, prepared;
    private float projection;
    int visible, pending;

    static int slot(int x,int z) {
        return Math.floorMod(x,SPAN)+Math.floorMod(z,SPAN)*SPAN;
    }

    static float radius(int level) {
        return level==LandscapeSettings.HIGH?68:level==LandscapeSettings.MEDIUM?44:24;
    }

    static int limit(int level) {
        return level==LandscapeSettings.HIGH?256:level==LandscapeSettings.MEDIUM?164:88;
    }

    static float fade(float distance2,float end) {
        if (distance2>=end*end) return 0;
        float t=Math.min(1,(1-distance2/(end*end))*2.5f);
        return t*t*(3-2*t);
    }

    // At 1080p, a 25 cm plant is about four pixels tall at 60 m. The same
    // clump thins earlier at wider fields of view or on a smaller surface.
    static float cardEnd(int level,int rank,float projected) {
        if (rank>=limit(level)) return 0;
        float persistence=1-rank*(1f/256);
        return Math.min(radius(level),projected*.30f)*(.34f+.66f*persistence*persistence);
    }

    static float bladeEnd(int level,float projected) {
        if (level==LandscapeSettings.LOW) return 0;
        return level==LandscapeSettings.MEDIUM?Math.min(10,projected/22):Math.min(16,projected/15);
    }

    static final class Patch implements Runnable, MeadowField.Sink {
        int x=Integer.MIN_VALUE,z,words;
        float low,high;
        float[] roots;
        private MeadowField source;
        private RuntimeException failure;
        volatile boolean busy;

        void prepare(int x,int z,MeadowField field) {
            this.x=x;
            this.z=z;
            source=field;
            words=0;
            low=Float.POSITIVE_INFINITY;
            high=Float.NEGATIVE_INFINITY;
            busy=true;
        }

        @Override public void run() {
            try {
                source.visit(x,z,this);
            } catch (RuntimeException e) {
                failure=e;
            } finally {
                // Never retain a terrain chunk after the immutable patch data has been read.
                source=null;
                busy=false;
            }
        }

        @Override public void root(float px,float y,float pz,float nx,float nz,float density,
                                   float dry,float lightGrass,float height,int seed) {
            if (roots==null) roots=new float[STRIDE*ROOTS];
            float ny=(float)Math.sqrt(Math.max(.01f,1-nx*nx-nz*nz));
            int rank=MeadowField.mix(seed^0x6f8073ad)>>>24;
            int style=MeadowField.mix(seed^0x56e45131);
            float angle=(style&65535)*(MathUtils.PI2/65536);
            int color=GroundCover.tint(dry,lightGrass);
            int r=color>>16, g=(color>>8)&255, b=color&255;
            float scale=.96f+.145f*(style>>>24)/255;
            float width=.73f+.30f*MathUtils.clamp((density-.15f)*1.8f,0,1);
            width*=.86f+.23f*((style>>>16)&255)/255;
            int k=words;
            roots[k++]=px;
            roots[k++]=y-.02f;
            roots[k++]=-pz;
            roots[k++]=height*(.73f+.46f*(MeadowField.mix(seed^0xa5f04081)>>>24)/255);
            // The Z reflection reverses the Z gradient. Anchor both sides of
            // a wide clump along the supporting triangle rather than a level plane.
            roots[k++]=-nx/ny;
            roots[k++]=nz/ny;
            roots[k++]=MathUtils.cos(angle)*width;
            roots[k++]=MathUtils.sin(angle)*width;
            // An even high byte avoids non-finite floats in packed libGDX colors.
            roots[k++]=Float.intBitsToFloat((int)(r*scale)|((int)(g*scale)<<8)|
                    ((int)(b*scale)<<16)|((rank&254)<<24));
            words=k;
            low=Math.min(low,y);
            high=Math.max(high,y);
        }
    }

    MeadowGrass() {
        for (int i=0;i<SLOTS;i++) slots[i]=new Patch();
        white.setColor(1,1,1,1);
        white.fill();
        neutral=new Texture(new PixmapTextureData(white,white.getFormat(),false,false,true));
        tufts=LeafMips.grass();
    }

    private void prepare(WorldStream world,int x,int z) {
        MeadowField source=world.meadow((x+.5f)*SIDE,(z+.5f)*SIDE);
        if (source==null) return;
        Patch patch=slots[slot(x,z)];
        if (patch.busy) {
            pending++;
            return;
        }
        if (patch.failure!=null) throw patch.failure;
        if (patch.x==x && patch.z==z) {
            if (patch.words>0) ready[prepared++]=patch;
            return;
        }
        patch.prepare(x,z,source);
        pending++;
        worker.execute(patch);
    }

    void collect(Camera camera,WorldStream world,int level,float focal) {
        Vector3 pos=camera.position;
        int cx=(int)Math.floor(pos.x/SIDE), cz=(int)Math.floor(-pos.z/SIDE);
        int lastPrepared=prepared;
        boolean loading=pending!=0;
        prepared=pending=0;
        // Concentric rings give spawn and teleports priority over prefetch.
        // At maximum quality the outer ring leaves at least 32 m of lookahead.
        int rings=level==LandscapeSettings.HIGH?RADIUS:level==LandscapeSettings.MEDIUM?4:3;
        prepare(world,cx,cz);
        for (int r=1;r<=rings;r++) {
            for (int i=-r;i<=r;i++) {
                prepare(world,cx+i,cz-r);
                prepare(world,cx+i,cz+r);
            }
            for (int i=1-r;i<r;i++) {
                prepare(world,cx-r,cz+i);
                prepare(world,cx+r,cz+i);
            }
        }
        if (!loading && pending==0 && lastPrepared==prepared && quality==level && projection==focal
                && eye.equals(pos) && forward.equals(camera.direction) && up.equals(camera.up)) return;
        eye.set(pos);
        forward.set(camera.direction);
        up.set(camera.up);
        projection=focal;
        quality=level;
        blades.clear();
        cards.clear();
        visible=0;
        visibility.begin(camera);
        float end=radius(level);
        for (int i=0;i<prepared;i++) {
            Patch p=ready[i];
            float x=(p.x+.5f)*SIDE, z=-(p.z+.5f)*SIDE;
            float dx=Math.max(0,Math.abs(eye.x-x)-10),dz=Math.max(0,Math.abs(eye.z-z)-10);
            if (dx*dx+dz*dz>end*end || !camera.frustum.boundsInFrustum(x,(p.low+p.high)*.5f,z,
                    11.25f,(p.high-p.low)*.5f+1,11.25f)) continue;
            visible++;
            visibility.patch(camera,x,(p.low+p.high)*.5f,z,(p.high-p.low)*.5f);
            float[] data=p.roots;
            for (int k=0;k<p.words;k+=STRIDE) {
                int rank=Float.floatToRawIntBits(data[k+8])>>>24;
                if (rank>=limit(level)) continue;
                float distance2=eye.dst2(data[k],data[k+1],data[k+2]);
                float projected=data[k+3]*focal;
                float cover=fade(distance2,cardEnd(level,rank,projected));
                if (cover<=0) continue;
                float tips=fade(distance2,bladeEnd(level,projected));
                if (!visibility.visible(data[k],data[k+1],data[k+2],data[k+3]*cover,tips>0)) continue;
                cards.add(data,k,cover*(1-.09f*tips));
                if (tips>0) blades.add(data,k,tips*cover);
            }
        }
    }

    void draw(ShaderProgram shader) {
        if (cards.count==0) return;
        shader.setUniformi("u_mode",16|1|FoliageWind.GRASS|FoliageWind.DETAIL);
        if (blades.count>0) {
            neutral.bind(0);
            blades.draw(shader);
        }
        tufts.bind(0);
        cards.draw(shader);
    }

    int roots() { return cards.count; }
    int draws() { return (cards.count>0?1:0)+(blades.count>0?1:0); }
    int triangles() { return (blades.count*blades.getNumIndices()+cards.count*cards.getNumIndices())/3; }

    @Override public void dispose() {
        worker.shutdownNow();
        blades.dispose();
        cards.dispose();
        tufts.dispose();
        neutral.dispose();
        white.dispose();
    }
}
