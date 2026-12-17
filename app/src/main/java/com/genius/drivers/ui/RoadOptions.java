package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
import com.genius.drivers.rendering.RoadSettings;

/** Uses the options panel's centred, height-independent coordinate system. */
final class RoadOptions {
    private static final String[] LABELS={"ROAD STYLE","ASPHALT DETAIL","SURFACE WEAR",
            "WET SURFACES","REFLECTIONS","WET GRIP LOSS"};
    private static final String[][] CHOICES={{"STANDARD","REALISTIC"},{"LOW","HIGH"},{"OFF","ON"},
            {"OFF","ON"},{"SKY","LOCAL","FULL"},{"OFF","ON"}};
    private static final int LEFT=-32, WIDTH=348, GAP=8, TOP=-235, STEP=68, HEIGHT=54;
    private final RoadSettings roads;
    private final Preferences prefs;
    boolean open;

    RoadOptions(RoadSettings roads,Preferences prefs) {
        this.roads=roads;
        this.prefs=prefs;
        roads.load(prefs);
    }

    private static float width(int row) { return (WIDTH+GAP)/(float)CHOICES[row].length-GAP; }

    private boolean available(int row) {
        return row==0 || row==5 || (roads.enabled && (row!=4 || roads.visibleWetness));
    }

    private int selection(int row) {
        switch (row) {
            case 0: return roads.enabled?1:0;
            case 1: return roads.detail?1:0;
            case 2: return roads.wear?1:0;
            case 3: return roads.visibleWetness?1:0;
            case 4: return roads.reflections;
            case 5: return roads.wetGrip?1:0;
            default: throw new IllegalArgumentException();
        }
    }

    void touch(float x,float y) {
        if (x<LEFT || x>=LEFT+WIDTH || y<TOP || y>=TOP+STEP*LABELS.length || (y-TOP)%STEP>=HEIGHT) return;
        int row=(int)((y-TOP)/STEP);
        float w=width(row);
        int col=(int)((x-LEFT)/(w+GAP));
        if ((x-LEFT)%(w+GAP)>=w || !available(row) || selection(row)==col) return;
        switch (row) {
            case 0: roads.enabled=col==1; break;
            case 1: roads.detail=col==1; break;
            case 2: roads.wear=col==1; break;
            case 3: roads.visibleWetness=col==1; break;
            case 4: roads.reflections=col; break;
            case 5: roads.wetGrip=col==1; break;
        }
        roads.save(prefs);
    }

    void draw(MenuCanvas ui,float x,float y) {
        for (int row=0;row<LABELS.length;row++) {
            float top=y+TOP+STEP*row;
            boolean available=available(row);
            float w=width(row);
            ui.text("title",LABELS[row],x-316,top+HEIGHT/2,24,false,available?.95f:.38f);
            for (int col=0;col<CHOICES[row].length;col++) {
                float left=x+LEFT+col*(w+GAP);
                boolean active=available && col==selection(row);
                if (active) {
                    ui.fill(left,top,w,HEIGHT,.01f,.39f,.54f,1);
                    ui.fill(left,top+HEIGHT-4,w,4,.12f,.86f,1,1);
                } else ui.fill(left,top,w,HEIGHT,.13f,.19f,.24f,available?.95f:.46f);
                ui.text("title",CHOICES[row][col],left+w/2,top+HEIGHT/2,21,true,
                        active?1:available?.78f:.34f);
            }
        }
        ui.text("title",roads.wetGrip?"RAIN REDUCES GRIP BY UP TO 7% ON ASPHALT":"DRY ASPHALT GRIP IN ALL WEATHER",
                x,y+202,18,true,.92f,.52f,.9f,1);
    }
}
