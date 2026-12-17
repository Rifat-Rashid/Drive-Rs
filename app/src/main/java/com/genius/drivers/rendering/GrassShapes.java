package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Color;
import java.util.Arrays;
import java.util.Random;

/** Two small reusable clumps. XZ is in metres, Y is a fraction of the stem height. */
final class GrassShapes {
    static final int STRIDE=9, BLADES=30, CARDS=6;
    static final int TILE=256, WIDTH=TILE*4;
    final float[] vertices;
    final short[] indices;
    private int vertex,index;

    private GrassShapes(int count,int triangles) {
        vertices=new float[count*STRIDE];
        indices=new short[triangles*3];
    }

    private void point(float x,float y,float z,float nx,float nz,float u,float v,float luminance) {
        int i=vertex;
        vertices[i++]=x; vertices[i++]=y; vertices[i++]=z;
        vertices[i++]=nx; vertices[i++]=1; vertices[i++]=nz;
        vertices[i++]=u; vertices[i++]=v;
        vertices[i++]=Color.toFloatBits(luminance,luminance,luminance,1);
        vertex=i;
    }

    private void face(int a,int b,int c) {
        indices[index++]=(short)a;
        indices[index++]=(short)b;
        indices[index++]=(short)c;
    }

    // Long curved stems above staggered shorter growth. Spread the roots
    // over the patch instead of fanning out from a single visible centre.
    static GrassShapes blades() {
        GrassShapes shape=new GrassShapes(BLADES*7,BLADES*5);
        Random r=new Random(0x47525353);
        for (int i=0;i<BLADES;i++) {
            double angle=i*2.39996323+r.nextFloat()*.42;
            float x=(float)Math.cos(angle), z=(float)Math.sin(angle);
            float spread=(float)Math.sqrt((i+.5f)/BLADES);
            float root=.445f*spread, bend=.057f+.125f*r.nextFloat();
            float width=.0029f+.0038f*r.nextFloat();
            float height=.65f+.68f*r.nextFloat()-.21f*spread;
            float curl=.06f+.34f*r.nextFloat();
            if (i%8==0) { height+=.31f; width*=.72f; curl*=.23f; bend*=.59f; }
            float light=.94f+.06f*r.nextFloat();
            float twist=1.25f*r.nextFloat()-.625f;
            for (int row=0;row<4;row++) {
                float t=row==0?0:row==1?.48f:row==2?.78f:1;
                float lean=root+t*t*bend;
                float side=width*(1-t*t);
                float lateral=t*t*twist*bend;
                for (int edge=0;edge<(row==3?1:2);edge++) {
                    float d=edge==0?-side:side;
                    float px=lean*x-(d+lateral)*z+d*twist*t*x;
                    float pz=lean*z+(d+lateral)*x+d*twist*t*z;
                    shape.point(px,height*t*(1-curl*t*t*t),pz,x*(.27f+t),z*(.27f+t),.5f,1-t,
                            light*(.97f+.03f*t));
                }
            }
            int k=i*7;
            shape.face(k,k+1,k+2);
            shape.face(k+1,k+3,k+2);
            shape.face(k+2,k+3,k+4);
            shape.face(k+3,k+5,k+4);
            shape.face(k+4,k+5,k+6);
        }
        return shape;
    }

    // Interleave the tall and short grasses. Each plane grows away from
    // the centre, matching the irregular root positions of the 3D stems.
    static GrassShapes cards() {
        GrassShapes shape=new GrassShapes(CARDS*4,CARDS*2);
        float[] heights={.80f,1.16f,.57f,1.04f,.71f,.96f};
        float[] offsets={.245f,.095f,.265f,.155f,.287f,.174f};
        for (int i=0;i<CARDS;i++) {
            double angle=i*1.044+.09*(i%3);
            float x=(float)Math.cos(angle), z=(float)Math.sin(angle);
            float h=heights[i], u=(i%4)*.25f;
            for (int row=0;row<2;row++) for (int edge=0;edge<2;edge++) {
                float side=(edge==0?-1:1)*(.361f+row*.045f);
                float reach=offsets[i]+row*.069f;
                shape.point(side*x-reach*z,h*row,side*z+reach*x,side*x,side*z,
                        u+.25f*edge,1-row,1);
            }
            int k=i*4;
            shape.face(k,k+1,k+2);
            shape.face(k+1,k+3,k+2);
        }
        return shape;
    }

    /** Four fine-cutout profiles. The root colour comes from the terrain,
     * so keep the atlas close to white even in the partially covered texels. */
    static int[] atlas() {
        int[] rgba=new int[WIDTH*TILE];
        Arrays.fill(rgba,0xf2f4db00);
        Random r=new Random(0x43525645);
        for (int slot=0;slot<4;slot++) {
            int count=56+slot*6;
            for (int i=0;i<count;i++) {
                float root=.045f+.91f*r.nextFloat();
                float length=.33f+.64f*r.nextFloat();
                float slant=.15f*(r.nextFloat()-.5f);
                float bend=.36f*(r.nextFloat()-.5f);
                float width=1.3f+1.31f*r.nextFloat();
                int tone=231+r.nextInt(25);
                int color=(tone<<24)|(Math.min(255,tone+4)<<16)|((tone-17)<<8);
                for (int y=0;y<TILE*length;y++) {
                    float t=y/(TILE*length);
                    float center=TILE*(root+t*(slant+t*bend));
                    float radius=width*(1-t*t);
                    int first=Math.max(2,(int)(center-radius)),last=Math.min(TILE-3,(int)(center+radius));
                    int row=(TILE-1-y)*WIDTH+slot*TILE;
                    for (int x=first;x<=last;x++) {
                        float coverage=Math.min(1,radius+.5f-Math.abs(x+.5f-center));
                        int alpha=(int)(255*coverage);
                        if (alpha>(rgba[row+x]&255)) rgba[row+x]=color|alpha;
                    }
                }
            }
        }
        return rgba;
    }
}
