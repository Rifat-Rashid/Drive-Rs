package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.function.Consumer;

/** Render-thread ownership of the shared 4096 x 3072 road distance map. */
public final class RoadDistance {
    public static final String FIELD="local/map/roads.png";
    private static Texture field;
    private static int clients;

    private RoadDistance() {}

    public static Texture acquire() {
        if (field==null) {
            // The source is single-channel. libGDX uploads grayscale as GL_ALPHA.
            field=new Texture(Gdx.files.internal(FIELD),false);
            field.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        clients++;
        return field;
    }

    /** Read one road tile at a time for waypoint elevation, without activating a render or physics cell. */
    public static void readSurfaces(Consumer<float[]> accept) {
        String base="local/chunks/";
        for (JsonValue cell:new JsonReader().parse(Gdx.files.internal(base+"index.json"))) {
            if (Thread.currentThread().isInterrupted()) return;
            if (cell.getInt(2)!=0)
                accept.accept(Geometry.collision(base+cell.getInt(0)+"_"+cell.getInt(1)+".col.drz"));
        }
    }

    public static void release(Texture image) {
        if (image==null || image!=field) throw new IllegalStateException("Unknown road map");
        if (--clients==0) {
            field.dispose();
            field=null;
        }
    }
}
