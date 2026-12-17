package com.genius.drivers.rendering;

import com.badlogic.gdx.Preferences;

/** Enhanced display choices and the independent, pre-existing rain grip response. */
public final class RoadSettings {
    public static final int SKY=0, LOCAL=1, FULL=2;
    public boolean enabled=true, detail=true, wear=true, visibleWetness=true, wetGrip=true;
    public int reflections=FULL;

    public void load(Preferences prefs) {
        if (prefs==null) return;
        enabled=prefs.getBoolean("realisticRoads",true);
        detail=prefs.getBoolean("roadDetail",true);
        wear=prefs.getBoolean("roadWear",true);
        visibleWetness=prefs.getBoolean("roadWetness",true);
        wetGrip=prefs.getBoolean("roadWetGrip",true);
        reflections=Math.max(SKY,Math.min(FULL,prefs.getInteger("roadReflections",FULL)));
    }

    public void save(Preferences prefs) {
        if (prefs==null) return;
        prefs.putBoolean("realisticRoads",enabled).putBoolean("roadDetail",detail)
                .putBoolean("roadWear",wear).putBoolean("roadWetness",visibleWetness)
                .putBoolean("roadWetGrip",wetGrip).putInteger("roadReflections",reflections).flush();
    }

    // Keep visual quality and wetness controls out of the tire model.
    float gripWetness(boolean enhanced,float wetness) {
        return enhanced && wetGrip ? wetness : 0;
    }
}
