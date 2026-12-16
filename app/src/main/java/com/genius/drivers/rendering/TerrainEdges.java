package com.genius.drivers.rendering;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/** Common height derivatives for touching terrain tiles. Each strip includes both corners. */
final class TerrainEdges {
    private static final int SIDE = 1000;
    private static final int INTERVALS = 256;
    private static final int COMPONENTS = 3 * (INTERVALS + 1);
    private static final int RECORD_BYTES = 5 + 2 * COMPONENTS;
    private final Map<Integer,short[]> alongX = new HashMap<>(), alongZ = new HashMap<>();

    TerrainEdges(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (b.remaining() < 8 || b.getInt() != 0x314e4554) throw new IllegalArgumentException("Terrain edge header");
        int count = b.getInt();
        if (count < 1 || (long)count * RECORD_BYTES != b.remaining())
            throw new IllegalArgumentException("Terrain edge count");
        for (int i = 0; i < count; i++) {
            int x = b.getShort(), z = b.getShort(), axis = b.get();
            if (x % SIDE != 0 || z % SIDE != 0 || (axis != 0 && axis != 1))
                throw new IllegalArgumentException("Terrain edge origin");
            short[] strip = new short[COMPONENTS];
            for (int j = 0; j < strip.length; j += 3) {
                int nx = strip[j] = b.getShort();
                int ny = strip[j+1] = b.getShort();
                int nz = strip[j+2] = b.getShort();
                long length2 = (long)nx*nx + (long)ny*ny + (long)nz*nz;
                if (ny <= 0 || Math.abs(length2 - 32767L*32767) > 65536)
                    throw new IllegalArgumentException("Terrain edge normal");
            }
            if ((axis == 0 ? alongX : alongZ).put(key(x,z), strip) != null)
                throw new IllegalArgumentException("Duplicate terrain edge");
        }
    }

    private static int key(int x, int z) {
        return (x / SIDE << 16) | (z / SIDE & 65535);
    }

    /** Vertices have already been reflected across Z. Leave position, UV and color untouched. */
    void apply(int x, int z, float[] vertices) {
        short[] west = alongZ.get(key(x,z)), east = alongZ.get(key(x+SIDE,z));
        short[] south = alongX.get(key(x,z)), north = alongX.get(key(x,z+SIDE));
        for (int i = 0; i < vertices.length; i += 9) {
            float dx = vertices[i] - x, dz = -vertices[i+2] - z;
            short[] strip = dx == 0 ? west : dx == SIDE ? east : null;
            float distance = dz;
            if (strip == null) {
                strip = dz == 0 ? south : dz == SIDE ? north : null;
                if (strip == null) continue;
                distance = dx;
            }
            int k = Math.round(distance * INTERVALS / SIDE);
            if (k < 0 || k > INTERVALS || distance != k * (SIDE / (float)INTERVALS)) continue;
            vertices[i+3] = strip[3*k] / 32767f;
            vertices[i+4] = strip[3*k+1] / 32767f;
            vertices[i+5] = -strip[3*k+2] / 32767f;
        }
    }
}
