package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;

/** The locally planar part of the road, in render coordinates. */
final class PuddlePlane {
    final Vector3 normal = new Vector3();
    private final Vector3 point = new Vector3();

    // Use the contact patch, not the car's origin. Different cars have different
    // pivots, and their bodies pitch under acceleration even on a flat road.
    boolean fit(VehicleState state) {
        normal.setZero();
        point.setZero();
        int count=0;
        for (int i=0;i<state.grounded.length;i++) {
            if (!state.grounded[i] || state.normalY[i]<.65f) continue;
            normal.add(state.normalX[i],state.normalY[i],-state.normalZ[i]);
            point.add(state.hitX[i],state.hitY[i],-state.hitZ[i]);
            count++;
        }
        if (count==0) return false;
        normal.nor();
        point.scl(1f/count);
        return true;
    }

    float height(Vector3 eye) {
        return (eye.x-point.x)*normal.x+(eye.y-point.y)*normal.y+(eye.z-point.z)*normal.z;
    }

    void reflect(Vector3 position,Vector3 direction,Vector3 up) {
        position.mulAdd(normal,-2*height(position));
        direction.mulAdd(normal,-2*direction.dot(normal));
        up.mulAdd(normal,-2*up.dot(normal));
    }
}
