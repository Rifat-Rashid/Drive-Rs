package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.Arrays;

/** Optional extension. All measurements and indices use the ordinary world grid. */
final class AlpinePack {
    static final String BASE="alpine/";
    static final String RIVIERA="riviera/";
    static final int LAKE=1<<20;
    static final int LIGHTS=1<<19;
    static final int TWO_SIDED=1<<17;
    // Bits 13..16 have no other meaning on static world meshes. They also
    // identify these materials in Legacy, where the PBR road pass is absent.
    static final int ROAD=1<<13, SHOULDER=1<<14, CONIFER=1<<15, STONE=1<<16;
    static final int WINTER_MATERIALS=ROAD|SHOULDER|CONIFER|STONE;

    static int winterMaterial(String name) {
        switch (name) {
            case "1c95b697099be618b47c.png": return ROAD;
            case "480e39a6e86cd0ba6282.png": return SHOULDER;
            case "510d4709b1165ba67eca.png":
            case "c5764a2d8420d1e1f57c.png": return CONIFER;
            case "alpine_masonry.png":
            case "alpine_slate.png":
            case "alpine_rock.png": return STONE;
            default: return 0;
        }
    }

    private AlpinePack() {}

    static JsonValue index() {
        return index(BASE);
    }

    static JsonValue index(String base) {
        FileHandle file=Gdx.files.internal(base+"index.json");
        if (!file.exists()) return null;
        JsonValue index=new JsonReader().parse(file);
        if (index.getInt("version")!=1) throw new IllegalArgumentException("Map version for "+base);
        return index;
    }

    static final class Cell {
        final int x,z;
        final boolean road,solids,overlay;
        final String stem;

        Cell(JsonValue row) {
            this(row,BASE);
        }

        Cell(JsonValue row,String base) {
            x=row.getInt(0);
            z=row.getInt(1);
            road=row.getInt(2)!=0;
            solids=row.getInt(3)!=0;
            overlay=row.getInt(4)!=0;
            if (x!=(short)x || z!=(short)z || row.size!=5)
                throw new IllegalArgumentException("Invalid cell in "+base);
            stem=base+x+"_"+z;
        }
    }

    // Append after the old world's face filters have been applied. The same
    // arrays reach the free drive, racing and background traffic cook paths.
    static float[] join(float[] existing,float[] extra) {
        if (existing==null) return extra;
        if (extra==null) return existing;
        float[] merged=Arrays.copyOf(existing,existing.length+extra.length);
        System.arraycopy(extra,0,merged,existing.length,extra.length);
        return merged;
    }
}
