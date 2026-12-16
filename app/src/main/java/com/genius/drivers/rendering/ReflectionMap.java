package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.utils.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Load a complete, prefiltered sRGB cubemap. Keep the authored roughness levels on context loss. */
final class ReflectionMap implements CubemapData {
    private final FileHandle file;
    private ByteBuffer pixels;
    private int side, levels;

    static Cubemap open(String location) {
        Cubemap cube=new Cubemap(new ReflectionMap(Gdx.files.internal(location)));
        cube.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        cube.setWrap(Texture.TextureWrap.ClampToEdge,Texture.TextureWrap.ClampToEdge);
        return cube;
    }

    private ReflectionMap(FileHandle file) { this.file=file; }
    @Override public int getWidth() { return side; }
    @Override public int getHeight() { return side; }
    @Override public boolean isManaged() { return true; }
    @Override public boolean isPrepared() { return pixels!=null; }

    @Override public void prepare() {
        byte[] data=file.readBytes();
        ByteBuffer header=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        side=header.getInt();
        levels=header.getInt();
        if (side<1 || side>2048 || Integer.bitCount(side)!=1 ||
                levels!=Integer.numberOfTrailingZeros(side)+1 || header.remaining()!=(4*side*side-1)*6)
            throw new IllegalArgumentException("Invalid reflection map");
        pixels=BufferUtils.newByteBuffer(header.remaining());
        pixels.put(header).flip();
    }

    @Override public void consumeCubemapData() {
        GL30 gl=Gdx.gl30;
        gl.glPixelStorei(GL20.GL_UNPACK_ALIGNMENT,1);
        try {
            for (int mip=0; mip<levels; mip++) {
                int size=side>>mip;
                for (int face=0; face<6; face++) {
                    gl.glTexImage2D(GL20.GL_TEXTURE_CUBE_MAP_POSITIVE_X+face,mip,GL30.GL_SRGB8,
                            size,size,0,GL20.GL_RGB,GL20.GL_UNSIGNED_BYTE,pixels);
                    pixels.position(pixels.position()+size*size*3);
                }
            }
        } finally {
            gl.glPixelStorei(GL20.GL_UNPACK_ALIGNMENT,4);
            pixels=null;
        }
    }
}
