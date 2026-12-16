package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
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
}
