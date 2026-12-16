package com.genius.drivers.rendering;

import com.badlogic.gdx.utils.JsonReader;
import org.junit.Test;

import static org.junit.Assert.*;

public final class MenuLightTest {
    private static final String RGB = "[0,0,0,0,65535,1,0.5,0.25]";
    private static final String LEVEL = "[0,0,0,0,24,1,0,0]";
    private final MenuLight light = new MenuLight(new JsonReader().parse(
            "{hour:9,minute:0,day:40,night:6,sunAngle:45,sunTilt:45,revolution:69,offset:100,"
            + "sky:"+RGB+",equator:"+RGB+",sun:"+RGB+",ground:"+RGB+",ambient:"+LEVEL
            + ",reflection:"+LEVEL+",power:"+LEVEL+",ambientScale:1.1,sunScale:1.22,reflectionScale:1.5}"));

    @Test public void clockRateChangesAtEightAndTwentyTwo() {
        assertEquals(9,light.hour);
        light.setTime(7,59);
        light.advance(1);
        assertEquals(8,light.hour);
        light.advance(60);
        assertEquals(8,light.hour);
        light.setTime(21,59);
        light.advance(4);
        assertEquals(22,light.hour);
        light.advance(31);
        assertEquals(23,light.hour);
        light.advance(31);
        assertEquals(0,light.hour);
        assertEquals(0,light.power,0);
    }

    @Test public void noonGradientsAndCurvesHaveIndependentScales() {
        light.setTime(12,0);
        assertArrayEquals(new float[]{.55f,.275f,.1375f},light.sky,.00001f);
        assertArrayEquals(light.sky,light.ground,0);
        assertArrayEquals(light.sky,light.equator,0);
        assertEquals(.5f,light.sun[0],.00001f);
        assertEquals(.61f,light.power,.00001f);
        assertEquals(.75f,light.reflection,.00001f);
        assertEquals(.55f,light.ambient,.00001f);
        float length = 0;
        for (float d : light.direction) length += d*d;
        assertEquals(1f,length,.00001f);
    }

    @Test public void cubicKeysUseIncomingAndOutgoingSlopesInHours() {
        float[] keys = {2,1,0,2,4,5,0,0};
        assertEquals(1,MenuLight.curve(keys,0),0);
        assertEquals(3.5f,MenuLight.curve(keys,3),0);
        assertEquals(5,MenuLight.curve(keys,7),0);
    }
}
