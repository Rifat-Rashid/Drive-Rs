package com.genius.drivers.audio;

import java.util.Arrays;

/** Allocation-free PCM voice, driven by the local player's simulation. */
abstract class EngineVoice {
    static final int RATE = EngineMixer.RATE;

    abstract void drive(float rpm, float pedal, int gear, boolean shifting, float turbine, float pressure);
    abstract void render(float[] output);
    abstract void reset();

    private final float[] echoes = new float[2048];
    private float bass;
    private int echo;

    final void resetStereo() {
        Arrays.fill(echoes, 0);
        bass = 0;
        echo = 0;
    }

    /** Constant peak gain band-pass. Frequencies stay in Hz as the engine sweeps through them. */
    static final class Resonance {
        final float gain, a1, a2;
        float s1, s2;
        Resonance(int hz, float q) {
            double w = 2 * Math.PI * hz / RATE;
            double alpha = Math.sin(w) / (2 * q);
            gain = (float) (alpha / (1 + alpha));
            a1 = (float) (2 * Math.cos(w) / (1 + alpha));
            a2 = (float) ((alpha - 1) / (1 + alpha));
        }
        float filter(float input) {
            float x = gain * input, y = x + s1;
            s1 = a1 * y + s2;
            s2 = a2 * y - x;
            return y;
        }
        void clear() { s1 = s2 = 0; }
    }

    /**
     * Short, unequal early reflections across the chase camera. Keep the low end centered
     * and add only a side signal, so a phone downmix recovers the original mono samples.
     */
    final void stereo(short[] center, short[] output) {
        for (int i = 0; i < center.length; ++i) {
            int sample = center[i];
            bass += .026f * (sample - bass);
            echoes[echo] = sample - bass;
            float reflected = .22f * echoes[(echo - 317) & 2047]
                    - .19f * echoes[(echo - 509) & 2047] + .11f * echoes[(echo - 1193) & 2047]
                    - .08f * echoes[(echo - 1619) & 2047];
            echo = (echo + 1) & 2047;
            int room = 31744 - Math.abs(sample);
            int side = Math.max(-room, Math.min(room, Math.round(reflected)));
            output[i * 2] = (short) (sample + side);
            output[i * 2 + 1] = (short) (sample - side);
        }
    }
}
