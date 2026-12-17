package com.genius.drivers.surfaces;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleConfig;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.*;

public final class SurfaceSystemTest {
    private static final float EPS = 0.00001f;
    private static final Vector3 CONTACT = new Vector3(1, 2, 3);
    private static final Vector3 VELOCITY = new Vector3(4, 0, 0);
    private static final Vector3 TIRE = new Vector3(0, 0, 6);
    private static final String MARKS = "{maxMarks:10,pressureBoost:0.75,minDistance:0.3,maxDistance:2.1,"
            + "groundOffset:0.02,textureOffsetY:0.05,fadeOutRange:0.5,texture:mark,tint:[1,1,1,1]}";

    private static final Random MIDPOINT = new Random() {
        @Override public float nextFloat() { return 0.5f; }
        @Override public int nextInt(int bound) { return 1234; }
    };

    private static String emitter(boolean water) {
        return "{capacity:12,texture:spray,tint:[1,1,1,1],mode:" + (water ? 1 : 0)
                + ",isWater:" + (water ? 1 : 0) + ",useVelocity:1,emissionRate:16,emissionShuffle:0.5,"
                + "maxLifetime:5,minVelocity:1,maxVelocity:19,tireVelocityScale:0.5,wheelVelocityScale:0.75,"
                + "waterVScale:0.3,waterYVelMin:0.6,waterYVelMax:1,particleAlpha:0.6,"
                + "Color1:[0.8,0.8,0.8],Color2:[0.4,0.4,0.4],NightColor1:[0.3,0.3,0.3],"
                + "NightColor2:[0.1,0.1,0.1],speed:1,gravityScale:0,force:[0,0,0,0,0,0],"
                + "velocity:[0,0,0,0,0,0],rotationSpeed:[0,0],limit:1,dampen:0,gradient:[1,1,1,1,1,1],"
                + "sizeScale:3,sizeKeys:[[0,0,0,1],[1,1,1,0]],alpha:[[0,0],[0.5,1],[1,0]]}";
    }

    private static SurfaceSystem system() {
        String wheel = "{position:[0,0,1],radius:0.4,travel:0.5,spring:40,damper:10,target:0.5,"
                + "appPoint:0,mass:3,damping:1,forward:[1,1,1,1,1],sideways:[1,1,1,1,1]}";
        VehicleConfig cfg = VehicleConfig.read(new JsonReader().parse(
                "{physics:{mass:100,com:[0,0,0],drag:0,angularDrag:0,wheels:[" + wheel + "," + wheel + "]}}"));
        String rows = "";
        for (int i = 0; i < 5; ++i) {
            if (i > 0) rows += ",";
            rows += "{index:" + i + ",material:" + (i == 0 ? "null" : "id" + i) + ",surfaceType:"
                    + (i == 4 ? 2 : i == 0 ? 0 : 1) + ",grip:1,drag:0,marks:ring,emitter:mud}";
        }
        JsonValue data = new JsonReader().parse("{schemaVersion:1,marks:{ring:" + MARKS
                + "},emitters:{mud:" + emitter(false) + "},rows:[" + rows + "],"
                + "tire:{minSlip:0.6,maxSlip:3.3,intensity:1,updateInterval:0.02,minIntensityTime:0.25,"
                + "maxIntensityTime:3,limitIntensityTime:4,driftSmokeMultiplier:1.95,wheelSpinBoost:0.2,"
                + "wheelSpinMinTyreWarmth:0.2,heavyBrakingBoost:0.15,heavyBrakingMinTyreWarmth:0.15,"
                + "driveTrain:0,centerX:[0,0]}}");
        return new SurfaceSystem(cfg, data, MIDPOINT);
    }

    @Test public void materialIdentityPrecedesExactStaticFriction() {
        SurfaceSystem fx = system();
        assertEquals(0, fx.resolve(null, 0.6f, false).index);
        assertEquals(3, fx.resolve("id3", 0.5f, false).index);
        assertEquals(4, fx.resolve("id3", 0.5f, true).index);
        assertEquals(2, fx.resolve("other", 0.6f, false).index);
        assertEquals(4, fx.resolve("other", 0.55f, false).index);
        assertEquals(1, fx.resolve("other", 0.5501f, false).index);
        assertEquals(1, fx.resolve("other", 1, false).index);
        assertTrue(fx.resolve("other", 0.4f, false).offRoad);
        assertFalse(fx.resolve("other", 0.55f, false).offRoad);
    }

    private static int add(TireTracks tracks, float z, int last) {
        return tracks.add(new Vector3(0, 0, z), Vector3.Y, 0.5f, 0.8f, 0.4f, last);
    }

    @Test public void sceneDepthFollowsLiveParticlesAndPersistentStrips() {
        SurfaceSystem fx=system();
        SurfaceSystem.Surface surface=fx.resolve(null,0,false);
        assertFalse(fx.needsSceneDepth());
        surface.particles.emit(10,9.75f,false,CONTACT,VELOCITY,TIRE,.8f,.5f,1,1);
        assertTrue(fx.needsSceneDepth());
        surface.particles.advance(2);
        assertFalse(fx.needsSceneDepth());
        int first=add(surface.tracks,0,-1);
        assertFalse(fx.needsSceneDepth());
        add(surface.tracks,1,first);
        assertEquals(0,fx.skidLevel(),0);
        assertTrue(fx.needsSceneDepth());
        fx.reset();
        assertFalse(fx.needsSceneDepth());
    }

    @Test public void distanceLimitsKeepPreviousAndFirstQuadIsDegenerate() {
        TireTracks t = new TireTracks(new JsonReader().parse(MARKS));
        assertEquals(0, add(t, 0, -1));
        assertEquals(0, add(t, 0.2f, 0));
        assertEquals(0, add(t, 4, 0));
        assertEquals(1, add(t, 1, 0));
        TireTracks.Quad q = t.quads[0];
        assertEquals(q.a, q.c);
        assertEquals(q.b, q.d);
        assertEquals(new Vector3(-0.2f, 0.02f, 1), q.a);
        assertEquals(new Vector3(0.2f, 0.02f, 1), q.b);
        assertEquals(-1, t.add(Vector3.Zero, Vector3.Y, 0, 0.9f, 0.4f, 1));
    }

    @Test public void wrappedFadeUsesOriginalAlphasAndOffsetOnSecondEdge() {
        TireTracks t = new TireTracks(new JsonReader().parse(MARKS));
        int last = -1;
        for (int i = 0; i <= 21; ++i) last = add(t, i, last);
        assertEquals(21, t.segments);
        assertEquals(0, t.alpha(0, false), EPS);
        assertEquals(0.2f, t.alpha(0, true), EPS);
        assertEquals(0.14f, t.alpha(1, false), EPS);
        assertEquals(0.34f, t.alpha(1, true), EPS);
        assertEquals(0.70f, t.alpha(9, true), EPS);
    }

    @Test public void markIntervalIsCheckedBeforeAddingFrameTime() {
        SurfaceSystem fx = system();
        SurfaceSystem.Wheel w = new SurfaceSystem.Wheel(true, 0);
        w.surface = fx.resolve(null, 0, false);
        w.point.set(CONTACT);
        w.normal.set(Vector3.Y);
        w.velocity.set(6,0,8);
        w.pressure = 0.6f;
        w.slip = 1.2f;
        w.forward = 0.8f;
        fx.mark(w, 0.02f);
        assertEquals(0, w.last);
        assertEquals(1.12f, w.tracks.points[0].position.x, EPS);
        w.point.z += 1;
        fx.mark(w, 0.02f);
        assertEquals(0, w.last);
        fx.mark(w, 0.02f);
        assertEquals(1, w.last);
        w.surface = null;
        fx.mark(w, 0.01f);
        assertEquals(-1, w.last);
    }

    @Test public void midpointBurstHasFourParticlesAndExpiresAfterTwoSeconds() {
        TireParticles e = new TireParticles(new JsonReader().parse(emitter(false)), MIDPOINT);
        float next = e.emit(10, 9.75f, false, CONTACT, VELOCITY, TIRE, 0.8f, 0.5f, 1, 1);
        assertEquals(10, next, EPS);
        assertEquals(4, e.live);
        TireParticles.Particle p = e.pool[0];
        assertEquals(CONTACT, p.position);
        assertEquals(new Vector3(3, 0, 3), p.velocity);
        assertEquals(2, p.life, EPS);
        assertEquals(0.4f, p.size, EPS);
        assertEquals(153, p.r * 255, EPS);
        assertEquals(153, p.alpha * 255, EPS);
        assertEquals(1.5f, e.size(0.5f), EPS);
        assertEquals(0.5f, e.alpha(0.75f), EPS);
        e.advance(2);
        assertEquals(0, e.live);
    }

    @Test public void nightSprayVelocityAndSecondaryAlpha() {
        TireParticles e = new TireParticles(new JsonReader().parse(emitter(true)), MIDPOINT);
        e.emit(10, -1, false, CONTACT, VELOCITY, TIRE, 0.8f, 0.5f, 0, 0.33f);
        e.emit(10, -1, true, CONTACT, VELOCITY, TIRE, 0.8f, 0.5f, 0, 0.33f);
        assertEquals(2, e.live);
        assertEquals(0.9f, e.pool[0].velocity.x, EPS);
        assertEquals(0.8f, e.pool[0].velocity.y, EPS);
        assertEquals(51, e.pool[0].b * 255, EPS);
        assertEquals(50, e.pool[0].alpha * 255, EPS);
        assertEquals(new Vector3(3, 0, 3), e.pool[1].velocity);
        assertEquals(84, e.pool[1].alpha * 255, EPS);
    }

    @Test public void poweredDriftEmitsBothChannelsAndAirCoolsWheel() {
        SurfaceSystem fx = system();
        SurfaceSystem.Wheel w = new SurfaceSystem.Wheel(true, 0);
        w.surface = fx.resolve("id1", 0.4f, false);
        w.pressure = 0.6f;
        w.slip = 1.2f;
        w.forward = 0.8f;
        w.warmth = 1;
        w.velocity.set(6, 0, 8);
        fx.emit(w, 0.02f, true, 30, 0, 0);
        assertEquals(2, w.emitter.live);
        assertEquals(0.11939045f * 5 * 0.885f, w.emitter.pool[0].life, EPS);
        assertEquals(0.2f * (1.475f * 1.2f - 0.6f) / 2.7f, fx.skidLevel(), EPS);
        float warm = w.warmth;
        w.surface = null;
        fx.emit(w, 0.02f, true, 30, 0, 0);
        assertEquals(-1, w.primary, EPS);
        assertEquals(-1, w.secondary, EPS);
        assertEquals(warm - 0.02f, w.warmth, EPS);
    }
}
