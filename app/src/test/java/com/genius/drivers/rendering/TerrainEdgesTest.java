package com.genius.drivers.rendering;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

public final class TerrainEdgesTest {
    private static final float STEP = 1000f / 256;

    private static byte[] edges(int x, int z, int... directions) {
        ByteBuffer b = ByteBuffer.allocate(8 + directions.length * (5 + 257 * 6)).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x314e4554).putInt(directions.length);
        for (int axis : directions) {
            b.putShort((short)x).putShort((short)z).put((byte)axis);
            for (int i = 0; i <= 256; i++) {
                // A tilted sample near one end catches endpoint and axis reversals.
                if (i == 7) b.putShort((short)-19660).putShort((short)26214).putShort((short)0);
                else b.putShort((short)0).putShort((short)26214).putShort((short)19660);
            }
        }
        return b.array();
    }

    private static float[] vertex(float x, float worldZ) {
        return new float[]{x, 1.875f, -worldZ, .8f, .6f, 0, 3, -7, .125f};
    }

    @Test public void bothSidesOfAJoinUseOneNormalIncludingNegativeCoordinates() {
        TerrainEdges table = new TerrainEdges(edges(-3000,-2000,1));
        for (int i = 0; i <= 256; i++) {
            float[] left = vertex(-3000,-2000+i*STEP);
            float[] right = left.clone();
            right[3] = -.8f;
            table.apply(-4000,-2000,left);
            table.apply(-3000,-2000,right);
            assertArrayEquals(left,right,0);
            assertArrayEquals(i == 7 ? new float[]{-.6f,.8f,0} : new float[]{0,.8f,-.6f},
                    Arrays.copyOfRange(left,3,6),.00002f);
        }
    }

    @Test public void acrossZOnlyTheNormalChangesAndItsZComponentIsReflected() {
        TerrainEdges table = new TerrainEdges(edges(0,1000,0));
        for (int i = 0; i <= 256; i++) {
            float[] expected = vertex(i*STEP,1000);
            float[] south = expected.clone(), north = expected.clone();
            expected[3] = i == 7 ? -19660/32767f : 0;
            expected[4] = 26214/32767f;
            expected[5] = i == 7 ? 0 : -19660/32767f;
            table.apply(0,0,south);
            table.apply(0,1000,north);
            assertArrayEquals(expected,south,0);
            assertArrayEquals(expected,north,0);
        }
    }

    @Test public void interiorOuterBoundaryAndOffGridSamplesAreUnchanged() {
        TerrainEdges table = new TerrainEdges(edges(-1000,0,0,1));
        for (float[] v : new float[][]{vertex(-500,500), vertex(-500,1000),
                vertex(-1000,STEP*.5f), vertex(-1000,-STEP), vertex(0,500)}) {
            float[] before = v.clone();
            table.apply(-1000,0,v);
            assertArrayEquals(before,v,0);
        }
    }

    @Test public void damagedStripsCannotSupplyInvalidNormals() {
        byte[] valid = edges(0,0,1);
        byte[] flat = valid.clone();
        Arrays.fill(flat,13,19,(byte)0);
        for (byte[] data : new byte[][]{new byte[0], new byte[8], flat, edges(0,0,2),
                edges(1,0,0), edges(0,0,0,0), Arrays.copyOf(valid,valid.length-1)})
            assertThrows(IllegalArgumentException.class, () -> new TerrainEdges(data));
    }
}
