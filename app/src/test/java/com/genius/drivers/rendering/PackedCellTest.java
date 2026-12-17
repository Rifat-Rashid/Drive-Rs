package com.genius.drivers.rendering;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public final class PackedCellTest {
    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try (GZIPOutputStream gzip=new GZIPOutputStream(output)) { gzip.write(data); }
        return output.toByteArray();
    }

    @Test public void keepsEveryByteAcrossCompressedAndOutputBufferBoundaries() throws Exception {
        Random random=new Random(35);
        for (int size:new int[]{4,65535,65536,65537,262144,700001}) {
            byte[] data=new byte[size];
            assertArrayEquals(data,PackedCell.inflate(gzip(data)));
            random.nextBytes(data);
            assertArrayEquals(data,PackedCell.inflate(gzip(data)));
        }
    }

    @Test public void rejectsBadSizesAndReadsThroughTheCrc() throws Exception {
        byte[] original=gzip(new byte[60]);
        assertThrows(IOException.class,()->PackedCell.inflate(new byte[17]));
        assertThrows(IOException.class,()->PackedCell.inflate(Arrays.copyOf(original,original.length-1)));
        for (int size:new int[]{0,59,61,67108865,-1}) {
            byte[] bad=original.clone();
            for (int i=0;i<4;i++) bad[bad.length-4+i]=(byte)(size>>>(8*i));
            assertThrows(IOException.class,()->PackedCell.inflate(bad));
        }
        original[original.length-8]^=1;
        assertThrows(IOException.class,()->PackedCell.inflate(original));
    }
}
