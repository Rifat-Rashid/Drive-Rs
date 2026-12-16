package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.progression.CircuitRace;

import java.util.Random;

/** Opaque finish arch and the smoke emitters shared by circuit gates and city drift flags. */
public final class CircuitMarkers implements Disposable {
    private static final String VERTEX =
            "#version 300 es\n" +
            "in vec3 a_position; in vec2 a_texCoord0; in vec4 a_color;\n" +
            "uniform mat4 u_vp; out vec2 uv; out vec4 tint;\n" +
            "void main(){gl_Position=u_vp*vec4(a_position,1.0); uv=a_texCoord0; tint=a_color;}";
    private static final String FRAGMENT =
            "#version 300 es\nprecision mediump float;\n" +
            "uniform sampler2D u_tex; uniform bool u_smoke;\n" +
            "in vec2 uv; in vec4 tint; out vec4 result;\n" +
            "void main(){vec4 c=u_smoke?texture(u_tex,uv)*tint:tint; result=vec4(c.rgb*c.a,c.a);}";
    private static final int STRIDE=9;
    private final ShaderProgram shader;
    private final Texture texture;
    private final Mesh arch, smoke;
    private final Vector3 center=new Vector3();
    private final float limit, archRadius;
    private final Plumes plumes;
    private final float[] vertices;
    private final Vector3 right=new Vector3(), dx=new Vector3(), dy=new Vector3(), corner=new Vector3();
    private int cursor;

    public CircuitMarkers(CircuitRace race) {
        this(goalPose(race),gateSites(race),null);
    }

    static float[] goalPose(CircuitRace race) {
        float[] pose=new float[6];
        race.goalPose(pose);
        return pose;
    }

    static float[][] gateSites(CircuitRace race) {
        int pairs=race.world?race.markerCount():2;
        float[][] sites=new float[2*pairs][4];
        for (int i=0;i<sites.length;i++) {
            int marker=race.world?i/2:i<2?0:race.markerCount()-1;
            race.markerPose(marker,(i&1)!=0,sites[i]);
        }
        return sites;
    }

    CircuitMarkers(float[] pose,float[][] sites,JsonValue flag) {
        JsonValue settings=new JsonReader().parse(Gdx.files.internal("local/circuits/markers.json"));
        if (settings.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Marker data version");
        JsonValue goal=settings.require("goal"), data=settings.require("smoke");
        plumes=new Plumes(sites,data,flag,flag==null ? new Random() : new com.badlogic.gdx.math.RandomXS128());
        shader=new ShaderProgram(VERTEX,FRAGMENT);
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        texture=new Texture(Gdx.files.internal("local/"+data.getString("texture")),true);
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        limit=goal.getFloat("lodSize")/goal.getFloat("minHeight");
        float[] shape=archVertices(pose,goal,center);
        float radius=0;
        for (int i=0;i<shape.length;i+=STRIDE)
            radius=Math.max(radius,center.dst2(shape[i],shape[i+1],shape[i+2]));
        archRadius=(float)Math.sqrt(radius);
        short[] triangles=goal.require("indices").asShortArray();
        // The input face cross products point along the original normals. Z reflection reverses them.
        for (int i=0;i<triangles.length;i+=3) {
            short tmp=triangles[i+1];
            triangles[i+1]=triangles[i+2];
            triangles[i+2]=tmp;
        }
        arch=mesh(true,shape.length/STRIDE,triangles);
        arch.setVertices(shape);
        int count=Math.max(1,plumes.pool.length);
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
        smoke=mesh(false,count*4,indices);
    }

    private static Mesh mesh(boolean fixed,int count,short[] indices) {
        Mesh mesh=new Mesh(fixed,count,indices.length,VertexAttribute.Position(),
                VertexAttribute.TexCoords(0),VertexAttribute.ColorUnpacked());
        mesh.setIndices(indices);
        return mesh;
    }

    private static float linear(float c) {
        return c<=.04045f ? c/12.92f : (float)Math.pow((c+.055f)/1.055f,2.4);
    }

    private static float display(float c) {
        return c<=.0031308f ? c*12.92f : 1.055f*(float)Math.pow(c,1.0/2.4)-.055f;
    }

    /** Bake the same diffuse sun and ambient terms as the world pass, plus the arch emission. */
    static float[] archVertices(float[] pose,JsonValue goal,Vector3 center) {
        Vector3 origin=Coordinates.vector(new Vector3(),pose[0],pose[1],pose[2]);
        Vector3 forward=Coordinates.vector(new Vector3(),pose[3],pose[4],pose[5]);
        Vector3 across=new Vector3(forward).crs(Vector3.Y).nor();
        Vector3 up=new Vector3(across).crs(forward);
        float[] pivot=goal.require("center").asFloatArray();
        center.set(origin).mulAdd(across,pivot[0]).mulAdd(up,pivot[1]).mulAdd(forward,pivot[2]);
        float[] source=goal.require("vertices").asFloatArray(), out=new float[STRIDE*(source.length/6)];
        float[] base=goal.require("albedo").asFloatArray(), light=goal.require("emission").asFloatArray();
        float diffuse=.96f*(1-goal.getFloat("metallic"));
        float[] sky={.212f,.227f,.259f}, horizon={.114f,.125f,.133f}, floor={.047f,.043f,.035f};
        Vector3 sun=new Vector3(0,.9135f,-.4067f).nor(), v=new Vector3();
        for (int i=0,j=0;i<source.length;i+=6,j+=STRIDE) {
            v.set(origin).mulAdd(across,source[i]).mulAdd(up,source[i+1]).mulAdd(forward,source[i+2]);
            out[j]=v.x;
            out[j+1]=v.y;
            out[j+2]=v.z;
            v.set(across).scl(source[i+3]).mulAdd(up,source[i+4]).mulAdd(forward,source[i+5]).nor();
            float direct=Math.max(0,v.dot(sun))*.764706f*1.23f;
            for (int channel=0;channel<3;channel++) {
                float ambient=MathUtils.lerp(horizon[channel],(v.y>0?sky:floor)[channel],Math.abs(v.y));
                out[j+5+channel]=display(light[channel]+linear(base[channel])*diffuse*(direct+.77f*ambient));
            }
            out[j+8]=1;
        }
        return out;
    }

    static final class Particle {
        final Vector3 position=new Vector3(), velocity=new Vector3();
        float[] site;
        float age, life, diameter, angle, spin;
    }

    /** Simulation stays in forward-positive world space. One emission clock per course. */
    static final class Plumes {
        final Particle[] pool;
        final float[] color, tint;
        final float maxScreenSize;
        final float[][] sites;
        private final boolean flags;
        private final Quaternion orientation=new Quaternion();
        private final Random random;
        private final float rate, scale, radius, slope, gravity, limit, dampen, sizeScale;
        private final float[] life, speed, diameter, angle, spin, velocity, acceleration, curve, alpha;
        private final Vector3 axis=new Vector3(), lateral=new Vector3();
        private float clock;
        int live;

        Plumes(float[][] sites,JsonValue data,JsonValue flag,Random random) {
            this.random=random;
            this.sites=sites;
            flags=flag!=null;
            JsonValue emission=flags ? flag : data;
            rate=emission.getFloat("rate");
            scale=data.getFloat("timeScale");
            maxScreenSize=data.getFloat("maxScreenSize");
            radius=data.getFloat("radius");
            slope=(float)Math.tan(data.getFloat("cone")*MathUtils.degreesToRadians);
            life=data.require("life").asFloatArray();
            speed=data.require("speed").asFloatArray();
            diameter=data.require("diameter").asFloatArray();
            angle=data.require("angle").asFloatArray();
            spin=data.require("spin").asFloatArray();
            velocity=data.require("velocity").asFloatArray();
            acceleration=data.require("acceleration").asFloatArray();
            gravity=data.getFloat("gravity");
            limit=data.getFloat("limit");
            dampen=data.getFloat("dampen");
            color=data.require("color").asFloatArray();
            tint=data.require("tint").asFloatArray();
            alpha=data.require("alpha").asFloatArray();
            curve=data.require("curve").asFloatArray();
            sizeScale=data.getFloat("sizeScale");
            int capacity=Math.min(emission.getInt("capacity"),1+(int)Math.ceil(rate*Math.max(life[0],life[1])));
            if (capacity*sites.length>16383) throw new IllegalArgumentException("Smoke index limit");
            pool=new Particle[sites.length*capacity];
            for (int i=0;i<pool.length;i++) pool[i]=new Particle();
        }

        private float sample(float[] pair,int i) {
            return MathUtils.lerp(pair[i],pair[i+1],random.nextFloat());
        }

        private void emit(float[] site,float age) {
            Particle p=pool[live++];
            p.site=site;
            p.age=0;
            p.life=sample(life,0);
            p.diameter=sample(diameter,0);
            p.angle=sample(angle,0);
            p.spin=sample(spin,0);
            float theta=random.nextFloat()*MathUtils.PI2, r=(float)Math.sqrt(random.nextFloat());
            if (flags) {
                // Only new particles follow the rotated nozzle. Velocity and forces are world-space.
                orientation.set(site[3],site[4],site[5],site[6]);
                orientation.transform(axis.set(0,1,0));
                orientation.transform(lateral.set(r*MathUtils.cos(theta),0,r*MathUtils.sin(theta)));
            } else {
                float yaw=site[3]*MathUtils.degreesToRadians;
                axis.set(MathUtils.sin(yaw),0,MathUtils.cos(yaw));
                lateral.set(axis.z,0,-axis.x).scl(r*MathUtils.cos(theta));
                lateral.y=r*MathUtils.sin(theta);
            }
            p.position.set(site[0],site[1],site[2]).mulAdd(lateral,radius);
            p.velocity.set(axis).mulAdd(lateral,slope).nor().scl(sample(speed,0));
            p.velocity.add(sample(velocity,0),sample(velocity,2),sample(velocity,4));
            if (age>0) move(p,age);
        }

        private void move(Particle p,float time) {
            p.age+=time;
            p.angle+=time*p.spin;
            Vector3 v=p.velocity;
            v.add(time*sample(acceleration,0),time*(gravity+sample(acceleration,2)),time*sample(acceleration,4));
            float speed=v.len();
            if (speed>limit) v.scl(1-dampen*(1-limit/speed));
            p.position.mulAdd(v,time);
        }

        void advance(float delta) {
            if (!(delta>0) || !Float.isFinite(delta)) return;
            float dt=delta*scale;
            for (int i=live-1;i>=0;i--) {
                Particle p=pool[i];
                if (p.age+dt<p.life && (!flags || p.site[7]>0)) {
                    move(p,dt);
                } else {
                    pool[i]=pool[--live];
                    pool[live]=p;
                }
            }
            clock+=dt*rate;
            while (clock>=1) {
                clock-=1;
                for (float[] site:sites) if (live<pool.length && (!flags || site[7]>0)) emit(site,clock/rate);
            }
        }

        float opacity(float t) {
            for (int i=2;i<alpha.length;i+=2) if (t<alpha[i]) {
                float f=(t-alpha[i-2])/(alpha[i]-alpha[i-2]);
                return MathUtils.lerp(alpha[i-1],alpha[i+1],f);
            }
            return alpha[alpha.length-1];
        }

        float size(float t) {
            for (int i=4;i<curve.length;i+=4) if (t<curve[i]) {
                float span=curve[i]-curve[i-4], u=(t-curve[i-4])/span;
                float start=curve[i-3], diff=curve[i+1]-start;
                float m=span*curve[i-1], n=span*curve[i+2];
                return sizeScale*(start+u*(m+u*(3*diff-2*m-n+u*(m+n-2*diff))));
            }
            return sizeScale*curve[curve.length-3];
        }
    }

    private void vertex(float x,float y,float u,float v,float tint,float alpha) {
        vertices[cursor++]=corner.x+x*dx.x+y*dy.x;
        vertices[cursor++]=corner.y+x*dx.y+y*dy.y;
        vertices[cursor++]=corner.z+x*dx.z+y*dy.z;
        vertices[cursor++]=u;
        vertices[cursor++]=v;
        vertices[cursor++]=tint*plumes.color[0];
        vertices[cursor++]=tint*plumes.color[1];
        vertices[cursor++]=tint*plumes.color[2];
        vertices[cursor++]=alpha*plumes.color[3];
    }

    private void billboards(PerspectiveCamera camera,float span) {
        right.set(camera.direction).crs(camera.up).nor();
        cursor=0;
        for (int i=0;i<plumes.live;i++) {
            Particle p=plumes.pool[i];
            Coordinates.vector(corner,p.position.x,p.position.y,p.position.z);
            float t=p.age/p.life;
            float depth=camera.direction.dot(corner)-camera.direction.dot(camera.position);
            if (depth<=0) continue;
            float diameter=Math.min(plumes.maxScreenSize*span*depth,p.diameter*plumes.size(t));
            if (!camera.frustum.sphereInFrustum(corner,diameter*.707107f)) continue;
            float c=MathUtils.cos(p.angle)*.5f*diameter, s=MathUtils.sin(p.angle)*.5f*diameter;
            dx.set(right).scl(c).mulAdd(camera.up,s);
            dy.set(camera.up).scl(c).mulAdd(right,-s);
            float shade=MathUtils.lerp(plumes.tint[0],plumes.tint[1],t), opacity=plumes.opacity(t);
            vertex(-1,-1,0,1,shade,opacity);
            vertex(1,-1,1,1,shade,opacity);
            vertex(-1,1,0,0,shade,opacity);
            vertex(1,1,1,0,shade,opacity);
        }
    }

    public void draw(PerspectiveCamera camera,float dt) {
        plumes.advance(dt);
        float span=2*(float)Math.tan(camera.fieldOfView*.5f*MathUtils.degreesToRadians);
        boolean visible=center.dst(camera.position)*span<=limit && camera.frustum.sphereInFrustum(center,archRadius);
        billboards(camera,span);
        if (!visible && cursor==0) return;
        GL20 gl=Gdx.gl;
        gl.glEnable(GL20.GL_DEPTH_TEST);
        shader.bind();
        shader.setUniformMatrix("u_vp",camera.combined);
        shader.setUniformi("u_tex",0);
        texture.bind(0);
        if (visible) {
            gl.glEnable(GL20.GL_CULL_FACE);
            shader.setUniformi("u_smoke",0);
            arch.render(shader,GL20.GL_TRIANGLES);
            gl.glDisable(GL20.GL_CULL_FACE);
        }
        if (cursor>0) {
            gl.glEnable(GL20.GL_BLEND);
            gl.glDepthMask(false);
            // Premultiplied soft additive. The destination weight is per channel.
            gl.glBlendFuncSeparate(GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_COLOR,GL20.GL_ZERO,GL20.GL_ONE);
            shader.setUniformi("u_smoke",1);
            smoke.setVertices(vertices,0,cursor);
            smoke.render(shader,GL20.GL_TRIANGLES,0,cursor/(STRIDE*4)*6);
            gl.glDepthMask(true);
            gl.glDisable(GL20.GL_BLEND);
        }
        gl.glDisable(GL20.GL_DEPTH_TEST);
    }

    @Override public void dispose() {
        smoke.dispose();
        arch.dispose();
        texture.dispose();
        shader.dispose();
    }
}
