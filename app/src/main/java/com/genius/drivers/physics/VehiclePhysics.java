package com.genius.drivers.physics;

/** One native scene, driven by the simulation thread. Close when unloading the scene. */
public final class VehiclePhysics implements AutoCloseable {
    public static final float STEP = 0.01f;
    static {
        System.loadLibrary("drivephysics");
    }

    private final VehicleState state;
    private long handle;

    public VehiclePhysics(VehicleConfig config) {
        state = new VehicleState(config.count);
        handle = create(config.parameters, config.shapes);
        if (handle == 0) throw new IllegalStateException("Could not initialize PhysX");
    }

    public synchronized void addPlane(float y) {
        addPlane(scene(), y);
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
            return attachMesh(scene(), road.mesh, layer);
        }
    }

    /** Unload a chunk and clear its wheel contacts. Stale handles are harmless. */
    public synchronized boolean removeRoad(int roadHandle) {
        if (!detachMesh(scene(), roadHandle, state.packet)) return false;
        state.decode();
        return true;
    }

    public synchronized void reset(float x, float y, float z, float headingDegrees) {
        resetBody(scene(), x, y, z, headingDegrees, state.packet);
        state.decode();
    }

    public synchronized void step(DriveCommand command) {
        if (command.motorTorque.length != state.rpm.length) throw new IllegalArgumentException("Wheel count");
        simulate(scene(), command.encode(), state.packet);
        state.decode();
    }

    /** Read on the simulation thread. Updated in place by step() and reset(). */
    public VehicleState state() {
        return state;
    }

    private long scene() {
        if (handle == 0) throw new IllegalStateException("Physics scene is closed");
        return handle;
    }

    @Override public synchronized void close() {
        if (handle != 0) destroy(handle);
        handle = 0;
    }

    private static native long create(float[] parameters, float[] shapes);
    private static native void addPlane(long handle, float y);
    private static native long cookMesh(float[] xyz, int[] indices);
    private static native void freeMesh(long mesh);
    private static native int attachMesh(long handle, long mesh, int layer);
    private static native boolean detachMesh(long handle, int roadHandle, float[] state);
    private static native void resetBody(long handle, float x, float y, float z, float heading, float[] state);
    private static native void simulate(long handle, float[] command, float[] state);
    private static native void destroy(long handle);
}
