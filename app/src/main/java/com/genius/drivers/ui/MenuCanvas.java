package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.NinePatch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.HashMap;

/** Top-left menu coordinates. Layout and hit testing use the same authored width. */
final class MenuCanvas implements Disposable {
    private static final String ART="local/menu/";
    private static final String FONTS="local/type/";
    private final SpriteBatch batch = new SpriteBatch();
    private final Matrix4 projection = new Matrix4();
    private final ShaderProgram sdf = new ShaderProgram(Gdx.files.internal("shaders/type.vert"),
                                                        Gdx.files.internal("shaders/type.frag"));
    private final ShaderProgram card = new ShaderProgram(Gdx.files.internal("shaders/type.vert"),
                                                        Gdx.files.internal("shaders/card.frag"));
    private final HashMap<String,Texture> art=new HashMap<>();
    private final HashMap<String,Face> faces=new HashMap<>();
    private final JsonValue metrics=new JsonReader().parse(Gdx.files.internal(FONTS+"metrics.json"));
    private final Pixmap mask = new Pixmap(76,76,Pixmap.Format.RGBA8888);
    private final Texture rounded;
    private final TextureRegion pixel;
    private final NinePatch panel;
    private float height;
    float opacity=1;

    private static final class Glyph {
        final TextureRegion image;
        final float bearing, ascent, advance;

        Glyph(Texture atlas,float[] row,int pad) {
            int x=(int)row[1], y=(int)row[2], w=(int)row[3], h=(int)row[4];
            image=y<0 || w==0 || row[0]==32 ? null :
                    new TextureRegion(atlas,x-pad,atlas.getHeight()-y-h-pad,w+2*pad,h+2*pad);
            bearing=row[5]-pad;
            ascent=row[6]+pad;
            advance=row[7];
        }
    }

    private static final class Face {
        final Texture atlas;
        final Glyph[] glyphs=new Glyph[256];
        final float size,cap;

        Face(String name,JsonValue data) {
            atlas=load((name.contains("/")?"":FONTS)+name+".png");
            size=data.getFloat("size");
            cap=data.getFloat("cap");
            for(JsonValue item:data.require("glyphs")) {
                float[] row=item.asFloatArray();
                glyphs[(int)row[0]]=new Glyph(atlas,row,Math.min(4,data.getInt("pad")));
            }
        }

        Glyph get(char ch) { return ch<glyphs.length && glyphs[ch]!=null ? glyphs[ch] : glyphs['?']; }
    }

    MenuCanvas() {
        if (!card.isCompiled()) throw new IllegalStateException(card.getLog());
        if (!sdf.isCompiled()) throw new IllegalStateException(sdf.getLog());
        mask.setColor(Color.WHITE);
        mask.fillCircle(38,38,37);
        rounded=new Texture(new PixmapTextureData(mask,Pixmap.Format.RGBA8888,false,false,true));
        rounded.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        panel=new NinePatch(rounded,37,37,37,37);
        pixel=new TextureRegion(rounded,37,37,1,1);
    }

    private long logoStart;

    /** The course waits for vehicle setup and the logo close callback. */
    boolean courseLogo() {
        long now=System.nanoTime();
        if (logoStart==0) logoStart=now;
        float width=Gdx.graphics.getWidth(),height=Gdx.graphics.getHeight();
        float scale=(float)Math.sqrt(width/1280*height/720);
        float x=width/(2*scale),y=height/(2*scale);
        begin(x*2,y*2);
        shade(0,0,2*x,2*y,1);
        race("logo",x-419,y-110,838,210,.88f);
        text("title","THE ULTIMATE DRIVING SIMULATOR",x,y+122,30,true,.9f);
        race("line",x-489,y-181,118,400,1,.1651f,.8201f,1);
        race("line",x+371,y-181,118,400,1,.7294f,.9412f,1);
        end();
        return now-logoStart>=850_000_000L;
    }

    private static Texture load(String path) {
        Texture t=new Texture(Gdx.files.internal(path));
        t.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        return t;
    }

    void begin(float w,float h) {
        height=h;
        opacity=1;
        batch.setProjectionMatrix(projection.setToOrtho2D(0,0,w,h));
        batch.begin();
    }

    void end() {
        batch.setShader(null);
        batch.end();
    }

    void image(String name,float x,float y,float w,float h,float tint,float alpha) {
        batch.setShader(null);
        batch.setColor(tint,tint,tint,opacity*alpha);
        batch.draw(art.computeIfAbsent(name,k->load(ART+k+".png")),x,height-y-h,w,h);
    }

    void asset(String path,float x,float y,float w,float h,float alpha) {
        asset(path,x,y,w,h,alpha,0,1,1,1);
    }

    void asset(String path,float x,float y,float w,float h,float alpha,
               float rotation,float r,float g,float b) {
        batch.setShader(null);
        batch.setColor(r,g,b,alpha*opacity);
        Texture image=art.computeIfAbsent(path,MenuCanvas::load);
        batch.draw(image,x,height-y-h,w*.5f,h*.5f,w,h,1,1,rotation,
                0,0,image.getWidth(),image.getHeight(),false,false);
    }

    void race(String name,float x,float y,float w,float h,float alpha) {
        race(name,x,y,w,h,alpha,1,1,1);
    }

    void race(String name,float x,float y,float w,float h,float alpha,float r,float g,float b) {
        batch.setShader(null);
        batch.setColor(r,g,b,alpha);
        batch.draw(art.computeIfAbsent("tracks/"+name,k->load("local/circuits/"+name+".png")),x,height-y-h,w,h);
    }

    void upgrade(String name,float x,float y,float size,int rgba) {
        batch.setShader(null);
        batch.setColor(((rgba>>>24)&255)/255f,((rgba>>>16)&255)/255f,((rgba>>>8)&255)/255f,(rgba&255)/255f);
        batch.draw(art.computeIfAbsent("parts/"+name,k->load("local/upgrades/"+name+".png")),
                x,height-y-size,size,size);
    }

    void accessory(String path,float x,float y,int rgba) {
        batch.setShader(null);
        batch.setColor(((rgba>>>24)&255)/255f,((rgba>>>16)&255)/255f,((rgba>>>8)&255)/255f,(rgba&255)/255f);
        batch.draw(art.computeIfAbsent(path,MenuCanvas::load),x,height-y-160,160,160);
    }

    private NinePatch frame;

    void frame(float x,float y,float w,float h) {
        if (frame==null) {
            Texture edge=art.computeIfAbsent("parts/partFrame",k->load("local/upgrades/partFrame.png"));
            frame=new NinePatch(edge,36,36,36,36);
        }
        batch.setShader(null);
        batch.setColor(1,1,1,1);
        frame.draw(batch,x,height-y-h,w,h);
    }

    void symbol(String name,float x,float y,float w,float h,float alpha) {
        batch.setShader(null);
        batch.setColor(1,1,1,alpha);
        batch.draw(art.computeIfAbsent("room/"+name,k->load("local/showroom_ui/"+name+".png")),
                x,height-y-h,w,h);
    }

    void disc(float x,float y,float diameter,float[] color) {
        batch.setShader(null);
        batch.setColor(color[0],color[1],color[2],1);
        batch.draw(rounded,x,height-y-diameter,diameter,diameter);
    }

    void strip(float x,float y,float w,float h,float r,float g,float b,float a,boolean center) {
        final int count=40;
        for (int i=0;i<count;i++) {
            float f=(i+.5f)/count;
            float edge=center ? Math.abs(f*2-1) : f;
            fill(x+w*i/count,y,w/count,h,r,g,b,a*Math.min(1,2*(1-edge)));
        }
    }

    void photo(String name,float x,float y,float w,float h,float tint,float top,float shade,float bottom) {
        batch.setShader(card);
        batch.flush();
        card.setUniformf("u_strips",top/h,shade,1-bottom/h,.25f);
        batch.setColor(tint,tint,tint,1);
        batch.draw(art.computeIfAbsent(name,k->load(ART+k+".png")),x,height-y-h,w,h);
    }

    void fill(float x,float y,float w,float h,float r,float g,float b,float a) {
        batch.setShader(null);
        batch.setColor(r,g,b,a*opacity);
        batch.draw(pixel,x,height-y-h,w,h);
    }

    void shade(float x,float y,float w,float h,float a) { fill(x,y,w,h,0,0,0,a); }

    void panel(float x,float y,float w,float h,float a) {
        panel(x,y,w,h,0,0,0,a);
    }

    void panel(float x,float y,float w,float h,float r,float g,float b,float a) {
        batch.setShader(null);
        batch.setColor(r,g,b,a*opacity);
        panel.draw(batch,x,height-y-h,w,h);
    }

    void face(String name,String path) {
        faces.computeIfAbsent(name,k->new Face(path,new JsonReader().parse(Gdx.files.internal(path+".json"))));
    }

    float width(String name,String value,float size) {
        Face f=faces.computeIfAbsent(name,k->new Face(k,metrics.require(k)));
        float advance=0;
        for (int i=0;i<value.length();i++) advance+=f.get(value.charAt(i)).advance;
        return advance*size/f.size;
    }

    void right(String name,String value,float right,float y,float size,float alpha) {
        right(name,value,right,y,size,alpha,1,1,1);
    }

    void right(String name,String value,float right,float y,float size,float alpha,float r,float g,float b) {
        text(name,value,right-width(name,value,size),y,size,false,alpha,r,g,b);
    }

    void text(String face,String value,float x,float centerY,float size,boolean centered,float alpha) {
        text(face,value,x,centerY,size,centered,alpha,1,1,1);
    }

    void text(String name,String value,float x,float centerY,float size,boolean centered,
              float alpha,float r,float g,float b) {
        text(name,value,x,centerY,size,centered,alpha,r,g,b,1);
    }

    void text(String name,String value,float x,float centerY,float size,boolean centered,
              float alpha,float r,float g,float b,float stretch) {
        text(name,value,x,centerY,size,centered,alpha,r,g,b,stretch,0);
    }

    void text(String name,String value,float x,float centerY,float size,boolean centered,
              float alpha,float r,float g,float b,float stretch,float letterSpacing) {
        Face face=faces.computeIfAbsent(name,k->new Face(k,metrics.require(k)));
        float scale=size/face.size, sx=scale*stretch;
        if (centered) x-=(width(name,value,size)*stretch+letterSpacing*Math.max(0,value.length()-1))*.5f;
        batch.setShader(sdf);
        batch.flush();
        boolean bold="heading".equals(name) || "italic".equals(name) || "wide".equals(name);
        sdf.setUniformf("u_weight",bold?.09375f:.025f);
        batch.setColor(r,g,b,alpha*opacity);
        float baseline=height-centerY-face.cap*scale*.5f;
        for(int i=0;i<value.length();i++) {
            Glyph c=face.get(value.charAt(i));
            if (c.image!=null) {
                float h=c.image.getRegionHeight()*scale;
                batch.draw(c.image,x+c.bearing*sx,baseline+c.ascent*scale-h,c.image.getRegionWidth()*sx,h);
            }
            x+=c.advance*sx+letterSpacing;
        }
    }

    @Override public void dispose() {
        batch.dispose();
        card.dispose();
        sdf.dispose();
        rounded.dispose();
        mask.dispose();
        for(Texture t:art.values()) t.dispose();
        for(Face f:faces.values()) f.atlas.dispose();
    }
}
