package com.genius.drivers.ui;

/** The two Enhanced settings pages share both the layout and the touch targets. */
abstract class SettingsPanel {
    private static final int LEFT=-32, WIDTH=348, GAP=8, TOP=-235, STEP=68, HEIGHT=54;
    final String title;
    private final String[] labels;
    private final String[][] choices;

    SettingsPanel(String title,String[] labels,String[][] choices) {
        this.title=title;
        this.labels=labels;
        this.choices=choices;
    }

    abstract boolean available(int row);
    abstract int selection(int row);
    abstract void change(int row,int col);
    abstract String caption();

    private float width(int row) { return (WIDTH+GAP)/(float)choices[row].length-GAP; }

    void touch(float x,float y) {
        if (x<LEFT || x>=LEFT+WIDTH || y<TOP || y>=TOP+STEP*labels.length || (y-TOP)%STEP>=HEIGHT) return;
        int row=(int)((y-TOP)/STEP);
        float w=width(row);
        int col=(int)((x-LEFT)/(w+GAP));
        if ((x-LEFT)%(w+GAP)>=w || !available(row) || selection(row)==col) return;
        change(row,col);
    }

    void draw(MenuCanvas ui,float x,float y) {
        for (int row=0;row<labels.length;row++) {
            float top=y+TOP+STEP*row;
            boolean available=available(row);
            float w=width(row);
            ui.text("title",labels[row],x-316,top+HEIGHT/2,24,false,available?.95f:.38f);
            for (int col=0;col<choices[row].length;col++) {
                float left=x+LEFT+col*(w+GAP);
                boolean active=available && col==selection(row);
                if (active) {
                    ui.fill(left,top,w,HEIGHT,.01f,.39f,.54f,1);
                    ui.fill(left,top+HEIGHT-4,w,4,.12f,.86f,1,1);
                } else ui.fill(left,top,w,HEIGHT,.13f,.19f,.24f,available?.95f:.46f);
                ui.text("title",choices[row][col],left+w/2,top+HEIGHT/2,21,true,
                        active?1:available?.78f:.34f);
            }
        }
        ui.text("title",caption(),
                x,y+202,18,true,.92f,.52f,.9f,1);
    }
}
