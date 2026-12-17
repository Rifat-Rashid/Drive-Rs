package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Disposable;
import java.util.Arrays;

/** Only wheel movement or a geometry, projection or target change alters
 * cabin horizons. Emissive characters and the moving needles are excluded. */
final class CabinGtao implements Disposable {
    private final ShaderProgram depth;
    private final Matrix4 projection=new Matrix4(), pose=new Matrix4(), identity=new Matrix4();
    private Mesh priorCabin,priorWheel;
    private int width,height;
    private float priorAspect;
    private Texture priorTexture;
    private RenderTarget field;

    CabinGtao(String vertex) {
        depth=EnhancedPost.program(vertex,EnhancedPost.source("gtaoDepth.frag"));
        // Match cockpit.vert's projection, converting the cabin to metres.
        projection.val[Matrix4.M11]=1.80405f;
        projection.val[Matrix4.M22]=-1.25f;
        projection.val[Matrix4.M23]=-.45f;
        projection.val[Matrix4.M32]=-1;
        projection.val[Matrix4.M33]=0;
    }

    void prepare(EnhancedPost post) {
        if (field==null || width!=post.width() || height!=post.height()) {
            if (field!=null) field.dispose();
            width=post.width();
            height=post.height();
            field=new RenderTarget((width+1)/2,(height+1)/2,false);
        }
    }

    RenderTarget render(EnhancedPost post,float aspect,Mesh cabin,Mesh wheel,Matrix4 wheelPose) {
        prepare(post);
        // The managed FBO receives a fresh attachment after context loss.
        if (priorTexture==field.getColorBufferTexture() && priorAspect==aspect
                && cabin==priorCabin && wheel==priorWheel && Arrays.equals(pose.val,wheelPose.val)) return field;

        projection.val[Matrix4.M00]=1.80405f/aspect;
        post.beginCabinDepth();
        depth.bind();
        depth.setUniformf("u_aspect",aspect);
        depth.setUniformMatrix("u_model",identity);
        cabin.render(depth,GL20.GL_TRIANGLES);
        depth.setUniformMatrix("u_model",wheelPose);
        wheel.render(depth,GL20.GL_TRIANGLES);
        post.cabinOcclusion(field,projection);
        priorAspect=aspect;
        priorCabin=cabin;
        priorWheel=wheel;
        pose.set(wheelPose);
        priorTexture=field.getColorBufferTexture();
        return field;
    }

    @Override public void dispose() {
        if (field!=null) field.dispose();
        depth.dispose();
    }
}
