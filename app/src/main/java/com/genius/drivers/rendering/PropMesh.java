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

/** One VAO per prop mesh. Keep the latest visible poses on the GPU, including
 * their attribute divisors, until movement or camera culling changes the list. */
final class PropMesh extends Mesh {
    private static final class Vertices extends VertexBufferObject {
        final int[] array=new int[1];
        int poses;

        Vertices(int count) {
            super(true,count,VertexAttribute.Position(),VertexAttribute.Normal(),VertexAttribute.TexCoords(0));
        }

        @Override public void invalidate() {
            // Mesh.invalidateAllMeshes restores vertices and indices. Rebuild
            // their VAO and the matching instance buffer in the same context.
            array[0]=poses=0;
            super.invalidate();
        }

        @Override public void dispose() {
            if (array[0]!=0) Gdx.gl30.glDeleteVertexArrays(1,array,0);
            if (poses!=0) Gdx.gl30.glDeleteBuffer(poses);
            super.dispose();
        }
    }

    private final FloatBuffer upload;

    PropMesh(float[] data,short[] triangles,int poseFloats) {
        super(new Vertices(data.length/8),new IndexBufferObject(true,triangles.length),false);
        setVertices(data);
        setIndices(triangles);
        upload=BufferUtils.newFloatBuffer(poseFloats);
    }

    void draw(ShaderProgram shader,PropVisibility visible,int count) {
        GL30 gl=Gdx.gl30;
        Vertices v=(Vertices)vertices;
        boolean fresh=v.array[0]==0;
        if (fresh) gl.glGenVertexArrays(1,v.array,0);
        gl.glBindVertexArray(v.array[0]);
        if (fresh) {
            super.bind(shader);
            v.poses=gl.glGenBuffer();
            gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,v.poses);
            for (int i=0;i<3;i++) {
                gl.glEnableVertexAttribArray(3+i);
                gl.glVertexAttribPointer(3+i,3,GL30.GL_FLOAT,false,36,12*i);
                gl.glVertexAttribDivisor(3+i,1);
            }
        }
        if (fresh || visible.changed) {
            upload.clear();
            upload.put(visible.packed,0,count*9);
            upload.flip();
            if (!fresh) gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,v.poses);
            gl.glBufferData(GL30.GL_ARRAY_BUFFER,36*count,upload,GL30.GL_DYNAMIC_DRAW);
            gl.glBindBuffer(GL30.GL_ARRAY_BUFFER,0);
        }
        gl.glDrawElementsInstanced(GL30.GL_TRIANGLES,getNumIndices(),GL30.GL_UNSIGNED_SHORT,0,count);
        gl.glBindVertexArray(0);
    }
}
