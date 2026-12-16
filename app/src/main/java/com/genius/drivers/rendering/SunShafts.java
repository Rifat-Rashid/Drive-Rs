package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

/** Shadowed scattering for the primary outdoor view. Integrate at reduced resolution,
 * then stop at each visible fragment's actual distance, including cutout silhouettes. */
final class SunShafts implements Disposable {
    // Outdoor passes can reuse the showroom fixture texture unit.
    private static final int GRID_UNIT=8;
    private final ShaderProgram shader=new ShaderProgram(Gdx.files.internal("shaders/shafts.vert"),
            Gdx.files.internal("shaders/shafts.frag"));
    private FrameBuffer field;
    private float invWidth,invHeight;

    SunShafts() {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
    }

    static float transmission(float cover,float storm,float rain) {
        float clear=1-storm;
        return clear*clear*(1-.45f*cover)*(1-.9f*rain);
    }

    void prepare(Camera camera,DriveLighting lighting,Sky sky,WeatherCycle weather) {
        invWidth=invHeight=0;
        float strength=transmission(weather.clouds,weather.storm,weather.rain);
        if (strength<.008f) return;
        int width=Gdx.graphics.getBackBufferWidth(), height=Gdx.graphics.getBackBufferHeight();
        if (width<=0 || height<=0) return;
        int w=(width+3)/4,h=(height+3)/4;
        if (field==null || field.getWidth()!=w || field.getHeight()!=h) {
            if (field!=null) field.dispose();
            field=new FrameBuffer(Pixmap.Format.RGBA8888,w,h,false) {
                @Override protected void build() {
                    textureAttachments.clear();
                    super.build();
                }
            };
        }
        field.begin();
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        lighting.bindSun(shader);
        shader.setUniformMatrix("u_inverse",camera.invProjectionView);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_sunDirection",weather.sun);
        shader.setUniformf("u_strength",strength);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3);
        field.end();
        invWidth=1f/width;
        invHeight=1f/height;
        sky.nextShafts=this;
    }

    void bind(ShaderProgram program,boolean rear) {
        if (rear || invWidth==0) {
            program.setUniformf("u_shaftScale",0,0);
            return;
        }
        program.setUniformf("u_shaftScale",invWidth,invHeight);
        field.getColorBufferTexture().bind(GRID_UNIT);
    }

    @Override public void dispose() {
        if (field!=null) field.dispose();
        shader.dispose();
    }
}
