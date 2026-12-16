package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.utils.GdxRuntimeException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** GLES 3 ETC2 texture. The header and all mip levels are little-endian, bottom row first. */
final class CityTexture implements TextureData {
    static final String ROOT="local/circuits/city/markers/";
    private static final int RGB_ETC2=0x9274, RGBA_ETC2=0x9278;
    private final FileHandle file;
    private int width, height, format;
    private ByteBuffer source;

    static Texture load(String name) {
        FileHandle file=Gdx.files.internal(ROOT+name);
        Texture t=name.endsWith(".etc") ? new Texture(new CityTexture(file)) : new Texture(file,true);
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        return t;
    }

    CityTexture(FileHandle file) { this.file=file; }

    @Override public void prepare() {
        source=ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN);
        width=source.getInt();
        height=source.getInt();
        format=source.getInt();
        if ((format!=RGB_ETC2 && format!=RGBA_ETC2) || width<=0 || width>4096 || width!=height
                || Integer.bitCount(width)!=1) throw invalid();
    }

    private GdxRuntimeException invalid() { return new GdxRuntimeException("Invalid texture "+file.name()); }

    @Override public void consumeCustomData(int target) {
        int bytes=format==RGB_ETC2 ? 8 : 16;
        ByteBuffer buffer=null;
        for (int side=width,level=0;side>0;side>>=1,level++) {
            int blocks=(side+3)/4;
            int size=blocks*blocks*bytes;
            if (source.remaining()<size) throw invalid();
            if (buffer==null) buffer=ByteBuffer.allocateDirect(size);
            buffer.clear();
            buffer.put(source.array(),source.position(),size);
            buffer.flip();
            Gdx.gl.glCompressedTexImage2D(target,level,format,side,side,0,size,buffer);
            source.position(source.position()+size);
        }
        if (source.hasRemaining()) throw invalid();
        source=null;
    }

    @Override public TextureDataType getType() { return TextureDataType.Custom; }
    @Override public boolean isPrepared() { return source!=null; }
    @Override public boolean isManaged() { return true; }
    @Override public int getWidth() { return width; }
    @Override public int getHeight() { return height; }
    @Override public Pixmap.Format getFormat() { return Pixmap.Format.RGBA8888; }
    @Override public boolean useMipMaps() { return true; }
    @Override public boolean disposePixmap() { return false; }
    @Override public Pixmap consumePixmap() { throw new UnsupportedOperationException(); }
}
