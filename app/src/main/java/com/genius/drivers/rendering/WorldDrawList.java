package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import java.util.List;

/** Collect the current view once. Keep opaque road order for coplanar markings.
 * Consecutive terrain and cutout draws reuse the same material bindings. */
final class WorldDrawList {
    static final class Entry {
        Geometry.Part part;
        int first,count;
    }

    static final class Pass {
        private Entry[] entries=new Entry[32];
        int size;
        void clear() {
            for (int i=0;i<size;i++) entries[i].part=null;
            size=0;
        }
        Entry get(int i) {return entries[i];}
        void add(Geometry.Part p,WorldRange range) {
            if (entries.length==size) entries=java.util.Arrays.copyOf(entries,size*2);
            Entry e=entries[size];
            if (e==null) entries[size]=e=new Entry();
            e.part=p;
            e.first=range.offset;
            e.count=range.count;
            size++;
        }

        // Stable grouping of common materials, without per-frame collections.
        void group() {
            for (int start=0;start+1<size;start++) {
                Geometry.Part head=entries[start].part;
                for (int j=start+1;j<size;j++) {
                    Entry candidate=entries[j];
                    if (candidate.part.texture!=head.texture || candidate.part.terrain!=head.terrain) continue;
                    if (++start==j) continue;
                    System.arraycopy(entries,start,entries,start+1,j-start);
                    entries[start]=candidate;
                }
            }
        }

        // Refine after sorting. Even an offscreen part can establish the
        // order of two materials elsewhere in the same pass.
        void refine(WorldRange range,Vector3 detailEye) {
            int keep=0;
            for (int i=0;i<size;i++) {
                Entry e=entries[i];
                range.refine(e.part.ranges,e.first,e.count,detailEye);
                if (range.count==0) continue;
                e.first=range.offset;
                e.count=range.count;
                entries[i]=entries[keep];
                entries[keep++]=e;
            }
            for (int i=keep;i<size;i++) entries[i].part=null;
            size=keep;
        }
    }

    final Pass[] passes={new Pass(),new Pass(),new Pass()};
    final WorldRange range=new WorldRange();
    int occluded;

    void collect(List<Geometry> scene,PerspectiveCamera camera,DriveLighting lighting,boolean extended,boolean rear) {
        for (Pass pass:passes) pass.clear();
        occluded=0;
        range.set(camera.combined);
        for (int i=0;i<scene.size();i++) {
            List<Geometry.Part> parts=scene.get(i).parts;
            for (int j=0;j<parts.size();j++) {
                Geometry.Part p=parts.get(j);
                if (!camera.frustum.boundsInFrustum(p.bounds)) continue;
                if (extended && !DriveRenderer.insideDetailRange(camera.position,p.bounds)) continue;
                int total=lighting!=null && lighting.ocean.available() ? p.landIndices : p.mesh.getNumIndices();
                range.select(p.ranges,total);
                if (range.count>0) passes[(p.flags&1)!=0 ? 2 : p.terrain!=null ? 1 : 0].add(p,range);
            }
        }
        if (!rear) {
            if (camera.near<=1 && camera.far>=490 && camera.fieldOfView<90) {
                rejectHidden(passes[0],camera);
                rejectHidden(passes[2],camera);
            }
            passes[1].group();
            passes[2].group();
            for (Pass pass:passes) pass.refine(range,extended ? camera.position : null);
        }
    }

    private void rejectHidden(Pass candidates,PerspectiveCamera camera) {
        Pass ground=passes[1];
        int keep=0;
        for (int i=0;i<candidates.size;i++) {
            Entry e=candidates.entries[i];
            Geometry.Part p=e.part;
            boolean hidden=false;
            if (p.ranges!=null && p.bounds.getWidth()<=126 && p.bounds.getDepth()<=126) {
                for (int g=0;g<ground.size;g++) {
                    TerrainScreen terrain=ground.get(g).part.occluder;
                    if (terrain!=null && terrain.hides(camera.position,camera.direction,p.bounds,1)) {
                        hidden=true;
                        break;
                    }
                }
            }
            if (!hidden) {
                candidates.entries[i]=candidates.entries[keep];
                candidates.entries[keep++]=e;
            }
        }
        for (int i=keep;i<candidates.size;i++) candidates.entries[i].part=null;
        occluded+=candidates.size-keep;
        candidates.size=keep;
    }
}
