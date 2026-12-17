package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;

/**
 * Art direction for Enhanced driving. One clock feeds all cameras and shadow passes.
 * The driving simulation samples wet pavement separately from visible rainfall.
 */
final class WeatherCycle {
    static final int PERIOD = 300;

    private static final class Key {
        final int second;
        final float azimuth, elevation, clouds, storm, rain, wet;
        final int zenith, haze, scatter;

        Key(int second, float azimuth, float elevation, float clouds, float storm, float rain,
            float wet, int zenith, int haze, int scatter) {
            this.second=second;
            this.azimuth=azimuth;
            this.elevation=elevation;
            this.clouds=clouds;
            this.storm=storm;
            this.rain=rain;
            this.wet=wet;
            this.zenith=zenith;
            this.haze=haze;
            this.scatter=scatter;
        }
    }

    // Time in seconds, sun angles in degrees, four fractions, then display-space RGB.
    // Wet pavement lingers as the shower lifts. Keep a visible sun above the skyline.
    private static final Key[] KEYS = {
        //         az   el   cloud   storm  rain   wet    zenith    haze      solar haze
        new Key( 0,30,  12,  .34f,   .00f,  0,     0,     0x114da7, 0xa1c8ed, 0xffbd79),
        new Key(46,38,  27,  .18f,   .00f,  0,     0,     0x0b60bb, 0xb0dbf6, 0xfff3d9),
        new Key(85,36,  23,  .86f,   .52f,  0,     0,     0x325279, 0xabc0d4, 0xe3dfd6),
        new Key(96,35,  21,  .95f,   .76f,  0,     0,     0x2e455f, 0x97aebf, 0xc5cfd9),
        new Key(111,33, 19,  1,     1,     1,     .72f,  0x253954, 0x8298aa, 0xa1b5c6),
        new Key(136,30, 18,  1,     .97f,  .92f,  1,     0x223852, 0x8096a9, 0xabbdc7),
        new Key(153,28, 16,  .82f,   .58f,  0,     .96f,  0x335784, 0xa1b6cd, 0xffdeb0),
        new Key(174,24, 13,  .43f,   .05f,  0,     .72f,  0x13589a, 0xa4cde1, 0xffcd89),
        new Key(218,20,  7,  .41f,   .00f,  0,     .08f,  0x313573, 0xe299a3, 0xff8837),
        new Key(247,22,  6,  .28f,   .00f,  0,     0,     0x25255b, 0x9e81ac, 0xff7974)
    };

    private double seconds;
    private boolean rainOnly;
    final LandscapeSettings landscape=new LandscapeSettings();
    final Vector3 sun = new Vector3(), zenith = new Vector3(), haze = new Vector3(), scatter = new Vector3();
    float phase, clouds, storm, rain, wet, headlights, night;
    // Keep the time-of-day sample independent of the viewer. A distant pass
    // must have the same snowline as it will when the car gets there.
    private final Vector3 baseZenith=new Vector3(),baseHaze=new Vector3(),baseScatter=new Vector3();
    private float baseClouds,baseLights,baseRain,front,region,altitude;
    float baseStorm,baseWet,cold,snowfall,whiteout;

    WeatherCycle() { seek(0); }

    void advance(float dt) {
        if (dt>0 && Float.isFinite(dt)) seek(seconds+dt);
    }

    /** Keep flow animated during a fixed-weather driving preview. */
    void animateRain(float dt) {
        if (dt>0 && Float.isFinite(dt)) {
            rainOnly=true;
            seconds=(seconds+dt)%PERIOD;
            phase=(float)(seconds/PERIOD);
        }
    }

    double time() { return seconds; }

    // Evaluate the next caster pose without advancing gameplay or the sky.
    // A held rainy preview still animates wind, but its sun and storm stay put.
    void shadowSample(WeatherCycle sample,double time) {
        if (!rainOnly) {
            sample.seek(time);
            if (region>0) sample.mountain(region,altitude);
        }
        else {
            sample.phase=(float)(time/PERIOD);
            sample.sun.set(sun);
            sample.storm=storm;
            sample.rain=rain;
        }
    }

    void seek(double time) {
        if (!Double.isFinite(time)) return;
        rainOnly=false;
        seconds=time%PERIOD;
        if (seconds<0) seconds+=PERIOD;
        phase=(float)(seconds/PERIOD);
        int index=0;
        while (index+1<KEYS.length && seconds>=KEYS[index+1].second) index++;
        Key a=KEYS[index], b=KEYS[(index+1)%KEYS.length];
        float t=(float)((seconds-a.second)/((b.second==0 ? PERIOD : b.second)-a.second));
        t=t*t*(3-2*t);
        double azimuth=Math.toRadians(mix(a.azimuth,b.azimuth,t));
        double elevation=Math.toRadians(mix(a.elevation,b.elevation,t));
        double radius=Math.cos(elevation);
        sun.set((float)(radius*Math.sin(azimuth)),(float)Math.sin(elevation),
                (float)(-radius*Math.cos(azimuth)));
        color(zenith,a.zenith,b.zenith,t);
        color(haze,a.haze,b.haze,t);
        color(scatter,a.scatter,b.scatter,t);
        clouds=mix(a.clouds,b.clouds,t);
        storm=mix(a.storm,b.storm,t);
        rain=mix(a.rain,b.rain,t);
        wet=mix(a.wet,b.wet,t);
        // Low sun and heavy cloud both call for dipped lights. Smooth the two
        // transitions independently so passing showers need no clock changes.
        night=ramp((float)(seconds-215)/28)*ramp((float)(PERIOD-seconds)/31);
        headlights=Math.max(night,Math.max(ramp((.205f-sun.y)/.082f),ramp((storm-.49f)/.41f)));
        baseZenith.set(zenith);
        baseHaze.set(haze);
        baseScatter.set(scatter);
        baseClouds=clouds;
        baseLights=headlights;
        baseStorm=storm;
        baseRain=rain;
        baseWet=wet;
        region=cold=snowfall=whiteout=0;
        // The first front crests the passes while the valley is still sunny.
        front=ramp((float)(seconds-44)/25)*ramp((float)(125-seconds)/23);
    }

    void localize(boolean alpine,float x,float y,float z) {
        float east=alpine && z>=AlpineBoundary.SOUTH && z<=AlpineBoundary.NORTH
                && x<=AlpineBoundary.EAST ? ramp((x-5000)/300) : 0;
        if (east>0 || region>0) mountain(east,y);
    }

    private void mountain(float east,float height) {
        region=east;
        altitude=height;
        float lift=east*ramp((height-102)/74);
        float cloud=lift*front;
        cold=east*ramp((height-155+baseStorm*17)/76);
        float precipitation=Math.max(baseRain,cloud*(.48f+.49f*ramp((height-152)/149)));
        // Mixed rain and snow only in the narrow band around the freezing level.
        float flakes=ramp((cold-.12f)/.73f);
        snowfall=flakes*precipitation;
        rain=(1-flakes)*precipitation;
        whiteout=snowfall*ramp((snowfall-.14f)/.80f);
        wet=Math.max(baseWet,cloud*.73f)*(1-.92f*flakes);
        storm=Math.max(baseStorm,.9f*cloud);
        clouds=mix(baseClouds,1,cloud);
        headlights=Math.max(baseLights,ramp((storm-.49f)/.41f));
        float overcast=Math.max(cloud*.57f,whiteout*.83f);
        zenith.set(baseZenith).lerp(GREY_SKY,overcast);
        haze.set(baseHaze).lerp(SNOW_HAZE,overcast);
        scatter.set(baseScatter).lerp(SNOW_LIGHT,overcast);
    }

    private static final Vector3 GREY_SKY=new Vector3(.42f,.54f,.68f);
    private static final Vector3 SNOW_HAZE=new Vector3(.74f,.81f,.87f);
    private static final Vector3 SNOW_LIGHT=new Vector3(.88f,.90f,.93f);

    private static float ramp(float f) {
        f=Math.min(1,Math.max(0,f));
        return f*f*(3-2*f);
    }

    private static float mix(float a, float b, float t) { return a+(b-a)*t; }

    private static void color(Vector3 out, int a, int b, float t) {
        out.set(mix(a>>16,b>>16,t),mix(a>>8 & 255,b>>8 & 255,t),mix(a & 255,b & 255,t)).scl(1f/255);
    }
}
