package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

/** Shared main-view pavement maps. Units 4 and 5 belong to the layered ground
 * between opaque roads and the later markings pass. No extra fragment samplers. */
final class RoadFinish implements Disposable {
    private static final int STONE=4, WEATHER=5;
    private static final int MAX_ANISOTROPY_EXT=0x84FE;
    private final int[] sampler=new int[1];
    private Texture aggregate, weathering;
    private boolean enabled, detail, wear, wet, main, filtering;
    private int reflections;
    private float anisotropy;

    enum Profile {
        // Grain contrast, repairs, wheel bands, atlas category.
        ASPHALT(1,.72f,1,0), COUNTRY(.94f,1,.92f,0), CROSSING(.92f,.62f,0,0),
        LOT(1,.85f,0,1), AGED(.84f,.56f,0,1), CITY(1,.75f,0,2),
        CEMENT(.53f,.22f,0,0), DECAL(.38f,0,0,0), LOOSE(0,0,0,-1);

        final float grain, repairs, lanes, kind;

        Profile(float grain,float repairs,float lanes,float kind) {
            this.grain=grain;
            this.repairs=repairs;
            this.lanes=lanes;
            this.kind=kind;
        }

        static Profile of(String image) {
            switch (image) {
                case "plain.webp":
                case "dotted.webp": return ASPHALT;
                case "secondary.webp": return COUNTRY;
                case "crossing.webp": return CROSSING;
                case "parking.webp": return LOT;
                case "damaged.webp": return AGED;
                case "city.webp": return CITY;
                case "bridge.webp":
                case "concrete.webp":
                case "ramp.webp": return CEMENT;
                case "highway.webp":
                case "patches.webp":
                case "pavers.webp":
                case "paint.webp":
                case "runway.webp":
                case "transition.webp": return DECAL;
                default: return LOOSE;
            }
        }
    }

    private static Texture tile(Texture image) {
        image.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        image.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        image.setAnisotropicFilter(2);
        return image;
    }

    void settings(boolean enabled,boolean detail,boolean wear,boolean wet,int reflections) {
        this.enabled=enabled;
        this.wear=wear;
        this.wet=wet;
        this.reflections=reflections;
        if (!enabled) {
            if (weathering!=null) dispose();
            return;
        }
        if (weathering==null) {
            weathering=tile(new Texture(new CityTexture(Gdx.files.internal("roads/weathering.etc"))));
        }
        if (detail && aggregate==null) aggregate=tile(PackTexture.open("roads/aggregate.webp"));
        if (!detail && aggregate!=null) {
            aggregate.dispose();
            aggregate=null;
        }
        if (this.detail!=detail || anisotropy==0) {
            this.detail=detail;
            anisotropy=Math.min(detail ? 4f : 2f,Texture.getMaxAnisotropicFilterLevel());
            prepareSampler();
        }
    }

    // ES3 sampler objects leave the shared texture state intact in every
    // other pass, including reflection captures, the mirror and Legacy.
    private void prepareSampler() {
        if (anisotropy<=1) return;
        GL30 gl=Gdx.gl30;
        if (sampler[0]==0 || !gl.glIsSampler(sampler[0])) {
            gl.glGenSamplers(1,sampler,0);
            gl.glSamplerParameteri(sampler[0],GL20.GL_TEXTURE_MIN_FILTER,GL20.GL_LINEAR_MIPMAP_LINEAR);
            gl.glSamplerParameteri(sampler[0],GL20.GL_TEXTURE_MAG_FILTER,GL20.GL_LINEAR);
        }
        gl.glSamplerParameterf(sampler[0],MAX_ANISOTROPY_EXT,anisotropy);
    }

    void restore() {
        // libGDX restores both managed maps on context recreation. The sampler
        // is a separate object, checked only when the shadow targets rebuild.
        if (sampler[0]!=0) prepareSampler();
    }

    boolean planar() {
        return !enabled || (wet && reflections==RoadSettings.FULL);
    }

    void begin(ShaderProgram shader,boolean rear) {
        main=enabled && !rear;
        if (main) {
            if (detail) aggregate.bind(STONE);
            weathering.bind(WEATHER);
            shader.setUniformf("u_asphalt",detail ? 2f : 1f,wear ? 1f : 0f,wet ? 1f : 0f,reflections);
        } else shader.setUniformf("u_asphalt",0f,0f,1f,RoadSettings.FULL);
    }

    void filter(boolean road) {
        boolean active=main && road && sampler[0]!=0;
        if (active==filtering) return;
        filtering=active;
        int id=active ? sampler[0] : 0;
        Gdx.gl30.glBindSampler(0,id);
        Gdx.gl30.glBindSampler(RoadDetail.UNIT,id);
    }

    @Override public void dispose() {
        filter(false);
        if (weathering!=null) weathering.dispose();
        if (aggregate!=null) aggregate.dispose();
        aggregate=weathering=null;
        if (sampler[0]!=0) Gdx.gl30.glDeleteSamplers(1,sampler,0);
        sampler[0]=0;
        anisotropy=0;
        main=false;
    }
}
