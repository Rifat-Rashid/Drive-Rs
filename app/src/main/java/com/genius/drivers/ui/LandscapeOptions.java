package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
import com.genius.drivers.rendering.LandscapeSettings;

final class LandscapeOptions extends SettingsPanel {
    private static final String[] LABELS={"LANDSCAPE","TERRAIN","GRASS","TREES","WIND","GRASS BENDING"};
    private static final String[][] CHOICES={{"STANDARD","REALISTIC"},{"STANDARD","DETAILED"},
            {"LOW","MEDIUM","HIGH"},{"STANDARD","DETAILED"},{"OFF","ON"},{"OFF","ON"}};
    private final LandscapeSettings landscape;
    private final Preferences prefs;

    LandscapeOptions(LandscapeSettings landscape,Preferences prefs) {
        super("SCENERY",LABELS,CHOICES);
        this.landscape=landscape;
        this.prefs=prefs;
        landscape.load(prefs);
    }

    @Override boolean available(int row) { return row==0 || landscape.enabled; }

    @Override int selection(int row) {
        switch (row) {
            case 0: return landscape.enabled?1:0;
            case 1: return landscape.terrain?1:0;
            case 2: return landscape.grass;
            case 3: return landscape.trees?1:0;
            case 4: return landscape.wind?1:0;
            case 5: return landscape.interaction?1:0;
            default: throw new IllegalArgumentException();
        }
    }

    @Override void change(int row,int col) {
        switch (row) {
            case 0: landscape.enabled=col==1; break;
            case 1: landscape.terrain=col==1; break;
            case 2: landscape.grass=col; break;
            case 3: landscape.trees=col==1; break;
            case 4: landscape.wind=col==1; break;
            case 5: landscape.interaction=col==1; break;
        }
        landscape.save(prefs);
    }

    @Override String caption() {
        return landscape.enabled?"GRASS QUALITY SETS DENSITY AND DRAW DISTANCE":"STANDARD KEEPS YOUR ROAD SETTINGS";
    }
}
