package com.genius.drivers.rendering;

import org.junit.Test;

import java.nio.ByteBuffer;

import static org.junit.Assert.*;

public final class BeachMaskTest {
    @Test public void samplesRedInSimulationCoordinatesAndKeepsUploadIntact() {
        ByteBuffer rgba=ByteBuffer.allocateDirect(16);
        for (int value:new int[]{255,128,64,0})
            rgba.put((byte)value).put((byte)255).put((byte)99).put((byte)7);
        rgba.position(4);
        BeachMask m=new BeachMask(2,2,rgba);
        assertEquals(4,rgba.position());
        rgba.put(0,(byte)0);
        assertEquals(1,m.sample(0,1000),0);
        assertEquals(64/255f,m.sample(0,0),0);
        assertEquals(0,m.sample(1000,0),0);
        assertEquals(128/255f,m.sample(1000,1000),0);
        assertEquals((255+128+64)/(4*255f),m.sample(500,500),.00001f);
        assertEquals(1,m.sample(-.01f,1000.01f),0);
    }
}
