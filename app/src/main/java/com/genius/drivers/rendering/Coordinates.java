package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/** Mapping across Z=0 from forward-positive simulation coordinates to the camera frame. */
public final class Coordinates {
    private Coordinates() {}

    public static Vector3 vector(Vector3 dst, float x, float y, float z) {
        return dst.set(x, y, -z);
    }

    public static Quaternion rotation(Quaternion dst, float x, float y, float z, float w) {
        return dst.set(-x, -y, z, w);
    }

    public static void vertex(float[] data, int i) {
        data[i + 2] = -data[i + 2];
        data[i + 5] = -data[i + 5];
    }

    public static void tangent(float[] data, int i) {
        data[i + 2] = -data[i + 2];
        data[i + 3] = -data[i + 3];
    }
}
