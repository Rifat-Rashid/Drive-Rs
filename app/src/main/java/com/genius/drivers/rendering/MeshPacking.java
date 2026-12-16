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

    /** Expand indexed collision geometry to the same ordered triangle list used for cooking. */
    static ByteBuffer terrain(ByteBuffer data) {
        if (data.getInt(0)!=0x54535244) return data;
        int faces=data.getInt(4), vertices=data.getInt(8);
        if (faces<1 || faces>(67108864-8)/36 || vertices<=0 || vertices>65535 ||
                12L+vertices*12L+faces*6L!=data.remaining())
            throw new IllegalArgumentException("Invalid terrain header");
        byte[] scratch=new byte[Math.max(vertices*12,faces*6)];
        data.position(12);
        expandBlock(data,scratch,vertices,12);
        expandBlock(data,scratch,faces*3,2);
        ByteBuffer result=ByteBuffer.allocate(8+36*faces).order(data.order());
        result.putInt(0x43535244).putInt(faces);
        int start=12+vertices*12;
        for(int corner=0;corner<faces*3;corner++) {
            int index=data.getShort(start+2*corner)&65535;
            if(index>=vertices) throw new IllegalArgumentException("Invalid terrain vertex");
            result.put(data.array(),data.arrayOffset()+12+index*12,12);
        }
        result.position(0);
        return result;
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
