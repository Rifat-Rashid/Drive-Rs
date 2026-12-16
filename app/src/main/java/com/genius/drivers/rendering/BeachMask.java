package com.genius.drivers.rendering;

import java.nio.ByteBuffer;

/** The sand weight from the same terrain control map sampled by the ground shader. */
final class BeachMask {
    private final int width, height;
    private final byte[] red;

    BeachMask(int width, int height, ByteBuffer rgba) {
        this.width=width;
        this.height=height;
        red=new byte[width*height];
        // Copy one row at a time from the direct upload buffer without moving its cursor.
        ByteBuffer src=rgba.duplicate();
        src.rewind();
        byte[] row=new byte[width*4];
        for (int y=0;y<height;y++) {
            src.get(row);
            for (int x=0;x<width;x++) red[y*width+x]=row[x*4];
        }
    }

    float sample(float xMetres,float zMetres) {
        // World +Z runs towards the top of the image. Texel centres span the full kilometre.
        float u=Math.min(1f,Math.max(0,xMetres*.001f))*(width-1);
        float v=Math.min(1f,Math.max(0,1-zMetres*.001f))*(height-1);
        int x=(int)u, y=(int)v;
        int x1=Math.min(width-1,x+1), y1=Math.min(height-1,y+1);
        float lo=row(x,x1,y,u-x), hi=row(x,x1,y1,u-x);
        return (lo+(hi-lo)*(v-y))/255f;
    }

    private float row(int x,int x1,int y,float t) {
        int a=red[y*width+x]&255, b=red[y*width+x1]&255;
        return a+(b-a)*t;
    }
}
