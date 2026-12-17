package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.AlpineWinter;
import com.genius.drivers.physics.VehicleState;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Shared procedural ground texture and wheel field, used only in the Enhanced main view. */
final class TerrainDetail implements Disposable {
    private TerrainTrails trails;
    private Pixmap grain,history;
    private Texture scatter,tracks,roads,soil;

    static boolean cliff(String name) { return "fc6a6ac7a7583fdc400c.png".equals(name); }

    void step(VehicleState state,VehicleConfig car,float dt,float wet,Shoreline shore,AlpineWinter winter) {
        if (trails==null) {
            if (wet<TerrainTrails.MIN_WET && shore==null && winter.snow(state.x,state.y,state.z)==0) return;
            history=new Pixmap(TerrainTrails.SIZE,TerrainTrails.SIZE,Pixmap.Format.RGBA8888);
            trails=new TerrainTrails(history.getPixels().order(ByteOrder.BIG_ENDIAN).asIntBuffer());
        }
        trails.advance(dt,state.x,state.z);
        float load=car.mass*9.81f/car.count;
        for (int i=0;i<car.count;i++) {
            float pack=winter.coverage(state.hitLayer[i],state.hitX[i],state.hitY[i],state.hitZ[i]);
            trails.contact(state,i,car.radius[i],load,Math.max(wet,pack),shore);
        }
    }

    void reset() { if (trails!=null) trails.reset(); }

    private static Texture texture(Pixmap pixels,boolean mip) {
        Texture t=new Texture(new PixmapTextureData(pixels,null,mip,false,true));
        t.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        t.setFilter(mip ? Texture.TextureFilter.MipMapLinearLinear : Texture.TextureFilter.Linear,
                Texture.TextureFilter.Linear);
        return t;
    }

    void bind(ShaderProgram shader,int pass,LandscapeSettings landscape) {
        // Each material borrows the channels that the other does not use.
        // The renderer restores the road inputs before drawing cutout decals.
        if (scatter==null) {
            grain=new Pixmap(GroundGrain.SIZE,GroundGrain.SIZE,Pixmap.Format.RGBA8888);
            grain.getPixels().put(GroundGrain.generate()).rewind();
            scatter=texture(grain,true);
            roads=RoadDistance.acquire();
        }
        boolean live=trails!=null && trails.visible();
        if (pass==0) {
            if (live) {
                if (tracks==null) tracks=texture(history,false);
                tracks.bind(3);
                upload();
                shader.setUniformf("u_trail",trails.centerX,trails.centerZ,trails.clock(),2);
            } else shader.setUniformf("u_trail",0,0,0,1);
        }
        if (pass==1) {
            shader.setUniformi("u_probe",9);
            roads.bind(9);
            // Original scatter still serves both road passes. Only the
            // enhanced terrain borrows unit 13 for its packed ground field.
            if (landscape.enabled && landscape.terrain) {
                if (soil==null) {
                    soil=PackTexture.open("terrain/soil.webp");
                    soil.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
                    soil.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
                    soil.setAnisotropicFilter(2);
                }
                soil.bind(13);
            } else {
                if (soil!=null) {
                    soil.dispose();
                    soil=null;
                }
                scatter.bind(13);
            }
            if (live) tracks.bind(14);
        } else {
            scatter.bind(1);
            roads.bind(2);
            if (pass==2 && live) tracks.bind(3);
        }
        Gdx.gl.glActiveTexture(GL30.GL_TEXTURE0);
    }

    void restoreScatter() {
        scatter.bind(1);
        Gdx.gl.glActiveTexture(GL30.GL_TEXTURE0);
    }

    // The horizon grid follows the completed world passes. It has its own
    // diffuse, cliff and height maps, and no more pavement draws in this view.
    void highlands() {
        soil.bind(13);
        Gdx.gl.glActiveTexture(GL30.GL_TEXTURE0);
    }

    private void upload() {
        ByteBuffer pixels=history.getPixels();
        boolean touched=false;
        try {
            for (TerrainTrails.Page p:trails.pages) {
                if (p.x1<=p.x0) continue;
                if (!touched) {
                    Gdx.gl30.glPixelStorei(GL30.GL_UNPACK_ROW_LENGTH,TerrainTrails.SIZE);
                    touched=true;
                }
                pixels.position((p.z0*TerrainTrails.SIZE+p.x0)*4);
                Gdx.gl30.glTexSubImage2D(GL30.GL_TEXTURE_2D,0,p.x0,p.z0,p.x1-p.x0,p.z1-p.z0,
                        GL30.GL_RGBA,GL30.GL_UNSIGNED_BYTE,pixels);
                p.clean();
            }
        } finally {
            pixels.rewind();
            if (touched) Gdx.gl30.glPixelStorei(GL30.GL_UNPACK_ROW_LENGTH,0);
        }
    }

    @Override public void dispose() {
        if (scatter!=null) scatter.dispose();
        if (soil!=null) soil.dispose();
        if (roads!=null) RoadDistance.release(roads);
        if (tracks!=null) tracks.dispose();
        if (grain!=null) grain.dispose();
        if (history!=null) history.dispose();
        scatter=roads=tracks=soil=null;
        grain=history=null;
        trails=null;
    }
}
