package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.Coordinates;

/** Home screen orbit, centred on the parked vehicle's transform in the hangar. */
public final class HomeCamera {
    private static final float RADIUS = 4f;
    private static final float HEIGHT = .16f;
    private static final float RESPONSE = 10f;
    private static final float MIN_Y = .5f - .1f; // The hangar floor is the local origin.
    private float yaw, pitch, yawRate, pitchRate, distance;
    private int previousX, previousY;
    private boolean dragging;

    public HomeCamera() {
        reset();
    }

    public void reset() {
        yaw = -160f;
        pitch = 0;
        yawRate = pitchRate = 0;
        distance = 32f;
        dragging = false;
    }

    /** The home orbit has a fixed radius for every car. The shared garage caller supplies length. */
    public void update(PerspectiveCamera camera, VehicleState state, float length, float delta, boolean allowTouch) {
        boolean held = allowTouch && Gdx.input.isTouched(0);
        int x = held ? Gdx.input.getX(0) : 0;
        int y = held ? Gdx.input.getY(0) : 0;
        move(camera, state, delta, delta, held, x, y);
    }

    void move(PerspectiveCamera camera, VehicleState state, float delta, float smoothDelta,
              boolean held, int x, int y) {
        if (held && dragging) {
            float gain = .002f * smoothDelta * 60f;
            yawRate += (x - previousX) * 20f * gain;
            // Screen Y increases downwards in the Android input frame.
            pitchRate += (y - previousY) * 20f * gain;
        }
        dragging = held;
        previousX = x;
        previousY = y;

        yaw += yawRate;
        pitch += pitchRate;
        if (pitch < -360) pitch += 360;
        else if (pitch > 360) pitch -= 360;
        pitch = Math.max(1f, Math.min(90f, pitch));

        float blend = Math.max(0f, Math.min(1f, RESPONSE * delta));
        // The animated distance target stays beyond the home camera's maximum.
        distance += (RADIUS - distance) * blend;
        yawRate += (0f - yawRate) * blend;
        pitchRate += (0f - pitchRate) * blend;

        double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
        float sa = (float)Math.sin(a), ca = (float)Math.cos(a);
        float sb = (float)Math.sin(b), cb = (float)Math.cos(b);
        // Construct both axes so orbiting directly overhead retains the heading.
        Coordinates.vector(camera.direction, sa * cb, -sb, ca * cb);
        Coordinates.vector(camera.up, sa * sb, cb, ca * sb);
        Coordinates.vector(camera.position, state.x, state.y, state.z)
                .mulAdd(camera.up, HEIGHT).mulAdd(camera.direction, -distance);
        camera.position.y = Math.max(MIN_Y, camera.position.y);
        float aspect = camera.viewportWidth / camera.viewportHeight;
        float scale = aspect > 1.5f ? 1.1f : .5f * (1f + (16f/9f) / aspect);
        camera.fieldOfView = 50f * scale;
        camera.update();
    }
}
