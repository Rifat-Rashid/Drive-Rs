package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.rendering.PackTexture;
import com.genius.drivers.world.RegionPacks;

/** Regional artwork uses the same metre-based transform for drawing, panning and picking. */
final class RegionalAtlas {
    enum Sheet {
        WORLD("", "", MapWaypoint.CENTER_X-MapWaypoint.WIDTH/2, MapWaypoint.CENTER_Z+MapWaypoint.HEIGHT/2,
                MapWaypoint.WIDTH,MapWaypoint.HEIGHT),
        ALPS("alpine/","ALPINE FRONTIER",4200,2150,8480,5300),
        RIVIERA("riviera/","RIVIERA",-8400,-1700,20800,10500);

        final String pack,title;
        final float left,top,width,height;

        Sheet(String pack,String title,float left,float top,float width,float height) {
            this.pack=pack;
            this.title=title;
            this.left=left;
            this.top=top;
            this.width=width;
            this.height=height;
        }

        static Sheet at(float x,float z,boolean alps,boolean riviera) {
            if (riviera && z< -3000) return RIVIERA;
            return alps && x>=5000 ? ALPS : WORLD;
        }

        float u(float x) { return (x-left)/width; }
        float v(float z) { return (top-z)/height; }

        void pin(MapWaypoint pin,float u,float v) {
            pin.x=left+u*width;
            pin.z=top-v*height;
            pin.active=true;
        }
    }

    static final class Site {
        final String title, detail;
        final float[] pose;
        Site(JsonValue row) {
            title=row.getString("title");
            detail=row.getString("subtitle");
            pose=row.require("spawn").asFloatArray();
            if (pose.length!=4 || !Float.isFinite(pose[0]+pose[1]+pose[2]+pose[3]))
                throw new IllegalArgumentException("Regional destination");
        }
    }

    final Sheet sheet;
    final Site[] sites;
    private Texture image;
    int selected;

    RegionalAtlas(Sheet sheet) {
        this.sheet=sheet;
        String pack=sheet.pack;
        if ((sheet==Sheet.RIVIERA ? RegionPacks.riviera() : Gdx.files.internal(pack+"index.json").exists())
                && Gdx.files.internal(pack+"sites.json").exists()
                && Gdx.files.internal(pack+"atlas.webp").exists()) {
            JsonValue items=new JsonReader().parse(Gdx.files.internal(pack+"sites.json"));
            if (items.size>7) throw new IllegalArgumentException("Too many regional destinations");
            sites=new Site[items.size];
            for (int i=0;i<items.size;i++) sites[i]=new Site(items.get(i));
        } else sites=new Site[0];
    }

    boolean available() { return sites.length>0; }

    Texture image() {
        if (image==null) {
            image=PackTexture.open(sheet.pack+"atlas.webp");
            image.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
        return image;
    }

    void dispose() {
        if (image!=null) image.dispose();
    }
}
