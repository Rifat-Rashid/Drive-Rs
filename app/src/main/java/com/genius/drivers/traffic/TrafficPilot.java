package com.genius.drivers.traffic;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.traffic.TrafficNetwork.Point;

/** Free-roam waypoint steering and speed control for a single traffic vehicle. */
final class TrafficPilot {
    private final TrafficNetwork network;
    private final int steering;
    private final float cruise, corner, maxAngle, angleScale, ease, gain;
    private final float wheelbase, steeringRadians;
    private final Vector3 target = new Vector3();
    private final Quaternion inverse = new Quaternion();
    private Point previous, triggered;
    Point current;
    float steer, gas, brake, speedTarget;
    boolean parked;
    private float bend;

    TrafficPilot(TrafficNetwork network, JsonValue model, VehicleConfig car) {
        this.network = network;
        JsonValue ai=model.require("ai");
        float front=car.wheelZ[0], rear=front;
        for (float z:car.wheelZ) {
            front=Math.max(front,z);
            rear=Math.min(rear,z);
        }
        wheelbase=front-rear;
        steeringRadians=(float)Math.toRadians(model.require("controller").getFloat("maxSteerAngle"));
        steering = ai.getInt("steeringSystem");
        cruise = ai.getFloat("maxSpeed");
        corner = ai.getFloat("cornerSpeed");
        maxAngle = ai.getFloat("maxTargetAngle");
        angleScale = ai.getFloat("ANGLE_SCALE");
        ease = ai.getFloat("virtuaSteeringEase");
        gain = ai.getFloat("steerSpeedOld");
        if (steering < 0 || steering > 2 || corner <= 0 || maxAngle <= 0)
            throw new IllegalArgumentException("Traffic steering profile");
    }

    void start(Point point) {
        previous = triggered = null;
        parked = false;
        current = point;
        speedTarget = 60;
        bend = steer = gas = brake = 0;
    }

    private void seek(Point point) {
        previous = current;
        current = point;
        bend = 0;
        if (current == null) return;
        Point b = current.preview(network.random);
        if (b == null) return;
        Point c = b.preview(network.random);
        if (c == null) return;
        Point d = c.preview(network.random);
        bend = Point.angle(current, b, c);
        if (d != null) bend = .5f * (bend + Point.angle(b, c, d));
    }

    private void advance(float mph) {
        current.cool();
        seek(current.exit(previous, mph, network.random));
    }

    private void track(VehicleState car, float mph, float distance2) {
        // A non-race search checks nine positions. Negative indices use the
        // point seven from the end, while positive overflow wraps once.
        Point[] lane = current.lane.points;
        Point nearest = current;
        float nearestDistance = distance2;
        for (int offset = -2; offset <= 6; ++offset) {
            int i = current.index + offset;
            if (i < 0) i = lane.length - 7;
            if (i >= lane.length) i -= lane.length;
            i = Math.max(0, Math.min(lane.length - 1, i));
            Point p = lane[i];
            float d = p.distance2(car);
            if (d < nearestDistance) {
                nearestDistance = d;
                nearest = p;
            }
        }
        if (nearest.index > current.index && nearest != previous) {
            distance2 = nearestDistance;
            seek(nearest);
            advance(mph);
            if (current == null) return;
        }
        if (distance2 > network.reach2) {
            triggered = null;
        } else if (triggered != current) {
            advance(mph);
            triggered = current;
        }
    }

    // Regional points are 2.5 m apart. Use progress along the active segment
    // instead of searching nearby hairpins or wrapping an open-ended path.
    private void profiled(VehicleState car, float mph, float forwardSpeed, float followingLimit) {
        float along=0;
        while (current.next!=null) {
            Point b=current.next;
            float x=b.x-current.x, z=b.z-current.z;
            float length2=x*x+z*z;
            float projection=(car.x-current.x)*x+(car.z-current.z)*z;
            if (projection<length2) {
                along=Math.max(0,projection/length2);
                break;
            }
            current.cool();
            current=b;
        }
        speedTarget=Math.min(current.profileMph,followingLimit);
        if (current.next==null || speedTarget==0) {
            steer=gas=0;
            parked=mph<1;
            brake=parked ? 0 : 1;
            return;
        }
        parked=false;
        // Pure pursuit, using the traffic model's own wheelbase and lock.
        float steps=along+MathUtils.clamp(1.15f+.18f*forwardSpeed,1.15f,7f);
        Point a=current;
        while (steps>=1 && a.next!=null) {
            steps-=1;
            a=a.next;
        }
        Point b=a.next==null ? a : a.next;
        target.set(a.x-car.x,a.y-car.y,a.z-car.z)
                .add(steps*(b.x-a.x),steps*(b.y-a.y),steps*(b.z-a.z));
        inverse.set(-car.qx,-car.qy,-car.qz,car.qw).transform(target);
        float angle=(float)Math.atan2(2*wheelbase*target.x,target.x*target.x+target.z*target.z);
        steer=MathUtils.clamp(angle/steeringRadians,-1,1);
        gas=MathUtils.clamp((speedTarget-mph)*.35f,0,1);
        brake=MathUtils.clamp((mph-speedTarget)*.35f,0,1);
    }

    void control(VehicleState car, float mph, float forwardSpeed, float followingLimit) {
        if (current == null) {
            gas = steer = 0;
            brake = forwardSpeed > 4 ? 1 : 0;
            return;
        }
        if (current.profileMph>=0) {
            profiled(car,mph,forwardSpeed,followingLimit);
            return;
        }
        target.set(current.x - car.x, current.y - car.y, current.z - car.z);
        float distance2 = target.len2();
        inverse.set(-car.qx, -car.qy, -car.qz, car.qw).transform(target);
        float degrees = (float)Math.toDegrees(Math.atan2(target.x, target.z));
        if (steering == 2) {
            steer = MathUtils.clamp(degrees * gain, -1, 1);
        } else if (steering == 1) {
            steer = MathUtils.clamp(degrees * angleScale / maxAngle, -1, 1) * ease;
        } else {
            steer = MathUtils.clamp(degrees / maxAngle, -1, 1);
        }
        if (forwardSpeed < 0) steer = -steer;

        float scaledBend = mph > corner ? bend * (mph / corner) : bend;
        speedTarget += .2f * (cruise - 1.2f * scaledBend - speedTarget);
        speedTarget = scaledBend >= 32 ? 15 : Math.max(corner, speedTarget);
        gas = mph < speedTarget - 2 ? 1 : 0;
        brake = mph > speedTarget + 2 ? 1 : 0;
        track(car, mph, distance2);
    }
}
