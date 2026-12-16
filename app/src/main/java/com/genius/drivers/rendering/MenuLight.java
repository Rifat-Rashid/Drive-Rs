package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** Day cycle and lighting of the home hangar. Colors are in the source gradient's RGB space. */
public final class MenuLight {
    public final float[] sky = new float[3], equator = new float[3], ground = new float[3];
    public final float[] sun = new float[3], direction = new float[3];
    public int hour;
    public float ambient, reflection, power;

    private final float[] skyKeys, equatorKeys, groundKeys, sunKeys;
    private final float[] ambientCurve, reflectionCurve, sunCurve;
    private final float day, night, ambientScale, reflectionScale, sunScale;
    private final double axisSin, axisCos, offset, x, y, z;
    private float time;

    public MenuLight() {
        this(new JsonReader().parse(Gdx.files.internal("local/showcase/light.json")));
    }

    MenuLight(JsonValue data) {
        day = data.getFloat("day");
        night = data.getFloat("night");
        time = data.getFloat("hour")/24f + data.getFloat("minute")/1440f;
        ambientScale = data.getFloat("ambientScale");
        reflectionScale = data.getFloat("reflectionScale");
        sunScale = data.getFloat("sunScale");
        skyKeys = data.require("sky").asFloatArray();
        equatorKeys = data.require("equator").asFloatArray();
        groundKeys = data.require("ground").asFloatArray();
        sunKeys = data.require("sun").asFloatArray();
        ambientCurve = data.require("ambient").asFloatArray();
        reflectionCurve = data.require("reflection").asFloatArray();
        sunCurve = data.require("power").asFloatArray();
        double angle = Math.toRadians(data.getFloat("sunAngle"));
        double tilt = Math.toRadians(data.getFloat("sunTilt"));
        double revolution = Math.toRadians(data.getFloat("revolution"));
        offset = data.getFloat("offset");
        axisSin = Math.sin(revolution);
        axisCos = Math.cos(revolution);
        // Forward in the parent space after the sun's local tilt and the axis's 180 degree roll.
        x = -Math.sin(angle)*Math.cos(tilt);
        y = Math.sin(tilt);
        z = Math.cos(angle)*Math.cos(tilt);
        sample();
    }

    public void advance(float delta) {
        time += delta / (hour>=8 && hour<=21 ? day : night) / 120f;
        if (time>=1f) time = 0f;
        sample();
    }

    public void setTime(int localHour, int minute) {
        time = localHour/24f + minute/1440f;
        sample();
    }

    private void sample() {
        float hours = time*24f;
        hour = (int)hours;
        color(skyKeys,sky,ambientScale);
        color(equatorKeys,equator,ambientScale);
        color(groundKeys,ground,ambientScale);
        color(sunKeys,sun,1f);
        ambient = curve(ambientCurve,hours)*ambientScale;
        reflection = curve(reflectionCurve,hours)*reflectionScale;
        float intensity = curve(sunCurve,hours)*sunScale;
        power = intensity>.05f ? intensity : 0;
        double pitch = Math.toRadians(time*360f-offset);
        double c = Math.cos(pitch), s = Math.sin(pitch);
        double forward = s*y+c*z;
        // Negate the light's forward direction to point to the sun, then reflect Z.
        direction[0] = (float)(-axisCos*x-axisSin*forward);
        direction[1] = (float)(s*z-c*y);
        direction[2] = (float)(axisCos*forward-axisSin*x);
    }

    private void color(float[] keys, float[] target, float scale) {
        float t = time*65535f;
        int b = 4;
        while (b+4<keys.length && keys[b]<t) b += 4;
        float f = Math.max(0,Math.min(1,(t-keys[b-4])/(keys[b]-keys[b-4])));
        for (int j=0; j<3; j++) {
            float a = keys[b-3+j];
            target[j] = scale*(a+f*(keys[b+1+j]-a));
        }
    }

    // Each key stores time, value, incoming slope and outgoing slope.
    static float curve(float[] keys, float t) {
        int b = 4;
        if (t<=keys[0]) return keys[1];
        while (b<keys.length && keys[b]<t) b += 4;
        if (b==keys.length) return keys[b-3];
        float step = keys[b]-keys[b-4], f = (t-keys[b-4])/step;
        float start = keys[b-3], diff = keys[b+1]-start;
        float m = keys[b-1]*step, n = keys[b+2]*step;
        return start + f*(m + f*((3*diff-2*m-n)+f*(m+n-2*diff)));
    }
}
