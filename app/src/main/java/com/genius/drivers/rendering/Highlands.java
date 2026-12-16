package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/** A shared grid for the distant terrain. No distant road, vegetation or collision loads. */
final class Highlands implements Disposable {
    static final float FAR=2600, TILE=500;
    static final int CELLS=64, MODE=1<<29;
    private static final String RELIEF="local/highlands/relief.png", COVER="local/highlands/cover.webp";
    private static final String ROCK=TerrainMaterial.BASE+"d1971ffd7f0c11a0ed6be.png";
    private final float[] centers;
    private final Texture relief,cover,rock;
    private final Mesh mesh;

    static boolean available() {
        return Gdx.files.internal(RELIEF).exists() && Gdx.files.internal(COVER).exists()
                && Gdx.files.internal(ROCK).exists();
    }

    Highlands() {
        // Use the real footprint of the map. Missing cells on the coast are open water.
        JsonValue tiles=new JsonReader().parse(Gdx.files.internal("local/chunks/index.json"));
        centers=new float[2*tiles.size];
        int index=0;
        for (JsonValue tile:tiles) {
            centers[index++]=(tile.getInt(0)+.5f)*TILE;
            centers[index++]=-(tile.getInt(1)+.5f)*TILE;
        }
        relief=new Texture(Gdx.files.internal(RELIEF));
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
        float[] p=new float[(CELLS+1)*(CELLS+1)*2];
        int i=0;
        for (int z=0;z<=CELLS;z++) for (int x=0;x<=CELLS;x++) {
            p[i++]=TILE*(x/(float)CELLS-.5f);
            p[i++]=TILE*(.5f-z/(float)CELLS);
        }
        return p;
    }

    static short[] triangles() {
        short[] t=new short[CELLS*CELLS*6];
        int i=0,side=CELLS+1;
        for (int z=0;z<CELLS;z++) for (int x=0;x<CELLS;x++) {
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

    static boolean inRange(float dx,float dz) {
        float x=Math.max(0,Math.abs(dx)-TILE*.5f), z=Math.max(0,Math.abs(dz)-TILE*.5f);
        return x*x+z*z<FAR*FAR;
    }

    void draw(Camera camera,ShaderProgram shader) {
        shader.setUniformi("u_mode",MODE);
        cover.bind(0);
        rock.bind(1);
        relief.bind(2);
        mesh.bind(shader);
        for (int i=0;i<centers.length;i+=2) {
            float x=centers[i], z=centers[i+1];
            if (!inRange(x-camera.position.x,z-camera.position.z)
                    || !camera.frustum.boundsInFrustum(x,150,z,TILE*.5f,152,TILE*.5f)) continue;
            shader.setUniformf("u_origin",x,z);
            mesh.render(shader,GL20.GL_TRIANGLES,0,mesh.getNumIndices(),false);
        }
        mesh.unbind(shader);
    }

    @Override public void dispose() {
        mesh.dispose();
        relief.dispose();
        cover.dispose();
        rock.dispose();
    }
}
