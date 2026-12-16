package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;

/** Moving bodywork sampled by both the renderer and the fixed-step force calculation. */
public interface ActiveAero {
    static ActiveAero create(String id) {
        if (ActiveWing.supports(id)) return new ActiveWing();
        if (LaFerrariAero.ID.equals(id)) return new LaFerrariAero();
        return HuayraAero.ID.equals(id) ? new HuayraAero() : null;
    }

    void reset();
    void preview(int stage, float dt);
    void step(DriveCommand command, VehicleState state, float speed, float brake, float dt);
    float cd();

    /** Body coordinates (+Y up, +Z forward). Apply forces and moments in world space. */
    static void apply(DriveCommand command, VehicleState state, float drag, float load, float pitch, float roll) {
        float x = state.qx, y = state.qy, z = state.qz, w = state.qw;
        command.forceX -= 2 * (x*y - w*z) * load + 2 * (x*z + w*y) * drag;
        command.forceY -= (1 - 2 * (x*x + z*z)) * load + 2 * (y*z - w*x) * drag;
        command.forceZ -= 2 * (y*z + w*x) * load + (1 - 2 * (x*x + y*y)) * drag;
        command.torqueX += (1 - 2 * (y*y + z*z)) * pitch + 2 * (x*z + w*y) * roll;
        command.torqueY += 2 * (x*y + w*z) * pitch + 2 * (y*z - w*x) * roll;
        command.torqueZ += 2 * (x*z - w*y) * pitch + (1 - 2 * (x*x + y*y)) * roll;
    }
}
