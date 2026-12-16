package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.CityEmitter.Particle;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/** Stunt failure bursts followed by fire attached to the player car. */
final class CityCrash implements Disposable {
    private static final String VERTEX =
            "#version 300 es\n" +
            "in vec3 a_position; in vec2 a_texCoord0,a_texCoord1; in vec4 a_color; in float a_mix;\n" +
            "uniform mat4 u_vp; out vec2 uv0,uv1; out vec4 tint; out float weight;\n" +
            "void main(){gl_Position=u_vp*vec4(a_position,1.0); uv0=a_texCoord0; uv1=a_texCoord1;\n" +
            "tint=a_color; weight=a_mix;}";
    private static final String FRAGMENT =
            "#version 300 es\nprecision highp float;\n" +
            "uniform sampler2D u_tex,u_glow; uniform vec4 u_tint; uniform vec3 u_emission;\n" +
            "uniform float u_cutoff; uniform bool u_map;\n" +
            "in vec2 uv0,uv1; in vec4 tint; in float weight; out vec4 result;\n" +
            "vec3 linearize(vec3 c){return mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c));}\n" +
            "vec3 display(vec3 l){return mix(l*12.92,1.055*pow(l,vec3(1.0/2.4))-.055,step(.0031308,l));}\n" +
            "vec4 sheet(sampler2D tex){vec4 a=texture(tex,uv0),b=texture(tex,uv1);\n" +
            "return mix(vec4(linearize(a.rgb),a.a),vec4(linearize(b.rgb),b.a),weight);}\n" +
            "void main(){vec4 c=sheet(u_tex)*u_tint*vec4(linearize(tint.rgb),tint.a);\n" +
            "if(c.a<u_cutoff)discard;\n" +
            "vec3 glow=u_emission*(u_map?sheet(u_glow).rgb:vec3(1.0));\n" +
            "result=vec4(display(c.rgb+glow),u_cutoff>0.0?1.0:c.a);}";

    private static final int STRIDE=12;
    private static final Comparator<Particle> BACK_TO_FRONT=(a,b)->Float.compare(b.depth,a.depth);
    private final Map<String,Material> materials=new HashMap<>();
    private final CityEmitter[] emitters;
    private final ShaderProgram shader;
    private final Mesh mesh;
    private final float[] vertices, tint=new float[4];
    private final Vector3 center=new Vector3(), right=new Vector3(), dx=new Vector3(), dy=new Vector3();
    private int cursor;

    private static final class Material {
        final Texture atlas, emission;
        final boolean blendFrames, png;
        final float[] color, light;
        final float cutoff;
        final int blend;

        Material(JsonValue src) {
            String name=src.getString("texture");
            png=name.endsWith(".png");
            atlas=CityTexture.load(name);
            emission=src.has("map") ? CityTexture.load(src.getString("map")) : null;
            light=src.has("emission") ? src.get("emission").asFloatArray() : new float[3];
            color=src.require("color").asFloatArray();
            cutoff=src.getFloat("cutoff",0);
            blend=src.getInt("blend");
            blendFrames=src.getBoolean("flipbook");
        }

        void bind(ShaderProgram shader) {
            if (emission!=null) emission.bind(1);
            atlas.bind(0);
            shader.setUniformi("u_map",emission==null ? 0 : 1);
            shader.setUniformf("u_cutoff",cutoff);
            shader.setUniformf("u_tint",color[0],color[1],color[2],color[3]);
            shader.setUniformf("u_emission",light[0],light[1],light[2]);
            Gdx.gl.glDepthMask(blend==1);
            if (blend==1) Gdx.gl.glDisable(GL20.GL_BLEND);
            else {
                Gdx.gl.glEnable(GL20.GL_BLEND);
                Gdx.gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA,blend==4 ? GL20.GL_ONE : GL20.GL_ONE_MINUS_SRC_ALPHA,
                        GL20.GL_ZERO,GL20.GL_ONE);
            }
        }
    }

    CityCrash(JsonValue data) {
        RandomXS128 random=new RandomXS128();
        JsonValue list=data.require("effects");
        emitters=new CityEmitter[list.size];
        int count=0, at=0;
        for (JsonValue src=list.child;src!=null;src=src.next) {
            CityEmitter emitter=new CityEmitter(src,random);
            emitters[at++]=emitter;
            count=Math.max(count,emitter.particles.length);
        }
        shader=new ShaderProgram(VERTEX,FRAGMENT);
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        for (JsonValue src=data.require("materials").child;src!=null;src=src.next)
            materials.put(src.name,new Material(src));
        // The opaque cutout debris writes depth before any transparent sheet.
        Arrays.sort(emitters,Comparator.comparingInt(e->materials.get(e.material).blend==1 ? 0 : 1));
        mesh=new Mesh(false,count*4,count*6,VertexAttribute.Position(),VertexAttribute.TexCoords(0),
                VertexAttribute.TexCoords(1),VertexAttribute.ColorUnpacked(),new VertexAttribute(Usage.Generic,1,"a_mix"));
        vertices=new float[count*4*STRIDE];
        short[] indices=new short[count*6];
        for (int i=0,j=0;i<count;i++) {
            int v=4*i;
            indices[j++]=(short)v;
            indices[j++]=(short)(v+1);
            indices[j++]=(short)(v+2);
            indices[j++]=(short)(v+2);
            indices[j++]=(short)(v+1);
            indices[j++]=(short)(v+3);
        }
        mesh.setIndices(indices);
    }

    private void vertex(float x,float y,float u0,float v0,float u1,float v1,float blend) {
        vertices[cursor++]=center.x+x*dx.x+y*dy.x;
        vertices[cursor++]=center.y+x*dx.y+y*dy.y;
        vertices[cursor++]=center.z+x*dx.z+y*dy.z;
        vertices[cursor++]=u0;
        vertices[cursor++]=v0;
        vertices[cursor++]=u1;
        vertices[cursor++]=v1;
        for (float color:tint) vertices[cursor++]=color;
        vertices[cursor++]=blend;
    }

    private void build(PerspectiveCamera camera,CityEmitter e,Material mat,float span) {
        cursor=0;
        float origin=camera.direction.dot(camera.position);
        for (int i=0;i<e.count;i++) {
            Particle p=e.particles[i];
            Vector3 v=p.position;
            p.depth=camera.direction.dot(v.x,v.y,-v.z)-origin;
        }
        if (e.sort) Arrays.sort(e.particles,0,e.count,BACK_TO_FRONT);
        float du=1f/e.cols, dv=(mat.png ? -1f : 1f)/e.rows;
        int tiles=e.cols*e.rows;
        for (int i=0;i<e.count;i++) {
            Particle p=e.particles[i];
            if (p.depth<=0) continue;
            float t=p.age/p.life;
            float size=e.growth==null ? p.size : p.size*CityEmitter.evaluate(e.growth,t,p.growth);
            float half=.5f*Math.min(size,span*p.depth*e.screen);
            if (half<=0) continue;
            Coordinates.vector(center,p.position.x,p.position.y,p.position.z);
            if (e.stretch>0) {
                Coordinates.vector(dy,p.velocity.x,p.velocity.y,p.velocity.z);
                dy.mulAdd(camera.direction,-dy.dot(camera.direction)).scl(e.stretch*.5f);
                dx.set(camera.direction).crs(dy).nor().scl(half);
                center.sub(dy);
            } else {
                float c=MathUtils.cos(p.angle)*half, s=MathUtils.sin(p.angle)*half;
                dx.set(right).scl(c).mulAdd(camera.up,s);
                dy.set(camera.up).scl(c).mulAdd(right,-s);
            }
            if (!camera.frustum.sphereInFrustum(center,half+dy.len())) continue;
            for (int ch=0;ch<4;ch++) {
                float initial=MathUtils.lerp(e.color[ch],e.color[ch+4],p.color);
                tint[ch]=initial*(ch==3 ? CityEmitter.gradient(e.alpha,2,1,t)
                        : CityEmitter.gradient(e.rgb,4,ch+1,t));
            }
            float frame=e.frame==null ? 0 : (p.start+CityEmitter.evaluate(e.frame,t,p.frame))*tiles;
            int a=MathUtils.floor(frame), b=(a+1)%tiles;
            float blend=mat.blendFrames ? frame-a : 0;
            a%=tiles;
            float u0=(a%e.cols)*du, u1=(b%e.cols)*du;
            float v0=(e.rows-1-a/e.cols)*dv+(mat.png ? 1 : 0);
            float v1=(e.rows-1-b/e.cols)*dv+(mat.png ? 1 : 0);
            vertex(-1,-1,u0,v0,u1,v1,blend);
            vertex(1,-1,u0+du,v0,u1+du,v1,blend);
            vertex(-1,1,u0,v0+dv,u1,v1+dv,blend);
            vertex(1,1,u0+du,v0+dv,u1+du,v1+dv,blend);
        }
    }

    void draw(PerspectiveCamera camera,VehicleState car,float dt) { draw(camera,car,dt,null); }

    void draw(PerspectiveCamera camera,VehicleState car,float dt,Vector3 impact) {
        float span=2*(float)Math.tan(camera.fieldOfView*.5f*MathUtils.degreesToRadians);
        right.set(camera.direction).crs(camera.up).nor();
        GL20 gl=Gdx.gl;
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDisable(GL20.GL_CULL_FACE);
        shader.bind();
        shader.setUniformMatrix("u_vp",camera.combined);
        shader.setUniformi("u_tex",0);
        shader.setUniformi("u_glow",1);
        for (CityEmitter e:emitters) {
            e.advance(car,dt,impact);
            if (e.count==0) continue;
            Material mat=materials.get(e.material);
            build(camera,e,mat,span);
            if (cursor==0) continue;
            mat.bind(shader);
            mesh.setVertices(vertices,0,cursor);
            mesh.render(shader,GL20.GL_TRIANGLES,0,cursor/(4*STRIDE)*6);
        }
        gl.glDepthMask(true);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    @Override public void dispose() {
        for (Material m:materials.values()) {
            m.atlas.dispose();
            if (m.emission!=null) m.emission.dispose();
        }
        mesh.dispose();
        shader.dispose();
    }
}
