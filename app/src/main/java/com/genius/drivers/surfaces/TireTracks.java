package com.genius.drivers.surfaces;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonValue;

/** One shared point/segment ring per ground renderer. All coordinates are still +Z forward. */
final class TireTracks {
    static final class Point {
        final Vector3 position = new Vector3(), left = new Vector3(), right = new Vector3();
        boolean joined;
        float alpha;
    }

    static final class Quad {
        final Vector3 a = new Vector3(), b = new Vector3(), c = new Vector3(), d = new Vector3();
        float alpha0, alpha1;
    }

    final String texture;
    final float[] tint;
    final float uvOffset;
    private final float minDistance, maxDistance, offset, exponent;
    private final int fade;
    final Point[] points;
    final Quad[] quads;
    private final Vector3 center = new Vector3(), edge = new Vector3();
    int count, segments;

    TireTracks(JsonValue config) {
        int capacity = Math.max(10, config.getInt("maxMarks"));
        points = new Point[capacity * 2];
        quads = new Quad[capacity];
        for (int i = 0; i < points.length; ++i) points[i] = new Point();
        for (int i = 0; i < capacity; ++i) quads[i] = new Quad();
        minDistance = config.getFloat("minDistance");
        maxDistance = config.getFloat("maxDistance");
        offset = config.getFloat("groundOffset");
        uvOffset = config.getFloat("textureOffsetY");
        fade = (int) (capacity * config.getFloat("fadeOutRange"));
        float bias = 0.5f + 0.5f * config.getFloat("pressureBoost");
        exponent = -1.4427f * (float) Math.log(1 - bias);
        texture = config.getString("texture");
        tint = config.require("tint").asFloatArray();
    }

    boolean gap(Vector3 contact,int last) {
        return last>=0 && contact.dst2(points[last%points.length].position)>maxDistance*maxDistance;
    }

    int add(Vector3 contact, Vector3 normal, float pressure, float skid, float width, int last) {
        if (skid <= 0 || pressure <= 0) return -1;
        float alpha = pressure >= 1 ? skid : (1 - (float) Math.pow(1 - pressure, exponent)) * skid;
        if (alpha <= 0) return -1;
        center.set(contact).mulAdd(normal, offset);
        Point prev = last < 0 ? null : points[last % points.length];
        if (prev != null) {
            float distance = center.dst(prev.position);
            if (distance < minDistance || distance > maxDistance) return last;
        }
        Point p = points[count % points.length];
        p.position.set(center);
        p.alpha = Math.min(alpha, 1f);
        p.joined = prev != null && last > count - points.length;
        if (p.joined) {
            edge.set(center).sub(prev.position).crs(normal);
            float length = edge.len();
            edge.scl(length > 1e-5f ? width * 0.5f / length : 0);
            p.left.set(center).add(edge);
            p.right.set(center).sub(edge);
            if (!prev.joined) {
                // The first segment duplicates the new edges at both ends.
                prev.left.set(p.left);
                prev.right.set(p.right);
            }
            Quad q = quads[segments++ % quads.length];
            q.a.set(prev.left);
            q.b.set(prev.right);
            q.c.set(p.left);
            q.d.set(p.right);
            q.alpha0 = prev.alpha;
            q.alpha1 = p.alpha;
        }
        return count++;
    }

    /** Index is relative to the oldest live quad. The second end has an additive 1/L. */
    float alpha(int index, boolean end) {
        int first = Math.max(0, segments - quads.length);
        Quad q = quads[(first + index) % quads.length];
        float a = end ? q.alpha1 : q.alpha0;
        int j = Math.max(quads.length - segments, 0) + index;
        if (j >= fade) return a;
        return a * j / fade + (end ? 1f / fade : 0);
    }
}
