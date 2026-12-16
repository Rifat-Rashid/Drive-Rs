package com.genius.drivers.audio;

import static org.junit.Assert.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Random;

public class LaFerrariEngineTest {
    private static final int RATE = EngineMixer.RATE;
    @Rule public final TemporaryFolder dir = new TemporaryFolder();

    private static float[] render(LaFerrariEngine voice, int frames) {
        float[] data = new float[frames];
        voice.render(data);
        return data;
    }

    private static double rms(float[] data) {
        double sum = 0;
        for (float x : data) sum += x * x;
        return Math.sqrt(sum / data.length) / 32768;
    }

    // First resolve short neighboring bins to allow natural cycle-to-cycle variation.
    private static double amplitude(float[] data, double hz) {
        double power = 0;
        for (int offset = -2; offset <= 2; ++offset) {
            double re = 0, im = 0;
            for (int i = 0; i < data.length; ++i) {
                double phase = 2 * Math.PI * (hz + offset) * i / RATE;
                re += data[i] * Math.cos(phase);
                im += data[i] * Math.sin(phase);
            }
            power += re * re + im * im;
        }
        return 2 * Math.sqrt(power) / data.length / 32768;
    }

    @Test public void starterFlareAndFastIdleSettleToWarmIdle() {
        LaFerrariEngine engine = new LaFerrariEngine();
        engine.drive(950, 0, 0, false, 0, 0);
        double starter = rms(render(engine, RATE / 2));
        render(engine, RATE / 5);
        double flare = rms(render(engine, RATE / 5));
        render(engine, RATE);
        float[] cold = render(engine, RATE);
        assertTrue(starter > .005 && flare > 2 * starter);
        assertTrue(flare > rms(cold));
        assertTrue(amplitude(cold, 135) > 5 * amplitude(cold, 95));
        float[] skip = new float[RATE];
        for (int i = 0; i < 8; i++) engine.render(skip);
        float[] warm = render(engine, RATE);
        // The ninth engine order at warm idle lies only 7.5 Hz above the
        // cold firing tone. Check both peaks against the valley between them.
        assertTrue(amplitude(warm, 95) > 5 * amplitude(warm, 115));
        assertTrue(amplitude(warm, 142.5) > 5 * amplitude(warm, 115));
        assertTrue(amplitude(warm, 95) > amplitude(warm, 135));
    }

    @Test public void pitchTracksSixFiringsPerTurnAndStopsAtRedline() {
        LaFerrariEngine voice = new LaFerrariEngine();
        for (int rpm : new int[]{3100, 5200, 7420, 8950, 9250, 10000}) {
            voice.drive(rpm, 1, 3, false, 0, 0);
            render(voice, RATE / 4);
            float[] data = render(voice, RATE);
            double firing = Math.min(9250, rpm) * .1;
            assertTrue("Firing order at " + rpm,
                    amplitude(data, firing) > 4 * amplitude(data, firing + 20));
            assertTrue(rms(data) > .1);
            for (float value : data) assertTrue(Math.abs(value) < 29000);
        }
    }

    @Test public void upshiftCutsTorqueAndCoastingInGearAddsEngineBraking() {
        LaFerrariEngine voice = new LaFerrariEngine();
        voice.drive(8200, 1, 4, false, 0, 0);
        render(voice, RATE);
        double loaded = rms(render(voice, RATE / 4));
        voice.drive(8200, 1, 5, true, 0, 0);
        double cut = rms(render(voice, RATE / 10));
        assertTrue(cut < .65 * loaded);
        voice.drive(8200, 1, 5, false, 0, 0);
        assertTrue(rms(render(voice, RATE / 4)) > 1.4 * cut);
        voice.drive(8200, 0, 5, false, 0, 0);
        render(voice, RATE);
        double braking = rms(render(voice, RATE / 2));
        voice.drive(8200, 0, 0, false, 0, 0);
        render(voice, RATE / 4);
        double neutral = rms(render(voice, RATE / 2));
        assertTrue(loaded > braking && braking > 1.04 * neutral);
    }

    @Test public void reverseRespondsImmediatelyAndIgnoresCompressorControls() {
        LaFerrariEngine a = new LaFerrariEngine(), b = new LaFerrariEngine();
        a.drive(3400, .7f, -1, false, 0, 0);
        b.drive(3400, .7f, -1, false, 1, 1);
        float[] driven = render(a, RATE / 3);
        assertArrayEquals(driven, render(b, RATE / 3), 0);
        assertTrue(rms(driven) > .085);
        a.reset();
        assertArrayEquals(render(new LaFerrariEngine(), RATE), render(a, RATE), 0);
    }

    @Test public void sampleClockIsIndependentOfDeviceBlockLength() {
        LaFerrariEngine a = new LaFerrariEngine(), b = new LaFerrariEngine();
        for (int speed = 1000; speed <= 9250; speed += 250) {
            a.drive(speed, .8f, 3, false, 0, 0);
            b.drive(speed, .8f, 3, false, 0, 0);
            float[] expected = render(a, 17 * 127);
            for (int block = 0; block < 17; ++block) {
                float[] actual = render(b, 127);
                for (int i = 0; i < 127; ++i) assertEquals(expected[block * 127 + i], actual[i], 0);
            }
        }
    }

    @Test public void catalogRouteNeedsOnlySkidsAndStereoPreservesMono() {
        FileHandle root = new FileHandle(dir.getRoot());
        root.child("tires").writeBytes(new byte[8], false);
        JsonReader reader = new JsonReader();
        String clip = "{path:tires,sampleRate:44100}";
        JsonValue config = reader.parse("{schemaVersion:1,vehicles:{LaFerrari:{rearWheels:[2,3],"
                + "lowPitchMin:1,lowPitchMax:6,pitchMultiplier:1,highPitchMultiplier:0.25,"
                + "idlePitchMultiplier:1,pitchTransitionAlpha:1,pitchTransitionAlphaHigh:1,"
                + "pitchTransitionHighThreshold:0.5,volumeMultiplier:0.5,decelVolumeMultiplier:0.25,"
                + "idleVolumeMultiplier:0.5,volumeTransitionAlpha:1,easeSound:true,pitch:0,currentVolume:0,"
                + "skidClip:" + clip + "}},softSkids:[" + clip + "]}");
        EngineMixer m = new EngineMixer(root, config, "LaFerrari", new Random(28));
        assertTrue(m.voice instanceof LaFerrariEngine);
        m.voice.drive(7800, 1, 3, false, 0, 0);
        short[] mono = new short[4096], stereo = new short[8192];
        m.render(new float[mono.length], mono);
        m.voice.stereo(mono, stereo);
        boolean differs = false;
        for (int i = 0; i < mono.length; ++i) {
            int l = stereo[2 * i], r = stereo[2 * i + 1];
            assertEquals(2 * mono[i], l + r);
            assertTrue(Math.abs(l) <= 31744 && Math.abs(r) <= 31744);
            differs |= l != r;
        }
        assertTrue(differs);
    }
}
