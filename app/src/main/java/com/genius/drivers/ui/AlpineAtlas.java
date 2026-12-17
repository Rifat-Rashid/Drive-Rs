package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.rendering.PackTexture;

/** Second sheet of the event map. Original artwork and normalized card positions stay unchanged. */
final class AlpineAtlas {
    static final float LEFT=4200, TOP=2150, WIDTH=8480, HEIGHT=5300;
    static final class Site {
        final String title, detail;
        final float[] pose;
        Site(JsonValue row) {
            title=row.getString("title");
            detail=row.getString("subtitle");
            pose=row.require("spawn").asFloatArray();
            if (pose.length!=4 || !Float.isFinite(pose[0]+pose[1]+pose[2]+pose[3]))
                throw new IllegalArgumentException("Alpine destination");
        }
    }

    final Site[] sites;
    private Texture image;
    boolean visible, credits;
    int selected;

    AlpineAtlas() {
        if (Gdx.files.internal("alpine/index.json").exists() && Gdx.files.internal("alpine/sites.json").exists()
                && Gdx.files.internal("alpine/atlas.webp").exists()) {
            JsonValue items=new JsonReader().parse(Gdx.files.internal("alpine/sites.json"));
            sites=new Site[items.size];
            for (int i=0;i<items.size;i++) sites[i]=new Site(items.get(i));
        } else sites=new Site[0];
    }

    boolean available() { return sites.length>0; }

    Texture image() {
        if (image==null) {
            image=PackTexture.open("alpine/atlas.webp");
            image.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
        return image;
    }

    static float u(float x) { return (x-LEFT)/WIDTH; }
    static float v(float z) { return (TOP-z)/HEIGHT; }

    static void pin(MapWaypoint pin,float u,float v) {
        pin.x=LEFT+u*WIDTH;
        pin.z=TOP-v*HEIGHT;
        pin.active=true;
    }

    void dispose() {
        if (image!=null) image.dispose();
    }
}
