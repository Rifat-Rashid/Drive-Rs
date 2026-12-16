package com.genius.drivers.ui;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class HomeCameraTest {
    private static final float STEP = 1f / 60f;
    private static final float EPS = .00001f;
    private final HomeCamera orbit = new HomeCamera();
    private final VehicleState car = new VehicleState(4);
    private final View view = new View();

    // Skip native matrix multiplication in this JVM test.
    private static final class View extends PerspectiveCamera {
        int updates;
        View() { viewportWidth = 1280; viewportHeight = 720; }
        @Override public void update() { updates++; }
    }

    private void pose(float yaw, float pitch, float distance) {
        Vector3 relative = new Vector3(car.x, car.y, -car.z).sub(view.position);
        assertEquals(distance, relative.dot(view.direction), EPS);
        assertEquals(-.16f, relative.dot(view.up), EPS);
        assertEquals(0f, relative.dot(view.direction.cpy().crs(view.up)), EPS);
        assertEquals(1f, view.direction.len(), EPS);
        assertEquals(1f, view.up.len(), EPS);
        assertEquals(0f, view.direction.dot(view.up), EPS);
        assertEquals(yaw, Math.toDegrees(Math.atan2(view.direction.x, -view.direction.z)), .0001);
        assertEquals(pitch, Math.toDegrees(Math.asin(-view.direction.y)), .0001);
    }

    @Test public void entranceFollowsVehicleAndSettlesAtFixedRadius() {
        car.x = 5;
        car.y = .6f;
        car.z = -8;
        orbit.update(view, car, 3.5f, .05f, false);
        pose(-160, 1, 18);
        orbit.update(view, car, 3.5f, .1f, false);
        pose(-160, 1, 4);
        car.z += 10;
        orbit.update(view, car, 6.4f, STEP, false);
        pose(-160, 1, 4);
        assertEquals(3, view.updates);
    }

    @Test public void verticalFramingStaysConstantOnWideScreens() {
        car.y = .6f;
        orbit.update(view, car, 4, .1f, false);
        assertEquals(55, view.fieldOfView, EPS);
        view.viewportWidth = 2424;
        view.viewportHeight = 1080;
        orbit.update(view, car, 4, STEP, false);
        assertEquals(55, view.fieldOfView, EPS);
        pose(-160, 1, 4);
        view.viewportWidth = 1440;
        orbit.update(view, car, 4, STEP, false);
        assertEquals(58.333333f, view.fieldOfView, EPS);
    }

    @Test public void dragPersistsAfterReleaseAndResetClearsVelocity() {
        car.y = .6f;
        orbit.move(view, car, .1f, STEP, true, 300, 300);
        pose(-160, 1, 4);
        orbit.move(view, car, STEP, STEP, true, 400, 350);
        pose(-156, 3, 4);
        orbit.update(view, car, 4, STEP, false);
        pose(-152.66667f, 4.666667f, 4);
        orbit.reset();
        orbit.move(view, car, .1f, STEP, true, 900, 30);
        pose(-160, 1, 4);
    }

    @Test public void poleAndFloorClampsKeepBothAxesUsable() {
        orbit.move(view, car, .1f, STEP, true, 10, 0);
        assertEquals(.4f, view.position.y, EPS);
        orbit.move(view, car, .1f, .05f, true, 10, 800);
        assertEquals(-1, view.direction.y, EPS);
        assertEquals(1f, view.up.len(), EPS);
        assertEquals(0f, view.direction.dot(view.up), EPS);
        car.y = .6f;
        orbit.move(view, car, .1f, .05f, true, 10, 0);
        pose(-160, 1, 4);
    }
}
