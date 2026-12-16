package com.genius.drivers.simulation;

final class DrivingMath {
    static final float DT = 0.01f;
    static final float STEER_EASE = 0.05f;
    static final float DEG = 57.2957802f;
    static final float RAD = 0.0174532924f;
    static final float MPH_SCALE = 1.4f;
    static final int FWD = 0, RWD = 1, AWD = 2;

    private DrivingMath() {}

    static float clamp(float v, float low, float high) {
        return v < low ? low : Math.min(v, high);
    }

    static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static float map(float a, float b, float start, float end, float input) {
        return mix(a, b, (1f / (end - start)) * (input - start));
    }

    static float bounded(float a, float b, float start, float end, float input) {
        return clamp(map(a, b, start, end, input), a, b);
    }

    /** Independent velocity memory for one critically damped control or tire channel. */
    static final class Damper {
        float value;
        private float velocity;

        float follow(float target, float time, float step) {
            float omega = 2f / Math.max(time, 0.0001f);
            float x = omega * step;
            float decay = 1f / (1f + x + 0.48f * x * x + 0.235f * x * x * x);
            float delta = value - target;
            float u = (velocity + omega * delta) * step;
            float next = (value - delta) + (delta + u) * decay;
            velocity = (velocity - omega * u) * decay;
            if ((target > value) == (next > target)) {
                velocity = 0f;
                next = target;
            }
            value = next;
            return next;
        }
    }
}
