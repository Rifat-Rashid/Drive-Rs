package com.genius.drivers.audio;

import static org.junit.Assert.assertEquals;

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

    @Before public void constantVoices() {
        FileHandle root = new FileHandle(folder.getRoot());
        JsonReader reader = new JsonReader();
        JsonValue config = reader.parse("{schemaVersion:1,vehicles:{test:{rearWheels:[2,3],"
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
}
