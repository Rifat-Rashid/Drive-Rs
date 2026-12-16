package com.genius.drivers.audio;

import java.util.Arrays;

/**
 * Original procedural sound design for the custom Veyron SS. One crank clock drives the
 * low orders, the sixteen combustion events per two revolutions and the intake pulses.
 * Pipe lengths, resonances and gains are voicing choices, not measured vehicle data.
 */
final class VeyronEngine {
    private static final int RATE = EngineMixer.RATE;
    private static final float FIRINGS_PER_RPM = 8f / (60 * RATE);
    private static final float[] SINE = new float[2049];
    static {
        for (int i = 0; i < SINE.length; i++) SINE[i] = (float) Math.sin(2 * Math.PI * i / 2048);
    }

    // Unequal runs to the collectors. Delay is in samples, relative to the shortest path.
    private static final int[] RUNNER = {4, 22, 9, 30, 6, 19, 14, 27, 2, 24, 12, 32, 8, 17, 11, 28};
    private static final float[] CYLINDER = {
            1.11f, .89f, 1.04f, .95f, 1.07f, .83f, 1.1f, .93f,
            1.03f, .94f, 1.07f, .81f, 1.12f, .97f, 1.05f, .89f
    };

    /** Constant peak gain band-pass. Frequencies stay in Hz as the engine sweeps through them. */
    private static final class Resonance {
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

    private final Resonance chest = new Resonance(116, 1.65f);
    private final Resonance cavity = new Resonance(74, 1.9f);
    private final Resonance pipe = new Resonance(316, 1.8f);
    private final Resonance intake = new Resonance(720, 1.25f);
    private final Resonance rasp = new Resonance(1510, 1.6f);
    private final Resonance air = new Resonance(2730, 1.05f);
    private final Resonance bypass = new Resonance(4780, 1.55f);
    private final float[] runners = new float[64], reflections = new float[512];
    private final float[] echoes = new float[2048];
    private float bass;
    private int echo;
    private int index, slot, gear, seed;
    private float targetRpm, targetPedal, targetSpool, targetBoost;
    private float rpm, pedal, spool, boost, cut, fade;
    private float phase, flutter, wobble, puff, gas, manifold, pitchDrift, throb;
    private float blade, blade2, blade3, blade4, vent, release, bark, crack, surge;
    private int afterfire;
    private boolean shifting;

    VeyronEngine() { reset(); }

    void reset() {
        index = slot = gear = afterfire = echo = 0;
        bass = 0;
        seed = 0x518bd617;
        targetRpm = rpm = 850;
        targetPedal = targetSpool = targetBoost = pedal = spool = boost = cut = fade = 0;
        phase = flutter = wobble = puff = gas = manifold = pitchDrift = throb = 0;
        blade = blade2 = blade3 = blade4 = vent = release = bark = crack = surge = 0;
        shifting = false;
        Arrays.fill(runners, 0);
        Arrays.fill(reflections, 0);
        Arrays.fill(echoes, 0);
        chest.clear();
        cavity.clear();
        pipe.clear();
        intake.clear();
        rasp.clear();
        air.clear();
        bypass.clear();
    }

    void drive(float engineRpm, float load, int newGear, boolean changing, float turbine, float pressure) {
        if (gear > 0 && newGear > gear && pedal > .35f) {
            // The torque cut softens the note, then the next pulses light the exhaust again.
            bark = pedal * (.3f + .7f * boost);
            afterfire = RATE / 22;
        }
        if (targetPedal >= .45f && load < .45f && spool > .24f) {
            release = Math.max(release, .35f * spool + .65f * boost);
            if (boost > .55f && rpm > 3800) afterfire = RATE / 11;
        }
        targetRpm = Math.max(600, Math.min(8500, engineRpm));
        targetPedal = unit(load);
        targetSpool = unit(turbine);
        targetBoost = unit(pressure);
        shifting = changing && gear > 0 && newGear > 0;
        gear = newGear;
    }

    /** Overwrite a mono 16-bit-scale PCM block. All envelopes and filters run on the audio clock. */
    void render(float[] output) {
        for (int i = 0; i < output.length; ++i) {
            rpm += .00115f * (targetRpm - rpm);
            pedal += .001f * (targetPedal - pedal);
            spool += .0004f * (targetSpool - spool);
            boost += .0004f * (targetBoost - boost);
            cut += .003f * ((shifting ? 1 : 0) - cut);
            fade = Math.min(1, fade + .0015f);
            float load = pedal * (1 - .86f * cut);
            float rev = unit((rpm - 850) / 5650);
            float wind = noise(), fire = noise();
            // A small, slowly wandering idle and independent cycle variation keep a held
            // throttle alive without pitching the crank away from the simulation.
            wobble += .00075f * (wind - wobble);
            pitchDrift += .0004f * (wobble - pitchDrift);
            float step = (rpm + (1900 + 2300 * rev) * pitchDrift) * FIRINGS_PER_RPM;
            phase += step;
            if (phase >= 1) {
                phase -= 1;
                slot = (slot + 1) & 15;
                float strength = CYLINDER[slot] + noise() * (.46f - .18f * load);
                // Split across adjacent samples so the pulse remains continuous as RPM rises.
                int at = index + RUNNER[slot] + 2 + (int) (noise() * 3);
                float fraction = phase / step;
                runners[at & 63] += strength * (1 - fraction);
                runners[(at - 1) & 63] += strength * fraction;
                flutter = noise();
                puff = strength;
            }
            float crank = (slot + phase) * .125f;
            throb += .014f * (flutter - throb);
            float bank = sin(2 * crank);
            float pair = sin(4 * crank + .16f + .064f * throb);
            float firing = sin(phase + .08f + .09f * throb);
            float rumble = (.10f + .62f * rev) * sin(crank + .19f) + (.40f + .09f * load) * bank
                    + (.64f - .43f * rev) * pair + (.52f - .35f * rev) * firing
                    + .16f * sin(3 * crank + .42f) + (.09f + .15f * rev) * sin(1.5f * crank);
            float exhaust = exhaust(rev, load, fire);
            float breath = induction(load, wind, pair, firing);
            float drive = .30f + .14f * rev + load * (.45f + .15f * boost);
            float signal = drive * (rumble * (1 + .42f * throb) + exhaust) + breath;
            // Smooth saturation adds body under load and leaves headroom for tire and impact FX.
            output[i] = fade * 29400 * signal / (2.65f + Math.abs(signal));
            index = (index + 1) & 511;
        }
    }

    private float exhaust(float rev, float load, float noise) {
        float pulse = runners[index & 63];
        runners[index & 63] = 0;
        if (afterfire > 0 && --afterfire == 0) {
            crack = .38f + .62f * boost;
            bark += .8f * crack;
            pulse += 5 * crack;
        }
        bark *= .99951f;
        crack *= .997f;
        puff *= .985f;
        // Pressure pulses, turbulence and the short broad-band combustion transient all
        // excite the same collector. Two damped return paths give the exhaust its depth.
        float pressure = pulse * (53 - 31 * rev) + noise * (1.75f + 3.1f * puff + 1.2f * load);
        pressure += noise * (12 * bark + 23 * crack);
        gas += (.085f + .10f * load) * (pressure - gas);
        float reflected = .34f * reflections[(index - 238) & 511]
                - .24f * reflections[(index - 107) & 511];
        manifold += .12f * (reflected - manifold);
        reflections[index] = gas + manifold;
        float body = chest.filter(pressure) + .9f * cavity.filter(pressure);
        float growl = pipe.filter(gas + manifold);
        float edge = rasp.filter(gas + .6f * manifold);
        return 1.45f * body + (.61f + .20f * load) * growl + (.15f + .16f * load) * edge;
    }

    private float induction(float load, float noise, float pair, float firing) {
        // Four slightly different compressor speeds share the simulated turbo state.
        float spin = (.006f + .033f * spool) * (1 + .18f * wobble);
        blade = wrap(blade + spin);
        blade2 = wrap(blade2 + spin * 1.017f);
        blade3 = wrap(blade3 + spin * .954f);
        blade4 = wrap(blade4 + spin * 1.048f);
        float whistle = sin(blade) + sin(blade2) + sin(blade3) + sin(blade4);
        release *= .9999f;
        vent += .0025f * (release - vent);
        surge = wrap(surge + (.00016f + .00023f * vent));
        float dump = vent * (.8f + .20f * sin(surge));
        float draw = load * (.38f + .62f * boost);
        float hiss = air.filter(noise);
        float flow = intake.filter(noise * (1 + .34f * pair + .22f * firing));
        return (.16f + 1.23f * draw) * flow + (.04f + .36f * draw + 1.5f * dump) * hiss
                + .68f * dump * bypass.filter(noise)
                + .034f * spool * (.1f + draw + dump) * whistle;
    }

    /**
     * Short, unequal early reflections across the chase camera. Keep the low end centered
     * and add only a side signal, so a phone downmix recovers the original mono samples.
     */
    void stereo(short[] center, short[] output) {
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

    private float noise() {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return seed * 0x1p-31f;
    }

    private static float unit(float x) { return Math.min(1, Math.max(0, x)); }
    private static float wrap(float x) { return x >= 1 ? x - 1 : x; }
    private static float sin(float cycles) {
        float at = 2048 * cycles;
        int whole = (int) at, i = whole & 2047;
        return SINE[i] + (at - whole) * (SINE[i + 1] - SINE[i]);
    }
}
