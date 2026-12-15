package com.genius.drivers.physics;

import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.JsonValue;

/** Body and wheel parameters in the vehicle root's local coordinate system. */
public final class VehicleConfig {
    public final int count;
    public final float mass, comX, comY, comZ;
    public final float[] wheelX, wheelY, wheelZ, radius, suspensionDistance, target;
    public final float[] forwardStiffness, sidewaysStiffness, wheelDamping;
    final float[] parameters;
    final float[] shapes;

    public static VehicleConfig read(JsonValue vehicle) {
        return new VehicleConfig(vehicle.require("physics"));
    }

    private VehicleConfig(JsonValue p) {
        JsonValue wheels = p.require("wheels");
        count = wheels.size;
        if (count < 2 || count > 20) throw new IllegalArgumentException("Wheel count");

        float[] com = vector(p, "com", 3);
        mass = p.getFloat("mass");
        comX = com[0];
        comY = com[1];
        comZ = com[2];
        wheelX = new float[count];
        wheelY = new float[count];
        wheelZ = new float[count];
        radius = new float[count];
        suspensionDistance = new float[count];
        target = new float[count];
        forwardStiffness = new float[count];
        sidewaysStiffness = new float[count];
        wheelDamping = new float[count];

        FloatArray data = new FloatArray(12 + 21 * count);
        data.add(mass, p.getFloat("drag"), p.getFloat("angularDrag"));
        data.addAll(com);
        data.addAll(p.has("inertia") ? vector(p, "inertia", 3) : new float[3]);
        data.add(count, p.getInt("lowSubsteps", 5), p.getInt("highSubsteps", 1));
        int i = 0;
        for (JsonValue wheel : wheels) {
            float[] pos = vector(wheel, "position", 3);
            float[] forward = vector(wheel, "forward", 5);
            float[] side = vector(wheel, "sideways", 5);
            wheelX[i] = pos[0];
            wheelY[i] = pos[1];
            wheelZ[i] = pos[2];
            radius[i] = wheel.getFloat("radius");
            suspensionDistance[i] = wheel.getFloat("travel");
            target[i] = wheel.getFloat("target");
            wheelDamping[i] = wheel.getFloat("damping");
            forwardStiffness[i] = forward[4];
            sidewaysStiffness[i] = side[4];
            data.addAll(pos);
            data.add(radius[i], suspensionDistance[i], wheel.getFloat("spring"));
            data.add(wheel.getFloat("damper"), target[i], wheel.getFloat("appPoint"));
            data.add(wheel.getFloat("mass"), wheelDamping[i]);
            data.addAll(forward);
            data.addAll(side);
            i++;
        }
        parameters = data.toArray();
        shapes = shapeData(p);
    }

    private static float[] vector(JsonValue object, String name, int size) {
        float[] vector = object.require(name).asFloatArray();
        if (vector.length != size) throw new IllegalArgumentException("Invalid " + name);
        return vector;
    }

    // Each shape record has a type, layer, then the shape's local dimensions.
    private static float[] shapeData(JsonValue p) {
        FloatArray data = new FloatArray();
        if (p.has("capsules")) for (JsonValue capsule : p.get("capsules")) {
            data.add(0, capsule.getInt("layer", 8));
            data.addAll(vector(capsule, "center", 3));
            data.add(capsule.getFloat("radius"), capsule.getFloat("height"), capsule.getInt("axis"));
        }
        if (p.has("boxes")) for (JsonValue box : p.get("boxes")) {
            data.add(1, box.getInt("layer", 10));
            data.addAll(vector(box, "center", 3));
            data.addAll(vector(box, "size", 3));
        }
        if (p.has("hull")) addHull(data, p.get("hull"), 10);
        int index = 0;
        if (p.has("hulls")) for (JsonValue hull : p.get("hulls")) {
            int layer = p.has("hullLayers") ? p.get("hullLayers").getInt(index) : 10;
            addHull(data, hull, layer);
            index++;
        }
        return data.toArray();
    }

    private static void addHull(FloatArray data, JsonValue hull, int layer) {
        if (hull.size < 12 || hull.size % 3 != 0) throw new IllegalArgumentException("Hull vertices");
        data.add(2, layer, hull.size / 3);
        data.addAll(hull.asFloatArray());
    }
}
