package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.Random;

/** Store the selection-room point lights in a small grid texture. */
final class ShowroomLights implements Disposable {
    private final JsonValue data=new JsonReader().parse(Gdx.files.internal("local/music/grid.json"));
    private final int width=data.getInt("gridX"), height=data.getInt("gridZ");
    private final float duration=data.getFloat("colourDuration"), period=data.getFloat("colourSwitchTime");
    private final float low=data.getFloat("intensityMin"), high=data.getFloat("intensityMax");
    private final float white=data.getFloat("colourWhiteBlend");
    private final Pixmap pixels=new Pixmap(width,height,Pixmap.Format.RGBA8888);
    private final Texture texture;
    private final ShowroomProbe probe;
    private final Random random=new Random();
    private final boolean stagger=random.nextBoolean(), pulse=random.nextBoolean();
    private final float[][] palette=new float[data.require("palette").size][];
    private float elapsed;
    private final float[] src=new float[width*height*4], dst=new float[src.length];
    private boolean transition;

    ShowroomLights() {
        pixels.setBlending(Pixmap.Blending.None);
        for (int i=0;i<palette.length;i++) palette[i]=data.get("palette").get(i).asFloatArray();
        for (int i=0;i<width*height;i++) {
            float[] color=palette[random.nextInt(palette.length)];
            System.arraycopy(color,0,dst,i*4,3);
            dst[i*4+3]=1.95f;
        }
        fill(false);
        texture=new Texture(new PixmapTextureData(pixels,pixels.getFormat(),false,false,true));
        probe=new ShowroomProbe(width,height,data.getFloat("gridSpacing"),data.getFloat("gridY"),pixels);
    }

    private static float ease(float t) {
        t=Math.min(1,Math.max(0,t));
        return t*(2-t);
    }

    private void fill(boolean animate) {
        for (int i=0;i<width*height;i++) {
            int k=i*4;
            float t=elapsed-(stagger?.005f*i:0);
            float rgb=animate?ease(t/duration):1;
            float power=animate?ease(t/(.5f*duration)):1;
            pixels.setColor(src[k]+rgb*(dst[k]-src[k]),src[k+1]+rgb*(dst[k+1]-src[k+1]),
                    src[k+2]+rgb*(dst[k+2]-src[k+2]),(src[k+3]+power*(dst[k+3]-src[k+3]))/high);
            pixels.drawPixel(i/height,i%height);
        }
    }

    void bind(ShaderProgram shader) {
        elapsed+=Gdx.graphics.getDeltaTime();
        // Both the probe update and palette switch use three seconds in this room.
        probe.bind(9,pixels,elapsed>=period);
        shader.setUniformi("u_probe",9);
        if (elapsed>=period) {
            elapsed=0;
            System.arraycopy(dst,0,src,0,src.length);
            float[] rgb=palette[random.nextInt(palette.length)];
            for (int i=0;i<dst.length;i+=4) {
                for (int j=0;j<3;j++) dst[i+j]=rgb[j]+(1-rgb[j])*white;
                dst[i+3]=pulse?low+(high-low)*random.nextFloat():2;
            }
            transition=true;
        }
        texture.bind(8);
        if (transition) {
            fill(true);
            Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,width,height,
                    GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,pixels.getPixels());
            transition=elapsed<duration+(stagger?.005f*width*height:0);
        }
        shader.setUniformi("u_grid",8);
        shader.setUniformf("u_gridSpec",data.getFloat("gridSpacing"),data.getFloat("gridY")+.2f,
                data.getFloat("range"),high);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    @Override public void dispose() {
        probe.dispose();
        texture.dispose();
        pixels.dispose();
    }
}
