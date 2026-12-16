package com.genius.drivers.audio;

/**
 * Naturally aspirated F140 FE voice. Twelve firing events per 720 degrees, two
 * six-into-one banks. Phase-locked spectra interpolate in crank angle, speed
 * and load. No recorded audio or per-sample allocations.
 */
final class LaFerrariEngine extends EngineVoice {
    private static final float IDLE = 950, REDLINE = 9250;
    private static final int SIZE = 1024;
    private static final int SPACING = 250;

    // Fourier components from a prescribed-speed gas-flow study, normalized
    // independently for the exhaust bank and inlet. Valve timing is estimated.
    private static final int[] RPM = {950, 1350, 2050, 3600, 5100, 6800, 7800, 9000, 9250};
    private static final float[] BANK = {.43f,.58f,.79f,1,.92f,.68f,.57f,.53f,.53f};
    private static final float[] DRAW = {.19f,.22f,.27f,.48f,.87f,1,.80f,.43f,.37f};

    /** One two-turn period with an extra sample for interpolation through zero. */
    private static final class Cycle {
        final float[] exhaust = new float[SIZE + 1];
        final float[] closed = new float[SIZE + 1];
        final float[] induction = new float[SIZE + 1];

        Cycle(int rpm, float[] sine) {
            int k = 0;
            while (k < RPM.length - 2 && rpm > RPM[k + 1]) ++k;
            float f = unit((rpm - RPM[k]) / (float) (RPM[k + 1] - RPM[k]));
            float draw = lerp(DRAW[k], DRAW[k + 1], f);
            float bank = lerp(BANK[k], BANK[k + 1], f);
            float high = smooth((rpm - 2600) / 4600f);
            float idle = 1 - smooth((rpm - 1400) / 1000f);
            float warm = 1 - smooth((rpm - 970) / 390f);

            // Order n below denotes n periods per 720 degrees. The collectors
            // reinforce orders 6 and 12, while the much narrower intake band
            // lights up successive sidebands around 800 Hz under load.
            for (int n = 2; n <= 60; ++n) {
                float hz = n * rpm / 120f;
                float body = bell(hz, 148, 66);
                float chamber = bell(hz, 435, 125);
                float howl = bell(hz, 810, 87);
                float edge = bell(hz, 1100, 140);
                float hiss = bell(hz, 2350, 980);
                float pipe, lift, inlet;
                switch (n) {
                    case 6:
                        pipe = .24f + .45f * bank + .27f * chamber + body;
                        lift = .12f + .09f * idle + .26f * body + .15f * chamber;
                        inlet = .04f; break;
                    case 12:
                        pipe = .69f + .58f * howl + .30f * body;
                        lift = .39f + .26f * howl + idle * (.61f - .35f * warm);
                        inlet = .16f + .10f * draw; break;
                    case 18:
                        pipe = .14f + .27f * chamber + .61f * howl;
                        lift = .09f + idle * (.12f + .77f * warm) + .25f * howl;
                        inlet = .05f + .12f * edge; break;
                    default:
                        float partial = n > 20 ? 16f / n : 1;
                        float bankHarmonic = n % 6 == 0 ? 1 : 0;
                        float grit = .055f * ((n * 73) % 17) / 17f + .028f;
                        pipe = partial * (grit + .14f * body + .15f * chamber
                                + .08f * edge + .11f * bankHarmonic + .07f * hiss);
                        lift = partial * (.036f + .10f * chamber + .05f * howl
                                + bankHarmonic * (.04f + .10f * idle));
                        inlet = partial * (.76f * howl + .22f * edge + .04f * hiss);
                        if (n == 5 || n == 7) pipe += high * .26f;
                        if (n == 11) inlet += .38f * high;
                        if (n == 13) inlet *= 1 - .80f * smooth((rpm - 7800) / 1100f);
                        if (n == 10 || n == 16 || n == 17) inlet *= .53f;
                        if (n == 21) lift += .07f * idle * (1 - warm);
                        if (n == 15) inlet += .19f * high;
                        if (n == 2) pipe += .23f * high;
                        if (n > 18 && n % 6 != 0) lift *= .58f;
                }
                // The moving intake resonance crosses the upper sideband
                // first, then the lower one at the very top of the pull.
                if (n == 11) {
                    float weight = 1 - high * (.86f - 1.02f * smooth((rpm - 7730) / 1200f))
                            + .38f * bell(rpm, 7400, 150);
                    inlet *= weight;
                    pipe *= weight;
                }
                if (n == 13) inlet *= (1 - .60f * bell(rpm, 7850, 175))
                        * (1 + .62f * high * (1 - smooth((rpm - 8300) / 500f)));
                if (n == 6) pipe *= 1 - .40f * bell(rpm, 8450, 350)
                        + .44f * bell(rpm, 7430, 220) + .32f * bell(rpm, 9100, 175);
                if (n == 15) inlet *= 1 - .47f * high;
                if (n == 9 || n == 10 || n == 14 || (n >= 16 && n != 18)) {
                    pipe *= 1 - .54f * high;
                    inlet *= 1 - .63f * high;
                }
                if (n == 18) pipe *= 1 - .42f * high;
                // Shared phase preserves each partial when load or pitch changes.
                int offset = (n * n * 71 + n * 301) & (SIZE - 1);
                for (int i = 0; i < SIZE; ++i) {
                    float wave = sine[(i * n + offset) & (SIZE - 1)];
                    exhaust[i] += pipe * wave;
                    closed[i] += lift * wave;
                    induction[i] += inlet * wave;
                }
            }
            // Cold idle carries a 67 Hz bank fundamental and a strong 11th
            // bank harmonic. Fade these narrow peaks out as the engine warms.
            float fastIdle = idle * (1 - warm);
            if (fastIdle > 0) {
                for (int i = 0; i < SIZE; ++i) {
                    closed[i] += fastIdle * (.25f * sine[(66 * i) & (SIZE - 1)]
                            + .22f * sine[(60 * i) & (SIZE - 1)]
                            + .13f * sine[(96 * i) & (SIZE - 1)]);
                }
            }
            normalize(exhaust, .96f);
            normalize(closed, .40f + .12f * high);
            normalize(induction, .16f + .48f * high + .17f * draw);
        }

        private static float bell(float hz, float center, float width) {
            float x = (hz - center) / width;
            return 1 / (1 + x * x);
        }

        private static void normalize(float[] wave, float gain) {
            double power = 0;
            for (int i = 0; i < SIZE; ++i) power += wave[i] * wave[i];
            gain /= (float) Math.sqrt(power / SIZE);
            for (int i = 0; i < SIZE; ++i) wave[i] *= gain;
            wave[SIZE] = wave[0];
        }
    }

    private static final Cycle[] MAP = new Cycle[(int) REDLINE / SPACING + 2];
    private static final float[] SINE = new float[SIZE];
    static {
        for (int i = 0; i < SIZE; ++i) SINE[i] = (float) Math.sin(i * 2 * Math.PI / SIZE);
        for (int i = 0; i < MAP.length; ++i) MAP[i] = new Cycle(i * SPACING, SINE);
    }

    private final Resonance chest = new Resonance(122, 1.9f);
    private final Resonance collector = new Resonance(385, 1.3f);
    private final Resonance throat = new Resonance(805, 2.1f);
    private final Resonance plenum = new Resonance(1310, 2.9f);
    private final Resonance air = new Resonance(2090, 1.2f);
    private final Resonance metal = new Resonance(4230, 1.45f);
    private float rpm, targetRpm, pedal, targetPedal, cut, start, fade;
    private float flutter, wobble, roughness, pulse, pressure, phase;
    private float kick, crunch, coast, lift, blip, low, filtered, damped, dc, reverse;
    private int seed, gear, shiftFrames, age;
    private boolean shifting;

    LaFerrariEngine() { reset(); }

    @Override void reset() {
        resetStereo();
        chest.clear();
        collector.clear();
        throat.clear();
        plenum.clear();
        air.clear();
        metal.clear();
        seed = 0x41212feb;
        gear = shiftFrames = age = 0;
        shifting = false;
        rpm = 440;
        targetRpm = IDLE;
        start = 1;
        pedal = targetPedal = cut = fade = 0;
        flutter = wobble = roughness = pulse = pressure = phase = 0;
        kick = crunch = coast = lift = blip = 0;
        low = filtered = damped = dc = reverse = 0;
    }

    @Override void drive(float speed, float throttle, int nextGear, boolean changing,
                         float ignoredTurbine, float ignoredBoost) {
        targetRpm = Math.max(IDLE, Math.min(REDLINE, speed));
        float nextPedal = unit(throttle);
        if (nextGear > 0 && gear > 0 && nextGear != gear) {
            // Trigger even if the render thread missed a short shift flag.
            shiftFrames = nextGear > gear ? RATE / 13 : RATE / 25;
            crunch = .24f + .76f * pedal;
            if (nextGear < gear) blip = .72f;
        }
        if (nextPedal < .32f && targetPedal >= .32f && rpm > 2500)
            lift = Math.max(lift, rpm / REDLINE);
        targetPedal = nextPedal;
        gear = nextGear;
        shifting = changing && gear > 0;
    }

    @Override void render(float[] output) {
        for (int i = 0; i < output.length; ++i) {
            float gasNoise = noise(), airNoise = noise();
            pedal = approach(pedal, targetPedal, .0015f);
            fade = Math.min(1, fade + .002f);
            if (age < 12 * RATE) ++age;
            float seconds = age * (1f / RATE);
            // The cold start is interruptible. A player launching immediately
            // leaves the start envelope and tracks the live tachometer.
            if (targetPedal > .04f || targetRpm > 1150 || gear < 0)
                start = Math.max(0, start - .001f);
            float fire = 1 - start * (1 - smooth((seconds - .50f) * 23));
            float flare = smooth((seconds - .49f) * 3.25f) * (1 - smooth((seconds - .80f) * 1.4f));
            float cold = 1 - smooth((seconds - 7) * .33f);
            float startRpm = 550 + 800 * fire + 710 * flare;
            float requested = lerp(targetRpm, startRpm, start * cold);
            rpm += .0011f * (requested - rpm);
            float high = unit((rpm - IDLE) / (REDLINE - IDLE));

            if (shiftFrames > 0 && --shiftFrames == 0) kick = .2f + pedal;
            cut = approach(cut, shifting || shiftFrames > 0 ? 1 : 0, .003f);
            blip = decay(blip, .99980f);
            float load = unit(pedal * (1 - .95f * cut) + blip + .49f * start * flare);
            float overrun = (gear > 0 ? 1 : 0) * (1 - load) * high;
            coast = approach(coast, overrun, .0006f);

            // A single angle clock drives both banks, also through RPM knots
            // and the boundaries of successive device buffers.
            flutter += .00049f * (airNoise - flutter);
            wobble += .00056f * (flutter - wobble);
            float rate = rpm + (1680 + 700 * high) * wobble;
            phase += rate * (SIZE / (120f * RATE));
            if (phase >= SIZE) phase -= SIZE;
            float event = phase * (12f / SIZE);
            if (event - (int) event < rate / (10 * RATE)) {
                pressure = noise();
                pulse = 1 + .32f * pressure;
            }
            roughness += .015f * (pressure - roughness);
            pulse *= .980f;
            float band = rpm / SPACING;
            int b = (int) band;
            Cycle a = MAP[b], z = MAP[b + 1];
            float f = band - b;
            float open = sample(a.exhaust, z.exhaust, f, phase);
            float closed = sample(a.closed, z.closed, f, phase);
            float intake = sample(a.induction, z.induction, f, phase);
            float bank = lerp(closed, open, load) * (1 + .22f * roughness);
            float draw = load * intake * (1 - .13f * roughness);

            // Excite the fixed acoustic cavities with turbulent flow, the
            // per-firing pressure envelope and separate transient envelopes.
            kick = decay(kick, .99942f);
            crunch = decay(crunch, .99887f);
            lift = decay(lift, .99988f);
            float burst = kick + crunch + .40f * lift;
            float wind = gasNoise * (1 + .86f * pulse + 1.4f * roughness + 4 * burst);
            float body = 1.92f * chest.filter(wind) + 1.58f * collector.filter(wind);
            float rasp = throat.filter(wind);
            float breath = air.filter(airNoise * (1 + .46f * pulse));
            float tick = metal.filter(gasNoise * pulse);
            float turbulent = high * load;
            float exhaust = (.34f + .86f * load + 1.2f * coast + 2.15f * turbulent) * body
                    + (.26f + .44f * start * cold + .65f * load + coast + 1.25f * turbulent) * rasp;
            float induction = (.10f + .75f * load + .25f * high + .40f * turbulent
                    + .43f * start * cold * fire) * breath + 2.16f * turbulent * plenum.filter(airNoise);
            float ignition = 0;
            if (fire < 1) {
                float compression = SINE[(int) (phase * 12) & (SIZE - 1)];
                float starter = SINE[(int) (phase * 336) & (SIZE - 1)];
                ignition = (1 - fire) * (.18f * compression + .09f * starter
                        + body + .76f * breath + .82f * tick);
            }
            float mechanics = (.19f + .25f * load + .38f * coast + 1.4f * burst) * tick;
            reverse = approach(reverse, gear < 0 ? 1 : 0, .001f);
            float level = (1 - .18f * reverse) * (1 - .36f * cut);
            float signal = level * fire * (bank + draw + exhaust + induction + mechanics)
                    + .58f * ignition;
            // Dampen the top end after saturation. Keep the roll-off in Hz,
            // independent of crank speed. Strip asymmetric waveform bias.
            float value = 29000 * signal / (4.25f + Math.abs(signal));
            low += .42f * (value - low);
            filtered += .42f * (low - filtered);
            damped += (.90f - .48f * high) * (filtered - damped);
            dc += .0027f * (damped - dc);
            output[i] = fade * (damped - dc);
        }
    }

    private float noise() {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return seed * 0x1p-31f;
    }

    private static float sample(float[] a, float[] z, float f, float phase) {
        int i = (int) phase;
        return lerp(lerp(a[i], a[i + 1], phase - i), lerp(z[i], z[i + 1], phase - i), f);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    private static float decay(float x, float factor) { return x < .000001f ? 0 : x * factor; }
    private static float approach(float x, float target, float alpha) {
        return Math.abs(x - target) < .000001f ? target : x + (target - x) * alpha;
    }
    private static float unit(float x) { return Math.min(1, Math.max(0, x)); }
    private static float smooth(float x) { x = unit(x); return x * x * (3 - 2 * x); }
}
