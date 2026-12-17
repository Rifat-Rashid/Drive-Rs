package com.genius.drivers.rendering;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SceneryShapesTest {
    private static byte[] pack() {
        ByteBuffer b=ByteBuffer.allocate(8+2*48).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x31504853).putInt(2);
        for (int x:new int[]{-2,1}) {
            b.putInt(x).putInt(-6).putInt(1);
            for (float v:new float[]{10,20,30,0,1,0,1,2,11}) b.putFloat(v);
        }
        return b.array();
    }

    @Test public void signedCoordinatesAndGroups() {
        int[] index={0};
        SceneryShapes.read(pack(),(x,z,rows)->{
            assertEquals(index[0]++==0?-2:1,x);
            assertEquals(-6,z);
            assertArrayEquals(new float[]{10,20,30,0,1,0,1,2,11},rows,0);
        });
        assertEquals(2,index[0]);
    }

    @Test public void streamedCellChecksOwnerAndPayload() {
        ByteBuffer b=ByteBuffer.wrap(Arrays.copyOf(pack(),56)).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(4,1);
        b.position(4);
        assertArrayEquals(new float[]{10,20,30,0,1,0,1,2,11},
                SceneryShapes.cell(b,-2,-6),0);
        b.position(4);
        assertThrows(IllegalArgumentException.class,()->SceneryShapes.cell(b,-1,-6));
        b.limit(55);
        b.position(4);
        assertThrows(IllegalArgumentException.class,()->SceneryShapes.cell(b,-2,-6));
    }

    @Test public void rejectsCorruptStreams() {
        byte[] valid=pack();
        for (int length=0;length<valid.length;length++) invalid(Arrays.copyOf(valid,length));
        invalid(Arrays.copyOf(valid,valid.length+1));
        for (int[] change:new int[][]{{0,1},{4,-1},{8,65536},{16,0},{16,Integer.MAX_VALUE},{56,-2}}) {
            invalid(ByteBuffer.wrap(pack()).order(ByteOrder.LITTLE_ENDIAN).putInt(change[0],change[1]).array());
        }
    }

    private static void invalid(byte[] data) {
        assertThrows(IllegalArgumentException.class,()->SceneryShapes.read(data,(x,z,r)->{}));
    }
}
