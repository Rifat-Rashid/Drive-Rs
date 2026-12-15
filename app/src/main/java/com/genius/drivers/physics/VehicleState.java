package com.genius.drivers.physics;

/** Reused snapshot in world coordinates (+Y up, +Z forward). Angular speed is rad/s. */
public final class VehicleState {
    public float x, y, z, qx, qy, qz, qw = 1;
    public float vx, vy, vz, wx, wy, wz;
    public final boolean[] grounded;
    public final int[] hitLayer;
    public final float[] rpm, forwardSlip, sidewaysSlip, load, jounce, spinRadians, localHitY;
    public final float[] hitX, hitY, hitZ, normalX, normalY, normalZ;
    public final float[] forwardX, forwardY, forwardZ, sidewaysX, sidewaysY, sidewaysZ;
    final float[] packet;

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
        packet = new float[13 + 20 * count];
    }

    void decode() {
        x = packet[0];
        y = packet[1];
        z = packet[2];
        qx = packet[3];
        qy = packet[4];
        qz = packet[5];
        qw = packet[6];
        vx = packet[7];
        vy = packet[8];
        vz = packet[9];
        wx = packet[10];
        wy = packet[11];
        wz = packet[12];
        for (int i = 0, p = 13; i < rpm.length; i++) {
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
    }
}
