package com.genius.drivers.physics;

/**
 * The Alpine expansion's snowline in simulation metres (+Y up, +Z north).
 * Keep the spatial functions in sync with alpineWinter.glsl. Weather is sampled
 * once per update, independent of camera position, shadow passes or vehicle count.
 */
public final class AlpineWinter {
    private boolean enabled;
    private float storm, melt, ice;

    /** Legacy has a fixed snow pack. Enhanced weather moves the snowline and ice patches. */
    public void update(boolean enabled, boolean enhanced, float storm, float wet, float sunY, float night) {
        this.enabled = enabled;
        if (!enabled || !enhanced) {
            this.storm = melt = ice = 0;
            return;
        }
        this.storm = unit(storm);
        wet = unit(wet);
        night = unit(night);
        float light = smooth(.03f, .445f, unit(sunY)) * (1 - night);
        melt = light * (1 - this.storm) * (.65f + .35f * wet);
        ice = wet * (1 - melt) * (.72f + .28f * Math.max(this.storm, night));
    }

    public boolean enabled() { return enabled; }
    public float storm() { return storm; }
    public float melt() { return melt; }
    public float ice() { return ice; }

    public static boolean isRoad(int layer) { return layer == 15; }
    public static boolean isSnowSurface(int layer) { return layer == 9 || isRoad(layer); }

    private static float unit(float f) {
        return f > 0 ? Math.min(1, f) : 0;
    }

    private static float smooth(float lo, float hi, float value) {
        float t = unit((value - lo) / (hi - lo));
        return t * t * (3 - 2 * t);
    }

    private boolean exposed(float x, float y, float z) {
        // The maximum storm shift is 18 m and the drift field adds at most 12 m.
        // Both entrance tunnels and the Livigno gallery are below this floor.
        return enabled && y > 150 && x > 5000 && x < 12000 && z > -3000 && z < 2000;
    }

    private static float wave(float x, float z) {
        return (float) Math.sin(.017f*x + .011f*z) + .5f*(float) Math.sin(.027f*z - .031f*x);
    }

    private float cover(float x, float y, float z, float wave) {
        float edge = Math.min(Math.min(x-5000, 12000-x), Math.min(z+3000, 2000-z));
        return smooth(0, 80, edge) * smooth(180, 300, y + 8*wave + 18*storm - 16*melt);
    }

    private float packed() { return .70f + .22f*storm - .32f*melt; }

    public float snow(float x, float y, float z) {
        return exposed(x, y, z) ? cover(x, y, z, wave(x, z)) : 0;
    }

    public float roadSnow(float x, float y, float z) {
        return snow(x, y, z) * packed();
    }

    public float roadIce(float x, float y, float z) {
        if (ice == 0 || !exposed(x, y, z)) return 0;
        float patch = wave(x, z);
        return cover(x, y, z, patch) * ice * smooth(-.5f, .65f, patch);
    }

    public float coverage(int layer, float x, float y, float z) {
        if (!isSnowSurface(layer)) return 0;
        return isRoad(layer) ? roadSnow(x, y, z) : snow(x, y, z);
    }

    /**
     * Both axes use the same calibrated gameplay multiplier. Bare pavement keeps its
     * existing rain response. In the covered fraction replace it with packed snow and
     * localized ice. PhysX still applies pavementGrip after its suspension raycasts.
     * Soil already has a separate material response from the controller.
     */
    float wheelScale(int layer, float x, float y, float z, float pavementGrip) {
        if (!isSnowSurface(layer) || !exposed(x, y, z)) return 1;
        float patch = wave(x, z);
        float cover = cover(x, y, z, patch);
        if (cover == 0) return 1;
        if (!isRoad(layer)) return 1 - .25f*cover;
        float winterGrip = 1 - .31f*packed() - .16f*ice*smooth(-.5f, .65f, patch);
        return 1 + cover*(winterGrip/pavementGrip - 1);
    }
}
