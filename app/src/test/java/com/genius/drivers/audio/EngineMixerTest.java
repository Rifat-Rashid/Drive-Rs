package com.genius.drivers.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

public final class EngineMixerTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private EngineMixer mixer;
    private FileHandle root;
    private JsonValue config;

    @Before public void constantVoices() {
        root = new FileHandle(folder.getRoot());
        JsonReader reader = new JsonReader();
        config = reader.parse("{schemaVersion:1,vehicles:{test:{rearWheels:[2,3],"
                + "lowPitchMin:1,lowPitchMax:6,pitchMultiplier:1,highPitchMultiplier:0.25,"
                + "idlePitchMultiplier:1,pitchTransitionAlpha:1,pitchTransitionAlphaHigh:1,"
                + "pitchTransitionHighThreshold:0.5,volumeMultiplier:0.5,decelVolumeMultiplier:0.25,"
                + "idleVolumeMultiplier:0.5,volumeTransitionAlpha:1,easeSound:true,pitch:0,currentVolume:0}},"
                + "softSkids:[]}");
        String[] keys = {"highAccelClip", "lowAccelClip", "highDecelClip", "lowDecelClip",
                "idleClip", "skidClip", "soft"};
        for (int i = 0; i < keys.length; ++i) {
            ByteBuffer bytes = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
            while (bytes.hasRemaining()) bytes.putShort((short) (1000 * (i + 1)));
            root.child(keys[i]).writeBytes(bytes.array(), false);
            JsonValue source = reader.parse("{sampleRate:44100,path:" + keys[i] + "}");
            if (i == 6) config.require("softSkids").addChild(source);
            else config.require("vehicles").require("test").addChild(keys[i], source);
        }
        mixer = new EngineMixer(root, config, "test", new Random(10));
    }

    private void effects() {
        JsonValue fx = new JsonReader().parse("{schemaVersion:1,vehicles:{test:{wheels:6,awd:true,"
                + "turboVolume:0.5,turboValveVolume:0.75,turboSoundRPMThreshold:0.5,"
                + "valveSoundPressureThreshold:1}},maxSounds:10,"
                + "compressor:{path:highAccelClip,sampleRate:22050},"
                + "valve:{path:lowAccelClip,sampleRate:24000},"
                + "impact:{clips:[{path:idleClip,sampleRate:44100}],choices:[0]}}");
        mixer = new EngineMixer(root, config, "test", new Random(10), fx);
    }

    private short[] renderBlock() {
        short[] output = new short[128];
        mixer.render(new float[output.length], output);
        return output;
    }

    private void expect(int amplitude) {
        short[] output = new short[512];
        mixer.render(new float[output.length], output);
        for (short sample : output) assertEquals(amplitude, sample);
    }

    @Test public void idleGivesWayToLowCoastAtFiveMph() {
        mixer.update(0, 0, 0, 0, false, 0, false, false, false);
        expect(2500);
        mixer.update(0, 0, 0, 5, false, 0, false, false, false);
        expect(1000);
    }

    @Test public void engineCrossfadesBothBandsAndUsesBrakeToReverse() {
        mixer.update(.2f, 1, 0, 6, false, 0, false, false, false);
        expect(1000);
        mixer.update(.5f, 1, 0, 6, false, 0, false, false, false);
        expect(1125);
        mixer.update(.8f, 1, 0, 6, false, 0, false, false, false);
        expect(500);
        mixer.update(.8f, 0, 1, 6, true, 0, false, false, false);
        expect(250);
    }

    @Test public void skidsSwitchSurfaceAndStopWhenAirborneOrSubmerged() {
        mixer.update(.8f, 1, 0, 6, false, .5f, false, false, false);
        expect(5000);
        mixer.update(.8f, 1, 0, 6, false, .5f, true, false, false);
        expect(2233);
        mixer.update(.8f, 1, 0, 6, false, .5f, true, true, false);
        expect(500);
        mixer.update(.8f, 1, 0, 6, false, .5f, false, false, true);
        expect(500);
    }

    @Test public void drivenWheelsAndFixedSkidDecisionControlSurfaceSwitches() {
        assertTrue(mixer.isOffRoad(2));
        assertFalse(mixer.isOffRoad(1));
        effects();
        assertFalse(mixer.isOffRoad(2));
        assertTrue(mixer.isOffRoad(3));
        assertTrue(mixer.isOffRoad(6));
        mixer.update(.8f, 1, 0, 6, false, .5f, false, false, false, false);
        expect(500);
        mixer.update(.8f, 1, 0, 6, false, .5f, false, false, false, true);
        expect(5000);
    }

    @Test public void compressorLoopsOnlyAboveSpoolThreshold() {
        effects();
        mixer.turbo(.49f, 1, 1, 1);
        expect(0);
        mixer.turbo(.75f, 1, 1, 1);
        expect(250);
        mixer.turbo(1, 1, 1, 1);
        expect(500);
        mixer.resetEffects();
        expect(0);
    }

    @Test public void valvePlaysOnceAndUsesRenderFrameRecovery() {
        effects();
        mixer.turbo(0, 1, 1, 0);
        mixer.turbo(0, 1, 2, .5f);
        expect(0);
        mixer.turbo(0, .8f, 2, 0);
        short[] output = renderBlock();
        assertEquals(1200, output[0]);
        assertEquals(1200, output[58]);
        assertEquals(0, output[59]);
        for (int i = 0; i < 199; ++i) mixer.turbo(0, 1, 2, 0);
        expect(0);
        mixer.turbo(0, 1, 2, 0);
        assertEquals(1500, renderBlock()[0]);
        mixer.resetEffects();
        mixer.turbo(0, 1, 2, 0);
        assertEquals(1500, renderBlock()[0]);
    }

    @Test public void silentImpactConsumesCooldownAndSmallImpulsesAreAudible() {
        effects();
        mixer.impact(13, 50000, 100, 0);
        mixer.impact(10, 50000, 100, 99_999_999L);
        expect(0);
        mixer.impact(10, 10000, 30, 100_000_000L);
        assertEquals(3000, renderBlock()[0]);
        mixer.impact(15, 1000, 0, 200_000_000L);
        short[] block = renderBlock();
        assertEquals(100, block[0]);
        assertEquals(100, block[31]);
        assertEquals(0, block[32]);
    }

    @Test public void impactGroupsFollowOtherColliderLayer() {
        effects();
        for (int i = 0; i < 32; ++i) {
            mixer.impact(i, 25000, 0, 100_000_000L * i);
            boolean included = i == 0 || i == 9 || i == 11 || i == 12 || i == 14 || i == 15 || i == 19 || i == 21;
            assertEquals(i == 10 ? 3000 : included ? 2500 : 0, renderBlock()[0]);
        }
    }

    private static Exhaust hotExhaust(float rated) {
        Exhaust exhaust = new Exhaust(rated, new Random() {
            @Override public float nextFloat() { return .8f; }
        });
        for (int i = 0; i < 1200; ++i) assertNull(exhaust.step(.01f, 1500, 1, 1, 1));
        return exhaust;
    }

    @Test public void stockGearPopRequiresHeatPowerAndGearTransition() {
        assertNull(hotExhaust(274).step(.01f, 1500, 1, 1, 2));
        Exhaust hot = hotExhaust(1500);
        assertNull(hot.step(.01f, 1500, 1, 1, 1));
        Exhaust.Burst pop = hot.step(.01f, 1500, 1, 1, 2);
        assertNotNull(pop);
        assertEquals(.6f, pop.volume, .0001f);
        assertEquals(1, pop.pitch, .0001f);
        assertNull(hot.step(.01f, 1500, 1, 1, 3));
        hot.reset();
        assertNull(hot.step(.01f, 1500, 1, 1, 2));
    }

    @Test public void stockReleasePopsAfterTenLowThrottleSteps() {
        Exhaust hot = hotExhaust(1500);
        for (int i = 0; i < 9; ++i) assertNull(hot.step(.01f, 1500, 1, .5f, 1));
        Exhaust.Burst pop = hot.step(.01f, 1500, 1, .5f, 1);
        assertNotNull(pop);
        assertEquals(.57f, pop.volume, .0001f);
        assertEquals(1.06f, pop.pitch, .0001f);
        assertEquals(.126f, pop.duration, .0001f);
        assertEquals(.126f, pop.delay, .0001f);
    }
}
