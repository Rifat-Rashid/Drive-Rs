package com.genius.drivers.traffic;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;

import java.nio.ByteBuffer;
import java.util.Random;

/** Non-racing lanes in simulation coordinates. Road meshes use the same origin. */
final class TrafficNetwork {
    static final class Lane {
        final int limit;
        final Point[] points;
        int density;

        Lane(int limit, int count) {
            this.limit = limit;
            points = new Point[count];
        }
    }

    static final class Point {
        final Lane lane;
        final int index;
        final float x, y, z;
        Point next;
        Point[] branches;
        int cooling;

        Point(Lane lane, int index, ByteBuffer data) {
            this.lane = lane;
            this.index = index;
            x = data.getFloat();
            y = data.getFloat();
            z = data.getFloat();
            if (!Float.isFinite(x+y+z)) throw new IllegalArgumentException("Traffic coordinate");
        }

        float distance2(VehicleState car) {
            return Vector3.dst2(car.x, car.y, car.z, x, y, z);
        }

        float heading() {
            return (float)Math.toDegrees(Math.atan2(next.x - x, next.z - z));
        }

        // Lookahead follows the current lane until its last point.
        Point preview(Random random) {
            if (next != null || branches == null) return next;
            return branches[random.nextInt(branches.length)];
        }

        // All lanes and traffic models in this graph have vehicle type zero.
        Point exit(Point previous, float mph, Random random) {
            if (branches == null) return next;
            if (previous == null || mph < 60 || branches.length < 2)
                return branches[random.nextInt(branches.length)];
            float best = Float.POSITIVE_INFINITY;
            Point choice = null;
            for (Point candidate : branches) {
                float turn = angle(previous, this, candidate);
                if (turn < best) {
                    best = turn;
                    choice = candidate;
                }
            }
            return choice;
        }

        static float angle(Point a, Point b, Point c) {
            float x = b.x - a.x, z = b.z - a.z;
            float u = c.x - b.x, v = c.z - b.z;
            double denom = Math.sqrt((x*x + z*z) * (u*u + v*v));
            if (denom < 1e-15) return 0;
            double dot = (x*u + z*v) / denom;
            return (float)Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
        }
    }

    final Random random;
    final Point[] points;
    final Lane[] lanes;
    private final Point[] spawn, denseSpawn, candidates;
    private final int checks;
    private final float minimum2, visible2;
    final float outer2, reach2;
    private int cursor, count, denseCount, available;

    TrafficNetwork(byte[] bytes, JsonValue settings, Random random) {
        this.random = random;
        minimum2 = square(settings.getFloat("minSpawnZone"));
        visible2 = square(settings.getFloat("actizeZone"));
        outer2 = square(settings.getFloat("spawnZone"));
        reach2 = square(settings.getFloat("waypointRadius"));
        ByteBuffer data = ByteBuffer.wrap(bytes);
        if (data.getInt() != 0x44525431) throw new IllegalArgumentException("Lane version");
        int laneCount = data.getInt(), pointCount = data.getInt();
        if (laneCount < 1 || pointCount < laneCount || data.remaining() < laneCount*8L + pointCount*13L)
            throw new IllegalArgumentException("Lane count");
        lanes = new Lane[laneCount];
        points = new Point[pointCount];
        int first = 0;
        for (int i = 0; i < lanes.length; i++) {
            int limit = data.getInt(), n = data.getInt();
            if (limit <= 0 || n < 1 || n > pointCount - first)
                throw new IllegalArgumentException("Invalid lane");
            lanes[i] = new Lane(limit, n);
            first += n;
        }
        if (first != pointCount) throw new IllegalArgumentException("Point count");
        int[][] links = new int[pointCount][];
        int k = 0;
        for (Lane lane : lanes) {
            for (int i = 0; i < lane.points.length; i++, k++) {
                Point p = lane.points[i] = points[k] = new Point(lane, i, data);
                if (i > 0) lane.points[i - 1].next = p;
                int n = data.get() & 0xff;
                if (n == 0) continue;
                links[k] = new int[n];
                for (int j = 0; j < n; j++) links[k][j] = data.getInt();
            }
        }
        if (data.hasRemaining()) throw new IllegalArgumentException("Unexpected traffic data");
        for (int i = 0; i < points.length; i++) {
            int[] ids = links[i];
            if (ids == null) continue;
            Point p = points[i];
            p.branches = new Point[ids.length];
            for (int j = 0; j < ids.length; j++) {
                int id = ids[j];
                if (id < 0 || id >= points.length) throw new IllegalArgumentException("Junction index");
                p.branches[j] = points[id];
            }
        }
        spawn = new Point[points.length];
        denseSpawn = new Point[points.length];
        checks = settings.getInt("maxChecksPerFrame");
        candidates = new Point[Math.multiplyExact(checks,2)];
        // Use the same single random draw per waypoint in either graphics mode.
        // Every original candidate remains available in the denser population.
        for (Point p : points) {
            int pick = random.nextInt(3);
            if (p.next == null) continue;
            if (pick == 1) spawn[count++] = p;
            if (pick != 0) denseSpawn[denseCount++] = p;
        }
    }

    private static float square(float f) { return f*f; }

    void reset() {
        cursor = available = 0;
        for (Lane lane : lanes) lane.density = 0;
        for (Point p : points) p.cooling = 0;
    }

    boolean eligible(float d2, boolean visible) {
        return d2 < outer2 && (d2 > visible2 || (d2 > minimum2 && !visible));
    }

    void scan(VehicleState player, PerspectiveCamera camera) {
        scan(player,camera,false);
    }

    void scan(VehicleState player, PerspectiveCamera camera, boolean enhanced) {
        available = 0;
        Point[] source = enhanced ? denseSpawn : spawn;
        int size = enhanced ? denseCount : count;
        int end = Math.min(size,enhanced ? checks*2 : checks);
        for (int i = 0; i < end; ++i) {
            if (cursor >= size) cursor = 0;
            Point p = source[cursor++];
            if (p.cooling > 0 && --p.cooling > 0) continue;
            float d2 = p.distance2(player);
            if (d2 >= outer2 || d2 <= minimum2) continue;
            boolean visible = camera.frustum.pointInFrustum(p.x, p.y, -p.z);
            if (eligible(d2, visible)) candidates[available++] = p;
        }
        // Consecutive staggered passes share their boundary sample.
        if (cursor > 0) --cursor;
    }

    Point draw() {
        if (available == 0) return null;
        int index = random.nextInt(available);
        Point p = candidates[index];
        candidates[index] = candidates[--available];
        return p;
    }
}
