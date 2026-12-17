package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;

/** Render-thread ownership of the shared 4096 x 3072 road distance map. */
public final class RoadDistance {
    private static Texture field;
    private static int clients;

    private RoadDistance() {}

    public static Texture acquire() {
        if (field==null) {
            // The source is single-channel. libGDX uploads grayscale as GL_ALPHA.
            field=new Texture(Gdx.files.internal("local/map/roads.png"),false);
            field.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        clients++;
        return field;
    }

    public static void release(Texture image) {
        if (image==null || image!=field) throw new IllegalStateException("Unknown road map");
        if (--clients==0) {
            field.dispose();
            field=null;
        }
    }
}
