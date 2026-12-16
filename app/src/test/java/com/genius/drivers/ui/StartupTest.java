package com.genius.drivers.ui;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Random;

import static com.genius.drivers.ui.Startup.Action.*;
import static org.junit.Assert.*;

public final class StartupTest {
    private final JsonValue data = new JsonReader().parse(
            "{referenceSize:[2340,1080],videoMargins:[56,64],profileCenterX:96,profileBottom:128,"
            + "profileWidth:500,profileHeight:64,profileLimit:32,profilePrefix:\"PLAYER #\","
            + "profileDigits:5,offlineDelay:5,clips:[0,1,2,3],phoneVideos:[1,0,0,1,1,1,3,3,3],"
            + "iPadVideos:[0,1,2,3,3],labels:{heading:\"ABCDEFGHIJKLMNOPQRST\",title:\"ABCDEFGH\",tap:\"Tap\"},"
            + "animations:{heading:{size:50,delay:0.5,duration:1.5},title:{size:64,delay:2,duration:1.9},"
            + "tap:{size:54,delay:3,duration:1}}}");

    private String saved, pending;
    private int writes;

    private Startup.Session session() {
        Preferences prefs = (Preferences)Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class},(proxy,method,args) -> {
                    if (args!=null) assertEquals("profileName",args[0]);
                    switch (method.getName()) {
                        case "getString": return saved==null ? args[1] : saved;
                        case "putString": pending = (String)args[1]; return proxy;
                        case "flush": saved = pending; writes++; return null;
                        default: throw new AssertionError(method);
                    }
                });
        return new Startup.Session(prefs,data,new Random(0));
    }

    @Test public void bothAspectRatiosMustReachThreeToTwoForTheWideList() {
        assertFalse(Startup.tablet(900,600,1200,800));
        assertTrue(Startup.tablet(899,600,1200,800));
        assertTrue(Startup.tablet(2424,1080,1024,768));
        assertFalse(Startup.tablet(1280,720,2424,1080));
        assertArrayEquals(new int[]{2,4,0,3},weights(false,9));
        assertArrayEquals(new int[]{1,1,1,2},weights(true,5));
    }

    private int[] weights(boolean tablet,int count) {
        int[] entries = new int[4];
        Random sequence = new Random() {
            int i;
            @Override public int nextInt(int bound) { assertEquals(count,bound); return i++; }
        };
        for (int i=0;i<count;i++) entries[Startup.selectClip(data,tablet,sequence).asInt()]++;
        return entries;
    }

    @Test public void videoMatchesWidthWhileFieldUsesGeometricMeanAndBottomAnchor() {
        Startup.Layout phone = new Startup.Layout(data,false,1600);
        phone.size(1280,720);
        assertEquals(642.267f,phone.videoHeight*720,.001f);
        assertTrue(phone.hit(548,605));
        assertTrue(phone.hit(848,642));
        assertFalse(phone.hit(489,624)); // label
        assertFalse(phone.hit(849,624));
        assertFalse(phone.hit(698,643));
        phone.size(2424,1080);
        assertEquals(939.88f,phone.videoHeight*1080,.001f);
        assertTrue(phone.hit(1056,885));
        assertTrue(phone.hit(1564,949));
        assertFalse(phone.hit(1310,884));
        assertFalse(phone.hit(1310,950));
        Startup.Layout tablet = new Startup.Layout(data,true,1600);
        tablet.size(1024,768);
        assertEquals(427.192f,tablet.videoHeight*768,.001f);
        assertTrue(tablet.hit(565,680));
    }

    @Test public void typeOnAndReversePulseFollowTheirOwnDelays() {
        Startup.Caption top = new Startup.Caption(data,"heading");
        Startup.Caption title = new Startup.Caption(data,"title");
        Startup.Caption tap = new Startup.Caption(data,"tap");
        assertEquals("",top.typed(.5f));
        assertEquals(15,top.typed(1.25f).length());
        assertEquals(top.text,top.typed(2));
        assertEquals("",title.typed(2));
        assertEquals("ABCDEF",title.typed(2.95f));
        assertEquals(title.text,title.typed(3.9f));
        assertEquals(0,tap.pulse(2),0);
        assertEquals(.75f,tap.pulse(3.5f),0);
        assertEquals(1,tap.pulse(4),0);
        assertEquals(.75f,tap.pulse(4.5f),0);
        assertEquals(0,tap.pulse(5),0);
        assertEquals(1,tap.pulse(12),0);
    }

    @Test public void earlyTapIsDiscardedAndOnlyTheFirstEligibleReleaseStarts() {
        Startup.Session s = session();
        assertEquals("PLAYER #08975",s.name);
        assertEquals(NONE,s.update(4.75f,true,false,false));
        assertEquals(NONE,s.update(.25f,false,false,false));
        assertNull(saved);
        assertEquals(START,s.update(0,true,false,false));
        assertEquals(s.name,saved);
        assertEquals(NONE,s.update(1,true,false,false));
        assertEquals(1,writes);
        assertEquals(saved,session().name);
    }

    @Test public void leavingTheFieldOrDismissingTheKeyboardNeverStartsTheGame() {
        saved = "Driver";
        Startup.Session s = session();
        assertEquals(NONE,s.update(6,true,true,true));
        assertEquals(NONE,s.update(0,false,false,false));
        assertEquals(EDIT,s.update(0,true,false,true));
        assertEquals(CLOSE_EDITOR,s.update(1,true,false,false));
        s.finishEdit("  First\r\n Last ");
        assertEquals("  First Last ",saved);
        assertEquals(NONE,s.update(0,true,false,false));
        assertEquals(NONE,s.update(0,true,true,false));
        assertEquals(START,s.update(.1f,false,false,false));
        assertEquals(1,writes);
    }

    @Test public void canceledEditKeepsTheProfileAndLongNamesRemainValidUtf16() {
        saved = "Local";
        Startup.Session s = session();
        assertEquals(EDIT,s.update(0,true,false,true));
        s.finishEdit(null);
        assertEquals("Local",s.name);
        assertEquals(0,writes);
        s.update(.1f,false,false,false);
        assertEquals(EDIT,s.update(0,true,false,true));
        String text = "0123456789012345678901234567890";
        s.finishEdit(text+"\ud83d\ude00");
        assertEquals(text,saved);
        s.update(.1f,false,false,false);
        assertEquals(EDIT,s.update(0,true,false,true));
        s.finishEdit(text+"123");
        assertEquals(text+"1",saved);
        assertEquals(saved,session().name);
    }

    @Test public void legacyAndBlankProfilesGenerateFiveIndependentDigits() {
        saved = "PLAYER1";
        Startup.Session s = session();
        assertEquals("PLAYER #08975",s.name);
        assertEquals(0,writes);
        assertEquals(EDIT,s.update(.1f,true,false,true));
        s.finishEdit("    ");
        assertTrue(saved.matches("PLAYER #[0-9]{5}"));
        assertNotEquals("PLAYER #08975",saved);
        assertEquals(saved,session().name);
    }
}
