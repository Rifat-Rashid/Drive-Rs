package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.IndexBufferObject;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.graphics.glutils.VertexBufferObject;

/** Immutable indexed scene geometry. Surface, probe and shadow programs share
 * one VAO including the element buffer, even though shadows ignore normals. */
final class SceneMesh extends Mesh {
    private static final int[] LAYOUT={0,1,2,3};

    private static final class Vertices extends VertexBufferObject {
        final int[] array=new int[1];

        Vertices(int count) {
            super(true,count,VertexAttribute.Position(),VertexAttribute.Normal(),
                    VertexAttribute.TexCoords(0),VertexAttribute.ColorPacked());
        }

        @Override public void invalidate() {
            // libGDX recreates both buffers on EGL context loss. The previous VAO
            // no longer exists, even if the new context reuses its numeric name.
            array[0]=0;
            super.invalidate();
        }

        @Override public void dispose() {
            if (array[0]!=0) Gdx.gl30.glDeleteVertexArrays(1,array,0);
            super.dispose();
        }
    }

    private boolean shared;

    SceneMesh(float[] data,short[] triangles) {
        super(new Vertices(data.length/9),new IndexBufferObject(true,triangles.length),false);
        setVertices(data);
        setIndices(triangles);
    }

    private boolean matches(ShaderProgram shader) {
        // Imported lamp shaders can have different attribute locations.
        for (int i=0;i<LAYOUT.length;i++) {
            int location=shader.getAttributeLocation(getVertexAttributes().get(i).alias);
            if (location>=0 && location!=LAYOUT[i]) return false;
        }
        return true;
    }

    @Override public void bind(ShaderProgram shader) {
        int[] array=((Vertices)vertices).array;
        // Geometry can outlive a lighting program across a menu visit. Query
        // libGDX's in-memory attribute table without retaining the program.
        shared=matches(shader);
        if (!shared) {
            super.bind(shader);
        } else if (array[0]==0) {
            Gdx.gl30.glGenVertexArrays(1,array,0);
            Gdx.gl30.glBindVertexArray(array[0]);
            super.bind(shader,LAYOUT,null);
        } else Gdx.gl30.glBindVertexArray(array[0]);
    }

    @Override public void unbind(ShaderProgram shader) {
        if (shared) Gdx.gl30.glBindVertexArray(0);
        else super.unbind(shader);
    }
}
