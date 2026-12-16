package com.genius.drivers.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.genius.drivers.world.DriveView.Canvas;
import com.genius.drivers.world.DriveView.Control;
import org.junit.Test;

public final class DriveHudTest {
    @Test public void refuelButtonRespectsItsBoundsAtBothAspectRatios() {
        assertTrue(DriveHud.insideRefuel(640, 335, 1280, 720));
        assertFalse(DriveHud.insideRefuel(640, 117, 1280, 720));
        assertFalse(DriveHud.insideRefuel(1002, 335, 1280, 720));
        assertTrue(DriveHud.insideRefuel(1212, 498, 2424, 1080));
        assertFalse(DriveHud.insideRefuel(2240, 691, 2424, 1080));
        assertFalse(DriveHud.insideRefuel(1212, 678, 2424, 1080));
    }

    @Test public void controlsKeepTheirReferenceAnchors() {
        for (Control c : Control.values()) {
            assertEquals(1, c.canvas().scale(1280, 720), 0);
            assertEquals((c.x + c.width/2) * 1280, c.centerX(1280), .001f);
            assertEquals((c.y + c.height/2) * 720, c.centerY(720), .001f);
            assertTrue(c.hit(c.centerX(1280), c.centerY(720), 1280, 720));
        }
    }

    @Test public void wideScreenControlsMatchTheRenderedLocations() {
        checkCenter(Control.LEFT, 214, 691);
        checkCenter(Control.RIGHT, 481, 694);
        checkCenter(Control.BRAKE, 2005, 693);
        checkCenter(Control.THROTTLE, 2240, 691);
        checkCenter(Control.HANDBRAKE, 2248, 396);
        checkCenter(Control.PAUSE, 237, 50);
        checkCenter(Control.RESET, 432, 49);
        float dial = Canvas.INSTRUMENTS.scale(2424, 1080);
        assertEquals(2302, 2424 - dial * 72, 1);
        assertEquals(965, 540 + dial * 252, 1);
    }

    private static void checkCenter(Control c, int px, int py) {
        float scale = c.canvas().scale(2424, 1080);
        float x = c.centerX(2424 / scale) * scale;
        float y = c.centerY(1080 / scale) * scale;
        assertEquals(px, x, 2);
        assertEquals(py, y, 2);
        for (Control other : Control.values()) {
            assertEquals(c == other, other.hit(px, py, 2424, 1080));
        }
        float halfWidth = c.width * Canvas.WIDTH/2 * scale;
        float halfHeight = c.height * Canvas.HEIGHT/2 * scale;
        assertTrue(c.hit(x - halfWidth + 1, y - halfHeight + 1, 2424, 1080));
        assertTrue(c.hit(x + halfWidth - 1, y + halfHeight - 1, 2424, 1080));
        assertFalse(c.hit(x - halfWidth - 1, y, 2424, 1080));
        assertFalse(c.hit(x, y + halfHeight + 1, 2424, 1080));
    }

    @Test public void needleHasIndependentTravelAndStopsAtBothLimits() {
        assertEquals(214, DriveHud.needleAngle(-1), .001f);
        assertEquals(214, DriveHud.needleAngle(0), .001f);
        assertEquals(92, DriveHud.needleAngle(5000), .001f);
        assertEquals(26.12f, DriveHud.needleAngle(7700), .001f);
        assertEquals(-30, DriveHud.needleAngle(10000), .001f);
        assertEquals(-30, DriveHud.needleAngle(12000), .001f);
    }

    @Test public void gearLabelDistinguishesReverseNeutralAndForwardGears() {
        assertEquals("R", DriveHud.gearLabel(-1, false));
        assertEquals("N", DriveHud.gearLabel(0, false));
        assertEquals("1", DriveHud.gearLabel(1, false));
        assertEquals("6", DriveHud.gearLabel(6, false));
        assertEquals("12", DriveHud.gearLabel(12, false));
    }

    @Test public void gearIsHiddenUntilShiftCompletes() {
        assertEquals("-", DriveHud.gearLabel(-1, true));
        assertEquals("-", DriveHud.gearLabel(0, true));
        assertEquals("-", DriveHud.gearLabel(3, true));
    }
}
