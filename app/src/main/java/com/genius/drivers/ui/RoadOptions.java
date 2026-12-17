package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
import com.genius.drivers.rendering.RoadSettings;

/** Uses the options panel's centred, height-independent coordinate system. */
final class RoadOptions extends SettingsPanel {
    private static final String[] LABELS={"ROAD STYLE","ASPHALT DETAIL","SURFACE WEAR",
            "WET SURFACES","REFLECTIONS","WET GRIP LOSS"};
    private static final String[][] CHOICES={{"STANDARD","REALISTIC"},{"LOW","HIGH"},{"OFF","ON"},
            {"OFF","ON"},{"SKY","LOCAL","FULL"},{"OFF","ON"}};
    private final RoadSettings roads;
    private final Preferences prefs;

    RoadOptions(RoadSettings roads,Preferences prefs) {
        super("ROAD SETTINGS",LABELS,CHOICES);
        this.roads=roads;
        this.prefs=prefs;
        roads.load(prefs);
    }

    @Override boolean available(int row) {
        return row==0 || row==5 || (roads.enabled && (row!=4 || roads.visibleWetness));
    }

    @Override int selection(int row) {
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

    @Override void change(int row,int col) {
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

    @Override String caption() {
        return roads.wetGrip?"RAIN REDUCES GRIP BY UP TO 7% ON ASPHALT":"DRY ASPHALT GRIP IN ALL WEATHER";
    }
}
