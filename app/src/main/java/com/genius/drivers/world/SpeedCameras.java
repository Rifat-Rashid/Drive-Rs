package com.genius.drivers.world;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.util.Arrays;

/** Roadside speed records. Only the player vehicle can trip a camera. */
public final class SpeedCameras {
    public static final class Camera {
        public final int id;
        public final String name;
        public final float x, y, z;
        public final float lampX, lampY, lampZ;
        /** Map markers can be offset from their roadside posts. */
        public final float mapX, mapZ;
        /** A locked map marker hides the camera identity. The roadside sensor stays live. */
        public final boolean locked;
        private final Vector3 center, halfSize;
        private final Quaternion inverse;
        private final float bound, flashMph, flashSeconds;
        private final int[] thresholds;
        private final int recoveryFrames;
        private final String key;
        private int best, stars, mph, recovery;
        private boolean inside, newRecord;

        private Camera(JsonValue data, Preferences save) {
            id = data.getInt("id");
            name = data.getString("name");
            locked = data.getBoolean("locked");
            Vector3 position = vector(data, "position");
            x = position.x;
            y = position.y;
            z = position.z;
            Vector3 lamp = vector(data, "lampPosition");
            lampX = lamp.x;
            lampY = lamp.y;
            lampZ = lamp.z;
            JsonValue marker = data.require("mapPosition");
            mapX = marker.getFloat(0);
            mapZ = marker.getFloat(1);
            center = vector(data, "center");
            halfSize = vector(data, "halfSize");
            bound = halfSize.len();
            float[] q = data.require("rotation").asFloatArray();
            if (q.length != 4) throw new IllegalArgumentException("Camera rotation");
            inverse = new Quaternion(q[0], q[1], q[2], q[3]).conjugate();
            thresholds = data.require("stars").asIntArray();
            flashMph = data.getFloat("flashMph");
            flashSeconds = data.getFloat("flashSeconds");
            recoveryFrames = data.getInt("recoveryFrames");
            if (!(Math.abs(inverse.len2() - 1) <= .0001f))
                throw new IllegalArgumentException("Camera orientation");
            if (!(halfSize.x > 0 && halfSize.y > 0 && halfSize.z > 0 && thresholds.length == 3
                    && thresholds[0] > 0 && thresholds[0] < thresholds[1] && thresholds[1] < thresholds[2]
                    && flashMph >= 0 && flashSeconds > 0 && recoveryFrames > 0))
                throw new IllegalArgumentException("Invalid speed camera");
            key = "speedCamera." + id + ".";
            if (save != null) {
                best = save.getInteger(key + "mph", 0);
                stars = save.getInteger(key + "stars", 0);
            }
        }

        private static Vector3 vector(JsonValue data, String key) {
            float[] v = data.require(key).asFloatArray();
            if (v.length != 3) throw new IllegalArgumentException("Camera " + key);
            return new Vector3(v);
        }

        public int bestMph() { return best; }
        public int stars() { return stars; }
        public int mph() { return mph; }
        public boolean newRecord() { return newRecord; }

        private boolean record(int speed, Preferences save) {
            boolean improved = speed > best;
            boolean notify = improved || speed > flashMph;
            // A silent pass must not change the text of a still-visible notice at high refresh rates.
            if (notify) {
                mph = speed;
                newRecord = improved;
            }
            int score = speed >= thresholds[2] ? 3 : speed >= thresholds[1] ? 2 : speed >= thresholds[0] ? 1 : 0;
            if (!improved && score <= stars) return notify;
            best = Math.max(best, speed);
            stars = Math.max(stars, score);
            if (save != null) {
                save.putInteger(key + "mph", best).putInteger(key + "stars", stars);
                save.flush();
            }
            return notify;
        }
    }

    private final Preferences preferences;
    private final Camera[] cameras;
    private final JsonValue vehicles;
    private final float mphPerMps, noticeSeconds;
    private final Vector3 center = new Vector3(), axis = new Vector3();
    private final Vector3 localCenter = new Vector3(), localAxis = new Vector3();
    private final Quaternion rotation = new Quaternion();
    private final float[] cuts = new float[8];
    private float[] capsule;
    private Camera notice, flash;
    private float noticeLeft, flashLeft;

    public SpeedCameras(JsonValue data, JsonValue triggers, Preferences preferences) {
        if (data.getInt("schemaVersion") != 1 || triggers.getInt("schemaVersion") != 1)
            throw new IllegalArgumentException("Unsupported speed camera or vehicle data");
        this.preferences = preferences;
        vehicles = triggers.require("cars");
        mphPerMps = data.getFloat("mphPerMps");
        noticeSeconds = data.getFloat("noticeSeconds");
        JsonValue rows = data.require("cameras");
        if (!(mphPerMps > 0 && noticeSeconds > 0 && rows.size > 0))
            throw new IllegalArgumentException("Missing speed camera settings");
        cameras = new Camera[rows.size];
        int index = 0;
        for (JsonValue row : rows) {
            Camera camera = new Camera(row, preferences);
            if (camera.id != index) throw new IllegalArgumentException("Unexpected camera id");
            cameras[index++] = camera;
        }
    }

    public int size() { return cameras.length; }
    public Camera camera(int index) { return cameras[index]; }
    public Camera notice() { return notice; }
    public Camera flash() { return flash; }

    /** Reanchor after a vehicle change or teleport. An existing recovery is preserved. */
    public void beginDrive(String vehicleId) {
        float[] shape = vehicles.require(vehicleId).asFloatArray();
        if (shape.length != 5 || !(shape[3] > 0 && shape[4] >= 2 * shape[3]))
            throw new IllegalArgumentException("Invalid player trigger");
        capsule = shape;
        for (Camera camera : cameras) camera.inside = false;
        notice = flash = null;
    }

    /** Once per unpaused world frame. Recovery is measured in frames, UI lifetimes in seconds. */
    public void updateFrame(float seconds) {
        for (Camera camera : cameras) if (camera.recovery > 0) camera.recovery--;
        if (notice != null && (noticeLeft -= seconds) <= 0) notice = null;
        if (flash != null && (flashLeft -= seconds) <= 0) flash = null;
    }

    /** Sample velocity once on entry, immediately after a physics step. */
    public void step(VehicleState car) {
        if (capsule == null) return;
        float radius = capsule[3], halfLength = capsule[4] * .5f;
        rotation.set(car.qx, car.qy, car.qz, car.qw);
        center.set(capsule[0], capsule[1], capsule[2]).mul(rotation).add(car.x, car.y, car.z);
        axis.set(0, 0, halfLength - radius).mul(rotation);
        for (Camera camera : cameras) {
            float reach = camera.bound + halfLength;
            boolean inside = false;
            if (center.dst2(camera.center) <= reach * reach) {
                localCenter.set(center).sub(camera.center).mul(camera.inverse);
                localAxis.set(axis).mul(camera.inverse);
                inside = overlaps(localCenter, localAxis, radius, camera.halfSize, cuts);
            }
            boolean entered = inside && !camera.inside;
            camera.inside = inside;
            if (!entered || camera.recovery > 0) continue;
            float speed = Vector3.len(car.vx, car.vy, car.vz) * mphPerMps;
            if (!Float.isFinite(speed)) continue;
            camera.recovery = camera.recoveryFrames;
            if (speed > camera.flashMph) {
                flash = camera;
                flashLeft = camera.flashSeconds;
            }
            if (camera.record((int)speed, preferences)) {
                notice = camera;
                noticeLeft = noticeSeconds;
            }
        }
    }

    /** Capsule vs axis-aligned box in camera space. The spine is p + t*d, -1 <= t <= 1. */
    static boolean overlaps(Vector3 p, Vector3 d, float radius, Vector3 half, float[] cuts) {
        // Squared point-to-box distance is convex and piecewise quadratic. Its derivative
        // is linear between successive face crossings, so locate the zero without iteration.
        int count = 0;
        count = faceCuts(p.x, d.x, half.x, cuts, count);
        count = faceCuts(p.y, d.y, half.y, cuts, count);
        count = faceCuts(p.z, d.z, half.z, cuts, count);
        Arrays.sort(cuts, 0, count);
        cuts[count++] = 1;
        float t = -1, slope = slope(p, d, half, t);
        for (int i = 0; slope < 0 && i < count; i++) {
            float end = cuts[i], next = slope(p, d, half, end);
            if (next >= 0) {
                t += (end - t) * (-slope / (next - slope));
                break;
            }
            t = end;
            slope = next;
        }
        float x = excess(p.x + t*d.x, half.x);
        float y = excess(p.y + t*d.y, half.y);
        float z = excess(p.z + t*d.z, half.z);
        return x*x + y*y + z*z <= radius*radius;
    }

    private static int faceCuts(float p, float d, float half, float[] cuts, int n) {
        if (d != 0) {
            float a = (-half - p) / d, b = (half - p) / d;
            if (a > -1 && a < 1) cuts[n++] = a;
            if (b > -1 && b < 1) cuts[n++] = b;
        }
        return n;
    }

    private static float excess(float point, float half) {
        return point > half ? point - half : point < -half ? point + half : 0;
    }

    private static float slope(Vector3 p, Vector3 d, Vector3 half, float t) {
        return d.x * excess(p.x + t*d.x, half.x)
                + d.y * excess(p.y + t*d.y, half.y)
                + d.z * excess(p.z + t*d.z, half.z);
    }
}
