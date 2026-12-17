package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** Instanced patches of the distant terrain. No distant road, vegetation or collision loads. */
final class Highlands implements Disposable {
    static final float FAR=2600, TILE=500;
    static final int CELLS=64, BLOCK=16, MODE=1<<29;
    static final float SIZE=TILE*BLOCK/CELLS;
    // Two XZ pairs per vec4 in surface.vert. Leave room for the cone matrices and wind.
    static final int CAPACITY=64;
    private static final String RELIEF="local/highlands/relief.png", COVER="local/highlands/cover.webp";
    private static final String ROCK=TerrainMaterial.BASE+"d1971ffd7f0c11a0ed6be.png";
    private final HighlandBlocks blocks;
    private final float[] centers=new float[CAPACITY*2];
    private final Texture relief,cover,rock;
    private final Mesh mesh;
    int submittedBlocks,submittedTriangles,submittedDraws;

    static boolean available() {
        return Gdx.files.internal(RELIEF).exists() && Gdx.files.internal(COVER).exists()
                && Gdx.files.internal(ROCK).exists();
    }

    Highlands() {
        // Use the real footprint of the map. Missing cells on the coast are open water.
        JsonValue tiles=new JsonReader().parse(Gdx.files.internal("local/chunks/index.json"));
        FileHandle file=Gdx.files.internal(RELIEF);
        Pixmap pixels=new Pixmap(file);
        try {
            if (pixels.getFormat()!=Pixmap.Format.RGBA8888)
                throw new IllegalArgumentException("Expected RGBA terrain relief");
            blocks=new HighlandBlocks(tiles,pixels.getPixels(),pixels.getWidth());
        } catch (RuntimeException e) {
            pixels.dispose();
            throw e;
        }
        // Upload the same decode. FileTextureData releases it and can reload after context loss.
        relief=new Texture(new FileTextureData(file,pixels,null,false));
        cover=PackTexture.open(COVER);
        cover.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        // Reuse the beach cliffs' original rock layer over the filtered material colours.
        rock=new Texture(Gdx.files.internal(ROCK),true);
        rock.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        rock.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        short[] triangles=triangles();
        float[] positions=positions();
        mesh=new Mesh(true,positions.length/2,triangles.length,
                new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"));
        mesh.setVertices(positions);
        mesh.setIndices(triangles);
    }

    static float[] positions() {
        float[] p=new float[(BLOCK+1)*(BLOCK+1)*2];
        int i=0;
        for (int z=0;z<=BLOCK;z++) for (int x=0;x<=BLOCK;x++) {
            p[i++]=SIZE*(x/(float)BLOCK-.5f);
            p[i++]=SIZE*(.5f-z/(float)BLOCK);
        }
        return p;
    }

    static short[] triangles() {
        short[] t=new short[BLOCK*BLOCK*6];
        int i=0,side=BLOCK+1;
        for (int z=0;z<BLOCK;z++) for (int x=0;x<BLOCK;x++) {
            int p=z*side+x;
            t[i++]=(short)p;
            t[i++]=(short)(p+1);
            t[i++]=(short)(p+side);
            t[i++]=(short)(p+side);
            t[i++]=(short)(p+1);
            t[i++]=(short)(p+side+1);
        }
        return t;
    }

    void draw(Camera camera,ShaderProgram shader) {
        submittedBlocks=submittedTriangles=submittedDraws=0;
        blocks.begin(camera);
        int count=blocks.collect(centers);
        if (count==0) return;
        shader.setUniformi("u_mode",MODE);
        cover.bind(0);
        rock.bind(1);
        relief.bind(2);
        mesh.bind(shader);
        do {
            shader.setUniform4fv("u_highlands[0]",centers,0,4*((count+1)/2));
            Gdx.gl30.glDrawElementsInstanced(GL20.GL_TRIANGLES,mesh.getNumIndices(),
                    GL20.GL_UNSIGNED_SHORT,0,count);
            submittedBlocks+=count;
            submittedDraws++;
        } while ((count=blocks.collect(centers))!=0);
        submittedTriangles=submittedBlocks*(mesh.getNumIndices()/3);
        mesh.unbind(shader);
    }

    @Override public void dispose() {
        mesh.dispose();
        relief.dispose();
        cover.dispose();
        rock.dispose();
    }
}
