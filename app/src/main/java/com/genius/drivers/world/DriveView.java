package com.genius.drivers.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.Coordinates;

/** Driving controls and the chase camera, sampled once per rendered frame. */
public final class DriveView extends InputAdapter {
    /** The toolbar, pedals and instruments respond differently to wider screens. */
    public enum Canvas {
        TOOLBAR, PEDALS, INSTRUMENTS;

        public static final float WIDTH = 1280, HEIGHT = 720;

        /** Pixels per reference unit, blending width and height in log space. */
        public float scale(float width, float height) {
            float sx = width / WIDTH;
            if (this == TOOLBAR) return sx;
            float middle = (float) Math.sqrt(sx * (height / HEIGHT));
            return this == INSTRUMENTS ? middle : (float) Math.sqrt(sx * middle);
        }
    }

    /** Fractions of the reference canvas, with the origin at the upper left. */
    public enum Control {
        LEFT(62, 389, 116, 111), RIGHT(211, 391, 116, 110),
        BRAKE(1001, 380, 89, 131), THROTTLE(1133, 375, 88, 139),
        HANDBRAKE(1139, 245, 85, 68), RESET(210, 8, 36, 36), PAUSE(113, 9, 24, 35),
        HOME(157, 8, 38, 36), SETTINGS(260, 8, 36, 36);

        public final float x, y, width, height;

        Control(int x, int y, int width, int height) {
            this.x = x / 1280f;
            this.y = y / 720f;
            this.width = width / 1280f;
            this.height = height / 720f;
        }

        public boolean contains(float u, float v) {
            return u >= x && u < x + width && v >= y && v < y + height;
        }

        public Canvas canvas() {
            return this == RESET || this == PAUSE || this == HOME || this == SETTINGS ? Canvas.TOOLBAR : Canvas.PEDALS;
        }

        // Pedals attach to the nearest side and are vertically centered as a group.
        private float offsetX(float w) { return x < .5f ? 0 : w - Canvas.WIDTH; }
        private float offsetY(float h) { return canvas() == Canvas.TOOLBAR ? 0 : (h - Canvas.HEIGHT) / 2; }

        public float centerX(float w) { return offsetX(w) + (x + width/2) * Canvas.WIDTH; }
        public float centerY(float h) { return offsetY(h) + (y + height/2) * Canvas.HEIGHT; }

        public boolean hit(float px, float py, float screenWidth, float screenHeight) {
            float scale = canvas().scale(screenWidth, screenHeight);
            return contains((px / scale - offsetX(screenWidth / scale)) / Canvas.WIDTH,
                    (py / scale - offsetY(screenHeight / scale)) / Canvas.HEIGHT);
        }
    }

    public float throttle, brake, steer, handbrake;
    public boolean resetPressed, pausePressed, tilt;
    public boolean hasTilt() { return Gdx.input.isPeripheralAvailable(Input.Peripheral.Accelerometer); }

    // libGDX expresses the Android sensor axes in a portrait frame. Positive steering is right.
    static float tiltAxis(float sensorY,int rotation) {
        return (rotation==270 || rotation==180 ? -sensorY : sensorY) / 9.80665f;
    }

    private boolean resetTap, pauseTap;
    private final CameraOrbit orbit=new CameraOrbit();

    public void cameraInput(boolean active,boolean adjustable) {
        if (!adjustable) orbit.reset();
        orbit.enable(active && adjustable);
    }
    // Some emulators translate one physical hold into repeated down/up pairs less than a
    // millisecond apart. Keep these pulses visible across the gap between repeats. A real
    // held key releases immediately, including when two keys are pressed together.
    static final class Button {
        private static final long PULSE_NS=80_000_000L;
        private boolean pressed, pulse;
        private long since;

        void event(boolean down,long now) {
            if (down==pressed) return;
            pressed=down;
            pulse=!down && now-since<=8_000_000L;
            since=now;
        }

        boolean held(long now) { return pressed || (pulse && now-since<PULSE_NS); }
        void clear() { pressed=pulse=false; }
    }

    private final Button gasKey=new Button(), brakeKey=new Button(), leftKey=new Button(), rightKey=new Button();
    private boolean digitalSteering;

    @Override public boolean keyDown(int code) { return key(code,true); }
    @Override public boolean keyUp(int code) { return key(code,false); }

    private boolean key(int code,boolean down) {
        Button key;
        switch (code) {
            case Input.Keys.W: key=gasKey; break;
            case Input.Keys.S: key=brakeKey; break;
            case Input.Keys.A: key=leftKey; break;
            case Input.Keys.D: key=rightKey; break;
            default: return orbit.key(code,down);
        }
        key.event(down,Gdx.input.getCurrentEventTime());
        return true;
    }

    public void releaseKeys() {
        orbit.release();
        gasKey.clear();
        brakeKey.clear();
        leftKey.clear();
        rightKey.clear();
        digitalSteering=false;
    }

    public boolean usingTilt() { return tilt && !digitalSteering; }

    private final Quaternion car = new Quaternion(), follow = new Quaternion();
    private final Vector3 forward = new Vector3(), right = new Vector3();
    private final Vector3 cameraRay = new Vector3();
    private boolean initialized, low;
    private float distance, height, extraDistance, rotationRate;

    public DriveView() {
        setVehicleSize(4.018649f, 1.592938f);
    }

    public void setVehicleSize(float length, float bodyHeight) {
        setVehicleSize(length,bodyHeight,0,0);
    }

    /** Combined renderer bounds at identity rotation, in metres. */
    public void setVehicleSize(float length,float bodyHeight,float overrideDistance,float overrideHeight) {
        float back = 4.5f, up = 1.5f;
        if (bodyHeight > 2.4f || length > 6) {
            back = length * 1.5f;
            up = bodyHeight * 1.5f;
        } else if (bodyHeight > 2 || length > 5) {
            back = length * 1.1f;
            up = bodyHeight * 1.05f;
        } else if (length > 4) {
            back = length * 1.1f;
            up = bodyHeight * .99f;
        } else if (bodyHeight >= 1.8f) {
            back = length * 1.33f;
            up = bodyHeight * 1.33f;
        }
        if (overrideDistance>1) {
            back=overrideDistance;
            if (overrideHeight>.1f) up=overrideHeight;
        }
        distance = (back - .2f) * .847f;
        height = up * .691f;
    }

    public void reset() {
        releaseKeys();
        initialized = low = false;
        rotationRate = extraDistance = 0;
        resetPressed = pausePressed = resetTap = pauseTap = false;
        steer = throttle = brake = handbrake = 0;
    }

    // A quick tap can begin and end between two frames.
    @Override public boolean touchDown(int x, int y, int pointer, int button) {
        float width = Gdx.graphics.getWidth(), height = Gdx.graphics.getHeight();
        resetTap |= Control.RESET.hit(x, y, width, height);
        pauseTap |= Control.PAUSE.hit(x, y, width, height);
        return resetTap || pauseTap || orbit.begin(pointer,x/width,y/height,Gdx.input.getCurrentEventTime());
    }

    @Override public boolean touchDragged(int x,int y,int pointer) {
        return orbit.drag(pointer,(float)x/Gdx.graphics.getWidth(),(float)y/Gdx.graphics.getHeight());
    }

    @Override public boolean touchUp(int x,int y,int pointer,int button) {
        return orbit.end(pointer,Gdx.input.getCurrentEventTime(),false);
    }

    @Override public boolean touchCancelled(int x,int y,int pointer,int button) {
        return orbit.end(pointer,Gdx.input.getCurrentEventTime(),true);
    }

    public void sample() {
        sample(Gdx.input,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    void sample(Input input,float width,float height) {
        resetPressed = resetTap;
        pausePressed = pauseTap;
        resetTap = pauseTap = false;
        long now=System.nanoTime();
        boolean left=leftKey.held(now), right=rightKey.held(now);
        digitalSteering=left || right;
        throttle=gasKey.held(now) ? 1 : 0;
        brake=brakeKey.held(now) ? 1 : 0;
        handbrake=0;
        for (int i = 0; i < input.getMaxPointers(); i++) {
            if (!input.isTouched(i) || orbit.controls(i)) continue;
            int x = input.getX(i), y = input.getY(i);
            if (!tilt) {
                left |= Control.LEFT.hit(x, y, width, height);
                right |= Control.RIGHT.hit(x, y, width, height);
            }
            if (Control.THROTTLE.hit(x, y, width, height)) throttle = 1;
            if (Control.BRAKE.hit(x, y, width, height)) brake = 1;
            if (Control.HANDBRAKE.hit(x, y, width, height)) handbrake = 1;
        }
        steer = usingTilt() ? tiltAxis(input.getAccelerometerY(),input.getRotation())
                : left == right ? 0 : right ? 1 : -1;
    }

    public void update(PerspectiveCamera camera, VehicleState s, float dt) {
        Coordinates.rotation(car, s.qx, s.qy, s.qz, s.qw);
        float speed = Vector3.len(s.vx, s.vy, s.vz);
        float speedRatio = Math.min(1, speed * 2.23694f / 200f);
        extraDistance += .2f * (.75f * speedRatio - extraDistance);
        boolean airborne = true;
        for (boolean grounded : s.grounded) airborne &= !grounded;
        rotationRate += .2f * ((airborne && !low ? .01f : 3.2f) - rotationRate);

        if (!initialized) {
            follow.set(car);
            initialized = true;
        } else {
            float t = 1 - (float)Math.exp(-rotationRate * dt);
            float sign = follow.dot(car) < 0 ? -1 : 1;
            follow.mul(1 - t).add(car.x * sign * t, car.y * sign * t,
                    car.z * sign * t, car.w * sign * t).nor();
        }
        follow.transform(forward.set(0, 0, -1));
        orbit.update(dt,speed);
        if (orbit.yaw!=0) forward.rotate(Vector3.Y,orbit.yaw);
        float pullBack=Math.max(0,orbit.lift)*.46f;
        Coordinates.vector(camera.position, s.x, s.y, s.z).mulAdd(forward,-distance-extraDistance-pullBack);
        float chaseHeight=height*(1-.25f*Math.min(1,speed*3.6f/100f));
        camera.position.y+=Math.max(.50f,chaseHeight+orbit.lift);
        camera.up.set(Vector3.Y);
        camera.lookAt(s.x, s.y, -s.z);
        camera.position.mulAdd(camera.up, -.15f);
        low = camera.position.y < s.y + .5f;

        // Pitch about the image's horizontal axis, then bank around the new sight line.
        camera.rotate(right.set(camera.direction).crs(camera.up).nor(), 9f);
        car.transform(right.set(Vector3.X));
        float lateral = right.dot(s.vx, s.vy, -s.vz);
        float bank = 30 * MathUtils.clamp(lateral, -1, 1) * Math.min(1, Math.abs(lateral) / 50);
        camera.up.rotate(camera.direction, -MathUtils.clamp(bank, -15, 15));
        float aspect = camera.viewportWidth / camera.viewportHeight;
        float scale = aspect > 1.5f ? 1f : (1 + (16f / 9) / aspect) * .5f;
        camera.fieldOfView = 63 * scale - 1 + 5 * speedRatio;
        camera.update();
    }

    // The road collider also carries the tunnel walls and ceiling. Ignore traffic,
    // triggers and foliage so they cannot pull the chase camera towards the car.
    static final int CAMERA_SOLIDS = (1 << 0) | (1 << 9) | (1 << 15);

    /** Apply once after update for the exterior driving view. Cast in simulation
     * coordinates. Only the rendered eye moves, leaving the orbit and follow state intact. */
    public void avoidObstacles(PerspectiveCamera camera, VehiclePhysics scene) {
        VehicleState s = scene.state();
        float margin = Math.max(.05f, camera.near * 1.5f);
        float length = cameraSegment(cameraRay, camera.position, s, margin);
        if (length == 0) return;
        float hit = scene.linecastDistance(s.x, s.y, s.z, cameraRay.x, cameraRay.y, cameraRay.z,
                CAMERA_SOLIDS);
        if (retract(camera.position, s, length, margin, hit)) camera.update();
    }

    // Probe slightly beyond the requested eye so the clearance grows continuously
    // as a wall approaches. The chassis root is above the road, even at low lift.
    static float cameraSegment(Vector3 end, Vector3 eye, VehicleState s, float margin) {
        end.set(eye.x - s.x, eye.y - s.y, -eye.z - s.z);
        float length = end.len();
        if (length > 0) end.scl(1 + margin / length).add(s.x, s.y, s.z);
        return length;
    }

    static boolean retract(Vector3 eye, VehicleState s, float length, float margin, float hit) {
        if (!Float.isFinite(hit) || hit <= 0 || length <= 0 || hit >= length + margin) return false;
        // A very close contact leaves less than the usual near-plane allowance.
        float allowed = Math.max(hit * .5f, hit - margin);
        if (allowed >= length) return false;
        eye.sub(s.x, s.y, -s.z).scl(allowed / length).add(s.x, s.y, -s.z);
        return true;
    }
}
