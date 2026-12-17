package com.genius.drivers.rendering;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import static org.junit.Assert.*;

public final class AlpineLakesTest {
    @Test public void shoreBandsPreserveConcaveBaysAndDoNotFloodNearbyGround() {
        AlpineLakes.Basin lake=new AlpineLakes.Basin(67,
                new float[]{0,42,42,13,13,0},new float[]{0,0,14,14,50,50});
        assertTrue(lake.contains(11,16));
        assertTrue(lake.contains(39,11));
        assertTrue(lake.contains(11,32));
        assertFalse(lake.contains(18,20));
        assertTrue(lake.near(17,33,5));
        assertFalse(lake.near(19,33,5));
        assertFalse(lake.near(-3,-4,4.9f));
        Shoreline water=new Shoreline(lake);
        for (int i=0;i<150;i++) {
            water.advance(null,.01f);
            assertEquals(67,water.height(9,30),.034f);
            assertEquals(Float.NEGATIVE_INFINITY,water.height(18,20),0);
            assertEquals(0,water.sand(9,30),0);
        }
    }

    @Test(expected=IOException.class) public void unsupportedLakeIndexCannotBeUsed() throws IOException {
        AlpineLakes.read(new DataInputStream(new ByteArrayInputStream(new byte[]{0,0,0,0,0,0})));
    }
}