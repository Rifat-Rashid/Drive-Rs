package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;

import java.util.Arrays;

/**
 * Road Huayra. The four independently moving surfaces, increased incidence on the
 * inside of a bend (+10 degrees) and rear airbrake are based on the road car.
 * The deployment curves, response rates and force coefficients are game tuning.
 */
public final class HuayraAero implements ActiveAero {
    public static final String ID = "PaganiHuayra";
    private static final float HALF_RHO_AREA = .5f * 1.225f * 1.92f;
    private static final float ON = 50 * .44704f;
    private final float[] angles = new float[4]; // front left/right, rear left/right
    private float turn;

    public void reset() {
        Arrays.fill(angles, 0);
        turn = 0;
    }

    public float degrees(int corner) { return angles[corner]; }

    private static float unit(float v) { return Math.max(0, Math.min(1, v)); }

    private void approach(int i, float target, float dt) {
        float delta = target - angles[i];
        float travel = dt * (delta > 0 ? 105 : 74);
        angles[i] += Math.max(-travel, Math.min(travel, delta));
    }

    public void preview(int stage, float dt) {
        if (stage < 0 || stage > 2) throw new IllegalArgumentException("Invalid flap stage");
        if (!(dt > 0)) return;
        for (int i = 0; i < angles.length; i++) {
            float target = stage == 0 ? 0 : stage == 1 ? (i < 2 ? 21 : 23) : (i < 2 ? 3 : 35);
            approach(i, target, dt);
        }
    }

    public float cd() {
        float front = (angles[0] + angles[1]) / 42;
        float rear = (angles[2] + angles[3]) / 70;
        return .31f + .012f * front + .048f * rear * rear;
    }

    public void step(DriveCommand command, VehicleState s, float speed, float brake, float dt) {
        if (!(dt > 0) || !Float.isFinite(speed)) return;
        // Local yaw rate times forward speed estimates lateral acceleration without
        // a one-frame steering spike when the car is countersteering or airborne.
        float yaw = 2 * (s.qx*s.qy - s.qw*s.qz) * s.wx
                + (1 - 2 * (s.qx*s.qx + s.qz*s.qz)) * s.wy
                + 2 * (s.qy*s.qz + s.qw*s.qx) * s.wz;
        float lateral = speed * yaw;
        boolean grounded = false;
        for (boolean contact : s.grounded) grounded |= contact;
        float demand = grounded ? Math.copySign(unit((Math.abs(lateral) - 1) / 6), lateral) : 0;
        turn += (demand - turn) * unit(9 * dt);
        float active = unit((speed - ON) / 7);
        float pace = unit((speed - ON) / 46);
        float stop = unit((brake - .1f) / .8f);
        float front = (3 + 8 * pace) * (1 - .8f * stop);
        float rear = (4 + 9 * pace) * (1 - stop) + 35 * stop;
        for (int side = 0; side < 2; side++) {
            float inside = 10 * Math.max(0, side == 0 ? -turn : turn);
            approach(side, active * (front + inside), dt);
            approach(side + 2, active * (rear + inside * (1 - stop)), dt);
        }
        // BodyControl supplies the base chassis load. Add just the flap loads and
        // their moments about the centre of mass (44/56, 2.795 m wheelbase).
        float pressure = HALF_RHO_AREA * speed * speed;
        float scale = speed > 0 ? pressure : 0;
        float f = scale * .00080f, r = scale * .00105f;
        float fore = f * (angles[0] + angles[1]);
        float aft = r * (angles[2] + angles[3]);
        float roll = .67f * f * (angles[0] - angles[1]) + .73f * r * (angles[2] - angles[3]);
        ActiveAero.apply(command, s, Math.copySign(pressure * cd(), speed), fore + aft,
                1.5652f * fore - 1.2298f * aft, roll);
    }
}
