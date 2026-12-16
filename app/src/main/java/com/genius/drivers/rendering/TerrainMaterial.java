package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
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

    TerrainMaterial(JsonValue row) {
        x = row.getInt("x");
        z = row.getInt("z");
        surface = row.getString("base");
        files[0] = row.getString("mask");
        for (int i=0; i<4; i++) files[i+1] = row.require("layers").getString(i);
        scale = row.require("scale").asFloatArray();
        if (scale.length!=4) throw new IllegalArgumentException("Layer scales");
    }

    void prepare(Geometry.Upload upload, Set<String> cached) {
        if (cached==null) return;
        for (String file:files) if (!cached.contains(file))
            upload.pixels.computeIfAbsent(file, key -> new Pixmap(Gdx.files.internal(BASE+key)));
    }

    void load(Map<String,Texture> cache, Geometry.Upload upload) {
        for (int i=0; i<files.length; i++) {
            layers[i] = cache.computeIfAbsent(files[i], key ->
                    Geometry.texture(BASE,key,upload.pixels.remove(key)));
        }
        layers[0].setWrap(Texture.TextureWrap.ClampToEdge,Texture.TextureWrap.ClampToEdge);
        layers[0].setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    void retain(Set<Texture> used) {
        for (Texture texture:layers) used.add(texture);
    }

    void bind(ShaderProgram shader) {
        shader.setUniformf("u_origin",x,-z);
        shader.setUniform4fv("u_scale",scale,0,4);
        for (int i=0; i<layers.length; i++) layers[i].bind(i+1);
    }
}
