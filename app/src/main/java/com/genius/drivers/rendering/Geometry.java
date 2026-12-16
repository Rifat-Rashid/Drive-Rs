package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import java.io.*;
import java.util.zip.GZIPInputStream;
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
        int landIndices;
        Texture texture;
        TerrainMaterial terrain;
        String name;
        int lampKind;
        float[] emitters;
        float[] vertices;
        short[] indices;
    }

    final List<Part> parts = new ArrayList<>();
    private final Map<String, Texture> images;
    private final boolean ownImages;

    static ByteBuffer read(String file, int magic) {
        byte[] bytes;
        if (file.endsWith(".drz")) {
            try (InputStream in = new GZIPInputStream(Gdx.files.internal(file).read(),65536);
                 ByteArrayOutputStream out = new ByteArrayOutputStream(262144)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n=in.read(buffer))!=-1) {
                    if (out.size()+n>67108864) throw new IOException("Cell too large");
                    out.write(buffer,0,n);
                }
                bytes=out.toByteArray();
            } catch (IOException e) { throw new IllegalStateException("Cannot read " + file,e); }
        } else bytes=Gdx.files.internal(file).readBytes();
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (magic==0x31535244) MeshPacking.expand(data);
        if (magic==0x43535244) data=MeshPacking.terrain(data);
        if (data.getInt() != magic) throw new IllegalArgumentException("Bad format in " + file);
        return data;
    }

    static float[] collision(String file) {
        ByteBuffer data = read(file, 0x43535244);
        int count = data.getInt();
        if (count <= 0 || data.remaining() != 36L * count) throw new IllegalArgumentException("Triangle data");
        float[] xyz = new float[count * 9];
        data.asFloatBuffer().get(xyz);
        return xyz;
    }

    static final class Upload implements AutoCloseable {
        final ArrayList<Part> parts = new ArrayList<>();
        final Map<String,Pixmap> pixels = new HashMap<>();
        @Override public void close() {
            for (Pixmap image:pixels.values()) image.dispose();
            pixels.clear();
            parts.clear();
        }
    }

    static Upload prepare(String base,ByteBuffer b,Set<String> loaded) {
        return prepare(base,b,loaded,null);
    }

    static Upload prepare(String base,ByteBuffer b,Set<String> loaded,TerrainMaterial terrain) {
        Upload upload = new Upload();
        try {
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
            if (terrain!=null && name.equals(terrain.surface)) {
                part.terrain=terrain;
                name="";
            }
            part.name=name;
            if (loaded!=null && !name.isEmpty() && !loaded.contains(name)) {
                upload.pixels.computeIfAbsent(name, key -> PackTexture.pixels(PackTexture.resolve(base+key)));
            }
            int nv = b.getInt(), ni = b.getInt();
            if (nv < 1 || nv>65535 || ni<3 || ni%3!=0 || b.remaining()<nv*36L+ni*2L)
                throw new IllegalArgumentException("Bad triangle batch");
            float[] vertices = new float[nv * 9];
            b.asFloatBuffer().get(vertices);
            b.position(b.position() + nv*36);
            // Index order is already clockwise in the authoring frame. Reflection produces CCW.
            for (int k=0; k<vertices.length; k+=9) {
                Coordinates.vertex(vertices, k);
                part.bounds.ext(vertices[k],vertices[k+1],vertices[k+2]);
            }
            short[] indices = new short[ni];
            b.asShortBuffer().get(indices);
            b.position(b.position()+ni*2);
            for (short index : indices) if ((index & 65535)>=nv) throw new IllegalArgumentException("Bad index");
            part.landIndices=part.flags==0 && size==0 && base.equals("local/chunks/")
                    ? CoastalWater.partition(vertices,indices) : ni;
            part.lampKind=StreetLights.kind(name);
            part.emitters=StreetLights.extract(part.lampKind,vertices,indices);
            part.vertices=vertices;
            part.indices=indices;
            upload.parts.add(part);
        }
        if (b.hasRemaining()) throw new IllegalArgumentException("Unexpected trailing geometry");
        upload.parts.sort(Comparator.comparingInt(p -> p.flags & 2));
        return upload;
        } catch (RuntimeException failure) {
            upload.close();
            throw failure;
        }
    }

    Geometry(String base,String file) {
        this(base,prepare(base,read(base+file,0x31535244),null),null);
    }

    Geometry(String base,Upload upload, Map<String,Texture> shared) {
        ownImages = shared==null;
        images = ownImages ? new HashMap<>() : shared;
        for (Part part:upload.parts) {
            part.texture=images.computeIfAbsent(part.name,key -> texture(base,key,upload.pixels.remove(key)));
            part.mesh = new Mesh(true,part.vertices.length/9,part.indices.length,VertexAttribute.Position(), VertexAttribute.Normal(),
                    VertexAttribute.TexCoords(0), VertexAttribute.ColorPacked());
            part.mesh.setVertices(part.vertices);
            part.mesh.setIndices(part.indices);
            part.vertices=null;
            part.indices=null;
            parts.add(part);
        }
        upload.close();
    }

    static Texture texture(String base,String name,Pixmap pixels) {
        if (name.isEmpty()) {
            Pixmap white = new Pixmap(1,1, Pixmap.Format.RGBA8888);
            white.setColor(Color.WHITE);
            white.fill();
            Texture t = new Texture(new com.badlogic.gdx.graphics.glutils.PixmapTextureData(
                    white, Pixmap.Format.RGBA8888, false, false, true));
            return t;
        }
        com.badlogic.gdx.files.FileHandle path=PackTexture.resolve(base+name);
        if (!path.exists()) path=Gdx.files.internal("local/geometry/"+name);
        if (!path.exists() && base.equals("local/dealer/")) path=Gdx.files.internal("local/traffic_models/"+name);
        Texture t=PackTexture.create(path,pixels);
        t.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        return t;
    }

    @Override public void dispose() {
        for (Part p : parts) p.mesh.dispose();
        if (ownImages) releaseTextures(images);
    }

    static void releaseTextures(Map<String,Texture> images) {
        for (Map.Entry<String,Texture> entry : images.entrySet()) {
            Texture t=entry.getValue();
            if (entry.getKey().isEmpty()) t.getTextureData().consumePixmap().dispose();
            t.dispose();
        }
        images.clear();
    }
}
