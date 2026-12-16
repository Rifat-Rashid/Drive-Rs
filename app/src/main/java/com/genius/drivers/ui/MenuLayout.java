package com.genius.drivers.ui;

/** Rectangles use reference pixels from the top left. */
final class MenuLayout {
    static final int WIDTH=2400, CARD_STEP=204, CARD_HEIGHT=192, START=96;
    static final int PANEL_X=733, PANEL_WIDTH=1600, PANEL_HEIGHT=970;
    static final int ITEM_WIDTH=320, ITEM_HEIGHT=256, ITEM_STEP_X=352, ITEM_STEP_Y=288;
    static final int CLOSE=-2, DAILY=6, OPTIONS=7, NONE=-1;

    private MenuLayout() {}

    static float panelY(float height) { return height/2-443; }

    static float scrollLimit(float height) {
        return Math.max(0,START+5*CARD_STEP+CARD_HEIGHT-height);
    }

    static int hit(float x,float y,float height,float scroll,int items) {
        if (x<0 || y<0 || x>=WIDTH || y>=height) return NONE;
        if (items==0 && x>=1624 && x<1948 && y<106) return OPTIONS;
        if (items>0) {
            float px=x-PANEL_X, py=y-panelY(height);
            if (px>=1488 && px<1584 && py>=16 && py<112) return CLOSE;
            if (px>=0 && px<PANEL_WIDTH && py>=0 && py<PANEL_HEIGHT) return NONE;
        }
        if (x>=1680 && y>=132 && y<324) return DAILY;
        if (x>=688 || y<START) return NONE;
        float offset=y+scroll-START;
        int index=(int)(offset/CARD_STEP);
        return index<6 && offset-index*CARD_STEP<CARD_HEIGHT ? index : NONE;
    }

    static int item(float x,float y,float height,int count) {
        float dx=x-PANEL_X-36, dy=y-panelY(height)-33;
        if (dx<0 || dy<0) return NONE;
        int col=(int)(dx/ITEM_STEP_X), row=(int)(dy/ITEM_STEP_Y);
        if (col>=4 || dx-col*ITEM_STEP_X>=ITEM_WIDTH || dy-row*ITEM_STEP_Y>=ITEM_HEIGHT) return NONE;
        int i=row*4+col;
        return i<count ? i : NONE;
    }

    static String denial(int level,int required,int tickets,int cost,int gold,int fallback) {
        if (level<required) return "LEVEL REQUIRED: "+required;
        if (tickets<cost && (fallback<=0 || gold<fallback)) return "YOU NEED TICKETS OR GOLD TO ENTER EVENT!";
        return null;
    }
}
