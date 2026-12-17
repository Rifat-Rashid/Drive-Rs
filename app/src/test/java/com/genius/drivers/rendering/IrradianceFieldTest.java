package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class IrradianceFieldTest {
    @Test public void briefOverheadObjectsDoNotFlashTheLamps() {
        IrradianceField field=new IrradianceField();
        field.advance(true,.04f);
        assertTrue(field.sheltered());
        assertEquals(0,field.enclosure(),0);
        field.advance(false,.1f);
        assertFalse(field.sheltered());
        assertEquals(0,field.enclosure(),0);
    }

    @Test public void followsTheSimulationClockThroughAPortalAndReset() {
        IrradianceField field=new IrradianceField();
        for (int i=0;i<30;i++) field.advance(true,.01f);
        assertEquals(1,field.enclosure(),0);
        field.advance(false,.2f);
        assertEquals(.5f,field.enclosure(),.0001f);
        assertFalse(field.sheltered());
        field.advance(false,.3f);
        assertEquals(0,field.enclosure(),0);
        field.advance(true,.4f);
        field.reset();
        assertFalse(field.sheltered());
        assertEquals(0,field.enclosure(),0);
    }
}
