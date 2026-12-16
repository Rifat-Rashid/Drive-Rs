package com.genius.drivers.audio;

import org.junit.Test;
import static org.junit.Assert.*;

public final class WaterAudioTest {
    @Test public void oneImpactAcrossFourWheelsAndResetRearmsIt() {
        WaterAudio sound=new WaterAudio();
        assertFalse(sound.entry(0,.01f));
        assertTrue(sound.entry(.85f,.01f));
        for (int i=0;i<3;i++) assertFalse(sound.entry(.8f,.15f));
        assertFalse(sound.entry(0,1));
        assertTrue(sound.entry(.2f,.01f));
        assertFalse(sound.entry(.3f,.01f));
        sound.stop();
        assertTrue(sound.entry(.3f,.01f));
    }
}
