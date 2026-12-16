package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class StreetLightsTest {
    @Test public void oneSourcePerDownwardDiffuser() {
        float[] vertices=new float[4*9];
        for (int i=0;i<4;i++) {
            vertices[9*i]=(i&1)*4-5;
            vertices[9*i+1]=12;
            vertices[9*i+2]=(i>>1)-9;
            vertices[9*i+4]=-1;
            vertices[9*i+6]=(i&1);
            vertices[9*i+7]=.5f;
        }
        short[] indices={0,2,1,2,3,1};
        assertArrayEquals(new float[]{-3,12,-8.5f},StreetLights.extract(StreetLights.RECT,vertices,indices),0);
        assertNull(StreetLights.extract(0,vertices,indices));
        for (int i=0;i<4;i++) vertices[9*i+4]=1;
        assertNull(StreetLights.extract(StreetLights.RECT,vertices,indices));
    }

    @Test public void cityMastAndSignalsAreNotEmitters() {
        float[] vertices=new float[27];
        short[] indices={0,1,2,1,2,0};
        for (int i=0;i<3;i++) vertices[9*i+4]=-1;
        assertNull(StreetLights.extract(StreetLights.CITY,vertices,indices));
        for (int i=0;i<3;i++) {
            vertices[9*i+6]=.54f;
            vertices[9*i+7]=.475f;
        }
        assertEquals(3,StreetLights.extract(StreetLights.CITY,vertices,indices).length);
    }

    @Test public void lightsFadeWithNightAcrossWeatherWrap() {
        WeatherCycle clock=new WeatherCycle();
        clock.seek(247);
        assertEquals(1,clock.night,0);
        for (int i=0;i<=300;i++) {
            clock.seek(i);
            assertTrue(clock.night>=0 && clock.night<=clock.headlights);
            if (i<=215 || i==300) assertEquals(0,clock.night,0);
            if (i>=243 && i<=269) assertEquals(1,clock.night,0);
        }
    }
}
