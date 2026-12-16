package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleState;

/** A live wide lens behind the cabin. Screen mirroring happens once at composition. */
final class RearView implements Disposable {
    static final float WIDTH=320, HEIGHT=80, TOP=10;
    private static final float VERTICAL_FOV=25;
    private final FrameBuffer target=new FrameBuffer(Pixmap.Format.RGBA8888,640,160,true) {
        @Override protected void build() {
            textureAttachments.clear();
            super.build();
        }
    };
    private final ShaderProgram shader=new ShaderProgram(Gdx.files.internal("shaders/type.vert"),
            Gdx.files.internal("shaders/mirror.frag"));
    private final SpriteBatch batch;
    private final Matrix4 projection=new Matrix4();
    private final Quaternion rotation=new Quaternion();
    final PerspectiveCamera camera=new PerspectiveCamera(VERTICAL_FOV,640,160);
    private Texture image;
    private float elapsed;

    RearView() {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        batch=new SpriteBatch(1,shader);
        camera.near=.17f;
        camera.far=245;
    }

    static float scale(float width,float height) { return Math.min(width/1280,height/720); }

    // The vehicle's local rear is +Z after the physics-to-render coordinate conversion.
    static void pose(VehicleState s,float height,float halfLength,Quaternion rot,
                     Vector3 eye,Vector3 direction,Vector3 up) {
        Coordinates.rotation(rot,s.qx,s.qy,s.qz,s.qw);
        eye.set(0,height*.46f,halfLength*.66f).mul(rot).add(s.x,s.y,-s.z);
        direction.set(0,-.066f,1).nor().mul(rot);
        up.set(0,1,.066f).nor().mul(rot);
    }

    boolean begin(VehicleState s,float height,float halfLength) {
        elapsed+=Gdx.graphics.getDeltaTime();
        Texture texture=target.getColorBufferTexture();
        if (image==texture && elapsed<1f/32
                && camera.position.dst2(s.x,s.y,-s.z)<64) return false;
        elapsed=Math.max(0,Math.min(1f/60,elapsed-1f/30));
        image=texture;
        pose(s,height,halfLength,rotation,camera.position,camera.direction,camera.up);
        camera.update();
        target.begin();
        return true;
    }

    void invalidate() { image=null; }

    void end() { target.end(); }

    void draw() {
        float width=Gdx.graphics.getWidth(),height=Gdx.graphics.getHeight();
        float s=scale(width,height);
        batch.setProjectionMatrix(projection.setToOrtho2D(0,0,width,height));
        batch.begin();
        batch.draw(image,(width-WIDTH*s)/2,height-(TOP+HEIGHT)*s,WIDTH*s,HEIGHT*s);
        batch.end();
    }

    @Override public void dispose() {
        batch.dispose();
        shader.dispose();
        target.dispose();
    }
}
