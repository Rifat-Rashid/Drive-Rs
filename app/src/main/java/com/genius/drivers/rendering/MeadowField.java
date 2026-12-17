package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.GZIPInputStream;
import static com.genius.drivers.rendering.MeadowLattice.*;

/**
 * A read-only terrain snapshot. Only the first visit expands the mask and indexes
 * the original drawing triangles, on the patch worker. Queued visits remain valid
 * even after the streaming tile has been evicted.
 * No GL objects, native handles, collision data or player state are retained here.
 */
final class MeadowField {
    static final String BASE="local/meadow/";
    static final int MAGIC=0x3157444d;
    private static final int BINS=64;
    private static final float TO_BIN=BINS/(float)TILE;
    private final int tx,tz;
    private final int paint,clearance;
    private final float[] xyz;
    private final short[] triangles;
    private byte[] data;
    private int[] starts,faces;
    private volatile boolean expanded;

    interface Sink {
        // Simulation coordinates, +Y up and +Z forward. Y is the actual surface
        // height, before a renderer's small root burial. Normal.y is positive.
        void root(float x,float y,float z,float nx,float nz,float density,float dry,
                  float lightGrass,float height,int seed);
    }

    private static final class Pack {
        static final boolean PRESENT=Gdx.files.internal(BASE+"index.bin").exists();
    }

    static boolean available() { return Pack.PRESENT; }
    static int mix(int value) { return MeadowLattice.mix(value); }

    MeadowField(int x,int z,float[] vertices,short[] indices,byte[] packed) {
        tx=x;
        tz=z;
        int count=vertices.length/9;
        int flags=(count+7)/8;
        paint=16+flags;
        clearance=paint+MASK*MASK;
        if (count<=0 || count*9!=vertices.length || indices.length%3!=0 ||
                packed.length<18 || ByteBuffer.wrap(packed).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(packed.length-4)!=clearance+DIM*DIM)
            throw new IllegalArgumentException("Invalid meadow tile");
        data=packed;
        // Vertex flags are the short prefix of the same gzip member. Read
        // only these before GL upload, even if grass is disabled indefinitely.
        byte[] header=new byte[paint];
        try (DataInputStream in=new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(data)))) {
            in.readFully(header);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid meadow header",e);
        }
        ByteBuffer source=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        if (source.getInt()!=MAGIC ||
                source.getInt()!=x || source.getInt()!=z || source.getInt()!=count)
            throw new IllegalArgumentException("Meadow tile does not match terrain");

        // Geometry.prepare already reflected Z. Copy only XYZ and share the
        // immutable index array. SceneMesh uploads it and releases its CPU view.
        xyz=new float[count*3];
        for (int i=0;i<count;i++) {
            int p=i*9;
            xyz[i*3]=vertices[p];
            xyz[i*3+1]=vertices[p+1];
            xyz[i*3+2]=-vertices[p+2];
            GroundCover.verge(vertices,p,(header[16+(i>>>3)]&(1<<(i&7)))==0);
        }
        triangles=indices;
    }

    // No file access or graphics calls here. The volatile write publishes
    // both lookup tables and the decoded mask to all later patch visitors.
    private synchronized void expand() {
        if (expanded) return;
        try {
            data=PackedCell.inflate(data);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid meadow data",e);
        }
        starts=new int[BINS*BINS+1];
        bins(null);
        for (int i=1;i<starts.length;i++) starts[i]+=starts[i-1];
        faces=new int[starts[starts.length-1]];
        bins(starts.clone());
        expanded=true;
    }

    private static int bin(float local) {
        return Math.max(0,Math.min(BINS-1,(int)(local*TO_BIN)));
    }

    /** Prefix sums keep the per-point search small even in irregular triangulation.
     * Use both sides of any shared boundary so a point exactly on it stays covered. */
    private void bins(int[] cursor) {
        for (int i=0;i<triangles.length;i+=3) {
            int a=(triangles[i]&65535)*3, b=(triangles[i+1]&65535)*3, c=(triangles[i+2]&65535)*3;
            float ax=xyz[a], bx=xyz[b], cx=xyz[c];
            float az=xyz[a+2], bz=xyz[b+2], cz=xyz[c+2];
            int left=bin(Math.min(ax,Math.min(bx,cx))-tx*TILE);
            int right=bin(Math.max(ax,Math.max(bx,cx))-tx*TILE);
            int low=bin(Math.min(az,Math.min(bz,cz))-tz*TILE);
            int high=bin(Math.max(az,Math.max(bz,cz))-tz*TILE);
            for (int r=low;r<=high;r++) for (int k=r*BINS+left;k<=r*BINS+right;k++) {
                if (cursor==null) starts[k+1]++;
                else faces[cursor[k]++]=i;
            }
        }
    }

    private static float smooth(float t) {
        t=Math.min(1,Math.max(0,t));
        return t*t*(3-2*t);
    }

    private static float blend(int a,int b,int c,int d,float u,float v) {
        // Rounding the two weighted rows can exceed 15 by one float ULP.
        return Math.min(1,((a+(b-a)*u)*(1-v)+(c+(d-c)*u)*v)/15);
    }

    /** Patch indices are in 20 m units, including for negative coordinates.
     * Density and plant identity depend only on the authored world and global lattice. */
    void visit(int patchX,int patchZ,Sink out) {
        int px=patchX-tx*PATCHES,pz=patchZ-tz*PATCHES;
        if (px<0 || pz<0 || px>=PATCHES || pz>=PATCHES) return;
        if (!expanded) expand();
        for (int j=0;j<N;j++) {
            int offset=clearance+(pz*N+j)*DIM+px*N;
            for (int i=0;i<N;i++) {
                int code=data[offset+i]&255;
                if (code==0) continue;
                int col=patchX*N+i,row=patchZ*N+j;
                int seed=MeadowLattice.seed(col,row);
                float x=position(col,seed),z=position(row,seed>>>8);
                float dx=x-tx*TILE,dz=z-tz*TILE;
                // Each half of a 512² authored mask includes one overlap
                // texel. The shader's texel centres span 511 intervals per km.
                float u=dx*.511f+(tx&1)*.5f,v=dz*.511f+(tz&1)*.5f;
                int p=paint+(int)u+(int)v*MASK;
                int a=data[p]&255,b=data[p+1]&255,c=data[p+MASK]&255,d=data[p+MASK+1]&255;
                u-=(int)u;
                v-=(int)v;
                float green=blend(a>>>4,b>>>4,c>>>4,d>>>4,u,v);
                if (green<=.42f) continue;
                float dry=GroundCover.dry(x,z);
                // Distance comes from edges of the local deck or shoulder,
                // including intersections. The final code is open countryside.
                int kind=code&3;
                float distance=(code>>>2)*.25f+.125f;
                float transition=kind==1?5.1f:kind==2?2.3f:3.5f;
                float growth=smooth((distance-.75f)/transition);
                float density=.90f*smooth((green-.42f)/.51f)*(1-.55f*dry)*(.12f+.88f*growth);
                float rank=(mix(seed^0x73c8a933)>>>8)*0x1p-24f;
                if (rank>=density) continue;
                float light=blend(a&15,b&15,c&15,d&15,u,v);
                int bucket=bin(dx)+bin(dz)*BINS;
                plant(x,z,density,dry,light,growth,seed,rank,bucket,out);
            }
        }
    }

    private void plant(float x,float z,float density,float dry,float light,float growth,
                       int seed,float rank,int bucket,Sink out) {
        for (int k=starts[bucket];k<starts[bucket+1];k++) {
            int i=faces[k];
            int a=(triangles[i]&65535)*3,b=(triangles[i+1]&65535)*3,c=(triangles[i+2]&65535)*3;
            float dx=x-xyz[a],dz=z-xyz[a+2];
            float ux=xyz[b]-xyz[a],uz=xyz[b+2]-xyz[a+2];
            float vx=xyz[c]-xyz[a],vz=xyz[c+2]-xyz[a+2];
            float det=ux*vz-vx*uz,s=dx*vz-dz*vx,t=dz*ux-dx*uz;
            if (det<=0 || s<0 || t<0 || s+t>det) continue;
            float uy=xyz[b+1]-xyz[a+1],vy=xyz[c+1]-xyz[a+1];
            float gx=(uy*vz-vy*uz)/det,gz=(ux*vy-vx*uy)/det;
            float grade2=gx*gx+gz*gz;
            float slope=1-smooth((grade2-.06f)/.2536f);
            density*=slope;
            if (rank>=density) return;
            float inverse=1/(float)Math.sqrt(1+grade2);
            float length=(mix(seed^0x51924d79)>>>8)*0x1p-24f;
            float height=(.23f+.17f*length)*(.48f+.52f*growth)*(1-.23f*dry)*(.76f+.24f*slope);
            out.root(x,xyz[a+1]+gx*dx+gz*dz,z,-gx*inverse,-gz*inverse,density,dry,light,height,seed);
            return;
        }
    }
}
