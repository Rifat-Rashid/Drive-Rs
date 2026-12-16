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
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.CityEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** City-specific dynamic scenery. The six stunt arches are already part of their course meshes. */
public final class CityMarkers implements Disposable {
    private static final String VERTEX =
            "#version 300 es\n" +
            "in vec3 a_position,a_normal; in vec2 a_texCoord0;\n" +
            "uniform mat4 u_vp; uniform vec3 u_origin; uniform vec4 u_q;\n" +
            "out vec2 uv; out vec3 light;\n" +
            "vec3 transform(vec3 p){vec3 a=2.0*cross(u_q.xyz,p);\n" +
            "return (p+u_q.w*a+cross(u_q.xyz,a))*vec3(1,1,-1);}\n" +
            "void main(){gl_Position=u_vp*vec4(u_origin+transform(a_position),1.0); uv=a_texCoord0;\n" +
            "vec3 n=normalize(transform(a_normal));\n" +
            "vec3 ambient=mix(vec3(.114,.125,.133),n.y>0.0?vec3(.212,.227,.259):vec3(.047,.043,.035),abs(n.y));\n" +
            "float sun=max(0.0,dot(n,normalize(vec3(0,.9135,-.4067))))*.764706*1.23;\n" +
            "light=.96*(1.0-.164)*(sun+.77*ambient);}";
    private static final String FRAGMENT =
            "#version 300 es\nprecision mediump float;\n" +
            "uniform sampler2D u_tex; in vec2 uv; in vec3 light; out vec4 result;\n" +
            "void main(){vec3 c=texture(u_tex,uv).rgb;\n" +
            "vec3 l=mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c))*light;\n" +
            "result=vec4(mix(l*12.92,1.055*pow(l,vec3(1.0/2.4))-.055,step(.0031308,l)),1.0);}";

    private final CityEvent course;
    private final CityCrash crash;
    private final CircuitMarkers shared;
    private final Mesh mesh;
    private final Texture flag;
    private final ShaderProgram shader;
    private final VehiclePhysics.Flags flags;
    private final float[][] emitters;
    private final float radius, limit, lift;
    private final Vector3 local=new Vector3();
    private final Site site=new Site();

    static final class Site {
        final Vector3 origin=new Vector3(), center=new Vector3();
        final Quaternion rotation=new Quaternion();
        private final Vector3 offset=new Vector3();

        boolean update(float[] poses,int at,Vector3 local,float lift,float[] smoke) {
            smoke[7]=poses[at+7];
            if (smoke[7]<=0) return false;
            float x=poses[at], y=poses[at+1], z=poses[at+2];
            rotation.set(poses[at+3],poses[at+4],poses[at+5],poses[at+6]);
            Coordinates.vector(origin,x,y,z);
            rotation.transform(offset.set(local));
            center.set(origin).add(offset.x,offset.y,-offset.z);
            // Rotate the child emitter offset in simulation space before reflecting for display.
            rotation.transform(offset.set(0,lift,0));
            smoke[0]=x+offset.x;
            smoke[1]=y+offset.y;
            smoke[2]=z+offset.z;
            System.arraycopy(poses,at+3,smoke,3,4);
            return true;
        }
    }

    static float[][] sites(CityEvent course) {
        float[][] result=new float[2*course.markerCount()][4];
        for (int i=0;i<result.length;i++) course.markerPose(i/2,(i&1)!=0,result[i]);
        return result;
    }

    public CityMarkers(CityEvent course,VehiclePhysics scene) {
        this(course,scene,null,null);
    }

    CityMarkers(CityEvent course,VehiclePhysics scene,float[] worldGoal,float[][] worldFlags) {
        this.course=course;
        JsonValue data=new JsonReader().parse(Gdx.files.internal(CityTexture.ROOT+"effects.json"));
        if (data.getInt("schemaVersion")!=1) throw new IllegalArgumentException("City markers version");
        if (course!=null && course.stunt()) {
            crash=new CityCrash(data);
            shared=null;
            mesh=null;
            flag=null;
            flags=null;
            emitters=null;
            shader=null;
            limit=radius=lift=0;
            return;
        }
        crash=null;
        JsonValue shape=data.require("flag");
        local.set(shape.require("center").asFloatArray());
        radius=shape.getFloat("size")*.5f;
        limit=2*radius/shape.getFloat("minHeight");
        lift=shape.getFloat("lift");
        flags=scene.addFlags(course==null?worldFlags:sites(course));
        emitters=new float[flags.count][8];
        if (course==null) {
            // Only the city variant carries child smoke emitters.
            shared=new CircuitMarkers(worldGoal,new float[0][],null);
        } else {
            float[] goal=new float[6];
            course.goalPose(goal);
            shared=new CircuitMarkers(goal,emitters,shape);
        }
        shader=new ShaderProgram(VERTEX,FRAGMENT);
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        flag=CityTexture.load(shape.getString("texture"));
        flag.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        ByteBuffer raw=ByteBuffer.wrap(Gdx.files.internal(CityTexture.ROOT+"flag.bin").readBytes())
                .order(ByteOrder.LITTLE_ENDIAN);
        int count=raw.getInt(), length=raw.getInt();
        if (count!=351 || length!=1446 || raw.remaining()!=count*32+length*2)
            throw new IllegalArgumentException("Invalid flag mesh");
        float[] vertices=new float[count*8];
        short[] indices=new short[length];
        raw.asFloatBuffer().get(vertices);
        raw.position(8+vertices.length*4);
        raw.asShortBuffer().get(indices);
        mesh=new Mesh(true,count,length,VertexAttribute.Position(),VertexAttribute.Normal(),VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices);
        mesh.setIndices(indices);
    }

    public void draw(PerspectiveCamera camera,VehicleState car,float dt,float alpha) {
        if (crash!=null) {
            if (course.failed()) crash.draw(camera,car,dt);
            return;
        }
        float max=limit/(2*(float)Math.tan(camera.fieldOfView*.5f*MathUtils.degreesToRadians));
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        shader.bind();
        shader.setUniformMatrix("u_vp",camera.combined);
        shader.setUniformi("u_tex",0);
        flag.bind(0);
        float[] poses=flags.interpolate(alpha);
        for (int i=0;i<emitters.length;i++) {
            if (!site.update(poses,8*i,local,lift,emitters[i])) continue;
            if (site.center.dst2(camera.position)>max*max || !camera.frustum.sphereInFrustum(site.center,radius)) continue;
            shader.setUniformf("u_origin",site.origin);
            Quaternion q=site.rotation;
            shader.setUniformf("u_q",q.x,q.y,q.z,q.w);
            mesh.render(shader,GL20.GL_TRIANGLES);
        }
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        shared.draw(camera,dt);
    }

    @Override public void dispose() {
        if (crash!=null) {
            crash.dispose();
            return;
        }
        flags.close();
        mesh.dispose();
        shader.dispose();
        flag.dispose();
        shared.dispose();
    }
}
