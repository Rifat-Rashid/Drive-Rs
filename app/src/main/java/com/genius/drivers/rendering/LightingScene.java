package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import java.util.ArrayList;
import java.util.List;

/** Only streamed tiles touching a cached view can change its contents.
 * Bounds come from immutable world-space vertices and survive GPU eviction. */
final class LightingScene {
    static final int NEAR=1, FAR=2, CUBE=4, ROAD=8, ALL=15;
    private final ArrayList<Geometry> previous=new ArrayList<>();
    private final ArrayList<BoundingBox> bounds=new ArrayList<>();

    void clear() { previous.clear(); }

    boolean visible(int index, Camera camera) {
        return camera.frustum.boundsInFrustum(bounds.get(index));
    }

    int sync(List<Geometry> scene,Camera near,Camera far,Camera road,Vector3 center,Vector3 last) {
        if (previous.equals(scene)) return 0;
        int dirty=0, retained=-1;
        for (int i=0;i<previous.size();i++) {
            Geometry tile=previous.get(i);
            int index=scene.indexOf(tile);
            if (index<0) dirty|=affected(tile,near,far,road,center,last);
            else {
                // Coplanar surfaces can depend on submission order.
                if (index<retained) dirty=ALL;
                retained=index;
            }
        }
        for (int i=0;i<scene.size();i++) {
            Geometry tile=scene.get(i);
            if (!previous.contains(tile)) dirty|=affected(tile,near,far,road,center,last);
            if (i==bounds.size()) bounds.add(new BoundingBox());
            BoundingBox box=bounds.get(i).inf();
            for (int j=0;j<tile.parts.size();j++) box.ext(tile.parts.get(j).bounds);
        }
        previous.clear();
        previous.addAll(scene);
        return dirty;
    }

    private static int affected(Geometry tile, Camera near, Camera far, Camera road,
                                Vector3 center, Vector3 last) {
        int dirty=0;
        for (int j=0;j<tile.parts.size();j++) {
            Geometry.Part part=tile.parts.get(j);
            if ((part.flags&2)!=0) continue;
            BoundingBox box=part.bounds;
            if (near.frustum.boundsInFrustum(box)) dirty|=NEAR;
            if (far.frustum.boundsInFrustum(box)) dirty|=FAR;
            if (road.frustum.boundsInFrustum(box)) dirty|=ROAD;
            // A partial sweep contains faces from two different origins.
            if (insideCube(box,center) || insideCube(box,last)) dirty|=CUBE;
            if (dirty==ALL) break;
        }
        return dirty;
    }

    private static boolean insideCube(BoundingBox box,Vector3 center) {
        // Each face has a 90-degree field of view. Pad for wind and roundoff.
        float r=DriveLighting.CUBE_FAR+1;
        return box.max.x>=center.x-r && box.min.x<=center.x+r
                && box.max.y>=center.y-r && box.min.y<=center.y+r
                && box.max.z>=center.z-r && box.min.z<=center.z+r;
    }
}
