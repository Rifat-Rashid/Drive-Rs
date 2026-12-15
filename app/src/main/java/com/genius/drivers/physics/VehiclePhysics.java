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

    /** Vertices use +Z forward. For an upward face, (b-a) cross (c-a) points up. */
    public void addRoad(float[] xyz, int[] triangles) {
        addRoad(xyz, triangles, 15);
    }

    public synchronized void addRoad(float[] xyz, int[] triangles, int layer) {
        addMesh(scene(), xyz, triangles, layer);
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
    private static native void addMesh(long handle, float[] xyz, int[] indices, int layer);
    private static native void resetBody(long handle, float x, float y, float z, float heading, float[] state);
    private static native void simulate(long handle, float[] command, float[] state);
    private static native void destroy(long handle);
}
