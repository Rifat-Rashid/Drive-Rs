package com.genius.drivers.audio;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

/** Mono engine, tires and effects. Procedural voices replace stock loops on selected cars. */
final class EngineMixer {
    static final int RATE = 44100;
    static final class Loop {
        private final short[] pcm;
        private final float step;
        private double position;
        private boolean active;
        float pitch = 1, volume;

        Loop(FileHandle root, JsonValue source, Random random) {
            byte[] bytes = root.child(source.getString("path")).readBytes();
            if (bytes.length < 4 || bytes.length % 2 != 0) throw new IllegalArgumentException("Invalid PCM");
            pcm = new short[bytes.length / 2];
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            step = source.getInt("sampleRate") / (float) RATE;
            if (random != null) {
                position = random.nextInt(pcm.length);
                active = true;
            }
        }

        Loop(Loop source) {
            pcm = source.pcm;
            step = source.step;
        }

        void target(float speed, float gain, float alpha) {
            pitch = speed;
            volume += alpha * (gain - volume);
            active = true;
        }

        void stop() {
            active = false;
            position = 0;
        }

        void trigger(float speed, float gain) {
            position = 0;
            target(speed, gain, 1);
        }

        void add(float[] output) {
            add(output, true);
        }

        void add(float[] output, boolean repeat) {
            if (!active) return;
            double phase = position, increment = pitch * step;
            for (int i = 0; i < output.length; i++) {
                int a = (int) phase, b = a + 1 == pcm.length ? (repeat ? 0 : a) : a + 1;
                float value = pcm[a] + (pcm[b] - pcm[a]) * (float) (phase - a);
                output[i] += value * volume;
                phase += increment;
                if (phase >= pcm.length) {
                    if (!repeat) {
                        stop();
                        return;
                    }
                    phase %= pcm.length;
                }
            }
            position = phase;
        }
    }

    /** One decoded buffer per distinct clip. Repeated indices preserve selection probabilities. */
    private static final class Group {
        final Loop[] clips;
        final int[] choices;

        Group(FileHandle root, JsonValue data) {
            JsonValue audio = data.require("clips");
            clips = new Loop[audio.size];
            for (int i = 0; i < clips.length; ++i) clips[i] = new Loop(root, audio.get(i), null);
            choices = data.require("choices").asIntArray();
        }

        Loop choose(Random random) {
            return new Loop(clips[choices[random.nextInt(choices.length)]]);
        }
    }

    private final Loop highOn, lowOn, highOff, lowOff, idle, skid, softSkid;
    final EngineVoice voice;
    final VeyronEngine veyron;
    private final float lowPitchMin, lowPitchMax, highPitchMultiplier, pitchMultiplier, idlePitchMultiplier;
    private final float volumeMultiplier, decelVolumeMultiplier, idleVolumeMultiplier;
    private final float pitchAlpha, pitchAlphaHigh, highThreshold, volumeAlpha;
    private final boolean ease;
    final int rearLeft, rearRight;
    private float pitch, skidVolume;
    final boolean awd;
    final int wheels;
    private final Loop compressor, valve;
    private final Random random;
    private final Exhaust exhaust;
    private final Group pops, clatter, impacts;
    private long lastImpact;
    private boolean hasImpact;
    private final float popPitch, clatterPitch, globalPitch;
    private final Loop[] voices;
    private Loop explosion;
    private final float turboVolume, valveVolume, rpmThreshold, valveDelay;
    private int valveRecovery;

    EngineMixer(FileHandle root, JsonValue audio, String id, Random random) {
        this(root, audio, id, random, null);
    }

    EngineMixer(FileHandle root, JsonValue audio, String id, Random random, JsonValue effects) {
        this(root, audio, id, random, effects, null, null);
    }

    EngineMixer(FileHandle root, JsonValue audio, String id, Random random, JsonValue effects,
                JsonValue bank, JsonValue upgrade) {
        this.random = random;
        if (audio.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Engine audio version");
        JsonValue car = audio.require("vehicles").require(id);
        veyron = "VeyronSS".equals(id) ? new VeyronEngine() : null;
        voice = "LaFerrari".equals(id) ? new LaFerrariEngine() : veyron;
        if (voice == null) {
            highOn = new Loop(root, car.require("highAccelClip"), random);
            lowOn = new Loop(root, car.require("lowAccelClip"), random);
            highOff = new Loop(root, car.require("highDecelClip"), random);
            lowOff = new Loop(root, car.require("lowDecelClip"), random);
            idle = car.has("idleClip") ? new Loop(root, car.get("idleClip"), random) : null;
        } else {
            highOn = lowOn = highOff = lowOff = idle = null;
        }
        skid = new Loop(root, car.require("skidClip"), null);
        JsonValue choices = audio.require("softSkids");
        softSkid = new Loop(root, car.has("softSkidClip") ? car.get("softSkidClip")
                : choices.get(random.nextInt(choices.size)), null);
        rearRight = car.require("rearWheels").getInt(0);
        rearLeft = car.require("rearWheels").getInt(1);
        lowPitchMin = car.getFloat("lowPitchMin");
        lowPitchMax = car.getFloat("lowPitchMax");
        highPitchMultiplier = car.getFloat("highPitchMultiplier");
        pitchMultiplier = car.getFloat("pitchMultiplier");
        idlePitchMultiplier = car.getFloat("idlePitchMultiplier");
        volumeMultiplier = car.getFloat("volumeMultiplier");
        decelVolumeMultiplier = car.getFloat("decelVolumeMultiplier");
        idleVolumeMultiplier = car.getFloat("idleVolumeMultiplier");
        pitchAlpha = car.getFloat("pitchTransitionAlpha");
        pitchAlphaHigh = car.getFloat("pitchTransitionAlphaHigh");
        highThreshold = car.getFloat("pitchTransitionHighThreshold");
        volumeAlpha = car.getFloat("volumeTransitionAlpha");
        ease = car.getBoolean("easeSound");
        pitch = car.getFloat("pitch");
        skidVolume = car.getFloat("currentVolume");
        if (effects != null && effects.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Audio effects version");
        JsonValue fx = effects == null ? null : effects.require("vehicles").require(id);
        wheels = fx == null ? 4 : fx.getInt("wheels");
        awd = fx != null && fx.getBoolean("awd");
        voices = new Loop[effects == null ? 0 : effects.getInt("maxSounds")];
        impacts = effects == null ? null : new Group(root, effects.require("impact"));
        if (bank != null && bank.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Parts audio version");
        JsonValue profile = bank == null || upgrade == null ? null : bank.require("vehicles").get(id);
        float ratedHp = profile != null && profile.getBoolean("hasExhaust")
                ? upgrade.getFloat("fittedHorsepower") : fx == null ? 0 : fx.getFloat("exhaustHP", 0);
        if (voice == null && ratedHp >= Exhaust.MIN_HP) {
            int level = profile == null ? 0 : upgrade.getInt("exhaustLevel", 0);
            exhaust = new Exhaust(ratedHp, random, level);
            if (level > 0) {
                JsonValue tier = bank.require("tiers").require(Integer.toString(level));
                pops = new Group(root.parent(), tier.require("pop"));
                clatter = new Group(root.parent(), tier.require("clatter"));
                popPitch = tier.getFloat("pitch");
                clatterPitch = bank.getFloat("clatterPitch");
            } else {
                pops = new Group(root, effects.require("exhaust"));
                clatter = null;
                popPitch = effects.getFloat("popBangPitch");
                clatterPitch = 0;
            }
            globalPitch = effects.getFloat("globalPitch");
        } else {
            exhaust = null;
            pops = clatter = null;
            popPitch = clatterPitch = globalPitch = 0;
        }
        boolean fittedTurbo = profile != null && upgrade.getInt("turboLevel", 0) > 0;
        JsonValue turbo = fittedTurbo ? profile : fx;
        if (voice == null && turbo != null && turbo.has("turboVolume")) {
            compressor = new Loop(root, effects.require("compressor"), null);
            valve = fittedTurbo ? new Loop(root.parent(), bank.require("valve"), null)
                    : new Loop(root, effects.require("valve"), null);
            turboVolume = turbo.getFloat("turboVolume");
            valveVolume = turbo.getFloat("turboValveVolume");
            rpmThreshold = turbo.getFloat("turboSoundRPMThreshold");
            valveDelay = turbo.getFloat("valveSoundPressureThreshold");
        } else {
            compressor = valve = null;
            turboVolume = valveVolume = rpmThreshold = valveDelay = 0;
        }
    }

    boolean isOffRoad(int softWheels) { return awd ? softWheels > 2 : softWheels == 2; }

    void resetEffects() {
        if (voice != null) voice.reset();
        skid.stop();
        softSkid.stop();
        valveRecovery = 0;
        hasImpact = false;
        Arrays.fill(voices, null);
        if (exhaust != null) exhaust.reset();
        if (compressor != null) {
            compressor.stop();
            valve.stop();
        }
    }

    void impact(int layer, float impulse, float speed, long now) {
        if (impacts == null || (hasImpact && now - lastImpact < 100_000_000L)) return;
        // Even a silent layer consumes the real-time interval before the clip group is selected.
        lastImpact = now;
        hasImpact = true;
        float volume = Math.min(1, impulse * (1f / 50000)) + Math.min(1, speed * (1f / 100));
        switch (layer) {
            case 10:
                volume *= 1.2f;
                break;
            case 0: case 9: case 11: case 12: case 14: case 15: case 19: case 21:
                break;
            default:
                return;
        }
        play(impacts.choose(random), Math.min(1, volume), 1);
    }

    void exhaust(float dt, float outputHp, float rpmScale, float throttle, int gear) {
        if (exhaust == null) return;
        Exhaust.Burst event = exhaust.step(dt, outputHp, rpmScale, throttle, gear);
        if (event != null) {
            float rate = event.clattering ? clatterPitch : popPitch;
            play((event.clattering ? clatter : pops).choose(random), event.volume, rate * event.pitch * globalPitch);
        }
    }

    void prepareExplosion(FileHandle root, JsonValue bank) {
        if (bank.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Challenge audio version");
        JsonValue group = bank.require("explosion");
        JsonValue choices = group.require("choices");
        int clip = choices.getInt(random.nextInt(choices.size));
        explosion = new Loop(root, group.require("clips").require(clip), null);
    }

    void explosion() {
        if (explosion == null) return;
        play(explosion, 1, 1);
        explosion = null;
    }

    private void play(Loop clip, float volume, float pitch) {
        for (int i = 0; i < voices.length; ++i) {
            if (voices[i] != null && voices[i].active) continue;
            voices[i] = clip;
            voices[i].trigger(pitch, volume);
            return;
        }
    }

    void turbo(float ratio, float pressure, float highTime, float rawThrottle) {
        if (compressor == null) return;
        if (valveRecovery > 0) valveRecovery--;
        if (ratio >= rpmThreshold) {
            float fraction = (ratio - rpmThreshold) / (1 - rpmThreshold);
            compressor.target(1, turboVolume * Math.min(1, fraction), 1);
        } else compressor.stop();
        if (rawThrottle < .5f && highTime > valveDelay && valveRecovery == 0) {
            valve.trigger(1, pressure * valveVolume);
            valveRecovery = 200;
        }
    }

    // Easing is applied per frame. The PCM output clock is independent of the game loop.
    void update(float rev, float throttle, float brake, float mph, boolean reverse,
                float skidLevel, boolean offRoad, boolean airborne, boolean water) {
        update(rev, throttle, brake, mph, reverse, skidLevel, offRoad, airborne, water, skidLevel >= .15f);
    }

    void update(float rev, float throttle, float brake, float mph, boolean reverse,
                float skidLevel, boolean offRoad, boolean airborne, boolean water, boolean skidFlag) {
        float blend = ease ? volumeAlpha : 1;
        if (voice == null) updateLoops(rev, throttle, brake, mph, reverse, blend);

        float gain = (.4f + .7f * skidLevel) * (offRoad ? .33f : 1);
        if (mph < 2 && throttle < .5f && brake < .5f) gain *= .001f;
        skidVolume += blend * (gain - skidVolume);
        boolean skidding = skidFlag && !airborne && !water;
        if (skidding && !offRoad) skid.target(1, Math.min(1, skidVolume), 1);
        else skid.stop();
        if (skidding && offRoad) softSkid.target(1, Math.min(1, skidVolume), 1);
        else softSkid.stop();
    }

    private void updateLoops(float rev, float throttle, float brake, float mph, boolean reverse, float blend) {
        float targetPitch = lowPitchMin * (1 - rev) + lowPitchMax * rev;
        float alpha = rev > highThreshold ? pitchAlphaHigh : pitchAlpha;
        pitch = Math.min(lowPitchMax, ease ? pitch + alpha * (targetPitch - pitch) : targetPitch);
        float lowRate = pitchMultiplier * pitch, highRate = highPitchMultiplier * lowRate;
        float pedal = Math.abs(reverse ? brake : throttle);
        float band = Math.min(1, Math.max(0, (rev - .2f) / .6f));
        float accel = 1 - square(1 - pedal), coast = 1 - square(pedal);
        float high = 1 - square(1 - band), low = 1 - square(band);
        float on = volumeMultiplier * (reverse ? .5f : 1);
        float off = decelVolumeMultiplier * (reverse ? .5f : 1);
        float lowCoast = off * coast * low;
        if (idle != null && mph < 5) {
            float gain = volumeMultiplier * coast * low * (rev > 0 ? .15f / rev : 15000.001f);
            idle.target((idlePitchMultiplier + lowRate) * .5f, idleVolumeMultiplier * Math.min(gain, 1), volumeAlpha);
            // Idle replaces the low coast voice at zero revs. This write follows reverse attenuation.
            lowCoast = coast * low * decelVolumeMultiplier * Math.min(1, rev / .15f);
        } else if (idle != null) {
            idle.stop();
        }
        lowOn.target(lowRate, on * accel * low, blend);
        lowOff.target(lowRate, lowCoast, blend);
        highOn.target(highRate, on * accel * high, blend);
        highOff.target(highRate, off * coast * high, blend);
    }

    private static float square(float v) { return v * v; }

    void render(float[] mix, short[] output) {
        if (voice != null) {
            voice.render(mix);
        } else {
            Arrays.fill(mix, 0);
            highOn.add(mix);
            lowOn.add(mix);
            highOff.add(mix);
            lowOff.add(mix);
            if (idle != null) idle.add(mix);
        }
        skid.add(mix);
        softSkid.add(mix);
        if (compressor != null) {
            compressor.add(mix);
            valve.add(mix, false);
        }
        for (Loop voice : voices) if (voice != null) voice.add(mix, false);
        for (int i = 0; i < mix.length; i++) {
            float sample = mix[i];
            if (voice != null && Math.abs(sample) > 24576) {
                // A soft knee leaves room for simultaneous impacts and tire squeal.
                float over = Math.abs(sample) - 24576;
                sample = Math.copySign(24576 + 7168 * over / (7168 + over), sample);
            }
            output[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample)));
        }
    }
}
