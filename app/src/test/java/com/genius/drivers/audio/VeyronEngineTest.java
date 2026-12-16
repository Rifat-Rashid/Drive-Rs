package com.genius.drivers.audio;

import static org.junit.Assert.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

public class VeyronEngineTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private static float[] render(VeyronEngine engine, int count) {
        float[] result = new float[count];
        engine.render(result);
        return result;
    }

    private static double rms(float[] signal) {
        double power = 0;
        for (float v : signal) power += v * v;
        return Math.sqrt(power / signal.length) / 32768;
    }

    private static double amplitude(float[] signal, double hz) {
        double re = 0, im = 0;
        for (int i = 0; i < signal.length; i++) {
            double angle = 2 * Math.PI * hz * i / EngineMixer.RATE;
            re += signal[i] * Math.cos(angle);
            im += signal[i] * Math.sin(angle);
        }
        return 2 * Math.hypot(re, im) / (signal.length * 32768);
    }

    @Test public void idleHasEightFiringsPerRevolutionAndLoadBuildsProgressively() {
        VeyronEngine engine = new VeyronEngine();
        float[] idle = render(engine, EngineMixer.RATE);
        double firing = 850 * 8 / 60.0;
        assertTrue(amplitude(idle, firing) > 3 * amplitude(idle, firing + 20));
        assertTrue(rms(idle) > .04);
        engine.drive(3500, .45f, 2, false, .55f, .25f);
        render(engine, 11025);
        double cruise = rms(render(engine, EngineMixer.RATE));
        engine.drive(6300, 1, 2, false, 1, 1);
        render(engine, 11025);
        float[] full = render(engine, EngineMixer.RATE);
        assertTrue(cruise > rms(idle));
        assertTrue(rms(full) > cruise);
        assertTrue(amplitude(full, 6300 / 60.0) > 3 * amplitude(full, 850 / 60.0));
        for (float sample : full) assertTrue(Math.abs(sample) < 29400);
    }

    @Test public void pressureAndGearEventsProduceDistinctResponses() {
        VeyronEngine shift = new VeyronEngine(), hold = new VeyronEngine(), lift = new VeyronEngine();
        for (VeyronEngine voice : new VeyronEngine[]{shift, hold, lift}) {
            voice.drive(6000, 1, 2, false, 1, 1);
            render(voice, 22050);
        }
        shift.drive(6000, 1, 3, true, 1, 1);
        lift.drive(6000, 0, 2, false, 1, 1);
        float[] changing = render(shift, 4410);
        float[] released = render(lift, 4410);
        double steady = rms(render(hold, 4410));
        assertTrue(rms(changing) < steady);
        assertTrue(rms(released) > rms(render(lift, 44100)));
        // Reset during an effect must clear the valve, afterfire and all filter histories.
        shift.reset();
        assertArrayEquals(render(new VeyronEngine(), 8192), render(shift, 8192), 0);
    }

    @Test public void deviceBlockLengthDoesNotChangeTheNote() {
        VeyronEngine small = new VeyronEngine(), large = new VeyronEngine();
        small.drive(5100, .8f, 4, false, .92f, .67f);
        large.drive(5100, .8f, 4, false, .92f, .67f);
        float[] expected = render(large, 512 * 75);
        for (int block = 0; block < 75; ++block) {
            float[] actual = render(small, 512);
            for (int i = 0; i < 512; i++) assertEquals(expected[block * 512 + i], actual[i], 0);
        }
    }

    @Test public void customMixerNeedsNoEngineLoopsAndStereoDownmixSurvivesLoudEffects() {
        FileHandle root = new FileHandle(folder.getRoot());
        ByteBuffer pcm = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN);
        while (pcm.hasRemaining()) pcm.putShort(Short.MAX_VALUE);
        root.child("test").writeBytes(pcm.array(), false);
        JsonReader reader = new JsonReader();
        String clip = "{path:test,sampleRate:44100}";
        JsonValue config = reader.parse("{schemaVersion:1,vehicles:{VeyronSS:{rearWheels:[2,3],"
                + "lowPitchMin:1,lowPitchMax:6,pitchMultiplier:1,highPitchMultiplier:0.25,"
                + "idlePitchMultiplier:1,pitchTransitionAlpha:1,pitchTransitionAlphaHigh:1,"
                + "pitchTransitionHighThreshold:0.5,volumeMultiplier:0.5,decelVolumeMultiplier:0.25,"
                + "idleVolumeMultiplier:0.5,volumeTransitionAlpha:1,easeSound:true,pitch:0,currentVolume:0,"
                + "skidClip:" + clip + "}},softSkids:[" + clip + "]}");
        JsonValue fx = reader.parse("{schemaVersion:1,vehicles:{VeyronSS:{wheels:4,awd:true,"
                + "exhaustHP:1183,turboVolume:0.19}},maxSounds:2,impact:{clips:[" + clip + "],choices:[0]}}");
        EngineMixer mixer = new EngineMixer(root, config, "VeyronSS", new Random(7), fx);
        mixer.veyron.drive(6500, 1, 3, false, 1, 1);
        mixer.update(1, 1, 0, 100, false, 1, false, false, false);
        mixer.impact(10, 50000, 100, 0);
        short[] center = new short[4096], stereo = new short[8192];
        mixer.render(new float[center.length], center);
        mixer.veyron.stereo(center, stereo);
        boolean widened = false;
        for (int i = 0; i < center.length; ++i) {
            int left = stereo[2 * i], right = stereo[2 * i + 1];
            assertEquals(2 * center[i], left + right);
            assertTrue(Math.abs(left) <= 31744 && Math.abs(right) <= 31744);
            widened |= left != right;
        }
        assertTrue(widened);
    }
}
