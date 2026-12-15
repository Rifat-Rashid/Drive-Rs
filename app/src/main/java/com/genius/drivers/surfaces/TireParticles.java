package com.genius.drivers.surfaces;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;

import java.util.Random;

/** One particle pool per emitter. Scheduling is per wheel, and per velocity or slip channel. */
final class TireParticles {
    static final class Particle {
        final Vector3 position = new Vector3(), velocity = new Vector3(), drift = new Vector3();
        float life, age, size, rotation, spin;
        float r, g, b, alpha;
    }

    final Particle[] pool;
    final String texture;
    final float[] tint, gradient;
    final boolean secondary, slipDriven;
    private final boolean water;
    private final float rate, shuffle, lifetime, minVelocity, maxVelocity, tireScale, wheelScale;
    private final float waterScale, waterYMin, waterYMax, particleAlpha, speed, gravityScale;
    private final float limit, dampen, sizeScale;
    private final float[] color1, color2, night1, night2, force, velocity, rotationSpeed;
    private final float[][] sizeKeys, alphaKeys;
    private final Random random;
    private final Random particleRandom = new Random(0);
    int live;

    TireParticles(JsonValue c, Random random) {
        this.random = random;
        pool = new Particle[c.getInt("capacity")];
        for (int i = 0; i < pool.length; ++i) pool[i] = new Particle();
        texture = c.getString("texture");
        tint = c.require("tint").asFloatArray();
        slipDriven = c.getInt("mode") == 0;
        secondary = slipDriven && c.getInt("useVelocity") != 0;
        water = c.getInt("isWater") != 0;
        rate = c.getFloat("emissionRate");
        shuffle = c.getFloat("emissionShuffle");
        lifetime = c.getFloat("maxLifetime");
        minVelocity = c.getFloat("minVelocity");
        maxVelocity = c.getFloat("maxVelocity");
        tireScale = c.getFloat("tireVelocityScale");
        wheelScale = c.getFloat("wheelVelocityScale");
        waterScale = c.getFloat("waterVScale");
        waterYMin = c.getFloat("waterYVelMin");
        waterYMax = c.getFloat("waterYVelMax");
        color1 = c.require("Color1").asFloatArray();
        color2 = c.require("Color2").asFloatArray();
        night1 = c.require("NightColor1").asFloatArray();
        night2 = c.require("NightColor2").asFloatArray();
        particleAlpha = c.getFloat("particleAlpha");
        speed = c.getFloat("speed");
        gravityScale = c.getFloat("gravityScale");
        force = c.require("force").asFloatArray();
        velocity = c.require("velocity").asFloatArray();
        rotationSpeed = c.require("rotationSpeed").asFloatArray();
        limit = c.getFloat("limit");
        dampen = c.getFloat("dampen");
        gradient = c.require("gradient").asFloatArray();
        sizeScale = c.getFloat("sizeScale");
        sizeKeys = keys(c.require("sizeKeys"));
        alphaKeys = keys(c.require("alpha"));
    }

    private static float[][] keys(JsonValue source) {
        float[][] output = new float[source.size][];
        int i = 0;
        for (JsonValue key : source) output[i++] = key.asFloatArray();
        return output;
    }

    private static float channel(float x) {
        return (float) Math.rint(MathUtils.clamp(x, 0, 1) * 255) / 255;
    }

    private float range(float a, float b) {
        return MathUtils.lerp(a, b, random.nextFloat());
    }

    private float sampleRange(float[] values, int i) {
        return MathUtils.lerp(values[i], values[i+1], particleRandom.nextFloat());
    }

    float emit(float now, float last, boolean second, Vector3 origin, Vector3 wheel, Vector3 tire,
               float pressure, float intensity, float sunlight, float alpha) {
        if (last < 0) last = now - 1f / rate;
        int count = (int) ((now - last) * rate);
        if (count < 1) return last;
        if (second || !slipDriven) {
            intensity = SurfaceSystem.fraction(minVelocity, maxVelocity, wheel.len() + tire.len());
        }
        float base = lifetime * pressure * intensity;
        if (base <= 0) return -1;
        float[] a = sunlight > 0.5f ? color1 : night1, b = sunlight > 0.5f ? color2 : night2;
        for (int i = 0; i < count && live < pool.length; ++i) {
            Particle p = pool[live++];
            p.age = 0;
            p.position.set(origin);
            p.velocity.set(wheel).scl(wheelScale).mulAdd(tire, tireScale);
            if (water && !second) {
                p.velocity.x *= waterScale;
                p.velocity.z *= waterScale;
                p.velocity.y = range(waterYMin, waterYMax);
            }
            p.life = base * range(0.77f, 1.23f);
            p.size = p.life / lifetime * range(0.8f, 1.2f);
            p.rotation = range(0, MathUtils.PI2);
            float t = random.nextFloat();
            p.r = channel(MathUtils.lerp(a[0], b[0], t));
            p.g = channel(MathUtils.lerp(a[1], b[1], t));
            p.b = channel(MathUtils.lerp(a[2], b[2], t));
            p.alpha = channel(second ? alpha : alpha * particleAlpha);
            particleRandom.setSeed(random.nextInt(20000));
            p.spin = sampleRange(rotationSpeed, 0);
            p.drift.set(sampleRange(velocity, 0), sampleRange(velocity, 2), sampleRange(velocity, 4));
        }
        return now + range(-shuffle, shuffle) / rate;
    }

    /** World-space module approximation. This does not enter the vehicle force calculation. */
    void advance(float delta) {
        float dt = delta * speed;
        for (int i = live - 1; i >= 0; --i) {
            Particle p = pool[i];
            p.age += dt;
            if (p.age >= p.life) {
                pool[i] = pool[--live];
                pool[live] = p;
                continue;
            }
            p.rotation += p.spin * dt;
            p.velocity.add(range(force[0], force[1]) * dt,
                    (range(force[2], force[3]) - gravityScale * 9.81f) * dt,
                    range(force[4], force[5]) * dt);
            float length = p.velocity.len();
            if (length > limit) p.velocity.scl(1f - dampen * (length - limit) / length);
            p.position.mulAdd(p.velocity, dt).mulAdd(p.drift, dt);
        }
    }

    float size(float age) {
        for (int i = 1; i < sizeKeys.length; ++i) {
            float[] a = sizeKeys[i-1], b = sizeKeys[i];
            if (age > b[0]) continue;
            float dt = b[0] - a[0], t = (age - a[0]) / dt;
            float diff = b[1] - a[1], m0 = a[3] * dt, m1 = b[2] * dt;
            return sizeScale * (a[1] + t * (m0 + t * (3*diff - 2*m0 - m1 + t * (m0 + m1 - 2*diff))));
        }
        return sizeScale * sizeKeys[sizeKeys.length - 1][1];
    }

    float alpha(float age) {
        for (int i = 1; i < alphaKeys.length; ++i) {
            float[] a = alphaKeys[i-1], b = alphaKeys[i];
            if (age <= b[0]) return MathUtils.lerp(a[1], b[1], (age - a[0]) / (b[0] - a[0]));
        }
        return alphaKeys[alphaKeys.length - 1][1];
    }
}
