package com.genius.drivers.ui;

/** The car information canvas scales with height. Upgrade panels scale with width. */
final class GarageLayout {
    static final float WIDTH=1920, HEIGHT=1080;
    static final int PITCH=200;
    static final float PAINT_X=80, TOP=148, PANEL=720;
    private GarageLayout() {}

    static int upgrade(float x,float y,float height,int count) {
        float dx=x-94,dy=y-(height/2-296);
        if (dx<0 || dy<0 || dx%288>=256 || dy%288>=256) return -1;
        int col=(int)(dx/288),row=(int)(dy/288);
        return col<6 && 6*row+col<count ? 6*row+col : -1;
    }

    static float paintTop(float height) { return height/2-392; }

    static boolean buyHit(float x,float y,float width) {
        return Math.abs(x-width/2)<180 && y>=877 && y<971;
    }

    static int swatch(float x,float y,float height,float scroll,int count) {
        float dx=x-PAINT_X,dy=y-paintTop(height);
        if (dx<0 || dx>=2*PITCH || dy<0 || dy>=PANEL) return -1;
        dy+=scroll;
        if (dx%PITCH>=192 || dy%PITCH>=192) return -1;
        int i=2*(int)(dy/PITCH)+(int)(dx/PITCH);
        return i<count ? i : -1;
    }

    static int limit(int count) {
        return Math.max(0,((count+1)/2)*PITCH-8-(int)PANEL);
    }

    static int neighbour(int index,int delta,int size) {
        return Math.floorMod(index+delta,size);
    }
}
