package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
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
    private float invWidth,invHeight,edge,shiftX,shiftY;

    SunShafts() {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
    }

    static float transmission(float cover,float storm,float rain) {
        float clear=1-storm;
        return clear*clear*(1-.45f*cover)*(1-.9f*rain);
    }

    void prepare(Camera camera,DriveLighting lighting,Sky sky,WeatherCycle weather,int width,int height,
                 boolean valleys) {
        invWidth=invHeight=0;
        float strength=transmission(weather.clouds,weather.storm,weather.rain);
        if (strength<.008f) return;
        if (width<=0 || height<=0) return;
        boolean pair=valleys && lighting.hasValleys();
        int panes=pair?2:1;
        int w=(width+3)/4*panes,h=(height+3)/4;
        if (field==null || field.getWidth()!=w || field.getHeight()!=h) {
            if (field!=null) field.dispose();
            field=new RenderTarget(w,h,false);
        }
        field.begin();
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        lighting.bindSun(shader);
        // Two adjacent quads in one draw. Keep the left pane's ray count and
        // noise pattern intact. Shift only the fog samples by a quarter texel
        // over four frames, undoing the offset when filtering the right pane.
        edge=pair?.5f/w:0;
        shiftX=shiftY=0;
        if (pair) {
            int phase=(int)Gdx.graphics.getFrameId();
            shiftX=((phase&1)==0?-.25f:.25f)/w;
            shiftY=((phase&2)==0?-.25f:.25f)/h;
            lighting.bindValleys(shader);
            shader.setUniformf("u_moisture",Math.max(.48f*weather.clouds,weather.wet));
        }
        shader.setUniformi("u_floor",7);
        shader.setUniformf("u_pane",1f/panes,shiftX*panes*2,shiftY*2);
        shader.setUniformMatrix("u_inverse",camera.invProjectionView);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_sunDirection",weather.sun);
        shader.setUniformf("u_strength",strength);
        Gdx.gl30.glDrawArraysInstanced(GL20.GL_TRIANGLE_STRIP,0,4,panes);
        field.end();
        invWidth=1f/(width*panes);
        invHeight=1f/height;
        sky.nextShafts=this;
    }

    void bind(ShaderProgram program,boolean rear) {
        if (rear || invWidth==0) {
            program.setUniformf("u_shaftScale",0,0);
            return;
        }
        program.setUniformf("u_shaftScale",invWidth,invHeight);
        program.setUniformf("u_fogGrid",shiftX,shiftY,edge);
        field.getColorBufferTexture().bind(GRID_UNIT);
    }

    @Override public void dispose() {
        if (field!=null) field.dispose();
        shader.dispose();
    }
}
