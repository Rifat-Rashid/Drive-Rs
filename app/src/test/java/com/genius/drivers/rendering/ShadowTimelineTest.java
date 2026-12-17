package com.genius.drivers.rendering;

import static org.junit.Assert.*;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

public final class ShadowTimelineTest {
    @Test public void everyFrameInterpolatesToTheCurrentTimeEvenAcrossMidnight() {
        for (int fps:new int[]{30,60,120}) for (int rate:new int[]{12,4}) {
            WeatherCycle clock=new WeatherCycle();
            clock.seek(WeatherCycle.PERIOD-.38);
            ShadowTimeline frames=new ShadowTimeline(rate);
            double[] rows={Double.NaN,Double.NaN};
            assertTrue(frames.update(clock.time(),true,false));
            frames.trees=true;
            rows[frames.row]=clock.time();
            int captures=0;
            for (int i=0;i<3*fps;i++) {
                clock.advance(1f/fps);
                int old=frames.row;
                if (frames.update(clock.time(),false,true)) {
                    assertEquals(1-old,frames.row);
                    rows[frames.row]=frames.time;
                    captures++;
                }
                double from=rows[1-frames.row],to=rows[frames.row];
                if (to<from) to+=WeatherCycle.PERIOD;
                double expected=clock.time();
                if (expected<from) expected+=WeatherCycle.PERIOD;
                assertTrue(frames.previousWeight>=0 && frames.previousWeight<=1);
                assertEquals(expected,to+(from-to)*frames.previousWeight,1e-7);
            }
            assertTrue(captures>=3*rate && captures<=3*rate+1);
        }
    }

    @Test public void pausedClockKeepsBothSamplesAndEmptySceneryRetainsTheOldCache() {
        ShadowTimeline frames=new ShadowTimeline(12);
        assertTrue(frames.update(20,true,false));
        assertFalse(frames.update(20.5,false,false));
        assertTrue(frames.update(21,false,true));
        frames.trees=true;
        assertFalse(frames.update(21,false,false));
        assertTrue(frames.update(21.02,false,false));
        int row=frames.row;
        float weight=frames.previousWeight;
        assertEquals(.76f,weight,1e-6f);
        for (int i=0;i<100;i++) {
            assertFalse(frames.update(21.02,false,false));
            assertEquals(row,frames.row);
            assertEquals(weight,frames.previousWeight,1e-6f);
        }
        assertFalse(frames.update(21.057,false,false));
        assertEquals(.316f,frames.previousWeight,1e-6f);
    }

    @Test public void relocationAndClockJumpsDiscardUnrelatedShadowsWithoutReplayingMissedFrames() {
        ShadowTimeline frames=new ShadowTimeline(4);
        frames.trees=true;
        assertTrue(frames.update(5,true,false));
        assertTrue(frames.update(5.025,false,false));
        assertEquals(.9f,frames.previousWeight,1e-6f);
        for (double now:new double[]{5.04,5.9,1}) {
            assertTrue(frames.update(now,now==5.04,false));
            assertEquals(now,frames.time,0);
            assertEquals(0,frames.previousWeight,0);
            assertFalse(frames.update(now,false,false));
        }
    }

    @Test public void forecastMatchesLiveAndFixedRainWithoutMovingTheGameplayClock() {
        WeatherCycle live=new WeatherCycle(), preview=new WeatherCycle();
        live.seek(107);
        Vector3 sun=new Vector3(live.sun);
        live.shadowSample(preview,107.25);
        assertEquals(107,live.time(),0);
        assertEquals(sun,live.sun);
        live.advance(.25f);
        assertEquals(live.sun,preview.sun);
        assertEquals(live.storm,preview.storm,0);
        assertEquals(live.rain,preview.rain,0);
        assertEquals(live.phase,preview.phase,0);

        live.animateRain(.25f);
        live.shadowSample(preview,107.75);
        assertEquals(live.sun,preview.sun);
        assertEquals(live.storm,preview.storm,0);
        assertEquals(live.rain,preview.rain,0);
        assertTrue(preview.phase>live.phase);
        live.animateRain(.25f);
        assertEquals(live.phase,preview.phase,0);
        live.advance(.25f);
        live.shadowSample(preview,108.25);
        assertNotEquals(live.sun,preview.sun);
    }
}
