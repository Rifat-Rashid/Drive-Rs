package com.genius.drivers.rendering;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import org.junit.Test;
import static org.junit.Assert.*;

public final class MeshPackingTest {
    @Test public void expandsAllLanesWithModuloArithmetic() {
        for (int width : new int[] {2,36}) {
            byte[] expected = new byte[4096*width];
            new Random(176).nextBytes(expected);
            ByteBuffer data = ByteBuffer.allocate(expected.length+4);
            data.putInt(176);
            for (int lane=0;lane<width;lane++) {
                int prev=0;
                for (int j=lane;j<expected.length;j+=width) {
                    data.put((byte)(expected[j]-prev));
                    prev=expected[j];
                }
            }
            data.position(4);
            MeshPacking.expandBlock(data,new byte[expected.length],4096,width);
            assertEquals(176,data.getInt(0));
            assertFalse(data.hasRemaining());
            data.position(4);
            byte[] result = new byte[expected.length];
            data.get(result);
            assertArrayEquals(expected,result);
        }
    }

    @Test(expected=IllegalArgumentException.class)
    public void rejectsInvalidBatchCount() {
        ByteBuffer data = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0,0x32535244);
        data.putInt(4,Integer.MAX_VALUE);
        MeshPacking.expand(data);
    }
}
