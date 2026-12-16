package com.genius.drivers.world;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.math.MathUtils;

/** Own one pointer in the unobstructed part of the driving view. Other fingers keep driving. */
final class CameraOrbit {
    private static final float MIN_LIFT=-.46f, MAX_LIFT=2.9f;
    private int pointer=-1;
    private boolean enabled,left,right,up,down,moved;
    private float startX,startY,lastX,lastY,previousX,previousY;
    private long pressedAt,lastTap;
    private float targetYaw, targetLift;
    float yaw, lift;

    void enable(boolean active) {
        if (enabled && !active) release();
        enabled=active;
    }

    boolean controls(int id) { return pointer==id; }

    void release() {
        pointer=-1;
        left=right=up=down=false;
        lastTap=0;
        yaw=targetYaw=0;
    }

    void reset() {
        release();
        lift=targetLift=0;
    }

    boolean key(int code,boolean pressed) {
        if (!enabled) return false;
        switch (code) {
            case Input.Keys.LEFT: left=pressed; return true;
            case Input.Keys.RIGHT: right=pressed; return true;
            case Input.Keys.UP: up=pressed; return true;
            case Input.Keys.DOWN: down=pressed; return true;
            case Input.Keys.C:
                if (pressed) targetYaw=targetLift=0;
                return true;
            default: return false;
        }
    }

    boolean begin(int id,float x,float y,long now) {
        // Coordinates normalized to the viewport. Exclude pedals, arrows, map and mirror.
        if (!enabled || pointer!=-1 || x<.275f || x>.74f || y<.185f || y>.93f) return false;
        pointer=id;
        startX=lastX=x;
        startY=lastY=y;
        pressedAt=now;
        moved=false;
        return true;
    }

    boolean drag(int id,float x,float y) {
        if (id!=pointer) return false;
        if (!moved && Math.abs(x-startX)+Math.abs(y-startY)<.012f) return true;
        moved=true;
        targetYaw=wrap(targetYaw+(lastX-x)*395);
        targetLift=MathUtils.clamp(targetLift+(y-lastY)*5,MIN_LIFT,MAX_LIFT);
        lastX=x;
        lastY=y;
        return true;
    }

    boolean end(int id,long now,boolean cancelled) {
        if (id!=pointer) return false;
        pointer=-1;
        if (!cancelled && !moved && now-pressedAt<240_000_000L) {
            if (lastTap!=0 && now-lastTap<330_000_000L && Math.abs(startX-previousX)+Math.abs(startY-previousY)<.09f) {
                targetYaw=targetLift=0;
                lastTap=0;
            } else {
                previousX=startX;
                previousY=startY;
                lastTap=now;
            }
        } else lastTap=0;
        if (cancelled) targetYaw=0;
        return true;
    }

    private static float wrap(float angle) {
        return angle-360*(float)Math.floor((angle+180)/360);
    }

    void update(float dt,float speed) {
        if (!enabled) return;
        boolean looking=left || right || pointer>=0;
        if (left!=right) targetYaw=wrap(targetYaw+dt*(left?-145:145));
        if (up!=down) targetLift=MathUtils.clamp(targetLift+dt*(up?-1.8f:1.8f),MIN_LIFT,MAX_LIFT);
        // Leave the chosen height in place. Return behind a moving car after a side glance.
        boolean following=!looking && speed>1.5f;
        if (following) targetYaw=0;
        float response=1-(float)Math.exp(-(following?6:17)*dt);
        yaw=wrap(yaw+wrap(targetYaw-yaw)*response);
        lift+=(targetLift-lift)*(1-(float)Math.exp(-11*dt));
    }
}
