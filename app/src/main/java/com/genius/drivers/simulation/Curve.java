package com.genius.drivers.simulation;

import com.badlogic.gdx.utils.JsonValue;

/** Cubic Hermite curve with unweighted tangents and constant end extrapolation. */
final class Curve {
    private final float[] time, value, incoming, outgoing;

    Curve(float[] time, float[] value, float[] incoming, float[] outgoing) {
        this.time = time;
        this.value = value;
        this.incoming = incoming;
        this.outgoing = outgoing;
    }

    static Curve read(JsonValue source) {
        JsonValue keys = source.require("m_Curve");
        int n = keys.size;
        if (n == 0) throw new IllegalArgumentException("An engine curve needs at least one key");
        float[] time = new float[n], value = new float[n], in = new float[n], out = new float[n];
        int i = 0;
        for (JsonValue key : keys) {
            if (key.getInt("weightedMode", 0) != 0) {
                throw new IllegalArgumentException("Weighted engine curves are unsupported");
            }
            time[i] = key.getFloat("time");
            if (i > 0 && time[i] <= time[i - 1]) {
                throw new IllegalArgumentException("Engine key times must increase");
            }
            value[i] = key.getFloat("value");
            in[i] = key.getFloat("inSlope");
            out[i] = key.getFloat("outSlope");
            ++i;
        }
        return new Curve(time, value, in, out);
    }

    float at(float x) {
        if (x <= time[0]) return value[0];
        for (int i = 1; i < time.length; ++i) {
            if (x >= time[i]) continue;
            float duration = time[i] - time[i - 1];
            float t = (x - time[i - 1]) / duration;
            float diff = value[i] - value[i - 1];
            float m0 = outgoing[i - 1] * duration;
            float m1 = incoming[i] * duration;
            return value[i - 1] + t * (m0 + t * (3 * diff - 2 * m0 - m1 + t * (m0 + m1 - 2 * diff)));
        }
        return value[value.length - 1];
    }
}
