package com.genius.drivers.rendering;

import java.util.Random;

/** Seamless four-metre scatter tile. RG is surface slope, B is relative
 * lightness and A marks the curled leaves and fallen twigs. */
final class GroundGrain {
    static final int SIZE=512;
    private final byte[] pixels=new byte[SIZE*SIZE*4];
    private final Random rng=new Random(0x53746f6e65L);

    static byte[] generate() {
        GroundGrain grain=new GroundGrain();
        grain.scatter();
        return grain.pixels;
    }

    private void scatter() {
        // A fine gritty bed remains between the loose stones.
        rng.nextBytes(pixels);
        for (int i=0;i<pixels.length;i+=4) {
            pixels[i]=(byte)(128+pixels[i]/6);
            pixels[i+1]=(byte)(128+pixels[i+1]/6);
            pixels[i+2]=(byte)(128+pixels[i+2]/5);
            pixels[i+3]=0;
        }
        // Stone flakes collect around the coarser gravel, leaving open areas.
        for (int i=0;i<240;i++) {
            int x=rng.nextInt(SIZE),y=rng.nextInt(SIZE);
            float size=2+10*rng.nextFloat()*rng.nextFloat();
            stamp(x,y,size,.51f+.43f*rng.nextFloat(),false);
            for (int j=rng.nextInt(19);j>0;j--)
                stamp(x+rng.nextInt(52)-26,y+rng.nextInt(52)-26,1+2.6f*rng.nextFloat(),.71f,false);
        }
        for (int i=0;i<47;i++)
            stamp(rng.nextInt(SIZE),rng.nextInt(SIZE),6+7*rng.nextFloat(),
                    i%4==0 ? .09f : .28f+.26f*rng.nextFloat(),true);
    }

    private static byte encode(float value) {
        return (byte)Math.max(0,Math.min(255,(int)(value+128)));
    }

    private void stamp(int x,int y,float length,float aspect,boolean leaf) {
        float angle=rng.nextFloat()*6.283185f;
        float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
        float tone=144*rng.nextFloat()-49;
        float curl=rng.nextFloat()-.5f;
        int reach=(int)(length*1.3f+2);
        for (int j=-reach;j<=reach;j++) for (int i=-reach;i<=reach;i++) {
            float u=(c*i+s*j)/length,v=(c*j-s*i)/(length*aspect);
            float h=u*u;
            if (leaf) v+=h*curl;
            float a=Math.abs(u),b=Math.abs(v);
            // Two clipped corners on a stone. A pointed tip on the leaf.
            float r=leaf ? h+b*(1+.33f*u) : Math.max(Math.max(a,b),
                    (.76f+curl*.25f)*a+.62f*b+.13f*u*v);
            if (r>1.23f) continue;
            int k=4*(((y+j)&(SIZE-1))*SIZE+((x+i)&(SIZE-1)));
            if (r>1) {
                // Dark contact seam under the raised rim.
                pixels[k+2]=encode(-74*(1.23f-r)/.23f);
                continue;
            }
            float nx,ny,light;
            if (leaf) {
                float rib=b<.14f ? 1 : 0;
                nx=.22f*u;
                ny=.26f*Math.signum(v)-.57f*v;
                light=tone*.52f+28*rib-23*b;
            } else {
                float facet=.65f+.48f*r;
                nx=facet*(u+.21f*curl+.19f*Math.signum(u+curl));
                ny=facet*(v-.14f*Math.signum(u-.23f*v));
                light=tone+24-57*r*r;
            }
            pixels[k]=encode(99*(c*nx-s*ny));
            pixels[k+1]=encode(99*(s*nx+c*ny));
            pixels[k+2]=encode(light+pixels[k+2]/14f);
            pixels[k+3]=leaf ? (byte)255 : 0;
        }
    }
}
