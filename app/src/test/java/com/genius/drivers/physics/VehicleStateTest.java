package com.genius.drivers.physics;

import org.junit.Test;

import static org.junit.Assert.*;

public final class VehicleStateTest {
    @Test public void reportsEveryEntryAfterTheLastWheelAndClearsOnNextTick() {
        for (int wheels : new int[]{4, 6}) {
            VehicleState state = new VehicleState(wheels);
            int offset = 13 + 20 * wheels;
            state.packet[9] = 15;
            state.packet[offset - 1] = -0.5f;
            float[] events = {2, 0, 0, 812.5f, 13.25f, 12, 210, 7};
            System.arraycopy(events, 0, state.packet, offset, events.length);
            state.decode();
            assertEquals(15, state.vz, 0);
            assertEquals(-0.5f, state.sidewaysZ[wheels - 1], 0);
            assertEquals(2, state.impactCount);
            assertFalse(state.impactOverflow);
            assertEquals(0, state.impactLayer[0]);
            assertEquals(812.5f, state.impactImpulse[0], 0);
            assertEquals(13.25f, state.impactSpeed[0], 0);
            assertEquals(12, state.impactLayer[1]);
            assertEquals(210, state.impactImpulse[1], 0);
            assertEquals(7, state.impactSpeed[1], 0);

            // A short native packet leaves the unused tail unchanged.
            state.packet[offset] = 0;
            state.decode();
            assertEquals(0, state.impactCount);
        }
    }

    @Test public void decodesTheLastAvailableEntryAndOverflowFlag() {
        VehicleState state = new VehicleState(4);
        int offset = 13 + 20 * 4;
        state.packet[offset] = state.impactLayer.length;
        state.packet[offset + 1] = 1;
        state.packet[state.packet.length - 1] = 22;
        state.decode();
        assertTrue(state.impactOverflow);
        assertEquals(22, state.impactSpeed[state.impactCount - 1], 0);
    }
}
