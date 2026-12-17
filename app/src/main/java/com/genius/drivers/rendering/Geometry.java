package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Geometry implements Disposable {
    static final class Part {
        final Vector3 pivot = new Vector3();
        final BoundingBox bounds = new BoundingBox().inf();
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
        float[] ranges;
        TerrainScreen occluder;
    }

    final List<Part> parts = new ArrayList<>();
    private final Map<String, Texture> images;
    private final boolean ownImages;

    static ByteBuffer read(String file, int magic) {
        byte[] bytes=Gdx.files.internal(file).readBytes();
        if (file.endsWith(".drz")) {
            try { bytes=PackedCell.inflate(bytes); }
            catch (IOException e) { throw new IllegalStateException("Cannot read " + file,e); }
        }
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

    // Some tunnel sections are mirrored. Their single-sided ceiling panels
    // face the mountain, with normals pointing along the road. Rebuild both
    // in render coordinates, leaving the collision geometry untouched.
    static void faceTunnelInterior(float[] v,short[] indices) {
        for (int p=0;p<v.length;p+=9) v[p+3]=v[p+4]=v[p+5]=0;
        for (int i=0;i<indices.length;i+=3) {
            int a=(indices[i]&65535)*9, b=(indices[i+1]&65535)*9, c=(indices[i+2]&65535)*9;
            float x=v[b]-v[a],y=v[b+1]-v[a+1],z=v[b+2]-v[a+2];
            float u=v[c]-v[a],w=v[c+1]-v[a+1],r=v[c+2]-v[a+2];
            float nx=y*r-z*w,ny=z*u-x*r,nz=x*w-y*u;
            if (ny>0) {
                short swap=indices[i+1];
                indices[i+1]=indices[i+2];
                indices[i+2]=swap;
                nx=-nx; ny=-ny; nz=-nz;
            }
            for (int j=i;j<i+3;j++) {
                int n=(indices[j]&65535)*9+3;
                v[n]+=nx; v[n+1]+=ny; v[n+2]+=nz;
            }
        }
        for (int p=3;p<v.length;p+=9) {
            float len=Vector3.len(v[p],v[p+1],v[p+2]);
            if (len>0) {
                v[p]/=len; v[p+1]/=len; v[p+2]/=len;
            } else v[p+1]=-1;
        }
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
        return prepare(base,b,loaded,terrain,null);
    }

    static Upload prepare(String base,ByteBuffer b,Set<String> loaded,TerrainMaterial terrain,java.util.BitSet skip) {
        return prepare(base,b,loaded,terrain,skip,false,false);
    }

    static Upload prepare(String base,ByteBuffer b,Set<String> loaded,TerrainMaterial terrain,
                          java.util.BitSet skip,boolean approach,boolean south) {
        int start=0;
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
                upload.pixels.computeIfAbsent(name, key -> PackTexture.pixels(PackTexture.resolve(path(base,key))));
            }
            int nv = b.getInt(), ni = b.getInt();
            if (nv < 1 || nv>65535 || ni<3 || ni%3!=0 || b.remaining()<nv*36L+ni*2L)
                throw new IllegalArgumentException("Bad triangle batch");
            float[] vertices = new float[nv * 9];
            b.asFloatBuffer().get(vertices);
            b.position(b.position() + nv*36);
            if (approach) AlpineBoundary.carve(vertices,9,part.terrain==null);
            if (south && part.terrain!=null) RivieraBoundary.carve(vertices,9);
            // Index order is already clockwise in the authoring frame. Reflection produces CCW.
            for (int k=0; k<vertices.length; k+=9) {
                Coordinates.vertex(vertices, k);
                part.bounds.ext(vertices[k],vertices[k+1],vertices[k+2]);
            }
            short[] indices = new short[ni];
            b.asShortBuffer().get(indices);
            b.position(b.position()+ni*2);
            for (short index : indices) if ((index & 65535)>=nv) throw new IllegalArgumentException("Bad index");
            if (south && ni%6==0 && terrain!=null && terrain.x>=5000
                    && AlpinePack.winterMaterial(name)==AlpinePack.CONIFER) {
                int kept=RivieraBoundary.clearCards(vertices,indices);
                if (kept==0) continue;
                if (kept!=ni) indices=java.util.Arrays.copyOf(indices,kept);
                ni=kept;
            }
            if (skip!=null) {
                int end=start+ni/3;
                int dst=0;
                for (int face=skip.nextClearBit(start);face<end;face=skip.nextClearBit(face+1)) {
                    int src=(face-start)*3;
                    indices[dst++]=indices[src];
                    indices[dst++]=indices[src+1];
                    indices[dst++]=indices[src+2];
                }
                start=end;
                if (dst==0) continue;
                if (dst!=ni) indices=java.util.Arrays.copyOf(indices,dst);
                ni=dst;
            }
            if (name.equals("593d12a8d8d10c28d7ab.png")) faceTunnelInterior(vertices,indices);
            part.landIndices=part.flags==0 && size==0 && base.equals("local/chunks/")
                    ? CoastalWater.partition(vertices,indices) : ni;
            // Only world-space batches with one stable index count. Keep the
            // original broad-phase bounds for Legacy, moving props and actors.
            if (part.mount==0 && (part.flags&~(1|AlpinePack.TWO_SIDED))==0 && part.landIndices==ni
                    && (base.equals("local/chunks/") || base.equals("local/structures/"))) {
                int wind=(part.flags&1)==0?0:FoliageWind.mode(name);
                if (wind==0 || FoliageWind.isCard(wind))
                    part.ranges=WorldRange.bounds(vertices,indices,wind!=0);
            }
            part.lampKind=StreetLights.kind(name);
            if ((part.flags&1)!=0 && (base.equals("local/chunks/") || FoliageWind.mode(name)!=0)) {
                // Keep animated cutouts inside the broad phase at peak gust.
                part.bounds.min.sub(1,1,1);
                part.bounds.max.add(1,1,1);
                part.bounds.update();
            }
            if (part.terrain!=null && part.flags==0 && part.landIndices==ni && base.equals("local/chunks/"))
                part.occluder=TerrainScreen.build(vertices,indices,part.bounds);
            if (base.equals("local/chunks/") && terrain!=null && terrain.x>=5000 && terrain.z>=-3000)
                part.flags|=AlpinePack.winterMaterial(name);
            part.emitters=StreetLights.extract(part.lampKind,vertices,indices);
            part.vertices=vertices;
            part.indices=indices;
            upload.parts.add(part);
        }
        if (skip!=null && skip.length()>start) throw new IllegalArgumentException("Road display range");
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
        this(shared);
        while (parts.size()<upload.parts.size()) append(base,upload);
        upload.close();
    }

    Geometry(Map<String,Texture> shared) {
        ownImages = shared==null;
        images = ownImages ? new HashMap<>() : shared;
    }

    /** Consume one part in the same order for immediate and staged uploads. */
    void append(String base, Upload upload) {
        Part part=upload.parts.get(parts.size());
        part.texture=images.computeIfAbsent(part.name,key -> texture(base,key,upload.pixels.remove(key)));
        part.mesh = new SceneMesh(part.vertices,part.indices);
        part.vertices=null;
        part.indices=null;
        parts.add(part);
    }

    static String path(String base,String name) {
        // The ridge uses the existing rough stone as an ordinary albedo. Its
        // sampler differs from the sRGB terrain layer, so keep a distinct key.
        if ("alpine_rock.png".equals(name)) return TerrainMaterial.BASE+"de8416392e72c5b390292.png";
        if (name.startsWith("riviera_")) return AlpinePack.RIVIERA+name;
        return (name.startsWith("alpine_") ? AlpinePack.BASE : base)+name;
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
        com.badlogic.gdx.files.FileHandle path=PackTexture.resolve(path(base,name));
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
