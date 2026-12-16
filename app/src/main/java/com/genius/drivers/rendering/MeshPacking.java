package com.genius.drivers.rendering;

import java.nio.ByteBuffer;

/** An optional lossless byte shuffle for compressing repeated mesh attributes. */
final class MeshPacking {
    private MeshPacking() {}

    static void expand(ByteBuffer data) {
        if (data.getInt(0) != 0x32535244) return;
        int count = data.getInt(4);
        if (count <= 0 || count > data.remaining()/32) throw new IllegalArgumentException("Batch count");
        byte[] scratch = new byte[0];
        ByteBuffer header = data.duplicate().order(data.order());
        header.position(8);
        for (int i=0; i<count; i++) {
            int size = header.getInt(header.position()+20);
            if (size<0 || size>128) throw new IllegalArgumentException("Invalid texture name");
            header.position(header.position()+24+size);
            int nv = header.getInt(), ni = header.getInt();
            if (nv<1 || nv>65535 || ni<3 || ni%3!=0 || nv*36L+ni*2L>header.remaining())
                throw new IllegalArgumentException("Invalid mesh size");
            int length = Math.max(nv*36,ni*2);
            if (scratch.length<length) scratch = new byte[length];
            expandBlock(header, scratch, nv, 36);
            expandBlock(header, scratch, ni, 2);
        }
        if (header.hasRemaining()) throw new IllegalArgumentException("Trailing mesh data");
        data.putInt(0,0x31535244);
    }

    static void expandBlock(ByteBuffer data, byte[] scratch, int rows, int width) {
        int offset = data.position();
        int size = rows*width;
        data.get(scratch,0,size);
        byte[] dest = data.array();
        int origin = offset + data.arrayOffset();
        for (int lane=0; lane<width; lane++) {
            int previous = 0;
            int end = (lane+1)*rows;
            int target = origin+lane;
            for (int k=lane*rows; k<end; k++,target+=width) {
                previous += scratch[k];
                dest[target] = (byte)previous;
            }
        }
    }
}
