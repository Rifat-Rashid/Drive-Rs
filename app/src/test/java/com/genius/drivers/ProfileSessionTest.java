package com.genius.drivers;

import com.badlogic.gdx.Preferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ProfileSessionTest {
    private final Map<String,Object> store=new HashMap<>();

    private ProfileSession launch() {
        Map<String,Object> changes=new HashMap<>();
        Preferences save=(Preferences)Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class},(p,method,a)->{
                    switch (method.getName()) {
                        case "contains": return store.containsKey(a[0]);
                        case "getInteger":
                        case "getBoolean": return store.getOrDefault(a[0],a[1]);
                        case "putInteger":
                        case "putBoolean": changes.put((String)a[0],a[1]); return p;
                        case "flush": store.putAll(changes); changes.clear(); return null;
                        default: throw new AssertionError(method);
                    }
                });
        return new ProfileSession(save);
    }

    @Test public void firstSessionAndGaragePromptsAreIndependent() {
        ProfileSession fresh=launch();
        assertTrue(fresh.firstPlay);
        assertFalse(fresh.awarded());
        assertFalse(fresh.chosePhysics());
        assertFalse(fresh.choseControls());
        store.put("credits",5000);
        fresh.starterShown();
        fresh.physics(2);
        ProfileSession returning=launch();
        assertFalse(returning.firstPlay);
        assertEquals(2,store.get("sessions"));
        assertEquals(5000,store.get("credits"));
        assertTrue(returning.awarded());
        assertTrue(returning.chosePhysics());
        assertFalse(returning.choseControls());
        assertEquals(2,returning.mode());
        returning.controls(false);
        assertTrue(launch().choseControls());
        assertEquals(false,store.get("tilt"));
    }

    @Test public void earlierSaveSkipsSetupAndKeepsItsChoices() {
        store.put("car","owned");
        store.put("mode",0);
        store.put("tilt",true);
        store.put("credits",278);
        ProfileSession previous=launch();
        assertFalse(previous.firstPlay);
        assertTrue(previous.awarded());
        assertTrue(previous.chosePhysics());
        assertTrue(previous.choseControls());
        assertEquals("owned",store.get("car"));
        assertEquals(0,previous.mode());
        assertEquals(true,store.get("tilt"));
        assertEquals(278,store.get("credits"));
        assertFalse(launch().firstPlay);
    }

    @Test public void earlierHangarVisitIsEnoughToMigrateWithoutDriving() {
        store.put("music.count",1);
        assertFalse(launch().firstPlay);
        assertTrue(launch().awarded());
        assertFalse(store.containsKey("credits"));
    }

    @Test public void closingDuringTheIntroDoesNotGrantAnyAwards() {
        assertTrue(launch().firstPlay);
        ProfileSession resumed=launch();
        assertFalse(resumed.firstPlay);
        assertFalse(resumed.awarded());
        assertFalse(resumed.chosePhysics());
        assertFalse(resumed.choseControls());
    }

    @Test public void badSavedModeCannotIndexTheControllerEnum() {
        store.put("mode",99);
        assertEquals(1,launch().mode());
    }
}
