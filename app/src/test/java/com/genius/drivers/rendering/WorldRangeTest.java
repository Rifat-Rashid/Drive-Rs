package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WorldRangeTest {
    private static final int BLOCK=WorldRange.BLOCK;
    private final WorldRange view=new WorldRange();

    @Test public void trimsBothEndsButNeverSplitsOrReordersTheMiddle() {
        float[] v=new float[9*65535];
        v[0]=-2;
        v[9]=2;
        v[18]=1;
        v[9*65534]=-.5f;
        short[] indices=new short[4*BLOCK+3];
        Arrays.fill(indices,BLOCK,2*BLOCK,(short)65534);
        Arrays.fill(indices,2*BLOCK,3*BLOCK,(short)1);
        Arrays.fill(indices,3*BLOCK,4*BLOCK,(short)2);
        view.set(new Matrix4());
        view.select(WorldRange.bounds(v,indices,false),indices.length);
        assertEquals(BLOCK,view.offset);
        assertEquals(3*BLOCK,view.count);
        // A final incomplete block can straddle the screen with every vertex outside.
        indices[indices.length-1]=1;
        view.select(WorldRange.bounds(v,indices,false),indices.length);
        assertEquals(BLOCK,view.offset);
        assertEquals(3*BLOCK+3,view.count);
    }

    @Test public void rejectsOnlyWhenAllCornersAreOutsideOnePlane() {
        view.set(new Matrix4());
        for (int axis=0;axis<3;axis++) for (int sign:new int[]{-1,1}) {
            float[] v=new float[18];
            v[axis]=sign*2;
            v[9+axis]=sign*3;
            short[] indices=new short[BLOCK+3];
            indices[BLOCK+2]=1;
            view.select(WorldRange.bounds(v,indices,false),indices.length);
            assertEquals(0,view.count);
            v[9+axis]=sign;
            view.select(WorldRange.bounds(v,indices,false),indices.length);
            assertEquals(BLOCK,view.offset);
            assertEquals(3,view.count);
        }
    }

    @Test public void currentTemporalSampleControlsEdgeVisibility() {
        PerspectiveCamera camera=new PerspectiveCamera();
        camera.near=.16f;
        camera.far=DriveRenderer.ENHANCED_FAR;
        camera.fieldOfView=90;
        camera.viewportWidth=camera.viewportHeight=128;
        camera.update(false);
        float[] v=new float[9];
        v[0]=100.2f;
        v[2]=-100;
        float[] box=WorldRange.bounds(v,new short[BLOCK],false);
        view.set(camera.combined);
        view.select(box,BLOCK);
        assertEquals(0,view.count);
        TemporalView temporal=new TemporalView();
        Matrix4 pose=new Matrix4();
        for (int i=0;i<8;i++) {
            temporal.begin(camera,pose,i,128,128);
            view.set(camera.combined);
            view.select(box,BLOCK);
            if (i==2) assertEquals(BLOCK,view.count);
            if (i==5) assertEquals(0,view.count);
            temporal.restore(camera);
        }
    }

    @Test public void reservesWindMotionAndResetsWhenTheNextPartHasNoRanges() {
        view.set(new Matrix4());
        float[] v=new float[9];
        v[0]=1.66f;
        view.select(WorldRange.bounds(v,new short[3],true),3);
        assertEquals(3,view.count);
        view.select(WorldRange.bounds(v,new short[3],false),3);
        assertEquals(0,view.count);
        view.select(null,15);
        assertEquals(0,view.offset);
        assertEquals(15,view.count);
    }

    @Test public void refinementStaysInsideCoarseSelectionAndKeepsInteriorGaps() {
        int step=WorldRange.FINE;
        float[] v=new float[18];
        v[0]=-2;
        short[] indices=new short[2*BLOCK+step+3];
        Arrays.fill(indices,BLOCK+step,BLOCK+2*step,(short)1);
        indices[indices.length-1]=1;
        view.set(new Matrix4());
        float[] bounds=WorldRange.bounds(v,indices,false);
        view.select(bounds,indices.length);
        assertEquals(BLOCK,view.offset);
        assertEquals(BLOCK+step+3,view.count);
        view.refine(bounds,view.offset,view.count,null);
        assertEquals(BLOCK+step,view.offset);
        assertEquals(BLOCK+3,view.count);
        // Removing the one visible vertex in the partial tail leaves
        // exactly the second fine block of the middle coarse block.
        indices[indices.length-1]=0;
        bounds=WorldRange.bounds(v,indices,false);
        view.select(bounds,indices.length);
        view.refine(bounds,view.offset,view.count,null);
        assertEquals(BLOCK+step,view.offset);
        assertEquals(step,view.count);
        view.refine(bounds,indices.length,0,null);
        assertEquals(0,view.count);
    }

    @Test public void detailDistanceOnlyAppliesToExtendedViewsAndReservesWind() {
        view.set(new Matrix4().setToScaling(.001f,.001f,.001f));
        Vector3 eye=new Vector3(100,0,0);
        float[] v=new float[9];
        v[0]=756.5f;
        float[] bounds=WorldRange.bounds(v,new short[3],false);
        view.select(bounds,3);
        assertEquals(3,view.count);
        view.refine(bounds,0,3,null);
        assertEquals(3,view.count);
        view.refine(bounds,0,3,eye);
        assertEquals(0,view.count);
        view.refine(WorldRange.bounds(v,new short[3],true),0,3,eye);
        assertEquals(3,view.count);
        v[0]=752;
        view.refine(WorldRange.bounds(v,new short[3],false),0,3,eye);
        assertEquals(3,view.count);
    }

    @Test public void longTrianglesCrossingDetailSphereSurviveAllCornersOutside() {
        view.set(new Matrix4().setToScaling(.001f,.001f,.001f));
        float[] v=new float[27];
        v[0]=-700;
        v[9]=700;
        v[19]=700;
        float[] bounds=WorldRange.bounds(v,new short[]{0,1,2},false);
        view.refine(bounds,0,3,new Vector3());
        assertEquals(3,view.count);
    }

    @Test public void passCompactionRetainsOrderAndResetsForTheNextCamera() {
        WorldDrawList.Pass pass=new WorldDrawList.Pass();
        Geometry.Part moving=new Geometry.Part(),far=new Geometry.Part(),near=new Geometry.Part();
        float[] v=new float[9];
        v[0]=800;
        far.ranges=WorldRange.bounds(v,new short[3],false);
        v[0]=100;
        near.ranges=WorldRange.bounds(v,new short[3],false);
        view.set(new Matrix4().setToScaling(.001f,.001f,.001f));
        for (Vector3 eye:new Vector3[]{new Vector3(),null}) {
            pass.clear();
            for (Geometry.Part p:new Geometry.Part[]{far,moving,far,near,far}) {
                view.select(p.ranges,3);
                pass.add(p,view);
            }
            pass.refine(view,eye);
            assertEquals(eye==null ? 5 : 2,pass.size);
            assertSame(moving,pass.get(eye==null ? 1 : 0).part);
            assertSame(near,pass.get(eye==null ? 3 : 1).part);
            for (int i=0;i<pass.size;i++) {
                assertEquals(0,pass.get(i).first);
                assertEquals(3,pass.get(i).count);
            }
        }
    }
}
