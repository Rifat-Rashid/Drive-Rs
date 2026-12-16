package com.genius.drivers.world;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.*;

public class SpeedCamerasTest {
    private static final String RULES = "halfSize:[1,2,4],stars:[90,150,200],"
            + "flashMph:60,flashSeconds:0.25,recoveryFrames:240";
    // Use a binary-exact scale so we can test strict and inclusive comparisons at the boundary.
    private static final String DATA = "{schemaVersion:1,mphPerMps:2,noticeSeconds:3,cameras:["
            + "{id:0,name:West,locked:false,position:[0,0,-4],mapPosition:[3,6],lampPosition:[0,1,-4],"
            + "center:[0,0,0],rotation:[0,0,0,1]," + RULES + "},"
            + "{id:1,name:East,locked:true,position:[96,0,0],mapPosition:[100,0],lampPosition:[97,1,0],"
            + "center:[100,0,0],"
            + "rotation:[0,0.70710678,0,0.70710678]," + RULES + "}]}";
    private static final String CARS = "{schemaVersion:1,cars:{car:[0,0,0,0.5,3],truck:[0,2,0,1,4]}}";
    private final VehicleState car = new VehicleState(4);

    private static SpeedCameras load(Preferences save) {
        JsonReader reader = new JsonReader();
        SpeedCameras cameras = new SpeedCameras(reader.parse(DATA), reader.parse(CARS), save);
        cameras.beginDrive("car");
        return cameras;
    }

    private static void frames(SpeedCameras cameras, int count) {
        for (int i = 0; i < count; i++) cameras.updateFrame(1f / 60);
    }

    @Test public void speedUsesFullVelocityAndAwardsInclusiveTiers() {
        for (int speed : new int[]{0, 1, 60, 61, 89, 90, 149, 150, 199, 200, 201}) {
            SpeedCameras cameras = load(null);
            car.vz = -speed * .5f;
            cameras.step(car);
            assertEquals(speed, cameras.camera(0).bestMph());
            assertEquals(speed >= 200 ? 3 : speed >= 150 ? 2 : speed >= 90 ? 1 : 0,
                    cameras.camera(0).stars());
            assertEquals(speed > 60, cameras.flash() != null);
            assertEquals(speed > 0, cameras.notice() != null);
        }
        SpeedCameras cameras = load(null);
        car.vx = 12;
        car.vy = -16;
        car.vz = 30;
        cameras.step(car);
        assertEquals(72, cameras.notice().mph());
    }

    @Test public void aSlowRecordNotifiesButFlashUsesTheUnroundedSpeed() {
        SpeedCameras cameras = load(null);
        car.vz = 30.25f;
        cameras.step(car);
        assertNotNull(cameras.flash());
        assertEquals(0, cameras.flash().lampX, 0);
        assertEquals(1, cameras.flash().lampY, 0);
        assertEquals(-4, cameras.flash().lampZ, 0);
        assertTrue(cameras.notice().newRecord());
        assertEquals(60, cameras.notice().mph());
        cameras.updateFrame(.25f);
        assertNull(cameras.flash());
        assertNotNull(cameras.notice());
        cameras.updateFrame(2.75f);
        assertNull(cameras.notice());
        car.z = 20;
        cameras.step(car);
        frames(cameras, 238);
        car.z = 0;
        cameras.step(car);
        assertNotNull(cameras.flash());
        assertNull(cameras.notice());
    }

    @Test public void aFreshEntryIsRequiredEvenAfterRecoveryExpires() {
        SpeedCameras cameras = load(null);
        car.vx = 45;
        cameras.step(car);
        frames(cameras, 239);
        car.vx = 105;
        car.x = 10;
        cameras.step(car);
        car.x = 0;
        cameras.step(car);
        frames(cameras, 1);
        for (int i = 0; i < 300; i++) cameras.step(car);
        assertEquals(90, cameras.camera(0).bestMph());
        car.x = 10;
        cameras.step(car);
        car.x = 0;
        cameras.step(car);
        assertEquals(210, cameras.camera(0).bestMph());
        assertEquals(3, cameras.camera(0).stars());
    }

    @Test public void returningAtLowerSpeedShowsScoreWithoutReducingRecord() {
        SpeedCameras cameras = load(null);
        car.vz = 80;
        cameras.step(car);
        car.z = 10;
        cameras.step(car);
        frames(cameras, 240);
        car.z = 0;
        car.vz = 31;
        cameras.step(car);
        assertEquals(62, cameras.notice().mph());
        assertFalse(cameras.notice().newRecord());
        assertEquals(160, cameras.notice().bestMph());
        assertEquals(2, cameras.notice().stars());
    }

    @Test public void aSilentPassDoesNotAlterOrExtendAnExistingNotice() {
        SpeedCameras cameras = load(null);
        car.vz = 55;
        cameras.step(car);
        car.z = 10;
        cameras.step(car);
        for (int i = 0; i < 240; i++) cameras.updateFrame(1f / 120);
        car.vz = 5;
        car.z = 0;
        cameras.step(car);
        assertEquals(110, cameras.notice().mph());
        assertTrue(cameras.notice().newRecord());
        cameras.updateFrame(1.01f);
        assertNull(cameras.notice());
    }

    @Test public void separateSensorsPersistWithoutChangingMapLocksOrWallet() {
        Map<String,Integer> values = new HashMap<>();
        int[] flushes = {0};
        Preferences prefs = (Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getInteger": return values.getOrDefault(args[0], (Integer)args[1]);
                        case "putInteger": values.put((String)args[0], (Integer)args[1]); return proxy;
                        case "flush": flushes[0]++; return null;
                        default: throw new AssertionError(method);
                    }
                });
        SpeedCameras cameras = load(prefs);
        car.vz = 75;
        cameras.step(car);
        car.x = 100;
        car.vz = 50;
        cameras.step(car);
        assertEquals(2, flushes[0]);
        assertEquals(4, values.size());
        for (String key : values.keySet()) assertTrue(key.startsWith("speedCamera."));
        SpeedCameras restored = load(prefs);
        assertEquals(2, restored.size());
        assertEquals(150, restored.camera(0).bestMph());
        assertEquals(2, restored.camera(0).stars());
        assertFalse(restored.camera(0).locked);
        assertEquals(3, restored.camera(0).mapX, 0);
        assertEquals(6, restored.camera(0).mapZ, 0);
        assertEquals(100, restored.camera(1).bestMph());
        assertEquals(1, restored.camera(1).stars());
        assertTrue(restored.camera(1).locked);
        assertNull(restored.notice());
        assertNull(restored.flash());
        restored.step(car);
        assertFalse(restored.notice().newRecord());
        assertEquals(2, flushes[0]);
        assertEquals(0, load(null).camera(1).bestMph());
    }

    @Test public void cameraAndPlayerRotationAndLocalCapsuleOffsetMatter() {
        SpeedCameras cameras = load(null);
        car.vx = 40;
        car.x = 2.25f;
        cameras.step(car);
        assertNull(cameras.notice());
        car.qy = car.qw = .70710678f;
        cameras.step(car);
        assertEquals("West", cameras.notice().name);
        cameras.beginDrive("truck");
        assertNull(cameras.notice());
        car.x = 103;
        car.y = 1.5f;
        cameras.step(car);
        assertNull(cameras.notice());
        car.y = 0;
        cameras.step(car);
        assertEquals("East", cameras.notice().name);
        cameras.beginDrive("car");
        car.x = 0;
        car.vx = 100;
        cameras.step(car);
        assertNull(cameras.notice());
        assertEquals(80, cameras.camera(0).bestMph());
    }

    @Test public void roundedCapsuleRejectsBoxCornerFalsePositives() {
        Vector3 half = new Vector3(1,2,3);
        Vector3 axis = new Vector3(0,0,2);
        float[] cuts = new float[8];
        assertFalse(SpeedCameras.overlaps(new Vector3(1.45f,2.45f,0), axis, .5f, half, cuts));
        assertTrue(SpeedCameras.overlaps(new Vector3(1.5f,2,0), axis, .5f, half, cuts));
        assertTrue(SpeedCameras.overlaps(new Vector3(0,0,5.5f), axis, .5f, half, cuts));
        assertFalse(SpeedCameras.overlaps(new Vector3(0,0,5.51f), axis, .5f, half, cuts));
    }

    @Test public void capsuleDistanceMatchesIndependentNumericalSearch() {
        Random rng = new Random(1731);
        Vector3 half = new Vector3(1.5f, 2, 3.5f);
        float[] cuts = new float[8];
        for (int i = 0; i < 2000; i++) {
            Vector3 p = randomVector(rng, 7);
            Vector3 d = randomVector(rng, 3);
            float radius = .25f + 2 * rng.nextFloat();
            double lo = -1, hi = 1;
            for (int j = 0; j < 64; j++) {
                double a = (2*lo + hi)/3, b = (lo + 2*hi)/3;
                if (distance(p,d,a,half) < distance(p,d,b,half)) hi = b;
                else lo = a;
            }
            assertEquals(distance(p,d,lo,half) <= radius,
                    SpeedCameras.overlaps(p,d,radius,half,cuts));
        }
    }

    private static Vector3 randomVector(Random rng, float extent) {
        return new Vector3(rng.nextFloat(), rng.nextFloat(), rng.nextFloat()).scl(2).sub(1,1,1).scl(extent);
    }

    private static double distance(Vector3 p, Vector3 d, double t, Vector3 half) {
        double x = Math.max(0, Math.abs(p.x + d.x*t) - half.x);
        double y = Math.max(0, Math.abs(p.y + d.y*t) - half.y);
        double z = Math.max(0, Math.abs(p.z + d.z*t) - half.z);
        return Math.sqrt(x*x + y*y + z*z);
    }
}
