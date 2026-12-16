package com.genius.drivers.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CityHudTest {
    @Test public void resultHasTwoIndependentActions() {
        assertEquals(CityHud.Action.RETRY,CityHud.hit(630,462,720,true));
        assertEquals(CityHud.Action.NONE,CityHud.hit(630,462,720,false));
        assertEquals(CityHud.Action.CONTINUE,CityHud.hit(640,541,720,false));
        assertEquals(CityHud.Action.NONE,CityHud.hit(1130,462,720,true));
        assertEquals(CityHud.Action.NONE,CityHud.hit(646,365,720,true));
    }

    @Test public void clockTruncatesFractionalMilliseconds() {
        assertEquals("00:00:000",CityHud.clock(0));
        assertEquals("00:00:009",CityHud.clock(.0099f));
        assertEquals("00:22:866",CityHud.clock(22.8665f));
        assertEquals("01:03:500",CityHud.clock(63.5f));
    }
}
