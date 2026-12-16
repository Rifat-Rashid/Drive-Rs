package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/** Packed surface detail maps keyed by the original mesh part's albedo name. */
final class RoadDetail implements Disposable {
    private static final String ROOT = "local/road-detail/";
    private static final int UNIT = 13;
    private final Map<String, Material> parts = new HashMap<>();
    private final Output output;
    private Material current;
    private ShaderProgram program;

    private static final class Material {
        final String path;
        final float gloss, normal;

        Material(JsonValue row) {
            String image = row.getString("image");
            if (!image.matches("[a-zA-Z0-9_-]+[.]webp"))
                throw new IllegalArgumentException("Invalid road detail filename: " + image);
            path = ROOT + image;
            gloss = row.getFloat("glossScale");
            normal = row.getFloat("normalScale");
            if (!Float.isFinite(gloss) || !Float.isFinite(normal))
                throw new IllegalArgumentException("Invalid road detail scales: " + row.name);
        }
    }

    RoadDetail() {
        this(new JsonReader().parse(Gdx.files.internal(ROOT + "index.json")), new Textures());
    }

    RoadDetail(JsonValue index, Output output) {
        this.output = output;
        if (!index.isObject()) throw new IllegalArgumentException("Expected road detail index");
        for (JsonValue row : index) {
            if (!row.name.matches("[a-zA-Z0-9_-]+[.]png") || !row.isObject() ||
                    parts.put(row.name, new Material(row)) != null)
                throw new IllegalArgumentException("Invalid road detail key: " + row.name);
        }
    }

    void beginFrame() {
        current = null;
        program = null;
    }

    boolean bind(String partName, ShaderProgram shader) {
        Material next = parts.get(partName);
        if (next == null) return false;
        if (next == current && shader == program) return true;
        Material previous = current;
        current = null;
        if (previous == null || !previous.path.equals(next.path)) {
            try {
                // Texture creation also binds on the active unit. Keep terrain slots intact.
                output.active(UNIT);
                output.bind(next.path);
            } finally {
                output.active(0);
            }
        }
        if (previous == null || program != shader ||
                previous.gloss != next.gloss || previous.normal != next.normal)
            output.parameters(shader, next.gloss, next.normal);
        current = next;
        program = shader;
        return true;
    }

    @Override public void dispose() {
        beginFrame();
        parts.clear();
        output.dispose();
    }

    interface Output extends Disposable {
        void active(int unit);
        void bind(String path);
        void parameters(ShaderProgram shader, float gloss, float normal);
    }

    private static final class Textures implements Output {
        private final Map<String, Texture> images = new HashMap<>();

        @Override public void active(int unit) {
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0 + unit);
        }

        @Override public void bind(String path) {
            Texture texture = images.get(path);
            if (texture == null) {
                // PackTexture preserves RGB even where the paint mask in alpha is zero.
                // Its managed data regenerates the mip chain on context restoration.
                texture = PackTexture.open(path);
                texture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
                texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
                images.put(path, texture);
            }
            texture.bind();
        }

        @Override public void parameters(ShaderProgram shader, float gloss, float normal) {
            shader.setUniformf("u_roadParams", gloss, normal);
        }

        @Override public void dispose() {
            for (Texture texture : images.values()) texture.dispose();
            images.clear();
        }
    }
}
