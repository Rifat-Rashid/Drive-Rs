package com.genius.drivers.surfaces;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

import java.util.HashMap;
import java.util.Map;

/** Draws ground strips, then unlit translucent camera-facing particles, with world depth testing. */
final class SurfaceRenderer implements Disposable {
    private static final String VERTEX =
            "attribute vec3 a_position; attribute vec2 a_texCoord0; attribute vec4 a_color;\n" +
            "uniform mat4 u_vp; varying vec2 v_uv; varying vec4 v_color;\n" +
            "void main(){gl_Position=u_vp*vec4(a_position,1.0); v_uv=a_texCoord0; v_color=a_color;}";
    private static final String FRAGMENT =
            "#ifdef GL_ES\nprecision mediump float;\n#endif\n" +
            "uniform sampler2D u_tex; varying vec2 v_uv; varying vec4 v_color;\n" +
            "void main(){gl_FragColor=texture2D(u_tex,v_uv)*v_color;}";
    private final ShaderProgram shader = new ShaderProgram(VERTEX, FRAGMENT);
    private final Map<String,Texture> textures = new HashMap<>();
    private final Mesh mesh;
    private final float[] vertices;
    private int cursor;
    private final Vector3 right = new Vector3(), dx = new Vector3(), dy = new Vector3(), corner = new Vector3();
    private float red, green, blue;

    SurfaceRenderer(TireTracks[] tracks, TireParticles[] particles) {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        int capacity = 0;
        for (TireTracks t : tracks) {
            load(t.texture);
            capacity = Math.max(capacity, t.quads.length);
        }
        for (TireParticles e : particles) {
            load(e.texture);
            capacity = Math.max(capacity, e.pool.length);
        }
        vertices = new float[capacity * 4 * 9];
        mesh = new Mesh(false, capacity * 4, capacity * 6,
                VertexAttribute.Position(), VertexAttribute.TexCoords(0), VertexAttribute.ColorUnpacked());
        short[] indices = new short[capacity * 6];
        for (int q = 0, i = 0; q < capacity; ++q) {
            int base = q * 4;
            indices[i++] = (short) base;
            indices[i++] = (short) (base + 1);
            indices[i++] = (short) (base + 2);
            indices[i++] = (short) (base + 2);
            indices[i++] = (short) (base + 1);
            indices[i++] = (short) (base + 3);
        }
        mesh.setIndices(indices);
    }

    private void load(String name) {
        if (textures.containsKey(name)) return;
        Texture t = new Texture(Gdx.files.internal("local/surfaces/" + name), true);
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        textures.put(name, t);
    }

    private void vertex(Vector3 pos, float u, float v, float alpha) {
        vertices[cursor++] = pos.x;
        vertices[cursor++] = pos.y;
        vertices[cursor++] = -pos.z;
        vertices[cursor++] = u;
        vertices[cursor++] = 1 - v;
        vertices[cursor++] = red;
        vertices[cursor++] = green;
        vertices[cursor++] = blue;
        vertices[cursor++] = alpha;
    }

    private void drawMarks(TireTracks t,boolean imprint) {
        int count = Math.min(t.segments, t.quads.length);
        red = t.tint[0];
        green = t.tint[1];
        blue = t.tint[2];
        float opacity=t.tint[3]*(imprint?.58f:1);
        for (int j = 0; j < count; ++j) {
            TireTracks.Quad q = t.quads[(t.segments - count + j) % t.quads.length];
            float a = opacity * t.alpha(j, false), b = opacity * t.alpha(j, true);
            vertex(q.a, 0, t.uvOffset, a);
            vertex(q.b, 1, t.uvOffset, a);
            vertex(q.c, 0, 1 - t.uvOffset, b);
            vertex(q.d, 1, 1 - t.uvOffset, b);
        }
        flush(t.texture, count);
    }

    private void drawParticles(TireParticles e, Camera camera) {
        float[] g = e.gradient;
        for (int i = 0; i < e.live; ++i) {
            TireParticles.Particle p = e.pool[i];
            float t = p.age / p.life;
            float half = p.size * e.size(t) * 0.5f;
            float c = MathUtils.cos(p.rotation) * half, s = MathUtils.sin(p.rotation) * half;
            // Move the camera basis into simulation coordinates before composing each corner.
            dx.set(right).scl(c).mulAdd(camera.up, s);
            dy.set(camera.up).scl(c).mulAdd(right, -s);
            dx.z = -dx.z;
            dy.z = -dy.z;
            red = p.r * e.tint[0] * MathUtils.lerp(g[0], g[3], t);
            green = p.g * e.tint[1] * MathUtils.lerp(g[1], g[4], t);
            blue = p.b * e.tint[2] * MathUtils.lerp(g[2], g[5], t);
            float alpha = p.alpha * e.tint[3] * e.alpha(t);
            vertex(corner.set(p.position).sub(dx).sub(dy), 0, 0, alpha);
            vertex(corner.set(p.position).add(dx).sub(dy), 1, 0, alpha);
            vertex(corner.set(p.position).sub(dx).add(dy), 0, 1, alpha);
            vertex(corner.set(p.position).add(dx).add(dy), 1, 1, alpha);
        }
        flush(e.texture, e.live);
    }

    private void flush(String name, int count) {
        textures.get(name).bind(0);
        mesh.setVertices(vertices, 0, cursor);
        mesh.render(shader, GL20.GL_TRIANGLES, 0, count * 6);
        cursor = 0;
    }

    void draw(Camera camera, TireTracks[] tracks, TireParticles[] particles, TireTracks sand) {
        GL20 gl = Gdx.gl;
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shader.bind();
        shader.setUniformMatrix("u_vp", camera.combined);
        shader.setUniformi("u_tex", 0);
        right.set(camera.direction).crs(camera.up).nor();
        for (TireTracks t : tracks) if (t.segments > 0) {
            // Shade the underlying grains through the tread's alpha mask. Painting
            // the strip a fixed colour would make it glow at night and on wet sand.
            if (t==sand) gl.glBlendFuncSeparate(GL20.GL_ZERO,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ZERO,GL20.GL_ONE);
            drawMarks(t,t==sand);
            if (t==sand) gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        }
        for (TireParticles e : particles) if (e.live > 0) drawParticles(e, camera);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    @Override public void dispose() {
        mesh.dispose();
        shader.dispose();
        for (Texture texture : textures.values()) texture.dispose();
    }
}
