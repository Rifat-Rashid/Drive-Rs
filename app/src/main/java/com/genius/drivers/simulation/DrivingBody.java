package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import static com.genius.drivers.simulation.DrivingMath.DEG;

/** Body axes and force accumulator in the simulation's +Z forward coordinate system. */
final class DrivingBody {
    static final class Axis {
        float x, y, z;

        void set(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        float dot(float vx, float vy, float vz) {
            return x * vx + y * vy + z * vz;
        }

        float component(float vx, float vy, float vz) {
            return dot(vx, vy, vz) / dot(x, y, z);
        }

        void scaleVelocity(DriveCommand out, float strength) {
            float v = component(out.vx, out.vy, out.vz) * strength;
            out.vx -= x * v;
            out.vy -= y * v;
            out.vz -= z * v;
        }
    }

    final Axis right = new Axis(), up = new Axis(), forward = new Axis();
    final Axis frictionRight = new Axis(), frictionForward = new Axis();
    private final VehicleConfig geometry;
    DriveCommand out;

    DrivingBody(VehicleConfig geometry) {
        this.geometry = geometry;
    }

    void begin(VehicleState state, DriveCommand out, float frictionRadians) {
        this.out = out;
        out.reset(geometry);
        out.replaceVelocity = true;
        out.vx = state.vx;
        out.vy = state.vy;
        out.vz = state.vz;
        out.wx = state.wx;
        out.wy = state.wy;
        out.wz = state.wz;
        float x = state.qx, y = state.qy, z = state.qz, w = state.qw;
        right.set(1f - 2f * (y*y + z*z), 2f * (x*y + w*z), 2f * (x*z - w*y));
        up.set(2f * (x*y - w*z), 1f - 2f * (x*x + z*z), 2f * (y*z + w*x));
        forward.set(2f * (x*z + w*y), 2f * (y*z - w*x), 1f - 2f * (x*x + y*y));
        float c = (float) Math.cos(frictionRadians), s = (float) Math.sin(frictionRadians);
        frictionRight.set(right.x*c - forward.x*s, right.y*c - forward.y*s, right.z*c - forward.z*s);
        frictionForward.set(right.x*s + forward.x*c, right.y*s + forward.y*c, right.z*s + forward.z*c);
    }

    float yawDegrees() {
        float yaw = DEG * (float) Math.atan2(forward.x, forward.z);
        return yaw < 0 ? yaw + 360f : yaw;
    }

    void force(Axis axis, float magnitude) {
        out.forceX += axis.x * magnitude;
        out.forceY += axis.y * magnitude;
        out.forceZ += axis.z * magnitude;
    }

    /** Apply at the wheel mount. Both force and moment are expressed in world space. */
    void forceAt(int index, Axis axis, float magnitude) {
        force(axis, magnitude);
        float x = geometry.wheelX[index] - geometry.comX;
        float y = geometry.wheelY[index] - geometry.comY;
        float z = geometry.wheelZ[index] - geometry.comZ;
        float dx = x*right.x + y*up.x + z*forward.x;
        float dy = x*right.y + y*up.y + z*forward.y;
        float dz = x*right.z + y*up.z + z*forward.z;
        out.torqueX += (dy*axis.z - dz*axis.y) * magnitude;
        out.torqueY += (dz*axis.x - dx*axis.z) * magnitude;
        out.torqueZ += (dx*axis.y - dy*axis.x) * magnitude;
    }

    void yawTorque(float amount) {
        out.torqueX += up.x * amount;
        out.torqueY += up.y * amount;
        out.torqueZ += up.z * amount;
    }

    void damp(float planar, float vertical) {
        out.vx *= planar;
        out.vy *= vertical;
        out.vz *= planar;
    }
}
