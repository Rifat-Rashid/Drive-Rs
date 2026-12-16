package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/** Main Enhanced view only. The original crossed cards stay in the streamed world. */
final class CloseFoliage implements Disposable {
    static final String BASE="local/canopy/";
    static final float FADE_START=42*DriveRenderer.DETAIL_SCALE;
    static final float FADE_END=62*DriveRenderer.DETAIL_SCALE;
    private final Matrix4 model=new Matrix4();
    private final Map<String,Texture> textures=new HashMap<>();
    private final Grove grove;
    private final Geometry[] trees;
    private final VergeGrass grass;
    private float reach;

    static final class Tree {
        final int species;
        final float x,y,z,yaw,width,height;
        float radius,low,high;

        Tree(ByteBuffer data,int count) {
            species=data.getInt();
            x=data.getFloat();
            y=data.getFloat();
            z=-data.getFloat();
            yaw=-data.getFloat();
            width=data.getFloat();
            height=data.getFloat();
            if (species<0 || species>=count || !Float.isFinite(x+y+z+yaw+width+height)
                    || width<=0 || height<=0) throw new IllegalArgumentException("Bad tree");
        }

        Matrix4 transform(Matrix4 m) {
            return m.setToTranslation(x,y,z).rotateRad(Vector3.Y,yaw).scale(width,height,width);
        }

        void bounds(Geometry mesh) {
            for (Geometry.Part part:mesh.parts) {
                Vector3 min=part.bounds.min, max=part.bounds.max;
                float dx=Math.max(Math.abs(min.x),Math.abs(max.x));
                float dz=Math.max(Math.abs(min.z),Math.abs(max.z));
                radius=Math.max(radius,(float)Math.sqrt(dx*dx+dz*dz)*width+.5f);
                low=Math.min(low,min.y*height-.5f);
                high=Math.max(high,max.y*height+.5f);
            }
        }
    }

    static final class Grove {
        final String[] files;
        final Tree[] entries;
        Grove(ByteBuffer data) {
            int n=data.getInt();
            if (n<=0 || n>64) throw new IllegalArgumentException("Tree species");
            files=new String[n];
            for (int i=0;i<n;i++) {
                int size=data.getInt();
                if (size<=0 || size>128) throw new IllegalArgumentException("Tree file size");
                byte[] text=new byte[size];
                data.get(text);
                String name=new String(text,StandardCharsets.US_ASCII);
                if (!name.matches("[a-zA-Z0-9_-]+[.]drz")) throw new IllegalArgumentException("Tree mesh");
                files[i]=name;
            }
            int total=data.getInt();
            if (total<=0 || data.remaining()!=total*28L) throw new IllegalArgumentException("Tree count");
            entries=new Tree[total];
            for (int i=0;i<total;i++) entries[i]=new Tree(data,n);
            Arrays.sort(entries,Comparator.comparingDouble(t->t.x));
        }

        int start(float x) {
            int a=0,b=entries.length;
            while (a<b) {
                int mid=(a+b)>>>1;
                if (entries[mid].x<x) a=mid+1;
                else b=mid;
            }
            return a;
        }
    }

    CloseFoliage() {
        String path=BASE+"placements.drz";
        grove=Gdx.files.internal(path).exists() ? new Grove(Geometry.read(path,0x31455254)) : null;
        trees=new Geometry[grove==null ? 0 : grove.files.length];
        for (int i=0;i<trees.length;i++) {
            ByteBuffer data=Geometry.read(BASE+grove.files[i],0x31535244);
            trees[i]=new Geometry(BASE,Geometry.prepare(BASE,data,null),textures);
        }
        if (grove!=null) for (Tree t:grove.entries) {
            t.bounds(trees[t.species]);
            reach=Math.max(reach,FADE_END+t.radius);
        }
        grass=Gdx.files.internal(VergeGrass.PATH).exists() ? new VergeGrass() : null;
    }

    boolean hasTrees() { return grove!=null; }

    void draw(Camera camera,ShaderProgram shader,WorldStream world) {
        if (grove!=null) drawTrees(camera,shader,camera.position,false);
        if (grass!=null) grass.draw(camera,shader,world);
    }

    void castTrees(Camera light,ShaderProgram shader,Vector3 anchor) {
        drawTrees(light,shader,anchor,true);
        shader.setUniformi("u_cutout",0);
        shader.setUniformi("u_mode",0);
    }

    private void drawTrees(Camera camera,ShaderProgram shader,Vector3 eye,boolean shadow) {
        for (int i=grove.start(eye.x-reach);i<grove.entries.length;i++) {
            Tree t=grove.entries[i];
            if (t.x>eye.x+reach) break;
            // Transition is per fragment. Include crowns reaching inside the fade radius.
            float dx=t.x-eye.x, dz=t.z-eye.z, limit=(shadow?FADE_START:FADE_END)+t.radius;
            if (dx*dx+dz*dz>limit*limit || !camera.frustum.boundsInFrustum(
                    t.x,t.y+(t.high+t.low)*.5f,t.z,t.radius,(t.high-t.low)*.5f,t.radius)) continue;
            shader.setUniformMatrix("u_model",t.transform(model));
            Geometry tree=trees[t.species];
            for (int j=0;j<tree.parts.size();j++) {
                Geometry.Part p=tree.parts.get(j);
                if (shadow) shader.setUniformi("u_cutout",p.flags&1);
                shader.setUniformi("u_mode",16|p.flags|FoliageWind.NEAR|FoliageWind.mode(p.name));
                p.texture.bind(0);
                p.mesh.render(shader,GL20.GL_TRIANGLES);
            }
        }
        shader.setUniformMatrix("u_model",model.idt());
    }

    @Override public void dispose() {
        if (grass!=null) grass.dispose();
        for (Geometry tree:trees) tree.dispose();
        Geometry.releaseTextures(textures);
    }
}
