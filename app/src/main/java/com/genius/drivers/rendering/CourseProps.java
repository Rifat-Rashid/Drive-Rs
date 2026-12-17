package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.progression.PickupEvent;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** One immutable mesh with a compact per-instance basis. The same bases locate collision boxes. */
final class CourseProps implements Disposable {
    private static final String BASE="local/open/";
    private static final String VERTEX="#version 300 es\n"
            +"layout(location=0) in vec3 a_position; layout(location=1) in vec3 a_normal;\n"
            +"layout(location=2) in vec2 a_texCoord0; layout(location=3) in vec3 i_origin;\n"
            +"layout(location=4) in vec3 i_forward; layout(location=5) in vec3 i_up;\n"
            +"uniform mat4 u_vp; out vec2 uv; out float shade;\n"
            +"void main(){mat3 r=mat3(cross(i_up,i_forward),i_up,i_forward);"
            +"vec3 n=r*a_normal; shade=.64+.48*max(0.,dot(n,normalize(vec3(.45,.85,-.35))));"
            +"uv=vec2(a_texCoord0.x,1.-a_texCoord0.y);"
            +"gl_Position=u_vp*vec4((i_origin+r*a_position)*vec3(1,1,-1),1.);}";
    private static final String FRAGMENT="#version 300 es\nprecision mediump float;\n"
            +"uniform sampler2D u_tex; uniform vec3 u_color; in vec2 uv; in float shade; out vec4 result;\n"
            +"void main(){result=vec4(texture(u_tex,uv).rgb*shade*u_color,1.);}";
    private final float[] poses;
    private final PropVisibility visible;
    private final float[] tint;
    private final PropMesh mesh;
    private final ShaderProgram shader;
    private final Texture texture;
    private final VehiclePhysics physics;
    private int walls;
    private PickupEvent items;

    static float[] read(JsonValue row) {
        int count=row.getInt("count"), offset=row.getInt("offset");
        byte[] bytes=new byte[Math.multiplyExact(count,36)];
        try (DataInputStream stream=new DataInputStream(Gdx.files.internal(BASE+"barriers.bin").read(32768))) {
            int index=Math.multiplyExact(offset,36);
            if (stream.skipBytes(index)!=index) throw new IOException("Bad pose offset");
            stream.readFully(bytes);
        } catch (IOException e) { throw new IllegalStateException("Missing course geometry",e); }
        float[] data=new float[9*count];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(data);
        return data;
    }

    static float[] box(JsonValue catalog) {
        float[] spec=new float[9];
        System.arraycopy(catalog.require("boxSize").asFloatArray(),0,spec,0,3);
        System.arraycopy(catalog.require("boxCenter").asFloatArray(),0,spec,3,3);
        spec[6]=catalog.getFloat("staticFriction");
        spec[7]=catalog.getFloat("dynamicFriction");
        spec[8]=catalog.getFloat("bounciness");
        return spec;
    }

    static CourseProps barriers(VehiclePhysics scene,int id) {
        if (!Gdx.files.internal(BASE+"barriers.json").exists()) return null;
        JsonValue catalog=new JsonReader().parse(Gdx.files.internal(BASE+"barriers.json"));
        for (JsonValue row:catalog.require("races")) if (row.getInt("sourceId")==id) {
            if (catalog.getInt("strideBytes")!=36 || catalog.getInt("frictionCombine")!=0 ||
                    catalog.getInt("bounceCombine")!=0) throw new IllegalArgumentException("Barrier profile");
            CourseProps props=new CourseProps(scene,catalog,read(row));
            float[] spec=box(catalog);
            try {
                props.walls=scene.addBarriers(spec,props.poses,catalog.getInt("layer"));
            } catch (RuntimeException failure) {
                props.dispose();
                throw failure;
            }
            return props;
        }
        return null;
    }

    static CourseProps pickups(VehiclePhysics scene,PickupEvent event) {
        JsonValue data=new JsonReader().parse(Gdx.files.internal(BASE+"pickups.json"));
        JsonValue shape=data.require(event.bomb()?"bomb":"sphere");
        float[] poses=new float[9*event.itemCount()];
        for (int i=0;i<event.itemCount();i++) {
            int k=i*9;
            poses[k]=event.x(i);
            poses[k+1]=event.y(i);
            poses[k+2]=event.z(i);
            double yaw=Math.toRadians(event.yaw(i));
            poses[k+3]=(float)Math.sin(yaw);
            poses[k+5]=(float)Math.cos(yaw);
            poses[k+7]=1;
        }
        CourseProps result=new CourseProps(scene,shape,poses);
        result.items=event;
        return result;
    }

    private static void sphere(float[] vertices,int[] indices,float radius) {
        int v=0,k=0;
        for (int band=0;band<=12;band++) {
            double a=(band/12.0-.5)*Math.PI;
            for (int col=0;col<=24;col++) {
                double b=col*Math.PI/12;
                float x=(float)(Math.cos(a)*Math.cos(b)),y=(float)Math.sin(a),z=(float)(Math.cos(a)*Math.sin(b));
                vertices[v++]=x*radius;
                vertices[v++]=y*radius;
                vertices[v++]=z*radius;
                vertices[v++]=x;
                vertices[v++]=y;
                vertices[v++]=z;
                v+=2;
                if (band==12 || col==24) continue;
                int p=band*25+col;
                indices[k++]=p;
                indices[k++]=p+25;
                indices[k++]=p+1;
                indices[k++]=p+1;
                indices[k++]=p+25;
                indices[k++]=p+26;
            }
        }
    }

    CourseProps(VehiclePhysics physics,JsonValue shape,float[] poses) {
        this.physics=physics;
        this.poses=poses;
        visible=new PropVisibility(poses);
        tint=shape.require("colour").asFloatArray();
        float[] vertices;
        int[] src;
        if (shape.has("diameter")) {
            vertices=new float[13*25*8];
            src=new int[12*24*6];
            sphere(vertices,src,shape.getFloat("diameter")*.5f);
        } else {
            vertices=shape.require("vertices").asFloatArray();
            src=shape.require("indices").asIntArray();
        }
        short[] indices=new short[src.length];
        for (int i=0;i<src.length;i++) {
            if (src[i]<0 || src[i]>=vertices.length/8 || src[i]>=65536) throw new IllegalArgumentException("Prop index");
            indices[i]=(short)src[i];
        }
        shader=new ShaderProgram(VERTEX,FRAGMENT);
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        mesh=new PropMesh(vertices,indices,poses.length);
        if (shape.has("sharedTexture")) texture=PackTexture.open("local/chunks/"+shape.getString("sharedTexture"));
        else if (shape.has("texture")) texture=PackTexture.open(BASE+shape.getString("texture"));
        else {
            Pixmap pixel=new Pixmap(1,1,Pixmap.Format.RGBA8888);
            pixel.drawPixel(0,0,0xffffffff);
            texture=new Texture(pixel,true);
            pixel.dispose();
        }
        if (shape.has("sharedTexture")) texture.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
    }

    void moved(int slot) { visible.moved(slot); }

    // The original program has no shadow sampler. It can also render to a
    // depth-only target without sampling the atlas currently being written.
    void cast(Camera camera) { draw(camera,1,null); }

    void draw(Camera camera,float brightness) { draw(camera,brightness,null); }

    void draw(Camera camera,float brightness,DriveLighting lighting) {
        int size=visible.select(camera,items);
        if (size==0) return;
        ShaderProgram view=shader;
        if (lighting!=null && lighting.headlights.active()) view=lighting.railLight();
        else shader.bind();
        texture.bind(0);
        view.setUniformi("u_tex",0);
        view.setUniformMatrix("u_vp",camera.combined);
        view.setUniformf("u_color",brightness*tint[0],brightness*tint[1],brightness*tint[2]);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        mesh.draw(view,visible,size);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
    }

    @Override public void dispose() {
        if (walls!=0) physics.removeRoad(walls);
        shader.dispose();
        texture.dispose();
        mesh.dispose();
    }
}
