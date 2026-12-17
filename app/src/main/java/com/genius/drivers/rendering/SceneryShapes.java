package com.genius.drivers.rendering;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;

/** Optional groups of static collision shapes, keyed by signed streaming coordinates. */
final class SceneryShapes {
    static final int GLOBAL=Short.MAX_VALUE;
    interface Sink { void accept(int x,int z,float[] values); }

    /** Single SHP1 group, with the magic already consumed by Geometry.read. */
    static float[] cell(ByteBuffer input,int x,int z) {
        if (input.remaining()<16 || input.getInt()!=1 || input.getInt()!=x || input.getInt()!=z)
            throw new IllegalArgumentException("Scenery cell mismatch");
        int count=input.getInt();
        if (count<1 || count>65535 || input.remaining()!=count*36)
            throw new IllegalArgumentException("Scenery cell length");
        float[] result=new float[count*9];
        input.asFloatBuffer().get(result);
        return result;
    }

    static void read(byte[] bytes,Sink sink) {
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (b.remaining()<8 || b.getInt()!=0x31504853)
            throw new IllegalArgumentException("Scenery format");
        int groups=b.getInt();
        if (groups<0 || groups>b.remaining()/48) throw new IllegalArgumentException("Scenery count");
        HashSet<Integer> seen=new HashSet<>();
        for (int i=0;i<groups;i++) {
            if (b.remaining()<12) throw new IllegalArgumentException("Truncated scenery");
            int x=b.getInt(),z=b.getInt(),count=b.getInt();
            if (x!=(short)x || z!=(short)z || !seen.add(WorldStream.id(x,z)))
                throw new IllegalArgumentException("Invalid scenery cell");
            if (count<1 || count>65535 || count>b.remaining()/36)
                throw new IllegalArgumentException("Scenery group size");
            float[] rows=new float[count*9];
            b.asFloatBuffer().get(rows);
            b.position(b.position()+36*count);
            sink.accept(x,z,rows);
        }
        if (b.hasRemaining()) throw new IllegalArgumentException("Trailing scenery data");
    }
}
