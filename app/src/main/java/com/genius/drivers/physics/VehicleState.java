package com.genius.drivers.physics;

/** Reused snapshot in world coordinates (+Y up, +Z forward). Angular speed is rad/s. */
public final class VehicleState {
    private static final int MAX_IMPACTS = 32;
    public float x, y, z, qx, qy, qz, qw = 1;
    public float vx, vy, vz, wx, wy, wz;
    public final boolean[] grounded;
    public final int[] hitLayer;
    public final float[] rpm, forwardSlip, sidewaysSlip, load, jounce, spinRadians, localHitY;
    public final float[] hitX, hitY, hitZ, normalX, normalY, normalZ;
    public final float[] forwardX, forwardY, forwardZ, sidewaysX, sidewaysY, sidewaysZ;
    /** New chassis contacts in the last fixed step, in solver report order. */
    public int impactCount;
    public boolean impactOverflow;
    public final int[] impactLayer = new int[MAX_IMPACTS];
    /** Magnitudes of the summed contact impulses (N s) and relative linear velocities (m/s). */
    public final float[] impactImpulse = new float[MAX_IMPACTS], impactSpeed = new float[MAX_IMPACTS];

    static int capacity(int wheels) {
        return 13 + 20 * wheels + 2 + 3 * MAX_IMPACTS;
    }

    public VehicleState(int count) {
        grounded = new boolean[count];
        hitLayer = new int[count];
        rpm = new float[count];
        forwardSlip = new float[count];
        sidewaysSlip = new float[count];
        load = new float[count];
        jounce = new float[count];
        spinRadians = new float[count];
        localHitY = new float[count];
        hitX = new float[count];
        hitY = new float[count];
        hitZ = new float[count];
        normalX = new float[count];
        normalY = new float[count];
        normalZ = new float[count];
        forwardX = new float[count];
        forwardY = new float[count];
        forwardZ = new float[count];
        sidewaysX = new float[count];
        sidewaysY = new float[count];
        sidewaysZ = new float[count];
    }

    /** Native snapshots are packed consecutively with just the live impact records. */
    int decode(float[] packet, int p) {
        x = packet[p++];
        y = packet[p++];
        z = packet[p++];
        qx = packet[p++];
        qy = packet[p++];
        qz = packet[p++];
        qw = packet[p++];
        vx = packet[p++];
        vy = packet[p++];
        vz = packet[p++];
        wx = packet[p++];
        wy = packet[p++];
        wz = packet[p++];
        for (int i = 0; i < rpm.length; i++) {
            rpm[i] = packet[p++];
            forwardSlip[i] = packet[p++];
            sidewaysSlip[i] = packet[p++];
            load[i] = packet[p++];
            jounce[i] = packet[p++];
            spinRadians[i] = packet[p++];
            localHitY[i] = packet[p++];
            hitLayer[i] = (int) packet[p++];
            grounded[i] = hitLayer[i] >= 0;
            hitX[i] = packet[p++];
            hitY[i] = packet[p++];
            hitZ[i] = packet[p++];
            normalX[i] = packet[p++];
            normalY[i] = packet[p++];
            normalZ[i] = packet[p++];
            forwardX[i] = packet[p++];
            forwardY[i] = packet[p++];
            forwardZ[i] = packet[p++];
            sidewaysX[i] = packet[p++];
            sidewaysY[i] = packet[p++];
            sidewaysZ[i] = packet[p++];
        }
        impactCount = (int) packet[p++];
        impactOverflow = packet[p++] != 0;
        for (int i = 0; i < impactCount; ++i) {
            impactLayer[i] = (int) packet[p++];
            impactImpulse[i] = packet[p++];
            impactSpeed[i] = packet[p++];
        }
        return p;
    }
}
