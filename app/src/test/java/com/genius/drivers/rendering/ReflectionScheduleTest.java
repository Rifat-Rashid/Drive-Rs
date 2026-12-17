package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ReflectionScheduleTest {
    private final ReflectionSchedule schedule=new ReflectionSchedule();
    private final PerspectiveCamera camera=new PerspectiveCamera();
    private final PuddlePlane plane=new PuddlePlane();
    private final Vector3 eye=camera.position;

    private void tick() {
        schedule.begin(1f/60,0);
        schedule.end();
    }

    @Test public void stationaryCapturesAreBoundedAndMotionRestoresFullRate() {
        for (int i=0;i<6;i++) {
            tick();
            assertTrue(schedule.face(eye,true,true,false));
        }
        assertTrue(schedule.road(camera,plane,plane,true,true,false));
        int faces=0,roads=0;
        for (int i=0;i<60;i++) {
            tick();
            if (schedule.face(eye,true,false,false)) faces++;
            if (schedule.road(camera,plane,plane,true,false,false)) roads++;
        }
        assertEquals(10,faces);
        assertEquals(10,roads);
        for (int i=0;i<60;i++) {
            tick();
            eye.x+=.35f;
            assertTrue(schedule.face(eye,false,false,false));
            assertTrue(schedule.road(camera,plane,plane,false,false,false));
        }
    }

    @Test public void roadTracksAccumulatedCameraMotionAndCutsEvenAtRest() {
        tick();
        assertTrue(schedule.road(camera,plane,plane,true,true,false));
        tick();
        eye.x+=.045f;
        assertFalse(schedule.road(camera,plane,plane,true,false,false));
        tick();
        eye.x+=.045f;
        assertTrue(schedule.road(camera,plane,plane,true,false,false));
        camera.direction.set(Vector3.X);
        assertTrue(schedule.road(camera,plane,plane,true,false,false));
        camera.viewportWidth++;
        assertTrue(schedule.road(camera,plane,plane,true,false,false));
        PuddlePlane grade=new PuddlePlane();
        grade.normal.set(Vector3.Y);
        assertTrue(schedule.road(camera,plane,grade,true,false,false));
        assertTrue(schedule.road(camera,plane,plane,true,true,false));
    }

    @Test public void passingTrafficUsesRenderCoordinatesAndDoesNotFreezeAtRest() {
        eye.z=-1400;
        VehicleState actor=new VehicleState(4);
        actor.z=1410;
        actor.vx=8;
        for (int i=0;i<5;i++) {
            schedule.begin(1f/60,0);
            schedule.actor(actor,eye);
            schedule.end();
            assertTrue(schedule.road(camera,plane,plane,true,false,false));
            assertTrue(schedule.face(eye,true,false,false));
        }
        tick();
        assertTrue(schedule.road(camera,plane,plane,true,false,false));
        tick();
        assertFalse(schedule.road(camera,plane,plane,true,false,false));
        schedule.begin(0,1);
        schedule.end();
        assertTrue(schedule.road(camera,plane,plane,true,false,false));
    }

    private static Geometry tile(float x) {
        Geometry tile=new Geometry("",new Geometry.Upload(),null);
        Geometry.Part part=new Geometry.Part();
        part.bounds.inf().ext(x,-1,-1).ext(x+1,1,1);
        tile.parts.add(part);
        return tile;
    }

    private static OrthographicCamera view(float edge) {
        OrthographicCamera view=new OrthographicCamera();
        view.frustum.planes[0].set(-1,0,0,edge);
        return view;
    }

    @Test public void streamingInvalidatesOnlyAffectedViewsIncludingPreviousSweep() {
        LightingScene tiles=new LightingScene();
        OrthographicCamera near=view(28),far=view(112),road=view(75);
        Geometry local=tile(1), horizon=tile(500), outer=tile(90), previous=tile(134);
        Vector3 last=new Vector3(10,0,0);
        assertEquals(LightingScene.ALL,tiles.sync(Collections.singletonList(local),near,far,road,eye,last));
        assertEquals(0,tiles.sync(Arrays.asList(local,horizon),near,far,road,eye,last));
        assertTrue(tiles.visible(0,near));
        assertFalse(tiles.visible(1,far));
        int outerMask=LightingScene.FAR|LightingScene.CUBE;
        assertEquals(outerMask,tiles.sync(Arrays.asList(local,outer),near,far,road,eye,last));
        assertEquals(outerMask,tiles.sync(Collections.singletonList(local),near,far,road,eye,last));
        assertEquals(LightingScene.CUBE,tiles.sync(Arrays.asList(local,previous),near,far,road,eye,last));
        assertEquals(LightingScene.ALL,tiles.sync(Arrays.asList(previous,local),near,far,road,eye,last));
        tiles.clear();
        assertEquals(LightingScene.ALL,tiles.sync(Collections.singletonList(local),near,far,road,eye,last));
    }
}
