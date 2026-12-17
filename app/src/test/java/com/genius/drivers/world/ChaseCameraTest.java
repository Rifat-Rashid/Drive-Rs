package com.genius.drivers.world;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public final class ChaseCameraTest {
    private static final float MARGIN = .24f;
    private final VehicleState car = new VehicleState(4);
    private final Vector3 end = new Vector3();

    @Test public void wallShortensOnlyTheRequestedOrbit() {
        car.x = 100;
        car.y = 25;
        car.z = -30;
        // Render +Z is simulation -Z. This orbit aims the eye towards the
        // opposite side of a wall 2.3 metres to the left of the vehicle.
        Vector3 eye = new Vector3(96, 26, 28);
        float length = DriveView.cameraSegment(end, eye, car, MARGIN);
        assertEquals(Math.sqrt(21), length, 1e-5);
        assertEquals(car.z + 2 * (1 + MARGIN / length), end.z, 1e-5);
        assertEquals(car.y + 1 + MARGIN / length, end.y, 1e-5);
        assertEquals(car.x - 4 * (1 + MARGIN / length), end.x, 1e-5);
        float hit = length * 2.3f / 4;
        assertTrue(DriveView.retract(eye, car, length, MARGIN, hit));
        assertTrue(eye.x > car.x - 2.3f);
        Vector3 boom = eye.sub(100, 25, 30);
        assertEquals(hit - MARGIN, boom.len(), 1e-5);
        assertTrue(boom.nor().epsilonEquals(new Vector3(-4, 1, -2).nor(), 1e-5f));
        assertEquals((1 << 0) | (1 << 9) | (1 << 15), DriveView.CAMERA_SOLIDS);
    }

    @Test public void clearRoadLeavesLowChasePositionUnchanged() {
        Vector3 eye = new Vector3(0, .35f, 4);
        Vector3 requested = eye.cpy();
        float length = DriveView.cameraSegment(end, eye, car, MARGIN);
        assertTrue(end.y > 0);
        assertTrue(end.z < -4);
        for (float hit : new float[]{Float.NaN, Float.POSITIVE_INFINITY, 0, length + MARGIN}) {
            assertFalse(DriveView.retract(eye, car, length, MARGIN, hit));
            assertEquals(requested, eye);
        }
    }

    @Test public void shortContactsAndCoincidentTargetsCannotReverseTheView() {
        Vector3 eye = new Vector3(0, 0, 4);
        assertTrue(DriveView.retract(eye, car, 4, MARGIN, .1f));
        assertTrue(eye.z > 0 && eye.z < .1f);
        eye.setZero();
        assertEquals(0, DriveView.cameraSegment(end, eye, car, MARGIN), 0);
        assertFalse(DriveView.retract(eye, car, 0, MARGIN, .1f));
        assertTrue(eye.isZero());
    }

    @Test public void risingGroundAndOverheadDecksConstrainBothDirections() {
        for (float y : new float[]{-1, 2}) {
            Vector3 eye = new Vector3(0, y, -4);
            float length = DriveView.cameraSegment(end, eye, car, MARGIN);
            assertTrue(DriveView.retract(eye, car, length, MARGIN, length / 2));
            assertTrue(eye.y / y > 0 && eye.y / y < .5f);
            assertEquals(eye.y / y, eye.z / -4, 1e-6);
        }
    }
}
