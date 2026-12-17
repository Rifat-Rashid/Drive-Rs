package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.JsonValue;
import java.util.Map;
import java.util.Set;

/** Four ground layers and their shared square weight field, in world metres. */
final class TerrainMaterial {
    static final String BASE = "local/splat/";
    final int x, z;
    final String surface;
    private final float[] scale;
    private final String[] files = new String[5];
    private final Texture[] layers = new Texture[5];
    private final boolean sandLayer;
    private final int groundSet;
    private BeachMask sand;

    // Keep one immutable table across the stream worker and synchronous spawn loads.
    private static final class Borders {
        static final TerrainEdges TABLE = read();

        private static TerrainEdges read() {
            FileHandle file = Gdx.files.internal("local/world27/edges.bin");
            return file.exists() ? new TerrainEdges(file.readBytes()) : null;
        }
    }

    TerrainMaterial(JsonValue row) {
        x = row.getInt("x");
        z = row.getInt("z");
        surface = row.getString("base");
        files[0] = row.getString("mask");
        for (int i=0; i<4; i++) files[i+1] = row.require("layers").getString(i);
        sandLayer="d7333f27d4aa3f029a1c7.png".equals(files[1]);
        // Painted meadow, coastal bluffs and the darker alpine layer stack.
        groundSet=sandLayer ? 1 : "d06c3dfdc27537e3a3883.png".equals(files[1]) ? 2 : 0;
        scale = row.require("scale").asFloatArray();
        if (scale.length!=4) throw new IllegalArgumentException("Layer scales");
    }

    boolean hasSand() { return sandLayer; }

    float sand(float px,float pz) {
        if (!sandLayer) return 0;
        if (sand==null) {
            // The player enabled Enhanced on a tile that Legacy had already uploaded.
            Pixmap source=rgba(new Pixmap(Gdx.files.internal(Geometry.path(BASE,files[0]))));
            try { sand=weights(source); }
            finally { source.dispose(); }
        }
        return sand.sample(px-x,pz-z);
    }

    void releaseMask() { sand=null; }

    private static BeachMask weights(Pixmap image) {
        return new BeachMask(image.getWidth(),image.getHeight(),image.getPixels());
    }

    BeachMask prepare(Geometry.Upload upload, Set<String> cached,boolean enhanced) {
        if (Borders.TABLE != null) {
            for (Geometry.Part part : upload.parts) {
                if (part.terrain == this) Borders.TABLE.apply(x,z,part.vertices);
            }
        }
        if (cached==null) return null;
        for (String file:files) if (!cached.contains(file))
            upload.pixels.computeIfAbsent(file, key -> rgba(new Pixmap(Gdx.files.internal(Geometry.path(BASE,key)))));
        Pixmap mask=upload.pixels.get(files[0]);
        return enhanced && sandLayer && mask!=null ? weights(mask) : null;
    }

    /** Advance one GPU texture at a time. The cell owns the cursor, so a
     * cancelled transfer never changes which layers a later cell will visit. */
    boolean loadLayer(int i,Map<String,Texture> cache,Geometry.Upload upload,BeachMask prepared,boolean enhanced) {
        if (i==0) {
            if (enhanced && prepared!=null) sand=prepared;
            if (enhanced && sandLayer && sand==null) {
                // The initial synchronous spawn has no worker decode. Reuse these pixels for upload.
                sand=weights(upload.pixels.computeIfAbsent(files[0], key -> rgba(new Pixmap(Gdx.files.internal(Geometry.path(BASE,key))))));
            }
            layers[0]=cache.computeIfAbsent(files[0],key ->
                    Geometry.texture(BASE,key,upload.pixels.remove(key)));
            layers[0].setWrap(Texture.TextureWrap.ClampToEdge,Texture.TextureWrap.ClampToEdge);
            layers[0].setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        } else {
            layers[i]=cache.computeIfAbsent(files[i],key -> {
                Texture t=new Texture(new Albedo(Gdx.files.internal(BASE+key),upload.pixels.remove(key)));
                t.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
                t.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
                return t;
            });
        }
        return i+1==files.length;
    }

    private static Pixmap rgba(Pixmap pixels) {
        if (pixels.getFormat() == Pixmap.Format.RGBA8888) return pixels;
        try {
            Pixmap data = new Pixmap(pixels.getWidth(),pixels.getHeight(),Pixmap.Format.RGBA8888);
            data.setBlending(Pixmap.Blending.None);
            data.drawPixmap(pixels,0,0);
            return data;
        } finally {
            pixels.dispose();
        }
    }

    // Keep linear mask weights separate. Decode albedo to linear light before
    // filtering. ES 3 requires the alpha format for automatic sRGB mip generation.
    private static final class Albedo extends FileTextureData {
        Albedo(FileHandle file, Pixmap pixels) {
            super(file,pixels,Pixmap.Format.RGBA8888,true);
        }

        @Override public TextureDataType getType() { return TextureDataType.Custom; }

        @Override public void consumeCustomData(int target) {
            // The worker normally supplies RGBA. Context restoration reopens the RGB file.
            Pixmap data = rgba(consumePixmap());
            try {
                Gdx.gl30.glTexImage2D(target,0,GL30.GL_SRGB8_ALPHA8,getWidth(),getHeight(),
                        0,GL30.GL_RGBA,GL30.GL_UNSIGNED_BYTE,data.getPixels());
                Gdx.gl30.glGenerateMipmap(target);
            } finally {
                data.dispose();
            }
        }
    }

    void retain(Set<Texture> used) {
        for (Texture texture:layers) used.add(texture);
    }

    void bind(ShaderProgram shader) {
        shader.setUniformf("u_origin",x,-z);
        shader.setUniform4fv("u_scale",scale,0,4);
        if (shader.hasUniform("u_groundSet")) shader.setUniformi("u_groundSet",groundSet);
        for (int i=0; i<layers.length; i++) layers[i].bind(i+1);
    }
}
