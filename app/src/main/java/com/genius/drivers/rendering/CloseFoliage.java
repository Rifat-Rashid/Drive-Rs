package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonValue;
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
    private final Batch[] batches;
    private final boolean hasMeadow=MeadowField.available();
    private final boolean hasVerges=Gdx.files.internal(VergeGrass.PATH).exists();
    private static final String FIR="c5764a2d8420d1e1f57c.png";
    private static final String FIR_DETAIL=BASE+"fir-detail.png";
    private static final String PINE="510d4709b1165ba67eca.png";
    private static final String PINE_DETAIL=BASE+"pine-detail.png";
    private final boolean hasFir=Gdx.files.internal(FIR_DETAIL).exists();
    private final boolean hasPine=Gdx.files.internal(PINE_DETAIL).exists();
    private Texture fir,pine;
    private VergeGrass grass;
    private MeadowGrass meadow;
    private float reach,fadeStart=FADE_START,fadeEnd=FADE_END,focal;
    private boolean improved,coverage,warmed;
    private int quality;
    // Per main camera, with indices multiplied by actual instance counts.
    int treeInstances,treeDraws,treeTriangles,grassPatches,grassRoots,grassDraws,grassTriangles,grassPending;
    boolean grassProfile;
    long grassBuildNs,grassUploadNs;

    static final class Tree {
        final int species;
        final float x,y,z,yaw,width,height;
        float radius,low,high;
        boolean repeated;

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

        boolean samePlacement(Tree t) {
            return species==t.species && Float.compare(x,t.x)==0 && Float.compare(y,t.y)==0
                    && Float.compare(z,t.z)==0 && Float.compare(yaw,t.yaw)==0
                    && Float.compare(width,t.width)==0 && Float.compare(height,t.height)==0;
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
            this(data,null);
        }

        Grove(ByteBuffer data,ByteBuffer extra) {
            this(data,extra,null);
        }

        private static int count(ByteBuffer group) {
            if (group==null) return 0;
            int n=group.getInt();
            if (n<0 || group.remaining()!=n*28L) throw new IllegalArgumentException("Regional tree count");
            return n;
        }

        Grove(ByteBuffer data,ByteBuffer extra,ByteBuffer south) {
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
            int additional=count(extra);
            Tree[] all=new Tree[total+additional+count(south)];
            for (int i=0;i<total;i++) all[i]=new Tree(data,n);
            int used=total;
            for (int i=0;i<additional;i++) {
                Tree tree=new Tree(extra,n);
                if (south==null || !RivieraBoundary.bridgeTree(tree.x,-tree.z)) all[used++]=tree;
            }
            for (int i=total+additional;i<all.length;i++) all[used++]=new Tree(south,n);
            entries=used==all.length ? all : Arrays.copyOf(all,used);
            Arrays.sort(entries,Comparator.comparingDouble(t->t.x));
            // Some source records repeat the exact same mesh and transform.
            // Retain the first occurrence and the complete placement list.
            for (int i=1;i<entries.length;i++) {
                Tree t=entries[i];
                for (int j=i-1;j>=0 && entries[j].x==t.x;j--) {
                    if (t.samePlacement(entries[j])) {
                        t.repeated=true;
                        break;
                    }
                }
            }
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

    // The surface shader already accepts 32 model matrices for instanced props.
    // All canopy parts are opaque or alpha-tested and write depth.
    static final class Batch {
        static final int INSTANCED=1<<30;
        final float[] transforms=new float[16*ConeBatch.CAPACITY];
        int count, slots, triangles;
        Texture leaves;

        boolean append(Tree tree,Matrix4 model) {
            System.arraycopy(tree.transform(model).val,0,transforms,16*count++,16);
            return count==ConeBatch.CAPACITY;
        }

        // Keep batch boundaries fixed even when a repeated depth-writing
        // instance is omitted. This preserves bark, leaf and species ordering.
        boolean submit(Tree tree,Matrix4 model,boolean skip) {
            if (!skip) append(tree,model);
            return ++slots==ConeBatch.CAPACITY;
        }

        void flush(Geometry tree,ShaderProgram shader,boolean shadow,boolean coverage) {
            slots=0;
            if (count==0) return;
            shader.setUniformMatrix4fv("u_cones[0]",transforms,0,16*count);
            for (int j=0;j<tree.parts.size();j++) {
                Geometry.Part p=tree.parts.get(j);
                int mode=16|p.flags|FoliageWind.NEAR|FoliageWind.mode(p.name);
                shader.setUniformi("u_mode",mode|INSTANCED);
                if (shadow) shader.setUniformi("u_cutout",p.flags&1);
                if ((p.flags&1)!=0 && coverage) leaves.bind(0);
                else if (!shadow || (p.flags&1)!=0) p.texture.bind(0);
                p.mesh.bind(shader);
                int indices=p.mesh.getNumIndices();
                Gdx.gl30.glDrawElementsInstanced(GL20.GL_TRIANGLES,indices,
                        GL20.GL_UNSIGNED_SHORT,0,count);
                p.mesh.unbind(shader);
            }
            count=0;
        }
    }

    CloseFoliage() {
        String path=BASE+"placements.drz";
        JsonValue index=AlpinePack.index();
        ByteBuffer extra=index!=null && index.getBoolean("trunks",false)
                ? Geometry.read(AlpinePack.BASE+"trees.drz",0x31525441) : null;
        JsonValue coast=index==null ? null : AlpinePack.index(AlpinePack.RIVIERA);
        ByteBuffer south=coast!=null && coast.getBoolean("trunks",false)
                ? Geometry.read(AlpinePack.RIVIERA+"trees.drz",0x31525441) : null;
        grove=Gdx.files.internal(path).exists() ? new Grove(Geometry.read(path,0x31455254),extra,south) : null;
        trees=new Geometry[grove==null ? 0 : grove.files.length];
        batches=new Batch[trees.length];
        for (int i=0;i<trees.length;i++) {
            batches[i]=new Batch();
            ByteBuffer data=Geometry.read(BASE+grove.files[i],0x31535244);
            trees[i]=new Geometry(BASE,Geometry.prepare(BASE,data,null),textures);
            for (Geometry.Part p:trees[i].parts) batches[i].triangles+=p.mesh.getNumIndices()/3;
        }
        if (grove!=null) for (Tree t:grove.entries) {
            t.bounds(trees[t.species]);
            reach=Math.max(reach,t.radius);
        }
    }

    boolean hasTrees() { return grove!=null; }

    int cardMode(String name) {
        return coverage && (hasFir && FIR.equals(name) || hasPine && PINE.equals(name))
                ? FoliageWind.DETAIL : 0;
    }

    Texture card(String name,Texture original) {
        if (cardMode(name)==0) return original;
        return FIR.equals(name)?fir:pine;
    }

    // Create managed texture chains before any shadow material can be bound.
    // The first sighting of a new species must not stall a moving camera.
    private void warmup() {
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        for (int i=0;i<trees.length;i++) {
            // Each supplied prototype has one distinct cutout material.
            for (Geometry.Part part:trees[i].parts) if ((part.flags&1)!=0) {
                batches[i].leaves=LeafMips.open(BASE+part.name);
                break;
            }
        }
        if (hasFir) fir=LeafMips.open(FIR_DETAIL);
        if (hasPine) pine=LeafMips.open(PINE_DETAIL);
        warmed=true;
    }

    static float projected(float viewportHeight,float verticalFov) {
        return (float)(.5*Math.min(1080,viewportHeight)/Math.tan(Math.toRadians(verticalFov*.5)));
    }

    void configure(LandscapeSettings settings,PerspectiveCamera camera) {
        improved=settings.enabled && hasMeadow;
        coverage=settings.enabled && settings.trees;
        if (coverage && !warmed && grove!=null) warmup();
        if (improved && meadow==null) {
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
            meadow=new MeadowGrass();
        }
        quality=settings.grass;
        focal=projected(camera.viewportHeight,camera.fieldOfView);
        // Both halves of the existing complementary handoff share the same
        // radius. Limit the overlap to projected 8 m crowns spanning 90–111
        // pixels at 1080p to keep dissimilar mesh and card silhouettes solid.
        fadeStart=coverage?Math.max(FADE_START,Math.min(76,focal*8/111)):FADE_START;
        fadeEnd=coverage?Math.max(FADE_END,Math.min(94,focal*8/90)):FADE_END;
    }

    void bindRanges(ShaderProgram shader) {
        shader.setUniformf("u_foliageRange",VergeGrass.FADE_START,VergeGrass.FADE_END,fadeStart,fadeEnd);
    }

    void draw(Camera camera,ShaderProgram shader,WorldStream world) {
        treeInstances=treeDraws=treeTriangles=0;
        grassPatches=grassRoots=grassDraws=grassTriangles=grassPending=0;
        grassBuildNs=grassUploadNs=0;
        if (grove!=null) drawTrees(camera,shader,camera.position,false);
        if (improved) {
            long start=grassProfile?System.nanoTime():0;
            meadow.collect(camera,world,quality,focal);
            long upload=grassProfile?System.nanoTime():0;
            meadow.draw(shader);
            if (grassProfile) {
                grassBuildNs=upload-start;
                grassUploadNs=System.nanoTime()-upload;
            }
            grassPatches=meadow.visible;
            grassRoots=meadow.roots();
            grassDraws=meadow.draws();
            grassTriangles=meadow.triangles();
            grassPending=meadow.pending;
        } else if (hasVerges) {
            if (grass==null) grass=new VergeGrass();
            grass.draw(camera,shader,world);
            grassPatches=grassDraws=grass.draws;
            grassTriangles=grass.triangles;
            grassRoots=grassTriangles/(VergeGrass.PLANES*2*VergeGrass.CLUMPS_PER_ROOT);
        }
    }

    boolean castTrees(Camera light,ShaderProgram shader,Vector3 anchor) {
        boolean visible=drawTrees(light,shader,anchor,true);
        shader.setUniformi("u_cutout",0);
        shader.setUniformi("u_mode",0);
        return visible;
    }

    private boolean drawTrees(Camera camera,ShaderProgram shader,Vector3 eye,boolean shadow) {
        boolean visible=false;
        float distance=shadow?FADE_START:fadeEnd;
        for (int i=grove.start(eye.x-reach-distance);i<grove.entries.length;i++) {
            Tree t=grove.entries[i];
            if (t.x>eye.x+reach+distance) break;
            // Transition is per fragment. Include crowns reaching inside the fade radius.
            float dx=t.x-eye.x, dz=t.z-eye.z, limit=distance+t.radius;
            if (dx*dx+dz*dz>limit*limit || !camera.frustum.boundsInFrustum(
                    t.x,t.y+(t.high+t.low)*.5f,t.z,t.radius,(t.high-t.low)*.5f,t.radius)) continue;
            Batch batch=batches[t.species];
            visible=true;
            boolean skip=!shadow && coverage && t.repeated;
            if (!shadow && !skip) {
                treeInstances++;
                treeTriangles+=batch.triangles;
                if (batch.count==0) treeDraws+=trees[t.species].parts.size();
            }
            if (batch.submit(t,model,skip)) batch.flush(trees[t.species],shader,shadow,coverage);
        }
        for (int i=0;i<batches.length;i++) batches[i].flush(trees[i],shader,shadow,coverage);
        shader.setUniformMatrix("u_model",model.idt());
        return visible;
    }

    @Override public void dispose() {
        if (fir!=null) fir.dispose();
        if (pine!=null) pine.dispose();
        if (grass!=null) grass.dispose();
        if (meadow!=null) meadow.dispose();
        for (Batch b:batches) if (b.leaves!=null) b.leaves.dispose();
        for (Geometry tree:trees) tree.dispose();
        Geometry.releaseTextures(textures);
    }
}
