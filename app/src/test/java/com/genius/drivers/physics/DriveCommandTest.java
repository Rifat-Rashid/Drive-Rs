package com.genius.drivers.physics;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DriveCommandTest {
    @Test public void appendCommandsWithoutGapsOrOverwritingAdjacentData() {
        DriveCommand car = new DriveCommand(4);
        car.forceX = 1; car.forceY = 2; car.forceZ = 3;
        car.torqueX = 4; car.torqueY = 5; car.torqueZ = 6;
        car.replaceVelocity = true;
        car.vx = 8; car.vy = 9; car.vz = 10;
        car.wx = 11; car.wy = 12; car.wz = 13;
        for (int i = 0; i < 4; i++) {
            car.steerDegrees[i] = 14 + 6 * i;
            car.motorTorque[i] = 15 + 6 * i;
            car.brakeTorque[i] = 16 + 6 * i;
            car.forwardStiffness[i] = 17 + 6 * i;
            car.sidewaysStiffness[i] = 18 + 6 * i;
            car.wheelDamping[i] = 19 + 6 * i;
        }
        DriveCommand truck = new DriveCommand(6);
        truck.wheelDamping[5] = 101;
        float[] packet = new float[1 + 37 + 49 + 1];
        Arrays.fill(packet, -1);
        int end = car.encode(packet, 1);
        assertEquals(38, end);
        assertEquals(87, truck.encode(packet, end));
        assertEquals(-1, packet[0], 0);
        for (int i = 1; i < end; ++i) assertEquals(i == 7 ? 1 : i, packet[i], 0);
        for (int i = end; i < 86; ++i) assertEquals(0, packet[i], 0);
        assertEquals(101, packet[86], 0);
        assertEquals(-1, packet[87], 0);
    }
}
