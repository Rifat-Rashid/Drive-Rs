package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;

/**
 * LaFerrari coupe. The quoted 90/360 kgf at 200 km/h cover the entire car,
 * including the diffusers, so its profile disables the linear chassis load.
 * Travel, response, drag and transition thresholds are game estimates.
 */
public final class LaFerrariAero implements ActiveAero {
    public static final String ID = "LaFerrari";
    private static final float REFERENCE = 200f / 3.6f;
    private static final float HALF_RHO_AREA = .5f * 1.225f * 1.91f;
    private float stroke;

    public void reset() { stroke = 0; }

    public float extension() { return stroke * stroke * (3 - 2 * stroke); }

    private void move(float target, float dt) {
        float delta = target - stroke;
        stroke += Math.min(dt / .30f, Math.max(-dt / .55f, delta));
    }

    public void preview(int stage, float dt) {
        if (stage < 0 || stage > 2) throw new IllegalArgumentException("Invalid spoiler stage");
        if (dt > 0) move(.5f * stage, dt);
    }

    public float cd() { return .30f + .055f * extension(); }

    private static float unit(float v) { return Math.min(1, Math.max(0, v)); }

    public void step(DriveCommand command, VehicleState s, float speed, float brake, float dt) {
        if (!(dt > 0) || !Float.isFinite(speed)) return;
        // Angular velocity projected onto the local up axis. Estimate lateral
        // acceleration only in contact, preserving symmetry through both turns.
        float yaw = 2 * (s.qx*s.qy - s.qw*s.qz) * s.wx
                + (1 - 2 * (s.qx*s.qx + s.qz*s.qz)) * s.wy
                + 2 * (s.qy*s.qz + s.qw*s.qx) * s.wz;
        boolean contact = false;
        for (boolean wheel : s.grounded) contact |= wheel;
        float turn = contact ? unit((Math.abs(speed * yaw) - 1.5f) / 6.5f) : 0;
        float stop = unit((brake - .12f) / .65f);
        move(unit((speed - 15) / 14) * Math.max(turn, stop), dt);
        float speedRatio = Math.max(0, speed) / REFERENCE;
        float load = (90 + 270 * extension()) * 9.80665f * speedRatio * speedRatio;
        float drag = HALF_RHO_AREA * cd() * speed * Math.abs(speed);
        ActiveAero.apply(command, s, drag, load, 0, 0);
    }
}
