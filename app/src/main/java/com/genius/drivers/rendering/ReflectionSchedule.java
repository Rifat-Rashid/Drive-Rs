package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehicleState;

/** Measurements are relative to the last capture, so small movements accumulate. */
final class ReflectionSchedule {
    private final Vector3 faceEye=new Vector3(), eye=new Vector3(), forward=new Vector3(), up=new Vector3();
    private float fov,width,height,faceAge,roadAge,brake,activity;
    private boolean brakeChange,actorChange;
    private int count,previousCount;

    void begin(float dt,float braking) {
        // Do not accumulate a backlog of captures across a pause.
        float elapsed=dt>0?Math.min(.25f,dt):0;
        faceAge+=elapsed;
        roadAge+=elapsed;
        brakeChange|=Math.abs(braking-brake)>.02f;
        brake=braking;
        count=0;
        activity=0;
    }

    void actor(VehicleState s,Vector3 origin) {
        float distance2=origin.dst2(s.x,s.y,-s.z);
        if (distance2>230*230) return;
        count++;
        // Apparent motion falls off with distance. Give a close pass priority
        // even if the player is stopped and the chase camera is locked.
        float speed2=s.vx*s.vx+s.vy*s.vy+s.vz*s.vz;
        activity=Math.max(activity,speed2/Math.max(4,distance2));
    }

    void end() {
        actorChange=count!=previousCount;
        previousCount=count;
    }

    boolean face(Vector3 position,boolean atRest,boolean filling,boolean waves) {
        float travel=faceEye.dst2(position);
        float hz=atRest?10:20;
        if (waves || activity>.01f) hz=Math.max(20,hz);
        if (activity>.16f || travel>=.25f*.25f) hz=60;
        if (!filling && !actorChange && travel<1 && faceAge+1e-6f<1/hz) return false;
        faceAge=0;
        faceEye.set(position);
        return true;
    }

    boolean road(PerspectiveCamera camera,PuddlePlane captured,PuddlePlane candidate,
                 boolean atRest,boolean invalid,boolean contactChange) {
        float travel=eye.dst2(camera.position);
        float turn=Math.max(forward.dst2(camera.direction),up.dst2(camera.up));
        float tilt=captured.normal.dst2(candidate.normal);
        float lift=Math.abs(captured.height(camera.position)-candidate.height(camera.position));
        boolean cut=invalid || width!=camera.viewportWidth || height!=camera.viewportHeight
                || Math.abs(fov-camera.fieldOfView)>.5f || travel>=1 || turn>.0025f
                || tilt>.0001f || lift>.05f || brakeChange || actorChange;
        boolean moving=travel>=.08f*.08f || turn>=.003f*.003f || tilt>=.001f*.001f
                || lift>=.01f || Math.abs(fov-camera.fieldOfView)>.1f || activity>.16f;
        float hz=moving?60:!atRest || contactChange || activity>.01f?30:10;
        if (!cut && roadAge+1e-6f<1/hz) return false;
        roadAge=0;
        brakeChange=false;
        width=camera.viewportWidth;
        height=camera.viewportHeight;
        fov=camera.fieldOfView;
        eye.set(camera.position);
        forward.set(camera.direction);
        up.set(camera.up);
        return true;
    }
}
