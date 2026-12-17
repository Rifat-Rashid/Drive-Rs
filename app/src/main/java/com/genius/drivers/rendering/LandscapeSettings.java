package com.genius.drivers.rendering;

import com.badlogic.gdx.Preferences;

/** Visual choices for the streamed landscape. They never participate in physics or traffic. */
public final class LandscapeSettings {
    public static final int LOW=0, MEDIUM=1, HIGH=2;
    public boolean enabled=true, terrain=true, trees=true, wind=true, interaction=true;
    public int grass=HIGH;

    public void load(Preferences prefs) {
        if (prefs==null) return;
        enabled=prefs.getBoolean("realisticLandscape",true);
        terrain=prefs.getBoolean("terrainDetail",true);
        trees=prefs.getBoolean("canopyDetail",true);
        wind=prefs.getBoolean("vegetationWind",true);
        interaction=prefs.getBoolean("grassInteraction",true);
        grass=Math.max(LOW,Math.min(HIGH,prefs.getInteger("grassQuality",HIGH)));
    }

    public void save(Preferences prefs) {
        if (prefs==null) return;
        prefs.putBoolean("realisticLandscape",enabled).putBoolean("terrainDetail",terrain)
                .putBoolean("canopyDetail",trees).putBoolean("vegetationWind",wind)
                .putBoolean("grassInteraction",interaction).putInteger("grassQuality",grass).flush();
    }
}
