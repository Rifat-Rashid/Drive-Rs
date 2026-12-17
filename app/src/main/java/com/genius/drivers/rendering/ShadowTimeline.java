package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Matrix4;

/** Two full-resolution samples bracket the weather clock. Reuse the old end
 * point as the next start so even a parked car sees continuous canopy motion. */
final class ShadowTimeline {
    private final double interval;
    final Matrix4 previous=new Matrix4();
    boolean trees;
    int row;
    double time;
    float previousWeight;

    ShadowTimeline(int samplesPerSecond) {
        interval=1.0/samplesPerSecond;
    }

    /** On a true result rasterize the indicated row exactly once, at time.
     * Normal cadence depends on the weather, never the number of cameras or
     * frames. A relocation, streaming change or time jump gets a fresh pose. */
    boolean update(double now,boolean reset,boolean sunMoved) {
        double late=now-time;
        if (late<-WeatherCycle.PERIOD*.5) late+=WeatherCycle.PERIOD;
        if (late>WeatherCycle.PERIOD*.5) late-=WeatherCycle.PERIOD;
        if (!reset && !trees && previousWeight==0 && !sunMoved) return false;
        if (reset || late>=interval || late<-interval || (!trees && late>=0)) {
            time=now;
            row=0;
            previousWeight=0;
            return true;
        }
        if (late>0) {
            time=(time+interval)%WeatherCycle.PERIOD;
            row^=1;
            previousWeight=(float)(1-late/interval);
            return true;
        }
        previousWeight=(float)(-late/interval);
        return false;
    }
}
