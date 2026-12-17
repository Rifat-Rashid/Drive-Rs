package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class RoadSettingsTest {
    @Test public void onlyTheSeparatePhysicsSwitchAndGraphicsModeAffectRainGrip() {
        RoadSettings roads=new RoadSettings();
        for (int mask=0;mask<16;mask++) {
            roads.enabled=(mask&1)!=0;
            roads.detail=(mask&2)!=0;
            roads.wear=(mask&4)!=0;
            roads.visibleWetness=(mask&8)!=0;
            for (roads.reflections=0;roads.reflections<=RoadSettings.FULL;roads.reflections++) {
                for (float wet:new float[]{0,.075f,.15f,.55f,1}) {
                    roads.wetGrip=true;
                    assertEquals(wet,roads.gripWetness(true,wet),0);
                    assertEquals(0,roads.gripWetness(false,wet),0);
                    roads.wetGrip=false;
                    assertEquals(0,roads.gripWetness(true,wet),0);
                }
            }
        }
    }
}
