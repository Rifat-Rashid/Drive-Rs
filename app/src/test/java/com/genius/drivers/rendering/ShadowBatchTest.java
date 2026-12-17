package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ShadowBatchTest {
    private final OrthographicCamera camera=new OrthographicCamera();
    private final Geometry.Part car=new Geometry.Part(), wheel=new Geometry.Part();
    private final Matrix4 pose=new Matrix4();
    private final ShadowBatch batch=new ShadowBatch();

    public ShadowBatchTest() {
        car.bounds.ext(-1,-.5f,-3).ext(1,1,2.5f);
        wheel.bounds.ext(-.2f,-.36f,-.36f).ext(.2f,.36f,.36f);
    }

    private boolean frame(boolean dirty,Geometry.Part... parts) {
        batch.begin(camera,dirty);
        for (Geometry.Part part:parts) batch.add(part,pose);
        return batch.update(camera);
    }

    @Test public void jitterIsRelativeToTheLastDrawAndCannotAccumulate() {
        assertTrue(frame(false,car));
        pose.translate(0,.0003f,0);
        assertFalse(frame(false,car));
        pose.translate(0,.0003f,0);
        assertTrue(frame(false,car));
        camera.position.x+=.0003f;
        assertFalse(frame(false,car));
        camera.position.x+=.0003f;
        assertTrue(frame(false,car));
    }

    @Test public void aNewTargetDifferentSunOrChangedVisibilityAlwaysRedraws() {
        assertTrue(frame(false,car,wheel));
        assertFalse(frame(false,car,wheel));
        assertTrue(frame(true,car,wheel));
        camera.direction.rotate(Vector3.Y,.01f);
        assertTrue(frame(false,car,wheel));
        camera.up.rotate(Vector3.Z,.01f);
        assertTrue(frame(false,car,wheel));
        assertTrue(frame(false,wheel,car));
        assertTrue(frame(false,wheel));
        assertTrue(frame(false,car));
        assertTrue(frame(false,car,wheel));
        assertTrue(frame(false));
        assertFalse(frame(false));
    }

    @Test public void eachCasterUsesItsOwnTransformAndBounds() {
        assertTrue(frame(false,car,wheel));
        pose.rotate(Vector3.Y,.02f);
        assertFalse(ShadowBatch.stable(car.bounds,new Matrix4(),pose));
        assertTrue(ShadowBatch.stable(wheel.bounds,new Matrix4(),pose));
        assertFalse(ShadowBatch.stable(wheel.bounds,new Matrix4(),pose.scale(1,.95f,1)));
        assertFalse(ShadowBatch.stable(car.bounds,new Matrix4(),pose.setToTranslation(.0004f,.0004f,0)));
        batch.begin(camera,false);
        batch.add(car,pose.idt());
        batch.add(wheel,pose.rotate(Vector3.X,45));
        assertTrue(batch.update(camera));
        batch.begin(camera,false);
        batch.add(car,pose.idt());
        batch.add(wheel,pose.rotate(Vector3.X,45));
        assertFalse(batch.update(camera));
    }

    @Test public void focusedTileMatchesReceiverCoordinatesAndPreservesDepth() {
        // Project the same vertices on both sides of the map origin and at a
        // coastline-sized offset. Only the light-space X and Y may change.
        Matrix4 broad=new Matrix4(),focused=new Matrix4();
        for (float x:new float[]{0,-3812.8f,4650}) {
            broad.setToOrtho(-31,31,-14,14,1,288)
                    .rotate(Vector3.X,18).rotate(Vector3.Y,37).translate(-x,-10,2148);
            DriveLighting.focus(focused,broad);
            for (float z:new float[]{-2.8f,0,2.8f}) {
                Vector3 point=new Vector3(x+.84f,10.6f,-2148+z);
                Vector3 wide=point.cpy().prj(broad);
                Vector3 close=point.cpy().prj(focused);
                assertEquals(wide.x*DriveLighting.FOCUS_X,close.x,.0003f);
                assertEquals(wide.y*DriveLighting.FOCUS_Y,close.y,.0003f);
                assertEquals(wide.z,close.z,0);
                assertTrue(Math.max(Math.abs(close.x),Math.abs(close.y))<.98f);
            }
        }
    }

    @Test public void contactBoundsFollowTransformedMeshesAndReleaseAbsentTraffic() {
        BoundingBox box=new BoundingBox();
        batch.begin(camera,false);
        batch.add(car,pose.setToTranslation(-4,0,5).rotate(Vector3.Y,90));
        batch.add(wheel,pose.setToTranslation(6,1,0));
        assertTrue(batch.update(camera));
        batch.bounds(box);
        assertEquals(-7,box.min.x,.00001f);
        assertEquals(6.2f,box.max.x,.00001f);
        assertEquals(-.36f,box.min.z,.00001f);
        assertEquals(6,box.max.z,.00001f);
        assertTrue(frame(false,wheel));
        batch.bounds(box);
        assertEquals(5.8f,box.min.x,.00001f);
        assertTrue(frame(false));
        assertTrue(batch.empty());
        batch.bounds(box);
        assertFalse(box.isValid());
    }
}
