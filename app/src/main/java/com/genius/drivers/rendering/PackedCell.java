package com.genius.drivers.rendering;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

/** Each DRZ is one gzip member. Allocate once, then verify size and CRC at EOF. */
final class PackedCell {
    private PackedCell() {}

    static byte[] inflate(byte[] packed) throws IOException {
        if (packed.length<18) throw new IOException("Missing gzip trailer");
        int p=packed.length-4;
        int size=(packed[p]&255) | ((packed[p+1]&255)<<8)
                | ((packed[p+2]&255)<<16) | (packed[p+3]<<24);
        if (size<4 || size>67108864) throw new IOException("Invalid cell size");
        try (GZIPInputStream input=new GZIPInputStream(new ByteArrayInputStream(packed),
                Math.min(65536,packed.length))) {
            byte[] data=new byte[size];
            for (int offset=0;offset<size;) {
                int n=input.read(data,offset,size-offset);
                if (n<=0) throw new IOException("Truncated cell");
                offset+=n;
            }
            if (input.read()!=-1) throw new IOException("Unexpected cell data");
            return data;
        }
    }
}
