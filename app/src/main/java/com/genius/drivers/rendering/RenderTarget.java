package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer;
import com.badlogic.gdx.utils.Array;

/** A managed target keeps one registration and one set of attachments across GL context loss. */
class RenderTarget extends FrameBuffer {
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
