package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

/** Near-ground diffuse transport for the open world, including the fixed rear camera.
 * The top two thirds hold linear bounce and sky visibility. Two coarser fields below
 * carry the terrain height, horizon direction, deck height, coverage and sun exposure. */
final class IrradianceField implements Disposable {
    private static final String FILE="local/highlands/irradiance.png";
    // The fragment stage already uses all sixteen units on a minimum ES 3 device.
    // This is vertex-only, inside the minimum 32 combined units.
    private static final int UNIT=16;
    private Texture field;
    private boolean missing;
    private float exposure;
    private boolean sheltered;

    void reset() {
        sheltered=false;
        exposure=0;
    }

    // Sample the actual roof above the car, independently of the orbit camera.
    // A narrow sign crossing the roof should not flash the headlights.
    void advance(boolean covered,float seconds) {
        sheltered=covered;
        exposure=covered ? Math.min(1,exposure+seconds*4) : Math.max(0,exposure-seconds*2);
    }

    boolean sheltered() { return sheltered; }

    float enclosure() {
        float t=Math.max(0,(exposure-.2f)*1.25f);
        return t*t*(3-2*t);
    }

    void bind(ShaderProgram shader,boolean outdoors) {
        if (outdoors && field==null && !missing) {
            FileHandle source=Gdx.files.internal(FILE);
            if (source.exists()) {
                field=new Texture(source);
                field.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
                field.setWrap(Texture.TextureWrap.ClampToEdge,Texture.TextureWrap.ClampToEdge);
            } else missing=true;
        }
        shader.setUniformi("u_irradiance",UNIT);
        boolean active=outdoors && field!=null;
        shader.setUniformi("u_hasIrradiance",active?1:0);
        if (active) field.bind(UNIT);
    }

    @Override public void dispose() {
        if (field!=null) field.dispose();
        field=null;
        reset();
    }
}
