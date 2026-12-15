package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehiclePhysics;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Geometry implements Disposable {
    static final class Part {
        final Vector3 pivot = new Vector3();
        final BoundingBox bounds = new BoundingBox();
        Mesh mesh;
        int flags, mount;
        Texture texture;
    }

    final List<Part> parts = new ArrayList<>();
    private final Map<String, Texture> images = new HashMap<>();

    static ByteBuffer read(String file, int magic) {
        ByteBuffer data = ByteBuffer.wrap(Gdx.files.internal(file).readBytes()).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt() != magic) throw new IllegalArgumentException("Bad format in " + file);
        return data;
    }

    static void attach(VehiclePhysics scene, String file, int layer) {
        ByteBuffer data = read(file, 0x43535244);
        int count = data.getInt();
        if (count <= 0 || data.remaining() != 36L * count) throw new IllegalArgumentException("Triangle data");
        float[] xyz = new float[count * 9];
        int[] indices = new int[count * 3];
        data.asFloatBuffer().get(xyz);
        for (int i=0; i<indices.length; i++) indices[i] = i;
        scene.addRoad(xyz, indices, layer);
    }

    Geometry(String base, String file) {
        ByteBuffer b = read(base + file, 0x31535244);
        int count = b.getInt();
        for (int n=0; n<count; n++) {
            Part part = new Part();
            part.mount = b.getInt();
            Coordinates.vector(part.pivot, b.getFloat(), b.getFloat(), b.getFloat());
            part.flags = b.getInt();
            int size = b.getInt();
            if (size<0 || size>128) throw new IllegalArgumentException("Bad texture reference");
            byte[] ref = new byte[size];
            b.get(ref);
            String name = new String(ref, StandardCharsets.UTF_8);
            if (!name.isEmpty() && !name.matches("[a-zA-Z0-9_-]+[.]png"))
                throw new IllegalArgumentException("Invalid texture file");
            part.texture = images.computeIfAbsent(name, key -> texture(base, key));
            int nv = b.getInt(), ni = b.getInt();
            if (nv < 1 || nv>65535 || ni<3 || ni%3!=0 || b.remaining()<nv*36L+ni*2L)
                throw new IllegalArgumentException("Bad triangle batch");
            float[] vertices = new float[nv * 9];
            b.asFloatBuffer().get(vertices);
            b.position(b.position() + nv*36);
            // Index order is already clockwise in the authoring frame. Reflection produces CCW.
            for (int k=0; k<vertices.length; k+=9) Coordinates.vertex(vertices, k);
            short[] indices = new short[ni];
            b.asShortBuffer().get(indices);
            b.position(b.position()+ni*2);
            for (short index : indices) if ((index & 65535)>=nv) throw new IllegalArgumentException("Bad index");
            part.mesh = new Mesh(true,nv,ni,VertexAttribute.Position(), VertexAttribute.Normal(),
                    VertexAttribute.TexCoords(0), VertexAttribute.ColorPacked());
            part.mesh.setVertices(vertices);
            part.mesh.setIndices(indices);
            part.mesh.calculateBoundingBox(part.bounds);
            parts.add(part);
        }
        if (b.hasRemaining()) throw new IllegalArgumentException("Unexpected trailing geometry");
        parts.sort(Comparator.comparingInt(p -> p.flags & 2));
    }

    private static Texture texture(String base, String name) {
        if (name.isEmpty()) {
            Pixmap white = new Pixmap(1,1, Pixmap.Format.RGBA8888);
            white.setColor(Color.WHITE);
            white.fill();
            Texture t = new Texture(new com.badlogic.gdx.graphics.glutils.PixmapTextureData(
                    white, Pixmap.Format.RGBA8888, false, false, true));
            return t;
        }
        Texture t = new Texture(Gdx.files.internal(base + name),true);
        t.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        return t;
    }

    @Override public void dispose() {
        for (Part p : parts) p.mesh.dispose();
        for (Texture texture : images.values()) texture.dispose();
    }
}
