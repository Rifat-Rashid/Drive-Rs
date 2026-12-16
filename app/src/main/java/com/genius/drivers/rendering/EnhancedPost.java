package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Disposable;

/** Enhanced driving only. Resolve screen reflections and temporal coverage together
 * so the ray hits benefit from temporal filtering without another full-size buffer. */
final class EnhancedPost implements Disposable {
    static final class Scene extends RenderTarget {
        Scene(int width,int height) {
            super(new FrameBufferBuilder(width,height).addBasicColorTextureAttachment(Pixmap.Format.RGBA8888)
                    .addDepthTextureAttachment(GL30.GL_DEPTH_COMPONENT24,GL20.GL_UNSIGNED_INT));
        }

        Texture depth() { return getTextureAttachments().get(1); }

        @Override protected void build() {
            super.build();
            // Never mix the depths of unrelated surfaces at a silhouette.
            depth().setFilter(Texture.TextureFilter.Nearest,Texture.TextureFilter.Nearest);
        }
    }

    private final TemporalView view=new TemporalView();
    private final ShaderProgram temporal, present;
    private Scene scene;
    private RenderTarget history, output;
    private Texture lastHistory;
    private boolean valid;
    boolean drawing;

    EnhancedPost() {
        String vertex=source("post.vert");
        temporal=program(vertex,source("temporal.frag").replace("// REFLECTIONS",source("reflections.glsl")));
        present=program(vertex,source("present.frag"));
    }

    private static String source(String name) {
        return Gdx.files.internal("shaders/"+name).readString("UTF-8");
    }

    private static ShaderProgram program(String vertex,String fragment) {
        ShaderProgram shader=new ShaderProgram(vertex,fragment);
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        return shader;
    }

    static int scaled(int pixels,int shortEdge) {
        return Math.max(1,shortEdge<=1080 ? pixels : Math.round(pixels*1080f/shortEdge));
    }

    int width() { return scene.getWidth(); }
    int height() { return scene.getHeight(); }
    Texture resolved() { return lastHistory; }
    void invalidate() { view.invalidate(); }

    void prepare() {
        int w=Gdx.graphics.getBackBufferWidth(), h=Gdx.graphics.getBackBufferHeight();
        int shortEdge=Math.min(w,h);
        w=scaled(w,shortEdge);
        h=scaled(h,shortEdge);
        if (scene!=null && w==width() && h==height()) return;
        releaseTargets();
        scene=new Scene(w,h);
        history=new RenderTarget(w,h,false);
        output=new RenderTarget(w,h,false);
    }

    void begin(PerspectiveCamera camera,Matrix4 player) {
        // Managed targets receive fresh textures on context restoration.
        if (lastHistory!=history.getColorBufferTexture()) invalidate();
        valid=view.begin(camera,player,Gdx.graphics.getFrameId(),width(),height());
        scene.begin();
        drawing=true;
    }

    void resolve(PerspectiveCamera camera) {
        drawing=false;
        view.restore(camera);
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glDisable(GL20.GL_BLEND);
        output.begin();
        temporal.bind();
        temporal.setUniformi("u_scene",0);
        temporal.setUniformi("u_depth",1);
        temporal.setUniformi("u_history",2);
        temporal.setUniformf("u_texel",1f/width(),1f/height());
        temporal.setUniformMatrix("u_projection",view.projection);
        temporal.setUniformMatrix("u_previous",view.previous);
        temporal.setUniformMatrix("u_previousCar",view.previousCar);
        temporal.setUniformi("u_valid",valid?1:0);
        history.getColorBufferTexture().bind(2);
        scene.depth().bind(1);
        scene.getColorBufferTexture().bind(0);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3);
        output.end();
        RenderTarget old=history;
        history=output;
        output=old;
        lastHistory=history.getColorBufferTexture();

        // The later rain, surface particles, tire marks and race markers still
        // depth-test at display resolution. Restore opaque alpha for the HUD.
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(true);
        gl.glDepthFunc(GL20.GL_ALWAYS);
        present.bind();
        present.setUniformi("u_image",0);
        present.setUniformi("u_depth",1);
        lastHistory.bind(0);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3);
        gl.glDepthFunc(GL20.GL_LESS);
        // Unit 1 is reused by terrain in the next scene pass.
        gl.glActiveTexture(GL20.GL_TEXTURE1);
        gl.glBindTexture(GL20.GL_TEXTURE_2D,0);
        gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    private void releaseTargets() {
        if (scene==null) return;
        scene.dispose();
        history.dispose();
        output.dispose();
        lastHistory=null;
    }

    @Override public void dispose() {
        releaseTargets();
        temporal.dispose();
        present.dispose();
    }
}
