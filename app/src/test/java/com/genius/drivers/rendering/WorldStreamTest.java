package com.genius.drivers.rendering;

import org.junit.Test;
import java.util.HashSet;
import static org.junit.Assert.*;

public final class WorldStreamTest {
    @Test public void floorAcrossSignedWorldBoundaries() {
        assertEquals(-1,WorldStream.cell(-0.0001f));
        assertEquals(0,WorldStream.cell(0));
        assertEquals(1,WorldStream.cell(500));
        assertEquals(-1,WorldStream.cell(-500));
        assertEquals(-2,WorldStream.cell(-500.001f));
        assertEquals(-7,WorldStream.cell(-3187.02f));
        assertEquals(3,WorldStream.cell(1587.1f));
    }

    @Test public void cellKeysAreUniqueAcrossAxes() {
        HashSet<Integer> keys=new HashSet<>();
        for (int x=-20;x<=20;x++) for (int z=-20;z<=20;z++)
            assertTrue(keys.add(WorldStream.id(x,z)));
    }
}
