package com.genius.drivers.physics;

import java.util.Arrays;

/** One fixed step of wheel inputs and world-space body forces (SI units). */
public final class DriveCommand {
    public final float[] steerDegrees, motorTorque, brakeTorque;
    public final float[] forwardStiffness, sidewaysStiffness, wheelDamping;
    public float forceX, forceY, forceZ;
    public float torqueX, torqueY, torqueZ;
    public boolean replaceVelocity;
    public float vx, vy, vz, wx, wy, wz;
    private final float[] packet;

    public DriveCommand(int count) {
        steerDegrees = new float[count];
        motorTorque = new float[count];
        brakeTorque = new float[count];
        forwardStiffness = new float[count];
        sidewaysStiffness = new float[count];
        wheelDamping = new float[count];
        packet = new float[13 + 6 * count];
    }

    public DriveCommand(VehicleConfig config) {
        this(config.count);
        reset(config);
    }

    public void reset(VehicleConfig config) {
        if (config.count != steerDegrees.length) throw new IllegalArgumentException("Wheel count");
        Arrays.fill(steerDegrees, 0);
        Arrays.fill(motorTorque, 0);
        Arrays.fill(brakeTorque, 0);
        System.arraycopy(config.forwardStiffness, 0, forwardStiffness, 0, config.count);
        System.arraycopy(config.sidewaysStiffness, 0, sidewaysStiffness, 0, config.count);
        System.arraycopy(config.wheelDamping, 0, wheelDamping, 0, config.count);
        forceX = forceY = forceZ = torqueX = torqueY = torqueZ = 0;
        vx = vy = vz = wx = wy = wz = 0;
        replaceVelocity = false;
    }

    float[] encode() {
        packet[0] = forceX;
        packet[1] = forceY;
        packet[2] = forceZ;
        packet[3] = torqueX;
        packet[4] = torqueY;
        packet[5] = torqueZ;
        packet[6] = replaceVelocity ? 1 : 0;
        packet[7] = vx;
        packet[8] = vy;
        packet[9] = vz;
        packet[10] = wx;
        packet[11] = wy;
        packet[12] = wz;
        for (int i = 0, p = 13; i < steerDegrees.length; i++) {
            packet[p++] = steerDegrees[i];
            packet[p++] = motorTorque[i];
            packet[p++] = brakeTorque[i];
            packet[p++] = forwardStiffness[i];
            packet[p++] = sidewaysStiffness[i];
            packet[p++] = wheelDamping[i];
        }
        return packet;
    }
}
