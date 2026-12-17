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
    private int waterContacts;

    public DriveCommand(int count) {
        steerDegrees = new float[count];
        motorTorque = new float[count];
        brakeTorque = new float[count];
        forwardStiffness = new float[count];
        sidewaysStiffness = new float[count];
        wheelDamping = new float[count];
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
        waterContacts = 0;
    }

    /** A submerged terrain contact keeps the existing water and drag response. */
    public void waterContact(int wheel) { waterContacts |= 1 << wheel; }

    /** Append this chassis in native command order and return the next free float. */
    int encode(float[] packet, int p) {
        return encode(packet, p, null, null, 1);
    }

    /** Scale the packet only. Traffic may retain a command over multiple fixed solves. */
    int encode(float[] packet, int p, VehicleState state, AlpineWinter winter, float pavementGrip) {
        packet[p++] = forceX;
        packet[p++] = forceY;
        packet[p++] = forceZ;
        packet[p++] = torqueX;
        packet[p++] = torqueY;
        packet[p++] = torqueZ;
        packet[p++] = replaceVelocity ? 1 : 0;
        packet[p++] = vx;
        packet[p++] = vy;
        packet[p++] = vz;
        packet[p++] = wx;
        packet[p++] = wy;
        packet[p++] = wz;
        for (int i = 0; i < steerDegrees.length; i++) {
            packet[p++] = steerDegrees[i];
            packet[p++] = motorTorque[i];
            packet[p++] = brakeTorque[i];
            float scale = 1;
            if (winter != null && state.grounded[i] && (waterContacts & (1 << i)) == 0)
                scale = winter.wheelScale(state.hitLayer[i], state.hitX[i], state.hitY[i],
                        state.hitZ[i], pavementGrip);
            packet[p++] = forwardStiffness[i] * scale;
            packet[p++] = sidewaysStiffness[i] * scale;
            packet[p++] = wheelDamping[i];
        }
        return p;
    }
}
