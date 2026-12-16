package com.genius.drivers.world;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class DriveViewTest {
    @Test public void tiltCompensatesForScreenRotation() {
        assertEquals(.5f,DriveView.tiltAxis(4.903325f,90),1e-6f);
        assertEquals(.5f,DriveView.tiltAxis(-4.903325f,270),1e-6f);
        assertEquals(-.5f,DriveView.tiltAxis(-4.903325f,0),1e-6f);
        assertEquals(-.5f,DriveView.tiltAxis(4.903325f,180),1e-6f);
    }
}
