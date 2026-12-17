package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Disposable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

/** Short, procedurally shaped blades. The bake supplies ground heights only on green verges. */
final class VergeGrass implements Disposable {
    static final int SIDE=20, N=24, MASK=N*N/8, PLANES=3, STRIDE=9;
    static final int TILE=128, VARIANTS=4, WIDTH=VARIANTS*TILE;
    static final int MAX_VERTICES=N*N*PLANES*4, CLUMPS_PER_ROOT=2;
    static final float FADE_START=17*DriveRenderer.DETAIL_SCALE;
    static final float FADE_END=29*DriveRenderer.DETAIL_SCALE;
    // One metre of slack includes blades leaning into the fade from the next patch.
    static final float REACH=FADE_END+1;
    static final int RADIUS=(int)Math.ceil(REACH/SIDE), SPAN=RADIUS*2+1;
    static final String PATH=CloseFoliage.BASE+"verges.drz";

    /** One bit per possible root followed by centimetre heights of the occupied samples. */
    static final class Field {
        final ByteBuffer data;
        final int[] offsets=new int[500*350];
        Field(ByteBuffer source) {
            data=source;
            int count=data.getInt();
            if (count<=0 || count>offsets.length) throw new IllegalArgumentException("Grass patch count");
            for (int k=0;k<count;k++) {
                int key=index(data.getShort(),data.getShort()), roots=data.getShort()&65535;
                if (key<0 || offsets[key]!=0 || roots<1 || roots>N*N)
                    throw new IllegalArgumentException("Grass patch");
                offsets[key]=data.position();
                data.position(data.position()+MASK+roots*2);
            }
            if (data.hasRemaining()) throw new IllegalArgumentException("Trailing grass data");
        }

        // The world spans [-5000,5000) x [-3000,4000) metres in simulation coordinates.
        private static int index(int x,int z) {
            return x< -250 || x>=250 || z< -150 || z>=200 ? -1 : (z+150)*500+x+250;
        }

        int offset(int x,int z) {
            int i=index(x,z);
            return i<0 ? 0 : offsets[i];
        }
    }

    static final class Patch {
        // Four rows per strip. The original index order lets us trim either
        // end with a single draw, without changing gl_VertexID or blade seeds.
        static final int STRIPS=6;
        static final float STEP=SIDE/(float)STRIPS;
        final int[] roots=new int[STRIPS+1];
        int offset,meshOffset,first,count;
        Mesh mesh;
        float y,halfHeight;

        void measure(Field field,int next) {
            ByteBuffer data=field.data;
            int n=data.getShort(next-2)&65535;
            int low=32767, high=0;
            for (int i=0;i<n;i++) {
                int h=data.getShort(next+MASK+i*2)&32767;
                low=Math.min(low,h);
                high=Math.max(high,h);
            }
            y=(low*.01f+high*.01f)*.5f;
            halfHeight=(high*.01f-low*.01f)*.5f+1;
            int occupied=0;
            for (int s=0;s<STRIPS;s++) {
                for (int b=0;b<MASK/STRIPS;b++)
                    occupied+=Integer.bitCount(data.get(next+s*(MASK/STRIPS)+b)&255);
                roots[s+1]=occupied;
            }
            if (occupied!=n) throw new IllegalArgumentException("Grass occupancy");
            offset=next;
        }

        boolean visible(Camera camera,float mx,float mz) {
            if (!camera.frustum.boundsInFrustum(mx,y,-mz,11,halfHeight,11)) return false;
            int start=0,end=STRIPS;
            while (start<end && !inView(camera,mx,mz,start)) start++;
            if (start==end) return false;
            while (end>start+1 && !inView(camera,mx,mz,end-1)) end--;
            first=roots[start]*PLANES*6;
            count=(roots[end]-roots[start])*PLANES*6;
            return true;
        }

        private boolean inView(Camera camera,float mx,float mz,int strip) {
            // Include the leaning tips, clump offset, wind and vehicle contact.
            return roots[strip]!=roots[strip+1] && camera.frustum.boundsInFrustum(
                    mx,y,-mz+SIDE*.5f-(strip+.5f)*STEP,11.25f,halfHeight,STEP*.5f+1.25f);
        }
    }

    private final Field field;
    private final Texture texture;
    private final Pixmap pixels;
    private final float[] vertices=new float[MAX_VERTICES*STRIDE];
    private final short[] indices=triangles();
    private final Patch[] cache=new Patch[SPAN*SPAN];
    int draws,triangles;

    VergeGrass() {
        field=new Field(Geometry.read(PATH,0x31475256));
        pixels=new Pixmap(WIDTH,TILE,Pixmap.Format.RGBA8888);
        pixels.getPixels().duplicate().order(ByteOrder.BIG_ENDIAN).asIntBuffer().put(atlas());
        texture=new Texture(new PixmapTextureData(pixels,pixels.getFormat(),true,false,true));
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        for (int i=0;i<cache.length;i++) cache[i]=new Patch();
    }

    /** Curved, tapering leaves with gaps between stems. Keep RGB beyond the silhouette
     * for filtering, and use a common V range so all variants bend at the tips only. */
    static int[] atlas() {
        int[] rgba=new int[WIDTH*TILE];
        Arrays.fill(rgba,0xd4d9bd00);
        Random rng=new Random(0x474c4144);
        for (int slot=0;slot<VARIANTS;slot++) {
            int count=15+slot*3;
            for (int blade=0;blade<count;blade++) {
                float root=.12f+.76f*rng.nextFloat();
                float length=.58f+.39f*rng.nextFloat()-.16f*Math.abs(root-.5f);
                float slant=(rng.nextFloat()-.5f)*.29f;
                float bend=(rng.nextFloat()-.5f)*.31f;
                float radius=1.8f+1.8f*rng.nextFloat();
                int tone=172+rng.nextInt(84);
                int color=(tone<<24)|(tone<<16)|((tone-16)<<8);
                for (int y=0;y<TILE*length;y++) {
                    float f=y/(TILE*length);
                    float center=TILE*(root+f*(slant+f*bend));
                    float w=radius*(1-f*f);
                    int from=Math.max(2,(int)(center-w)), to=Math.min(TILE-3,(int)(center+w));
                    int row=(TILE-1-y)*WIDTH+slot*TILE;
                    for (int x=from;x<=to;x++) {
                        float coverage=Math.min(1,w+.5f-Math.abs(x+.5f-center));
                        int alpha=(int)(255*coverage);
                        if (alpha>(rgba[row+x]&255)) rgba[row+x]=color|alpha;
                    }
                }
            }
        }
        return rgba;
    }

    // Same 32-bit integer jitter as the bake. World cells never track the camera.
    static int seed(int i,int j) {
        int a=i*0x9e3779b1 ^ j*0x85ebca77;
        a=(a^(a>>>16))*0x7feb352d;
        a=(a^(a>>>15))*0x846ca68b;
        return a^(a>>>16);
    }

    static float sample(int cell,int hash) {
        return (cell+.04f+(hash&255)*(.92f/255))*(SIDE/(float)N);
    }

    private static int vertex(float[] v,int k,float x,float y,float z,float nx,float nz,
                              float u,float t,float tint) {
        v[k++]=x; v[k++]=y; v[k++]=z;
        v[k++]=nx; v[k++]=1; v[k++]=nz;
        v[k++]=u; v[k++]=t; v[k++]=tint;
        return k;
    }

    static int tuft(float[] v,int k,int i,int j,int packedHeight) {
        int hash=seed(i,j);
        float x=sample(i,hash), z=-sample(j,hash>>>8);
        float y=(packedHeight&32767)*.01f;
        boolean dry=(packedHeight&32768)!=0;
        float angle=(hash>>>24)*(MathUtils.PI2/256);
        float size=.66f+((hash>>>16)&255)*(.46f/255);
        float shade=.84f+((hash>>>10)&63)*(.26f/63);
        float root=Color.toFloatBits((dry?.43f:.21f)*shade,(dry?.46f:.31f)*shade,.08f,1);
        for (int plane=0;plane<PLANES;plane++) {
            hash=hash*1664525+1013904223;
            float dx=MathUtils.cos(angle), dz=MathUtils.sin(angle);
            float half=(.16f+.045f*((hash>>>16)&255)/255f)*size;
            float top=half*1.65f, side=.045f*size, lean=side*2;
            // The bake rejects grades above 0.456. Bury both ends on downhill slopes.
            float base=y-.14f;
            float height=y+(.22f+.07f*(hash>>>24)/255f)*size;
            float light=shade*(.88f+.20f*((hash>>>8)&255)/255f);
            float tip=Color.toFloatBits((dry?.83f:.60f)*light,(dry?.82f:.72f)*light,.26f*light,1);
            float u=(hash&3)*.25f, end=u+.25f;
            float ax=x+dz*side, az=z-dx*side, bx=x+dz*lean, bz=z-dx*lean;
            float nx=.4f*dx,nz=.4f*dz;
            k=vertex(v,k,ax-dx*half,base,az-dz*half,-nx,-nz,u,1,root);
            k=vertex(v,k,ax+dx*half,base,az+dz*half,nx,nz,end,1,root);
            k=vertex(v,k,bx+dx*top,height,bz+dz*top,nx,nz,end,0,tip);
            k=vertex(v,k,bx-dx*top,height,bz-dz*top,-nx,-nz,u,0,tip);
            angle+=1.94f+.30f*(hash&255)/255;
        }
        return k;
    }

    // Preserve the six original corners in draw order. Both triangles now
    // share their diagonal endpoints, including wind and contact deformation.
    static short[] triangles() {
        short[] indices=new short[MAX_VERTICES/4*6];
        int k=0;
        for (int i=0;i<MAX_VERTICES;i+=4) {
            indices[k++]=(short)i;
            indices[k++]=(short)(i+1);
            indices[k++]=(short)(i+2);
            indices[k++]=(short)(i+2);
            indices[k++]=(short)(i+3);
            indices[k++]=(short)i;
        }
        return indices;
    }

    static int populate(Field field,Patch patch,float[] vertices,int offset,int x,int z) {
        if (patch.offset!=offset) patch.measure(field,offset);
        ByteBuffer data=field.data;
        int cursor=offset+MASK, k=0;
        for (int b=0;b<MASK;b++) {
            int mask=data.get(offset+b)&255;
            while (mask!=0) {
                int bit=b*8+Integer.numberOfTrailingZeros(mask);
                mask&=mask-1;
                int h=data.getShort(cursor)&65535;
                cursor+=2;
                k=tuft(vertices,k,x*N+bit%N,z*N+bit/N,h);
            }
        }
        return k;
    }

    private void load(Patch patch,int offset,int x,int z) {
        int k=populate(field,patch,vertices,offset,x,z);
        if (patch.mesh==null) {
            patch.mesh=new Mesh(false,true,MAX_VERTICES,indices.length,new VertexAttributes(
                    VertexAttribute.Position(),VertexAttribute.Normal(),VertexAttribute.TexCoords(0),
                    VertexAttribute.ColorPacked()));
            patch.mesh.setIndices(indices);
        }
        patch.mesh.setVertices(vertices,0,k);
        patch.meshOffset=offset;
    }

    static int patchIndex(int x,int z) {
        return Math.floorMod(x,SPAN)+SPAN*Math.floorMod(z,SPAN);
    }

    void draw(Camera camera,ShaderProgram shader,WorldStream world) {
        draws=triangles=0;
        float px=camera.position.x,pz=-camera.position.z;
        int cx=(int)Math.floor(px/SIDE), cz=(int)Math.floor(pz/SIDE);
        boolean bound=false;
        for (int z=cz-RADIUS;z<=cz+RADIUS;z++) for (int x=cx-RADIUS;x<=cx+RADIUS;x++) {
            int offset=field.offset(x,z);
            if (offset==0) continue;
            float mx=(x+.5f)*SIDE, mz=(z+.5f)*SIDE;
            float dx=Math.max(0,Math.abs(mx-px)-10), dz=Math.max(0,Math.abs(mz-pz)-10);
            if (dx*dx+dz*dz>REACH*REACH || !world.loaded(mx,mz)) continue;
            Patch p=cache[patchIndex(x,z)];
            if (p.offset!=offset) p.measure(field,offset);
            if (!p.visible(camera,mx,mz)) continue;
            if (p.meshOffset!=offset) load(p,offset,x,z);
            if (!bound) {
                shader.setUniformi("u_mode",FoliageWind.GRASS|16|1);
                texture.bind(0);
                bound=true;
            }
            // Both sets share the same baked heights and GPU buffer. surface.vert
            // separates the two stems and varies the second clump's cutout.
            p.mesh.bind(shader);
            Gdx.gl30.glDrawElementsInstanced(GL20.GL_TRIANGLES,p.count,
                    GL20.GL_UNSIGNED_SHORT,p.first*Short.BYTES,CLUMPS_PER_ROOT);
            draws++;
            triangles+=p.count/3*CLUMPS_PER_ROOT;
            p.mesh.unbind(shader);
        }
    }

    @Override public void dispose() {
        for (Patch p:cache) if (p.mesh!=null) p.mesh.dispose();
        texture.dispose();
        pixels.dispose();
    }
}
