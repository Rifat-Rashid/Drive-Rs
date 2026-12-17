package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
import com.genius.drivers.rendering.RoadSettings;
import com.genius.drivers.rendering.LandscapeSettings;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public final class OptionsMenuTest {
    @Test public void scaledButtonsMatchTheirLabels() {
        for (int[] viewport:new int[][]{{1280,720},{2560,1440},{2424,1080},{1024,768}}) {
            float w=viewport[0],h=viewport[1],s=Math.min(w/1280,h/720);
            for (int i=0;i<7;i++) {
                float y=h/2+(-208+68*i)*s;
                assertEquals(i*2,OptionsMenu.hit(w/2+71*s,y,w,h));
                assertEquals(i*2+1,OptionsMenu.hit(w/2+221*s,y,w,h));
                assertEquals(-1,OptionsMenu.hit(w/2+146*s,y,w,h));
                assertEquals(-1,OptionsMenu.hit(w/2+71*s,y+36*s,w,h));
            }
            assertEquals(14,OptionsMenu.hit(w/2,h/2+269*s,w,h));
            assertEquals(14,OptionsMenu.hit(w/2+284*s,h/2-280*s,w,h));
            assertEquals(-1,OptionsMenu.hit(w/2-281*s,h/2-280*s,w,h));
        }
    }

    @Test public void rearViewStartsOnAndPersistsIndependently() {
        Map<String,Boolean> stored=new HashMap<>(),pending=new HashMap<>();
        stored.put("minimap",false);
        stored.put("enhanced",true);
        Preferences prefs=(Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class},(proxy,method,args)->{
                    switch (method.getName()) {
                        case "getBoolean": return stored.getOrDefault(args[0],(Boolean)args[1]);
                        case "getInteger": return args[1];
                        case "putBoolean": pending.put((String)args[0],(Boolean)args[1]); return proxy;
                        case "flush": stored.putAll(pending); pending.clear(); return null;
                        default: throw new AssertionError(method);
                    }
                });
        OptionsMenu first=new OptionsMenu(null,null,null,prefs);
        assertTrue(first.mirrorEnabled());
        assertTrue(first.freeCamera());
        assertFalse(first.select(OptionsMenu.hit(1146,1120,2560,1440)));
        assertTrue(new OptionsMenu(null,null,null,prefs).cockpit());
        assertFalse(first.freeCamera());
        assertFalse(first.select(OptionsMenu.hit(711,560,1280,720)));
        assertFalse(first.freeCamera());
        assertFalse(first.select(OptionsMenu.hit(711,492,1280,720)));
        assertFalse(first.mirrorEnabled());
        assertEquals(Boolean.FALSE,stored.get("mirror"));
        OptionsMenu restored=new OptionsMenu(null,null,null,prefs);
        assertFalse(restored.mirrorEnabled());
        assertFalse(restored.freeCamera());
        assertFalse(restored.minimapEnabled());
        assertTrue(restored.enhancedGraphics());
        assertFalse(restored.select(OptionsMenu.hit(1544,738,2424,1080)));
        assertTrue(restored.mirrorEnabled());
        assertEquals(Boolean.TRUE,stored.get("mirror"));
        assertEquals(Boolean.FALSE,stored.get("minimap"));
        assertEquals(Boolean.TRUE,stored.get("enhanced"));
        assertTrue(restored.select(OptionsMenu.hit(640,629,1280,720)));
        assertFalse(restored.select(8));
        assertFalse(new OptionsMenu(null,null,null,prefs,true).enhancedGraphics());
        assertFalse(restored.select(9));
        assertTrue(new OptionsMenu(null,null,null,prefs).enhancedGraphics());
    }

    @Test public void weatherPreviewHonorsLiveGraphicsSelectionWithoutSaving() {
        OptionsMenu menu=new OptionsMenu(null,null,null,null,true);
        assertTrue(menu.enhancedGraphics());
        assertFalse(menu.select(OptionsMenu.hit(1422,848,2560,1440)));
        assertFalse(menu.enhancedGraphics());
        assertTrue(menu.mirrorEnabled());
        assertTrue(menu.minimapEnabled());
        assertFalse(menu.select(OptionsMenu.hit(1722,848,2560,1440)));
        assertTrue(menu.enhancedGraphics());
        assertFalse(new OptionsMenu(null,null,null,null).enhancedGraphics());
    }

    @Test public void cockpitIsExclusiveToEnhancedAndReleasesOrbitOnSelection() {
        OptionsMenu menu=new OptionsMenu(null,null,null,null);
        int cockpit=OptionsMenu.hit(1146,1120,2560,1440);
        assertFalse(menu.select(cockpit));
        assertFalse(menu.cockpit());
        assertTrue(menu.freeCamera());
        menu.select(9);
        menu.select(cockpit);
        assertTrue(menu.cockpit());
        assertFalse(menu.freeCamera());
        menu.select(13);
        assertFalse(menu.cockpit());
        assertTrue(menu.freeCamera());
        menu.select(cockpit);
        menu.select(8);
        assertFalse(menu.cockpit());
        assertTrue(menu.freeCamera());
        menu.select(9);
        assertFalse(menu.cockpit());
    }

    @Test public void rearViewAlsoWorksWithoutAProfile() {
        OptionsMenu menu=new OptionsMenu(null,null,null,null);
        assertTrue(menu.mirrorEnabled());
        assertFalse(menu.select(OptionsMenu.hit(711,492,1280,720)));
        assertFalse(menu.mirrorEnabled());
        assertTrue(menu.minimapEnabled());
        assertFalse(menu.enhancedGraphics());
        menu.dispose();
    }

    @Test public void menuHeaderIsIndependentOfTheDailyCardAndTrackPanel() {
        assertEquals(MenuLayout.OPTIONS,MenuLayout.hit(1790,52,1350,0,0));
        assertEquals(MenuLayout.DAILY,MenuLayout.hit(1790,187,1350,0,0));
        assertEquals(MenuLayout.NONE,MenuLayout.hit(1790,52,1350,0,3));
    }

    @Test public void roadOptionsRequireEnhancedAndReturnToTheFirstPageOnBack() {
        for (int[] viewport:new int[][]{{1280,720},{2424,1080},{1024,768}}) {
            float w=viewport[0],h=viewport[1],s=Math.min(w/1280,h/720);
            RoadSettings roads=new RoadSettings();
            OptionsMenu menu=new OptionsMenu(null,null,null,null,false,roads);
            assertFalse(menu.touch(w/2-226*s,h/2-296*s,w,h));
            assertFalse(menu.backToOptions());
            menu.select(9);
            assertFalse(menu.touch(w/2-226*s,h/2-296*s,w,h));
            assertFalse(menu.touch(w/2+38*s,h/2-208*s,w,h));
            assertFalse(roads.enabled);
            assertFalse(menu.touch(w/2,h/2+285*s,w,h));
            assertFalse(menu.backToOptions());
            assertTrue(menu.touch(w/2,h/2+285*s,w,h));
            menu.touch(w/2-226*s,h/2-296*s,w,h);
            assertTrue(menu.touch(w/2+284*s,h/2-296*s,w,h));
            assertFalse(menu.backToOptions());
            menu.touch(w/2-226*s,h/2-296*s,w,h);
            assertTrue(menu.backToOptions());
        }
    }

    @Test public void enhancedStartsWithSceneryAndKeepsAsphaltIndependent() {
        for (int[] viewport:new int[][]{{1280,720},{2560,1440},{2424,1080},{1024,768}}) {
            float w=viewport[0],h=viewport[1],s=Math.min(w/1280,h/720);
            RoadSettings roads=new RoadSettings();
            LandscapeSettings landscape=new LandscapeSettings();
            OptionsMenu menu=new OptionsMenu(null,null,null,null,false,roads,landscape);
            assertFalse(menu.touch(w/2+165*s,h/2-296*s,w,h));
            assertFalse(menu.backToOptions());
            menu.select(9);
            assertTrue(landscape.enabled && landscape.terrain && landscape.trees
                    && landscape.wind && landscape.interaction);
            assertEquals(LandscapeSettings.HIGH,landscape.grass);
            assertFalse(menu.touch(w/2+165*s,h/2-296*s,w,h));
            menu.touch(w/2+50*s,h/2-208*s,w,h);
            assertFalse(landscape.enabled);
            menu.touch(w/2+50*s,h/2-72*s,w,h);
            assertEquals(LandscapeSettings.HIGH,landscape.grass);
            assertTrue(roads.enabled);
            menu.touch(w/2+230*s,h/2-208*s,w,h);
            menu.touch(w/2+142*s,h/2-72*s,w,h);
            assertEquals(LandscapeSettings.MEDIUM,landscape.grass);
            for(int row=1;row<6;row++) menu.touch(w/2+40*s,h/2+(-208+row*68)*s,w,h);
            assertEquals(LandscapeSettings.LOW,landscape.grass);
            assertFalse(landscape.terrain || landscape.trees || landscape.wind || landscape.interaction);
            assertTrue(roads.enabled && roads.wear && roads.visibleWetness && roads.wetGrip && roads.detail);
            assertTrue(menu.backToOptions());
            menu.touch(w/2-226*s,h/2-296*s,w,h);
            menu.touch(w/2+40*s,h/2-208*s,w,h);
            assertFalse(roads.enabled);
            assertTrue(landscape.enabled);
        }
    }

    @Test public void roadStyleAndWeatherChoicesAreIndependentAndPersist() {
        Map<String,Object> stored=new HashMap<>(),pending=new HashMap<>();
        Preferences prefs=(Preferences)Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class},(proxy,method,args)->{
                    switch (method.getName()) {
                        case "getInteger":
                        case "getBoolean": return stored.getOrDefault(args[0],args[1]);
                        case "putInteger":
                        case "putBoolean": pending.put((String)args[0],args[1]); return proxy;
                        case "flush": stored.putAll(pending); pending.clear(); return null;
                        default: throw new AssertionError(method);
                    }
                });
        RoadSettings roads=new RoadSettings();
        RoadOptions page=new RoadOptions(roads,prefs);
        assertTrue(roads.enabled && roads.detail && roads.wear && roads.visibleWetness && roads.wetGrip);
        assertEquals(RoadSettings.FULL,roads.reflections);
        page.touch(141,-208); // Gap between Standard and Realistic
        page.touch(24,-174);  // Space between rows
        assertTrue(stored.isEmpty());
        page.touch(24,-208);
        page.touch(24,-140);
        page.touch(24,-72);
        page.touch(24,-4);
        page.touch(24,64);
        assertTrue(roads.detail && roads.wear && roads.visibleWetness);
        assertEquals(RoadSettings.FULL,roads.reflections);
        page.touch(24,132);
        assertFalse(roads.wetGrip);
        page.touch(230,-208);
        page.touch(24,-140);
        page.touch(24,-72);
        page.touch(24,64);
        assertEquals(RoadSettings.SKY,roads.reflections);
        page.touch(142,64);
        page.touch(24,-4);
        page.touch(270,64); // Hidden reflections should retain the previous selection.
        RoadSettings restored=new RoadSettings();
        RoadOptions reloaded=new RoadOptions(restored,prefs);
        assertTrue(restored.enabled);
        assertFalse(restored.detail);
        assertFalse(restored.wear);
        assertFalse(restored.visibleWetness);
        assertFalse(restored.wetGrip);
        assertEquals(RoadSettings.LOCAL,restored.reflections);
        reloaded.touch(230,-4);
        reloaded.touch(270,64);
        assertTrue(restored.visibleWetness);
        assertEquals(RoadSettings.FULL,restored.reflections);
        assertFalse(restored.wetGrip);
    }
}
