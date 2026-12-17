package com.genius.drivers.rendering;

/** Stable meadow colour and vigour in simulation XZ metres. Shared by the
 * placement worker and the terrain shader, independent of streaming order. */
final class GroundCover {
    private GroundCover() {}

    // The same 512-square lattice is the alpha channel of terrain/soil.webp.
    // The short and long rotations have different periods and directions.
    private static float sample(int x,int z) {
        int h=(x&511)*0x8da6b343 ^ (z&511)*0xd8163841 ^ 0x47bc61d3;
        h=(h^(h>>>16))*0x7feb352d;
        h=(h^(h>>>15))*0x846ca68b;
        return Math.max(1,h>>>24)*(1f/255f);
    }

    private static float smooth(float t) { return t*t*(3-2*t); }

    private static float field(float x,float z) {
        int i=(int)Math.floor(x), j=(int)Math.floor(z);
        float u=smooth(x-i), v=smooth(z-j);
        float a=sample(i,j), b=sample(i+1,j);
        float c=sample(i,j+1), d=sample(i+1,j+1);
        return (a+(b-a)*u)*(1-v)+(c+(d-c)*u)*v;
    }

    static float dry(float x,float z) {
        float broad=field((19*x-11*z)/1024,(11*x+19*z)/1024);
        float local=field((27*x+15*z)/128,(27*z-15*x)/128);
        return smooth(Math.max(0,Math.min(1,(.59f*broad+.41f*local-.43f)/.41f)));
    }

    /** sRGB 0xRRGGBB for an untinted, white blade or a greyscale cutout.
     * Light grass is the fraction of meadow red in the green paint channels. */
    static int tint(float dry,float lightGrass) {
        int r=Math.round(83+51*lightGrass+(63-14*lightGrass)*dry);
        int g=Math.round(108+43*lightGrass+(19-12*lightGrass)*dry);
        int b=Math.round(41+28*lightGrass+(26-6*lightGrass)*dry);
        return r<<16|g<<8|b;
    }

    /** Suppress the projected road edge when terrain and deck are separated.
     * RGB, position and normal stay intact. 0xfe is libGDX's full packed alpha. */
    static void verge(float[] vertices,int offset,boolean enabled) {
        int k=offset+8;
        int rgb=Float.floatToRawIntBits(vertices[k])&0x00ffffff;
        vertices[k]=Float.intBitsToFloat(rgb|(enabled ? 0xfe000000 : 0));
    }
}
