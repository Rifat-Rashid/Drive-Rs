package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

/** One sparse draw on the inside of the windshield, before the cabin covers its edges. */
final class Windshield implements Disposable {
    private static final int QUADS=GlassRain.LIMIT+24;
    private static final int ARM=-1, BLADE=-2, CLIP=-3, FILM=-4;
    final GlassRain rain=new GlassRain();
    final float[] vertices=new float[QUADS*4*8];
    private int cursor;
    private Mesh mesh;
    private ShaderProgram shader;

    private void prepare() {
        shader=new ShaderProgram(Gdx.files.internal("shaders/windshield.vert"),
                Gdx.files.internal("shaders/windshield.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        mesh=new Mesh(false,QUADS*4,QUADS*6,
                new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"),
                VertexAttribute.TexCoords(0),VertexAttribute.ColorUnpacked());
        short[] indices=new short[QUADS*6];
        for (int i=0;i<QUADS;i++) {
            int k=6*i, v=4*i;
            indices[k]=indices[k+3]=(short)v;
            indices[k+1]=(short)(v+1);
            indices[k+2]=indices[k+4]=(short)(v+2);
            indices[k+5]=(short)(v+3);
        }
        mesh.setIndices(indices);
    }

    private void vertex(float x,float y,float u,float v,float dx,float dy,float kind,float amount) {
        vertices[cursor++]=x;
        vertices[cursor++]=y;
        vertices[cursor++]=u;
        vertices[cursor++]=v;
        vertices[cursor++]=dx;
        vertices[cursor++]=dy;
        vertices[cursor++]=kind;
        vertices[cursor++]=amount;
    }

    private void strip(float x,float y,float dx,float dy,float width,float low,float high,
                       float bottom,float top,float kind,float amount) {
        float ax=x+low*dx, ay=y+low*dy, bx=x+high*dx, by=y+high*dy;
        float rx=width*dy, ry=-width*dx;
        vertex(ax-rx,ay-ry,-1,bottom,dx,dy,kind,amount);
        vertex(ax+rx,ay+ry, 1,bottom,dx,dy,kind,amount);
        vertex(bx+rx,by+ry, 1,top,dx,dy,kind,amount);
        vertex(bx-rx,by-ry,-1,top,dx,dy,kind,amount);
    }

    private void film(GlassRain.Blade b) {
        float arc=Math.max(-.25f,Math.min(.25f,rain.wake-rain.angle));
        float opacity=Math.min(1,Math.abs(arc)*6);
        if (opacity<.01f) return;
        float a=rain.angle, dx=(float)Math.cos(a), dy=(float)Math.sin(a);
        for (int i=0;i<5;i++) {
            float t=i*.2f;
            vertex(b.x+b.inner*dx,b.y+b.inner*dy,0,t,0,0,FILM,opacity);
            vertex(b.x+b.outer*dx,b.y+b.outer*dy,1,t,0,0,FILM,opacity);
            a=rain.angle+arc*(t+.2f);
            dx=(float)Math.cos(a);
            dy=(float)Math.sin(a);
            vertex(b.x+b.outer*dx,b.y+b.outer*dy,1,t+.2f,0,0,FILM,opacity);
            vertex(b.x+b.inner*dx,b.y+b.inner*dy,0,t+.2f,0,0,FILM,opacity);
        }
    }

    private void blade(GlassRain.Blade b) {
        float dx=(float)Math.cos(rain.angle), dy=(float)Math.sin(rain.angle);
        float mid=(b.inner+b.outer)*.5f;
        strip(b.x,b.y,dx,dy,6.2f,b.inner,b.outer,0,1,BLADE,0);
        // Offset the stamped arm from the rubber rail and return to the center clip.
        float x=b.x+dy*11, y=b.y-dx*11;
        strip(x,y,dx,dy,4.3f,0,mid-22,0,1,ARM,0);
        float ux=(24*dx-11*dy)/26.4f, uy=(24*dy+11*dx)/26.4f;
        strip(x+dx*(mid-24),y+dy*(mid-24),ux,uy,4.3f,-2,26.4f,0,1,ARM,0);
        strip(b.x,b.y,dx,dy,8.5f,mid-15,mid+15,0,1,CLIP,0);
    }

    int build() {
        cursor=0;
        if (rain.wiping) {
            film(rain.driver);
            film(rain.passenger);
        }
        for (int i=0;i<rain.count;i++) {
            GlassRain.Bead b=rain.beads[i];
            float radius=b.radius*Math.min(1,Math.min(b.age*17,(b.life-b.age)*4));
            if (radius<.4f) continue;
            float speed=(float)Math.sqrt(b.vx*b.vx+b.vy*b.vy);
            float dx=speed<1?0:b.vx/speed, dy=speed<1?1:b.vy/speed;
            float tail=Math.min(4,Math.max(0,(speed-10)*.011f));
            // Negative trail length carries the melting fraction. A frozen
            // bead has no trail and shares the same sparse mesh and draw.
            if (b.ice>0) tail=0;
            strip(b.x,b.y,dx,dy,1.2f*radius,-(1.2f+tail)*radius,1.2f*radius,
                    -1.2f-tail,1.2f,radius,b.ice>0?-b.ice:tail);
        }
        if (rain.wiping) {
            blade(rain.passenger);
            blade(rain.driver);
        }
        return cursor/32;
    }

    void draw(Texture scene,float side,boolean utility,float light,float amount) {
        int quads=build();
        if (quads==0) return;
        if (mesh==null) prepare();
        mesh.setVertices(vertices,0,cursor);
        shader.bind();
        scene.bind(0);
        shader.setUniformi("u_scene",0);
        shader.setUniformf("u_glass",side,utility?1:0,light,Math.min(1,amount*12));
        shader.setUniformf("u_pixel",1f/Gdx.graphics.getBackBufferWidth(),1f/Gdx.graphics.getBackBufferHeight());
        mesh.render(shader,GL20.GL_TRIANGLES,0,quads*6);
    }

    @Override public void dispose() {
        if (mesh!=null) mesh.dispose();
        if (shader!=null) shader.dispose();
    }
}
