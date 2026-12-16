package com.genius.drivers.ui;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class GarageTipTest {
    // Synthetic strings keep the private localization and fonts out of the JVM tests.
    private static JsonValue content() {
        return new JsonReader().parse("{heading:ABC,centers:[-20,0,20],lineHeight:40,"
                + "tips:[{title:X,lines:[A,B]},{title:Y,lines:[C,D]}],choices:[0,1,0,0]}");
    }

    private static GarageTip makeTip() {
        return new GarageTip(content(), new Random(17));
    }

    @Test public void firstVisitWaitsFifteenSecondsAndOnlySlidesOnce() {
        GarageTip tip = makeTip();
        tip.advance(30);
        assertEquals(-1, tip.selected());
        tip.reset(false);
        tip.advance(15);
        assertEquals(-1400, tip.offset(), 0);
        tip.advance(.25f);
        assertEquals(-1020.5f, tip.offset(), 0);
        tip.advance(.25f);
        assertEquals(-894, tip.offset(), 0);
        tip.advance(6);
        assertEquals(-894, tip.offset(), 0);
        tip.advance(.25f);
        assertEquals(-1020.5f, tip.offset(), 0);
        tip.advance(.25f);
        assertEquals(-1400, tip.offset(), 0);
        tip.advance(60);
        assertEquals(-1400, tip.offset(), 0);
    }

    @Test public void laterVisitRestartsTheClockAndUsesTwoSeconds() {
        GarageTip tip = makeTip();
        tip.reset(false);
        tip.advance(16);
        assertEquals(-894, tip.offset(), 0);
        tip.reset(true);
        tip.advance(2);
        assertEquals(-1400, tip.offset(), 0);
        tip.advance(.125f);
        assertEquals(-1178.625f, tip.offset(), 0);
        tip.advance(0);
        assertEquals(-1178.625f, tip.offset(), 0);
        tip.advance(.375f);
        assertEquals(-894, tip.offset(), 0);
        tip.advance(9);
        assertEquals(-1400, tip.offset(), 0);
    }

    @Test public void resetSamplesSceneSlotsIncludingRepeatsOnlyOnce() {
        Random expected = new Random(17);
        GarageTip tip = makeTip();
        int[] choices = {0, 1, 0, 0};
        for (int i = 0; i < 32; i++) {
            int id = choices[expected.nextInt(choices.length)];
            tip.reset(true);
            assertEquals(id, tip.selected());
            tip.advance(4);
            assertEquals(id, tip.selected());
            tip.advance(7);
            assertEquals(id, tip.selected());
        }
    }

    @Test public void invalidSceneSlotAndInconsistentHeadingFailAtLoad() {
        JsonValue slots = content();
        slots.get("choices").get(0).set(2L, null);
        assertThrows(IllegalArgumentException.class, () -> new GarageTip(slots, new Random()));
        JsonValue label = content();
        label.get("centers").remove(1);
        assertThrows(IllegalArgumentException.class, () -> new GarageTip(label, new Random()));
    }
}
