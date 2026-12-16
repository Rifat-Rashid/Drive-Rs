package com.genius.drivers.physics;

import org.junit.Test;

import static org.junit.Assert.*;

public final class RoadGripTest {
    @Test public void dryDampAndSoaked() {
        assertEquals(1f, RoadGrip.scale(0), 0);
        assertEquals(.985f, RoadGrip.scale(.075f), .000001f);
        assertEquals(.97f, RoadGrip.scale(.15f), .000001f);
        assertEquals(.95f, RoadGrip.scale(.575f), .000001f);
        assertEquals(.93f, RoadGrip.scale(1), 0);
        assertEquals(.93f, RoadGrip.scale(1.2f), 0);
        assertEquals(1f, RoadGrip.scale(Float.NaN), 0);
    }

    @Test public void continuousThroughDryingAndRain() {
        float previous = 1;
        for (int n = 1; n <= 1000; ++n) {
            float next = RoadGrip.scale(n * .001f);
            assertTrue(next <= previous && previous - next < .00021f);
            previous = next;
        }
    }
}
