package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;

import static com.badlogic.gdx.math.MathUtils.*;

/** Indexed surfaces in cabin coordinates (millimetres, eye at the origin).
 * RGB is the material tint. The fourth unpacked colour component selects
 * the material or one of the four dynamic character positions. */
final class CabinMesh {
    static final int LEATHER=0, MATTE=1<<24, CARBON=2<<24, METAL=3<<24,
            LIT=4<<24, TYPE=5<<24, TACH=6<<24, SPEED=7<<24, LED=8<<24,
            GRIP=9<<24, PILLAR=10<<24, SEAM=11<<24, LCD=16;
    static final int STRIDE=12;
    final FloatArray points=new FloatArray(false,4096);
    final ShortArray indices=new ShortArray(false,6144);

    Mesh upload() {
        Mesh mesh=new Mesh(true,count(),indices.size, VertexAttribute.Position(),
                VertexAttribute.Normal(),VertexAttribute.TexCoords(0),VertexAttribute.ColorUnpacked());
        mesh.setVertices(points.items,0,points.size);
        mesh.setIndices(indices.items,0,indices.size);
        return mesh;
    }

    int count() { return points.size/STRIDE; }

    void vertex(int tint,float x,float y,float z,float nx,float ny,float nz,float u,float v) {
        if (count()>=65535) throw new IllegalStateException("Cabin mesh too large");
        points.add(x,y,z);
        points.add(nx,ny,nz);
        points.add(u,v);
        points.add(((tint>>16)&255)/255f,((tint>>8)&255)/255f,(tint&255)/255f,tint>>>24);
    }

    void face(int a,int b,int c,int d) {
        indices.add((short)a,(short)b,(short)c);
        indices.add((short)a,(short)c,(short)d);
    }

    void grid(int base,int rows,int columns) {
        for (int r=1;r<rows;r++) for (int i=1;i<columns;i++) {
            int p=base+(r-1)*columns+i-1;
            face(p,p+1,p+columns+1,p+columns);
        }
    }

    void panel(int tint,float x,float y,float z,float w,float h) {
        panel(tint,x-w/2,y-h/2,z,w,h,0,0,1,1);
    }

    void panel(int tint,float x,float y,float z,float w,float h,float u,float v,float s,float t) {
        int p=count();
        vertex(tint,x,y,z,0,0,1,u,v);
        vertex(tint,x+w,y,z,0,0,1,s,v);
        vertex(tint,x+w,y+h,z,0,0,1,s,t);
        vertex(tint,x,y+h,z,0,0,1,u,t);
        face(p,p+1,p+2,p+3);
    }

    void disc(int tint,float x,float y,float z,float r) {
        int n=r<10?20:80, p=count();
        vertex(tint,x,y,z,0,0,1,0,0);
        for (int i=0;i<=n;i++) {
            float a=PI2*i/n, u=cos(a), v=sin(a);
            vertex(tint,x+r*u,y+r*v,z,0,0,1,u,v);
            if (i!=0) indices.add((short)p,(short)(p+i),(short)(p+i+1));
        }
    }

    /** Revolve a round profile along an arc, allowing separate upper and lower trim. */
    void ring(int tint,float x,float y,float z,float radius,float tube,float start,float end) {
        int p=count(), n=Math.max(4,(int)((end-start)*(radius<10?.06f:radius<45?.14f:.25f)));
        int sides=tube>2?10:6;
        for (int i=0;i<=n;i++) {
            float a=start+(end-start)*i/n, dx=cosDeg(a), dy=sinDeg(a);
            for (int j=0;j<=sides;j++) {
                float b=PI2*j/sides, dr=cos(b), dz=sin(b);
                float r=radius+dr*tube;
                vertex(tint,x+r*dx,y+r*dy,z+dz*tube,dx*dr,dy*dr,dz,a*degreesToRadians*radius,b);
            }
        }
        grid(p,n+1,sides+1);
    }

    void ring(int tint,float x,float y,float z,float radius,float tube) {
        ring(tint,x,y,z,radius,tube,0,360);
    }

    /** A tapered elliptical extrusion along a polyline, with smooth section normals. */
    void rail(int tint,float depth,float... sections) {
        int p=count(), rows=sections.length/4;
        int sides=depth<2?6:12;
        float distance=0;
        for (int r=0;r<rows;r++) {
            int j=4*r, a=Math.max(0,j-4), b=Math.min(j+4,sections.length-4);
            float x=sections[j], y=sections[j+1], z=sections[j+2], radius=sections[j+3];
            float dx=sections[b]-sections[a], dy=sections[b+1]-sections[a+1];
            float d=(float)Math.sqrt(dx*dx+dy*dy);
            float vx=x-sections[a],vy=y-sections[a+1];
            distance+=(float)Math.sqrt(vx*vx+vy*vy);
            float nx=-dy/d, ny=dx/d;
            for (int k=0;k<=sides;k++) {
                float t=PI2*k/sides, c=cos(t), s=sin(t);
                vertex(tint,x+radius*nx*c,y+radius*ny*c,z+depth*s,nx*c,ny*c,s,distance,t);
            }
        }
        grid(p,rows,sides+1);
    }

    /** Loft the fascia across the car. Taper the ends back towards the doors. */
    void dash(int tint,float rise,float... yz) {
        final int levels=yz.length/2, steps=104;
        int p=count();
        for (int j=0;j<levels;j++) {
            int before=Math.max(0,2*j-2), after=Math.min(yz.length-2,2*j+2);
            float dy=yz[after]-yz[before], dz=yz[after+1]-yz[before+1];
            float scale=1/(float)Math.sqrt(dy*dy+dz*dz);
            for (int i=0;i<=steps;i++) {
                float x=(i-steps/2)*30f, t=x/1500;
                float z=yz[2*j+1]+80*t*t;
                float y=yz[2*j]+rise*t*t;
                vertex(tint,x,y,z,-t*.10f,dz*scale,-dy*scale,x,j);
            }
        }
        grid(p,levels,steps+1);
    }
}
