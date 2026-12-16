package com.genius.drivers.ui;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class EventMapTest {
    @Test public void displaysTheFirstTickAfterEachMedalCutoff() {
        assertEquals("0:59.99",EventMap.time(5999*.01f));
        assertEquals("1:00.01",EventMap.time(6001*.01f));
        assertEquals("1:30.01",EventMap.time(9001*.01f));
        assertEquals("2:00.01",EventMap.time(12001*.01f));
    }
}
