package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

import static org.junit.Assert.*;

public final class WeatherCycleTest {
    @Test public void cloudsArriveBeforeRainAndRoadDriesAfterItStops() {
        WeatherCycle clock=new WeatherCycle();
        clock.seek(46);
        assertTrue(clock.clouds<.25f);
        assertEquals(0,clock.wet,0);
        clock.seek(90);
        assertTrue(clock.clouds>.8f);
        assertEquals(0,clock.rain,0);
        clock.seek(115);
        assertTrue(clock.rain>.9f);
        assertTrue(clock.wet>.5f);
        clock.seek(174);
        assertEquals(0,clock.rain,0);
        assertTrue(clock.wet>.5f);
        clock.seek(247);
        assertEquals(0,clock.wet,0);
        assertTrue(clock.sun.y<.15f);
        assertTrue(clock.scatter.x>clock.scatter.z);
    }

    @Test public void daylightAndRainAreContinuousIncludingAtWrap() {
        WeatherCycle clock=new WeatherCycle();
        Vector3 sun=new Vector3(clock.sun);
        Vector3 haze=new Vector3(clock.haze);
        float rain=clock.rain, wet=clock.wet;
        for (int i=1;i<=30*WeatherCycle.PERIOD;i++) {
            clock.seek(i/30.0);
            assertEquals(1,clock.sun.len2(),1e-6);
            assertTrue(clock.sun.y>0);
            assertTrue(sun.dst(clock.sun)<.001f);
            assertTrue(haze.dst(clock.haze)<.003f);
            assertTrue(Math.abs(rain-clock.rain)<.005f);
            assertTrue(Math.abs(wet-clock.wet)<.005f);
            assertTrue(clock.rain>=0 && clock.rain<=1 && clock.wet>=0 && clock.wet<=1);
            sun.set(clock.sun);
            haze.set(clock.haze);
            rain=clock.rain;
            wet=clock.wet;
        }
        assertEquals(0,clock.phase,0);
    }

    @Test public void debugSeekAndElapsedTimeAgreeAcrossFrameRates() {
        WeatherCycle actual=new WeatherCycle(), expected=new WeatherCycle();
        expected.seek(104.5);
        for (int fps:new int[]{30,60,120}) {
            actual.seek(WeatherCycle.PERIOD-2.5);
            for (int i=0;i<107*fps;i++) actual.advance(1f/fps);
            assertEquals(expected.phase,actual.phase,1e-6);
            assertEquals(expected.rain,actual.rain,1e-6);
            assertEquals(expected.wet,actual.wet,1e-6);
            assertTrue(expected.sun.epsilonEquals(actual.sun,1e-6f));
        }
    }

    @Test public void pausedOrInvalidStepsLeaveClockAlone() {
        WeatherCycle clock=new WeatherCycle();
        clock.seek(115);
        float phase=clock.phase;
        clock.advance(0);
        clock.advance(-1);
        clock.advance(Float.NaN);
        clock.seek(Float.POSITIVE_INFINITY);
        assertEquals(phase,clock.phase,0);
    }

    @Test public void shadowCacheTracksChangingSunWhenParked() {
        WeatherCycle clock=new WeatherCycle();
        Vector3 sun=new Vector3(clock.sun);
        clock.advance(1f/60);
        assertFalse(DriveLighting.sunMoved(sun,clock.sun));
        clock.advance(5);
        assertTrue(DriveLighting.sunMoved(sun,clock.sun));
    }

    @Test public void dippedLightsRampInForBothStormAndDusk() {
        WeatherCycle clock=new WeatherCycle();
        for (int second:new int[]{0,46,174,300}) {
            clock.seek(second);
            assertEquals(0,clock.headlights,0);
        }
        for (int second:new int[]{115,136,218,247}) {
            clock.seek(second);
            assertEquals(1,clock.headlights,0);
        }
        clock.seek(0);
        for (int i=1;i<=WeatherCycle.PERIOD*30;i++) {
            float previous=clock.headlights;
            clock.seek(i/30.);
            assertTrue(clock.headlights>=0 && clock.headlights<=1);
            assertTrue(Math.abs(clock.headlights-previous)<.01f);
        }
    }
}
