package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import java.io.DataInputStream;
import java.io.IOException;

/** Each lake has its own datum and shoreline. A single disturbance grid follows the player.
 * The sampled height drives wheel immersion, drag and spray in either graphics mode. */
final class AlpineLakes implements Disposable {
    static final class Basin {
        final float[] x,z;
        final float level;
        float x0=Float.MAX_VALUE,z0=Float.MAX_VALUE,x1=-Float.MAX_VALUE,z1=-Float.MAX_VALUE;
        private final int[][] bands;
        Basin(float h,float[] x,float[] z) {
            if (!Float.isFinite(h) || x.length!=z.length || x.length<3)
                throw new IllegalArgumentException("Lake ring");
            level=h;
            this.x=x;
            this.z=z;
            for (int i=0;i<x.length;i++) {
                if (!Float.isFinite(x[i]+z[i])) throw new IllegalArgumentException("Lake outline");
                x0=Math.min(x0,x[i]); x1=Math.max(x1,x[i]);
                z0=Math.min(z0,z[i]); z1=Math.max(z1,z[i]);
            }
            // Winding tests only need the segments crossing this strip.
            bands=new int[1+(int)((z1-z0)/16)][];
            for (int b=0;b<bands.length;b++) {
                float lo=z0+16*b;
                int[] temp=new int[x.length];
                int n=0;
                for (int i=0,j=x.length-1;i<x.length;j=i++) {
                    if (Math.max(z[i],z[j])>=lo && Math.min(z[i],z[j])<=lo+16) temp[n++]=i;
                }
                bands[b]=java.util.Arrays.copyOf(temp,n);
            }
        }

        boolean contains(float px,float pz) {
            if (px<x0 || px>x1 || pz<z0 || pz>=z1) return false;
            boolean wet=false;
            for (int i:bands[(int)((pz-z0)/16)]) {
                int j=i==0 ? z.length-1 : i-1;
                if ((z[i]>pz)!=(z[j]>pz) && px<x[i]+(pz-z[i])*(x[j]-x[i])/(z[j]-z[i]))
                    wet=!wet;
            }
            return wet;
        }

        boolean near(float px,float pz,float margin) {
            if (px<x0-margin || px>x1+margin || pz<z0-margin || pz>z1+margin) return false;
            if (contains(px,pz)) return true;
            int end=Math.min(bands.length-1,(int)((pz+margin-z0)/16));
            for (int b=Math.max(0,(int)((pz-margin-z0)/16));b<=end;b++) {
                for (int i:bands[b]) {
                    int j=i==0 ? z.length-1 : i-1;
                    float dx=x[j]-x[i],dz=z[j]-z[i],u=px-x[i],v=pz-z[i];
                    float t=Math.max(0,Math.min(1,(u*dx+v*dz)/Math.max(.000001f,dx*dx+dz*dz)));
                    u-=dx*t; v-=dz*t;
                    if (u*u+v*v<=margin*margin) return true;
                }
            }
            return false;
        }
    }

    static Basin[] read(DataInputStream in) throws IOException {
        if (in.readInt()!=0x414c4b31) throw new IOException("Lake version");
        Basin[] list=new Basin[in.readUnsignedShort()];
        for (int i=0;i<list.length;i++) {
            float h=in.readFloat();
            int count=in.readUnsignedShort();
            float[] x=new float[count], z=new float[count];
            for (int j=0;j<count;j++) { x[j]=in.readFloat(); z[j]=in.readFloat(); }
            list[i]=new Basin(h,x,z);
        }
        if (in.read()!=-1) throw new IOException("Lake ring data");
        return list;
    }

    private Basin[] basins;
    private Basin selected;
    private Shoreline shore;
    private SurfField field;
    private WaterSpray spray;
    private Texture flow,noise;
    private Pixmap pixels;
    private boolean dirty;
    private Headlamps off;
    private WeatherCycle clear;

    void reset() {
        if (field!=null) field.reset();
        if (spray!=null) spray.reset();
        selected=null;
    }

    Shoreline step(VehicleState s,VehicleConfig car,float dt) {
        if (s.x<5000 || s.x>12000 || s.z< -3000 || s.z>2000) {
            if (selected!=null) reset();
            return null;
        }
        if (basins==null) {
            FileHandle file=Gdx.files.internal(AlpinePack.BASE+"lakes.bin");
            if (!file.exists()) basins=new Basin[0];
            else try (DataInputStream in=new DataInputStream(file.read(8192))) {
                basins=read(in);
            } catch (IOException e) { throw new IllegalStateException("Alpine lakes",e); }
        }
        Basin match=null;
        for (Basin lake:basins) {
            if (s.y>lake.level+5 || !lake.near(s.x,s.z,5)) continue;
            if (lake.contains(s.x,s.z)) { match=lake; break; }
            if (match==null) match=lake;
        }
        if (match!=selected) {
            reset();
            if (match!=null) {
                selected=match;
                shore=new Shoreline(match);
                if (field==null) { field=new SurfField(); spray=new WaterSpray(field); }
            }
        }
        if (selected==null) return null;
        shore.advance(null,dt);
        field.step(shore,s,car,dt);
        spray.step(shore,s,car,dt);
        dirty=field.active;
        return shore;
    }

    float impact() { return selected==null ? 0 : spray.impact; }

    void raiseCamera(Camera camera,VehicleState s) {
        if (selected==null) return;
        Vector3 p=camera.position;
        float y=shore.chaseHeight(s,p.x,p.y,-p.z);
        if (y>p.y) {
            p.y=y;
            camera.update();
        }
    }

    // Record the transform before any pass specialization. Unit 1 is also used
    // for road grain in this pass, so bind the field only while drawing water.
    void bind(ShaderProgram shader) {
        if (selected==null || !field.active) {
            shader.setUniformf("u_lakeZone",0f,0f,0f,0f);
            return;
        }
        shader.setUniformf("u_lakeZone",field.x,field.z,1f/(SurfField.SIZE*SurfField.CELL),shore.level);
    }

    boolean bindFlow() {
        if (selected==null || !field.active) return false;
        int n=SurfField.SIZE;
        if (pixels==null) pixels=new Pixmap(n,n,Pixmap.Format.RGBA8888);
        if (dirty) field.pack(pixels.getPixels());
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE1);
        if (flow==null) {
            flow=new Texture(new PixmapTextureData(pixels,null,false,false,true));
            flow.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
            dirty=false;
        }
        flow.bind(1);
        if (dirty) {
            Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,n,n,GL20.GL_RGBA,
                    GL20.GL_UNSIGNED_BYTE,pixels.getPixels());
            dirty=false;
        }
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        return true;
    }

    boolean hasSpray() { return selected!=null && spray.live>0; }

    void draw(Camera camera,WeatherCycle weather,DriveLighting lights) {
        if (!hasSpray()) return;
        if (noise==null) {
            noise=new Texture(Gdx.files.internal("local/coast/normal.png"),true);
            noise.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
            noise.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        }
        if (lights==null && off==null) { off=new Headlamps(); clear=new WeatherCycle(); }
        spray.draw(camera,noise,lights==null?clear:weather,lights==null?off:lights.headlights);
    }

    @Override public void dispose() {
        if (noise!=null) noise.dispose();
        if (flow!=null) flow.dispose();
        if (pixels!=null) pixels.dispose();
        if (spray!=null) spray.dispose();
    }
}
