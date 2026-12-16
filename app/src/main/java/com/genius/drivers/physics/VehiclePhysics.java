package com.genius.drivers.physics;

import java.util.ArrayList;

/** One chassis in a native scene. Its owner advances all cars together on the simulation thread. */
public final class VehiclePhysics implements AutoCloseable {
    public static final float STEP = 0.01f;
    static {
        System.loadLibrary("drivephysics");
    }

    private final VehicleState state;
    private final VehiclePhysics owner;
    private final DriveCommand attachedCommand;
    private final ArrayList<VehiclePhysics> members;
    private float[][] inputs, outputs;
    private long handle;

    public VehiclePhysics(VehicleConfig config) {
        this(null, config, null);
    }

    private VehiclePhysics(VehiclePhysics parent, VehicleConfig config, DriveCommand command) {
        owner = parent == null ? this : parent;
        attachedCommand = command;
        members = parent == null ? new ArrayList<>() : parent.members;
        state = new VehicleState(config.count);
        handle = create(parent == null ? 0 : parent.ownerHandle(), config.parameters, config.shapes);
        if (handle == 0) throw new IllegalStateException("Could not initialize PhysX");
        members.add(this);
        owner.resizePackets();
    }

    /**
     * Add another dynamic chassis to this scene. Reset it to its spawn pose
     * and fill its retained command before each owner step. Close to despawn.
     */
    public synchronized VehiclePhysics addVehicle(VehicleConfig config, DriveCommand command) {
        if (command.motorTorque.length != config.count) throw new IllegalArgumentException("Wheel count");
        return new VehiclePhysics(this, config, command);
    }

    private void resizePackets() {
        // Native and Java both append vehicles and preserve order on removal.
        inputs = new float[members.size()][];
        outputs = new float[members.size()][];
        for (int i = 0; i < members.size(); ++i) outputs[i] = members.get(i).state.packet;
    }

    private void decodeStates() {
        for (int i = 0; i < members.size(); ++i) members.get(i).state.decode();
    }

    public synchronized void addPlane(float y) {
        addPlane(ownerHandle(), y);
    }

    /**
     * Reusable native triangle mesh. Close when evicting it from a cache.
     * Active scene attachments keep their own references until removed.
     */
    public static final class Road implements AutoCloseable {
        private long mesh;

        private Road(float[] xyz, int[] triangles) {
            mesh = cookMesh(xyz, triangles);
            if (mesh == 0) throw new IllegalStateException("Could not cook road mesh");
        }

        @Override public synchronized void close() {
            if (mesh != 0) freeMesh(mesh);
            mesh = 0;
        }
    }

    /** Cook without changing a scene. Vertices use +Z forward, with (b-a) cross (c-a) pointing outward. */
    public static Road cookRoad(float[] xyz, int[] triangles) {
        if (triangles == null) throw new IllegalArgumentException("Missing mesh indices");
        return new Road(xyz, triangles);
    }

    /** Cook unindexed triangles, nine floats per face. */
    public static Road cookRoad(float[] xyz) {
        return new Road(xyz, null);
    }

    public int addRoad(float[] xyz, int[] triangles) {
        return addRoad(xyz, triangles, 15);
    }

    public int addRoad(float[] xyz, int[] triangles, int layer) {
        try (Road road = cookRoad(xyz, triangles)) {
            return addRoad(road, layer);
        }
    }

    public int addRoad(float[] xyz, int layer) {
        try (Road road = cookRoad(xyz)) {
            return addRoad(road, layer);
        }
    }

    /** Attach between fixed steps. The positive return value identifies this attachment only. */
    public synchronized int addRoad(Road road, int layer) {
        synchronized (road) {
            if (road.mesh == 0) throw new IllegalStateException("Road mesh is closed");
            return attachMesh(ownerHandle(), road.mesh, layer);
        }
    }

    /** Unload a chunk and clear its wheel contacts. Stale handles are harmless. */
    public synchronized boolean removeRoad(int roadHandle) {
        if (!detachMesh(ownerHandle(), roadHandle, outputs)) return false;
        decodeStates();
        return true;
    }

    /** Y of the nearest loaded pavement (static layer 15) at or below the given world point, or NaN. */
    public float roadHeight(float x, float y, float z) {
        synchronized (owner) {
            return queryRoadHeight(bodyHandle(), x, y, z);
        }
    }

    /** Metres to the closest selected shape along a world-space segment, excluding this chassis.
     * An empty segment, empty layer mask or clear line returns NaN. */
    public float linecastDistance(float x, float y, float z, float endX, float endY, float endZ,
                                  int layerMask) {
        synchronized (owner) {
            return querySegment(bodyHandle(), x, y, z, endX, endY, endZ, layerMask);
        }
    }

    public void reset(float x, float y, float z, float headingDegrees) {
        synchronized (owner) {
            resetBody(bodyHandle(), x, y, z, headingDegrees, state.packet);
            state.decode();
        }
    }

    /** Integrate every active chassis once, then refresh all snapshots in place. */
    public synchronized void step(DriveCommand command) {
        long scene = ownerHandle();
        if (command.motorTorque.length != state.rpm.length) throw new IllegalArgumentException("Wheel count");
        inputs[0] = command.encode();
        for (int i = 1; i < members.size(); ++i) inputs[i] = members.get(i).attachedCommand.encode();
        simulate(scene, inputs, outputs);
        decodeStates();
    }

    /** Read on the simulation thread. Updated in place by step() and reset(). */
    public VehicleState state() {
        return state;
    }

    private long ownerHandle() {
        if (owner != this) throw new IllegalStateException("Only the scene owner can perform this operation");
        return bodyHandle();
    }

    private long bodyHandle() {
        if (handle == 0) throw new IllegalStateException("Physics vehicle is closed");
        return handle;
    }

    private void release() {
        destroy(handle);
        handle = 0;
        state.impactCount = 0;
        state.impactOverflow = false;
    }

    @Override public void close() {
        synchronized (owner) {
            if (handle == 0) return;
            if (this == owner) {
                for (int i = members.size() - 1; i >= 0; --i) members.get(i).release();
                members.clear();
                inputs = outputs = null;
            } else {
                release();
                members.remove(this);
                owner.resizePackets();
            }
        }
    }

    private static native long create(long owner, float[] parameters, float[] shapes);
    private static native void addPlane(long handle, float y);
    private static native long cookMesh(float[] xyz, int[] indices);
    private static native void freeMesh(long mesh);
    private static native int attachMesh(long handle, long mesh, int layer);
    private static native boolean detachMesh(long handle, int roadHandle, float[][] states);
    private static native float queryRoadHeight(long handle, float x, float y, float z);
    private static native float querySegment(long handle, float x, float y, float z,
                                             float endX, float endY, float endZ, int layerMask);
    private static native void resetBody(long handle, float x, float y, float z, float heading, float[] state);
    private static native void simulate(long handle, float[][] commands, float[][] states);
    private static native void destroy(long handle);
}
