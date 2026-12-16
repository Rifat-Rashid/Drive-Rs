package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

final class Sky implements Disposable {
    private final ShaderProgram shader = new ShaderProgram(Gdx.files.internal("shaders/sky.vert"),
            Gdx.files.internal("shaders/sky.frag"));
    private final Mesh screen = new Mesh(true,3,0,new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"));
    private final Texture clouds = new Texture(Gdx.files.internal("local/clouds.png"),true);

    Sky() {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        screen.setVertices(new float[]{-1,-1,3,-1,-1,3});
        clouds.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        clouds.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
    }
    void draw(Camera camera) {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        shader.setUniformMatrix("u_inverse",camera.invProjectionView);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformi("u_cloud",0);
        clouds.bind(0);
        screen.render(shader,GL20.GL_TRIANGLES);
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
    }
    @Override public void dispose() {
        shader.dispose();
        screen.dispose();
        clouds.dispose();
    }
}
