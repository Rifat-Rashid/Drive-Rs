package com.genius.drivers.rendering;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import java.io.IOException;
import java.io.InputStream;

/** Android WebP decoding with straight alpha. Reopen the source after a GL context change. */
public final class PackTexture implements TextureData {
    private final FileHandle file;
    private Pixmap data;
    private int width, height;

    private PackTexture(FileHandle file,Pixmap data) {
        this.file=file;
        this.data=data;
    }

    static FileHandle resolve(String path) {
        FileHandle source=Gdx.files.internal(path);
        if (path.endsWith(".png") && !source.exists()) {
            FileHandle packed=Gdx.files.internal(path.substring(0,path.length()-4)+".webp");
            if (path.startsWith("local/canopy/") && !packed.exists())
                return Gdx.files.internal("local/chunks/"+packed.name());
            if ((path.startsWith("local/showcase/") || path.startsWith("local/showroom/")
                    || path.startsWith("local/wheels/") || path.startsWith("local/racers/") || path.startsWith("local/circuits/images/")) && !packed.exists()) {
                FileHandle candidate=Gdx.files.internal("local/dealer/"+packed.name());
                if (candidate.exists()) return candidate;
                candidate=Gdx.files.internal("local/geometry/"+source.name());
                if (candidate.exists()) return candidate;
                candidate=Gdx.files.internal("local/traffic_models/"+source.name());
                if (candidate.exists()) return candidate;
                return Gdx.files.internal("local/chunks/"+packed.name());
            }
            return packed;
        }
        return source;
    }

    public static Texture open(String path) { return create(resolve(path),null); }

    static Texture create(FileHandle file,Pixmap loaded) {
        return new Texture(file.extension().equals("webp") ? new PackTexture(file,loaded)
                : new FileTextureData(file,loaded,null,true));
    }

    static Pixmap pixels(FileHandle file) {
        if (!file.extension().equals("webp")) return new Pixmap(file);
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inScaled=false;
        options.inPremultiplied=false;
        options.inPreferredConfig=Bitmap.Config.ARGB_8888;
        try (InputStream input=file.read()) {
            Bitmap image=BitmapFactory.decodeStream(input,null,options);
            if (image==null) throw new IllegalArgumentException("Invalid WebP: "+file);
            try {
                if (image.getConfig()!=Bitmap.Config.ARGB_8888 || image.getRowBytes()!=image.getWidth()*4)
                    throw new IllegalArgumentException("Unexpected WebP pixel layout");
                Pixmap result=new Pixmap(image.getWidth(),image.getHeight(),Pixmap.Format.RGBA8888);
                image.copyPixelsToBuffer(result.getPixels());
                result.getPixels().rewind();
                return result;
            } finally { image.recycle(); }
        } catch (IOException e) { throw new IllegalStateException("Cannot read "+file,e); }
    }

    @Override public void prepare() {
        if (data==null) data=pixels(file);
        width=data.getWidth();
        height=data.getHeight();
    }
    @Override public boolean isPrepared() { return data!=null && width!=0; }
    @Override public Pixmap consumePixmap() {
        if (!isPrepared()) throw new IllegalStateException("Missing image");
        Pixmap result=data;
        data=null;
        return result;
    }
    @Override public boolean disposePixmap() { return true; }
    @Override public int getWidth() { return width; }
    @Override public int getHeight() { return height; }
    @Override public boolean isManaged() { return true; }
    @Override public Pixmap.Format getFormat() { return Pixmap.Format.RGBA8888; }
    @Override public boolean useMipMaps() { return true; }
    @Override public TextureDataType getType() { return TextureDataType.Pixmap; }
    @Override public void consumeCustomData(int target) { throw new UnsupportedOperationException(); }
}
