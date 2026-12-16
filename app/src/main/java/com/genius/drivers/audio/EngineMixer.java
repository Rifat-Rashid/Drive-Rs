package com.genius.drivers.audio;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

/** A four-channel engine with independent idle and tire loops. All source samples are mono. */
final class EngineMixer {
    static final int RATE = 44100;
    private static final class Loop {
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

        void target(float speed, float gain, float alpha) {
            pitch = speed;
            volume += alpha * (gain - volume);
            active = true;
        }

        void stop() {
            active = false;
            position = 0;
        }

        void add(float[] output) {
            if (!active) return;
            double phase = position, increment = pitch * step;
            for (int i = 0; i < output.length; i++) {
                int a = (int) phase, b = a + 1 == pcm.length ? 0 : a + 1;
                float value = pcm[a] + (pcm[b] - pcm[a]) * (float) (phase - a);
                output[i] += value * volume;
                phase += increment;
                if (phase >= pcm.length) phase -= pcm.length;
            }
            position = phase;
        }
    }

    private final Loop highOn, lowOn, highOff, lowOff, idle, skid, softSkid;
    private final float lowPitchMin, lowPitchMax, highPitchMultiplier, pitchMultiplier, idlePitchMultiplier;
    private final float volumeMultiplier, decelVolumeMultiplier, idleVolumeMultiplier;
    private final float pitchAlpha, pitchAlphaHigh, highThreshold, volumeAlpha;
    private final boolean ease;
    final int rearLeft, rearRight;
    private float pitch, skidVolume;

    EngineMixer(FileHandle root, JsonValue audio, String id, Random random) {
        if (audio.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Engine audio version");
        JsonValue car = audio.require("vehicles").require(id);
        highOn = new Loop(root, car.require("highAccelClip"), random);
        lowOn = new Loop(root, car.require("lowAccelClip"), random);
        highOff = new Loop(root, car.require("highDecelClip"), random);
        lowOff = new Loop(root, car.require("lowDecelClip"), random);
        idle = car.has("idleClip") ? new Loop(root, car.get("idleClip"), random) : null;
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
    }

    // Easing is applied per frame. The PCM output clock is independent of the game loop.
    void update(float rev, float throttle, float brake, float mph, boolean reverse,
                float skidLevel, boolean offRoad, boolean airborne, boolean water) {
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
        float blend = ease ? volumeAlpha : 1;
        lowOn.target(lowRate, on * accel * low, blend);
        lowOff.target(lowRate, lowCoast, blend);
        highOn.target(highRate, on * accel * high, blend);
        highOff.target(highRate, off * coast * high, blend);

        float gain = (.4f + .7f * skidLevel) * (offRoad ? .33f : 1);
        if (mph < 2 && throttle < .5f && brake < .5f) gain *= .001f;
        skidVolume += blend * (gain - skidVolume);
        boolean skidding = skidLevel >= .15f && !airborne && !water;
        if (skidding && !offRoad) skid.target(1, Math.min(1, skidVolume), 1);
        else skid.stop();
        if (skidding && offRoad) softSkid.target(1, Math.min(1, skidVolume), 1);
        else softSkid.stop();
    }

    private static float square(float v) { return v * v; }

    void render(float[] mix, short[] output) {
        Arrays.fill(mix, 0);
        highOn.add(mix);
        lowOn.add(mix);
        highOff.add(mix);
        lowOff.add(mix);
        if (idle != null) idle.add(mix);
        skid.add(mix);
        softSkid.add(mix);
        for (int i = 0; i < mix.length; i++) {
            output[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(mix[i])));
        }
    }
}
