package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.IndexBufferObject;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.graphics.glutils.VertexBufferObject;
import com.badlogic.gdx.utils.BufferUtils;
import java.nio.FloatBuffer;

/** One instanced draw per clump shape. GL lifetime follows the same managed
 * buffer and VAO pattern as PropMesh, including EGL context restoration. */
final class GrassMesh extends Mesh {
    static final int WORDS=9;
    private static final int BYTES=WORDS*Float.BYTES;

    private static final class Vertices extends VertexBufferObject {
        final int[] array=new int[1];
        int roots;

        Vertices(int count) {
            super(true,count,VertexAttribute.Position(),VertexAttribute.Normal(),
                    VertexAttribute.TexCoords(0),VertexAttribute.ColorPacked());
        }

        @Override public void invalidate() {
            array[0]=roots=0;
            super.invalidate();
        }

        @Override public void dispose() {
            if (array[0]!=0) Gdx.gl30.glDeleteVertexArrays(1,array,0);
            if (roots!=0) Gdx.gl30.glDeleteBuffer(roots);
            super.dispose();
        }
    }

    private final FloatBuffer data;
    private final float[] staging;
    private boolean changed;
    int count;

    GrassMesh(GrassShapes shape,int capacity) {
        super(new Vertices(shape.vertices.length/GrassShapes.STRIDE),
                new IndexBufferObject(true,shape.indices.length),false);
        setVertices(shape.vertices);
        setIndices(shape.indices);
        data=BufferUtils.newFloatBuffer(capacity*WORDS);
        staging=new float[capacity*WORDS];
    }

    void clear() {
        count=0;
        changed=true;
    }

    void add(float[] roots,int i,float scale) {
        int j=count*WORDS;
        if (j>=staging.length) return;
        staging[j]=roots[i];
        staging[j+1]=roots[i+1];
        staging[j+2]=roots[i+2];
        staging[j+3]=roots[i+3]*scale;
        staging[j+4]=roots[i+4];
        staging[j+5]=roots[i+5];
        staging[j+6]=roots[i+6];
        staging[j+7]=roots[i+7];
        staging[j+8]=roots[i+8];
        count++;
    }

    void draw(ShaderProgram shader) {
        if (count==0) return;
        GL30 gl=Gdx.gl30;
        Vertices v=(Vertices)vertices;
        boolean fresh=v.array[0]==0;
        if (fresh) gl.glGenVertexArrays(1,v.array,0);
        gl.glBindVertexArray(v.array[0]);
        if (fresh) {
            super.bind(shader);
            v.roots=gl.glGenBuffer();
            gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,v.roots);
            // Locations 4 and 5 hold the root, height, local slope and yaw.
            // Location 6 is an sRGB multiplier with a stable variation byte.
            for (int i=0;i<3;i++) {
                gl.glEnableVertexAttribArray(4+i);
                gl.glVertexAttribPointer(4+i,4,i==2?GL30.GL_UNSIGNED_BYTE:GL30.GL_FLOAT,i==2,BYTES,i*16);
                gl.glVertexAttribDivisor(4+i,1);
            }
        }
        if (changed || fresh) {
            if (!fresh) gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,v.roots);
            data.clear();
            BufferUtils.copy(staging,data,count*WORDS,0);
            gl.glBufferData(GL30.GL_ARRAY_BUFFER,count*BYTES,data,GL30.GL_STREAM_DRAW);
            gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,0);
            changed=false;
        }
        gl.glDrawElementsInstanced(GL30.GL_TRIANGLES,getNumIndices(),GL30.GL_UNSIGNED_SHORT,0,count);
        gl.glBindVertexArray(0);
    }
}
