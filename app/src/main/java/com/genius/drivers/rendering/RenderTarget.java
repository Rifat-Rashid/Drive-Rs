package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.BufferUtils;
import java.nio.IntBuffer;

/** A managed target keeps one registration and one set of attachments across GL context loss. */
class RenderTarget extends FrameBuffer {
    private static final IntBuffer DEPTH=BufferUtils.newIntBuffer(1).put(0,GL20.GL_DEPTH_ATTACHMENT);

    /** Call before unbinding a color target whose depth renderbuffer is cleared
     * on every update. Never discard sampled depth or cached shadow tiles. */
    static void discardDepth() {
        Gdx.gl30.glInvalidateFramebuffer(GL20.GL_FRAMEBUFFER,1,DEPTH);
    }

    RenderTarget(int w,int h,boolean depth) {
        super(Pixmap.Format.RGBA8888,w,h,depth);
    }

    RenderTarget(GLFrameBufferBuilder<? extends GLFrameBuffer<Texture>> builder) {
        super(builder);
    }

    @Override protected void build() {
        textureAttachments.clear();
        super.build();
        keepSingleRegistration(this);
    }

    // libGDX 1.14.2 rebuilds a live list, and build() appends the same object on every
    // reload. Only undo that final append if the original entry is still present.
    static void keepSingleRegistration(GLFrameBuffer<?> target) {
        Array<?> managed=buffers.get(Gdx.app);
        if (managed==null || managed.size<2 || managed.peek()!=target) return;
        for (int i=0;i<managed.size-1;i++) {
            if (managed.get(i)==target) {
                managed.pop();
                return;
            }
        }
    }
}
