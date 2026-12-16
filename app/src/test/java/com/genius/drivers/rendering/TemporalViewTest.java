package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TemporalViewTest {
    private static final int WIDTH=1920, HEIGHT=1080;
    private final TemporalView temporal=new TemporalView();
    private final PerspectiveCamera camera=new PerspectiveCamera();
    private final Matrix4 car=new Matrix4().setToTranslation(1,0,-6);

    public TemporalViewTest() {
        camera.near=.16f;
        camera.far=DriveRenderer.ENHANCED_FAR;
        camera.fieldOfView=62;
        camera.viewportWidth=WIDTH;
        camera.viewportHeight=HEIGHT;
        camera.position.set(0,1,0);
    }

    private boolean frame(int number) {
        camera.update(false);
        boolean valid=temporal.begin(camera,car,number,WIDTH,HEIGHT);
        temporal.restore(camera);
        return valid;
    }

    @Test public void jitterCoversEightCenteredSubpixelsAndLeavesTheLogicalViewIntact() {
        camera.update(false);
        Matrix4 stable=camera.combined.cpy(), inverse=camera.invProjectionView.cpy();
        Vector3 point=new Vector3(1,1,-5);
        Vector3 center=point.cpy().prj(stable);
        float x=0,y=0;
        int columns=0, rows=0;
        for (int i=0;i<8;i++) {
            assertEquals(i>0,temporal.begin(camera,car,i,WIDTH,HEIGHT));
            Vector3 raster=point.cpy().prj(camera.combined);
            float dx=(raster.x-center.x)*WIDTH*.5f, dy=(raster.y-center.y)*HEIGHT*.5f;
            assertTrue(Math.abs(dx)<.5f && Math.abs(dy)<.5f);
            columns|=1<<(int)((dx+.5f)*8);
            rows|=1<<(int)((dy+.5f)*8);
            x+=dx;
            y+=dy;
            assertArrayEquals(inverse.val,camera.invProjectionView.val,0);
            temporal.restore(camera);
            assertArrayEquals(stable.val,camera.combined.val,0);
        }
        assertEquals(255,columns);
        assertEquals(255,rows);
        assertEquals(0,x,.0005f);
        assertEquals(0,y,.0005f);
    }

    @Test public void reprojectsWorldAndRotatingChassisIntoTheirOwnPriorClips() {
        assertFalse(frame(30));
        Vector3 world=new Vector3(1,2,-13), panel=new Vector3(.65f,.72f,1.1f);
        Vector3 expectedWorld=world.cpy().prj(camera.combined);
        Vector3 expectedCar=panel.cpy().mul(car).prj(camera.combined);
        camera.position.add(.24f,.03f,-.9f);
        camera.direction.rotate(Vector3.Y,-7f);
        camera.fieldOfView+=1.2f;
        car.setToTranslation(1.4f,.05f,-7).rotate(Vector3.Y,16);
        assertTrue(frame(31));
        Vector3 eyeWorld=world.cpy().mul(camera.view);
        Vector3 eyePanel=panel.cpy().mul(car).mul(camera.view);
        assertTrue(expectedWorld.epsilonEquals(eyeWorld.prj(temporal.previous),.00001f));
        assertTrue(expectedCar.epsilonEquals(eyePanel.cpy().prj(temporal.previousCar),.00001f));
        assertFalse(expectedCar.epsilonEquals(eyePanel.prj(temporal.previous),.01f));
    }

    @Test public void motionlessProjectionDoesNotDriftAtTheEdgeOfTheMap() {
        camera.position.set(-3900,502,2850);
        camera.direction.set(.5f,-.3f,-.7f).nor();
        camera.normalizeUp();
        car.setToTranslation(-3897,500,2846).rotate(Vector3.Y,-34);
        assertFalse(frame(40));
        assertTrue(frame(41));
        Vector3 sample=new Vector3(.5f,-.25f,-4);
        Vector3 stable=sample.cpy().prj(camera.projection);
        assertTrue(stable.epsilonEquals(sample.cpy().prj(temporal.previous),.000001f));
        assertTrue(stable.epsilonEquals(sample.cpy().prj(temporal.previousCar),.000001f));
    }

    @Test public void rejectsSkippedFramesExplicitResetsCutsAndTeleports() {
        assertFalse(frame(0));
        assertTrue(frame(1));
        assertFalse(frame(3));
        assertTrue(frame(4));
        temporal.invalidate();
        assertFalse(frame(5));
        camera.position.x+=12;
        assertFalse(frame(6));
        car.translate(0,0,25);
        assertFalse(frame(7));
        camera.direction.rotate(Vector3.Y,45);
        assertFalse(frame(8));
        camera.fieldOfView=89;
        assertFalse(frame(9));
        camera.far=300;
        assertFalse(frame(10));
        camera.near=.2f;
        assertFalse(frame(11));
        assertTrue(frame(12));
    }

    @Test public void capsTheShortEdgeWithoutUpscalingSmallSurfaces() {
        assertEquals(2400,EnhancedPost.scaled(3200,1440));
        assertEquals(1080,EnhancedPost.scaled(1440,1440));
        assertEquals(1920,EnhancedPost.scaled(1920,1080));
        assertEquals(720,EnhancedPost.scaled(720,720));
        assertEquals(1,EnhancedPost.scaled(0,0));
    }
}
