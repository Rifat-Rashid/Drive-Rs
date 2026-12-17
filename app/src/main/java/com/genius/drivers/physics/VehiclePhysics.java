package com.genius.drivers.physics;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.Arrays;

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
    // Owner only. Commands are consumed before snapshots replace them in the same buffer.
    private float[] packet;
    private long handle;
    private final ArrayList<Cones> cones = new ArrayList<>();
    private int nextGroup;
    private Flags flags;
    private boolean fences;
    private float[] flagTrigger;
    private int playerLayer;
    private float playerMph;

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
        owner.reservePacket();
    }

    /**
     * Add another dynamic chassis to this scene. Reset it to its spawn pose
     * and fill its retained command before each owner step. Close to despawn.
     */
    public synchronized VehiclePhysics addVehicle(VehicleConfig config, DriveCommand command) {
        if (command.motorTorque.length != config.count) throw new IllegalArgumentException("Wheel count");
        return new VehiclePhysics(this, config, command);
    }

    private void reservePacket() {
        // The maximum state is always larger than a command. Keep spare capacity on despawn.
        int needed = 0;
        for (int i = 0; i < members.size(); ++i)
            needed = Math.addExact(needed, VehicleState.capacity(members.get(i).state.rpm.length));
        if (packet == null) packet = new float[needed];
        else if (packet.length < needed) packet = new float[Math.max(needed, packet.length + packet.length / 2)];
    }

    private void decodeStates() {
        int offset = 0;
        for (int i = 0; i < members.size(); ++i) offset = members.get(i).state.decode(packet, offset);
    }

    public synchronized void addPlane(float y) {
        addPlane(ownerHandle(), y);
    }

    /** Course props never count as vehicles or drivable surfaces. */
    public abstract class Props implements AutoCloseable {
        public static final int STRIDE = 8;
        public final int count;
        public final float[] poses;
        private float[] previous, current;
        private final Quaternion rotation = new Quaternion(), target = new Quaternion();

        private Props(int count) {
            this.count = count;
            if (count == 0) throw new IllegalArgumentException("Empty prop group");
            poses = new float[Math.multiplyExact(count, STRIDE)];
        }

        final void initialize() {
            previous = poses.clone();
            current = poses.clone();
        }

        abstract void read(float[] out);
        @Override public abstract void close();

        final void capture() {
            float[] scratch = previous;
            previous = current;
            current = scratch;
            read(current);
        }

        /** Render poses in simulation axes. Each row contains XYZ, quaternion XYZW and uniform scale. */
        public float[] interpolate(float alpha) {
            synchronized (owner) {
                if (flags != this && !cones.contains(this)) throw new IllegalStateException("Closed prop group");
                if (!(alpha >= 0 && alpha <= 1)) throw new IllegalArgumentException("Interpolation fraction");
                for (int i = 0; i < poses.length; i += STRIDE) {
                    for (int j = i; j < i + 3; ++j)
                        poses[j] = previous[j] + alpha * (current[j] - previous[j]);
                    rotation.set(previous[i+3], previous[i+4], previous[i+5], previous[i+6]);
                    target.set(current[i+3], current[i+4], current[i+5], current[i+6]);
                    rotation.slerp(target, alpha).nor();
                    poses[i+3] = rotation.x;
                    poses[i+4] = rotation.y;
                    poses[i+5] = rotation.z;
                    poses[i+6] = rotation.w;
                    poses[i+7] = current[i+7];
                }
                return poses;
            }
        }
    }

    public final class Cones extends Props {
        private final int id = ++nextGroup;
        private final String name;

        private Cones(JsonValue group) {
            super(group.size);
            name = group.name;
            int index = 0;
            for (JsonValue row : group) {
                if (row.size != STRIDE) throw new IllegalArgumentException("Prop transform");
                for (JsonValue component : row) poses[index++] = component.asFloat();
            }
        }

        @Override void read(float[] out) { readCones(handle, id, out); }

        @Override public void close() {
            synchronized (owner) {
                if (cones.remove(this)) detachCones(handle, id);
            }
        }
    }

    /** A triangle under a cone can belong to the adjacent road tile. */
    private float support(float x,float y,float z) {
        float above=y+3;
        float gap=linecastDistance(x,above,z,x,y-20,z,(1<<9)|(1<<15));
        return above-gap;
    }

    public synchronized boolean supportsCones(JsonValue group) {
        for (JsonValue row:group) {
            if (!Float.isFinite(support(row.getFloat(0),row.getFloat(1),row.getFloat(2)))) return false;
        }
        return true;
    }

    public synchronized Cones addCones(JsonValue spec, String eventName) {
        return addCones(spec,eventName,false);
    }

    /** A world group waits for supporting road triangles. Course transforms are used verbatim. */
    public synchronized Cones addCones(JsonValue spec, String eventName, boolean streamed) {
        long scene = ownerHandle();
        for (Cones active:cones) if (active.name.equals(eventName))
            throw new IllegalStateException("Prop group already active: " + eventName);
        if (spec.getInt("schemaVersion") != 1 || !spec.getBoolean("gravity") ||
            spec.getInt("collision") != 0 || spec.getInt("constraints") != 0 || spec.getInt("interpolate") != 1)
            throw new IllegalArgumentException("Unsupported prop settings");
        JsonValue group = spec.require("groups").get(eventName);
        if (group == null || !group.name.equals(eventName)) return null;
        Cones next = new Cones(group);
        if (streamed) {
            float[] poses=next.poses;
            for (int i=0;i<poses.length;i+=Props.STRIDE) {
                float ground=support(poses[i],poses[i+1],poses[i+2]);
                if (!Float.isFinite(ground)) return null;
                // A convex body below a one-sided surface cannot settle on it.
                if (poses[i+1]<ground) poses[i+1]=ground+.01f;
            }
        }
        next.initialize();
        attachCones(scene, next.id, spec.require("vertices").asFloatArray(), next.poses, spec.getInt("layer"),
                spec.getFloat("mass"), spec.getFloat("drag"), spec.getFloat("angularDrag"));
        cones.add(next);
        return next;
    }

    /** A removed flag retains its slot and has scale zero. */
    public final class Flags extends Props {
        private Flags(int count) { super(count); }

        @Override void read(float[] out) { readFlags(handle, out); }

        @Override public void close() {
            synchronized (owner) {
                if (flags != this) return;
                detachFlags(handle);
                flags = null;
            }
        }
    }

    /** Configure the player's local +Z trigger capsule before attaching flags or fences. */
    public synchronized void setFlagTrigger(float[] centerRadiusHeight, int bodyLayer) {
        ownerHandle();
        if (centerRadiusHeight == null || centerRadiusHeight.length != 5 || bodyLayer < 0 || bodyLayer >= 32)
            throw new IllegalArgumentException("Invalid flag trigger");
        if (flags != null || fences) {
            if (playerLayer == bodyLayer && Arrays.equals(flagTrigger, centerRadiusHeight)) return;
            throw new IllegalStateException("Cannot replace the active player trigger");
        }
        flagTrigger = centerRadiusHeight.clone();
        playerLayer = bodyLayer;
    }

    /** World XYZ and yaw in degrees, one row per flag. */
    public synchronized Flags addFlags(float[][] sites) {
        long scene = ownerHandle();
        if (flags != null) throw new IllegalStateException("Flag group is already active");
        if (flagTrigger == null) throw new IllegalStateException("Missing player trigger");
        Flags next = new Flags(sites.length);
        float[] markers = new float[sites.length * 4];
        for (int i = 0; i < sites.length; ++i) {
            if (sites[i].length != 4) throw new IllegalArgumentException("Flag transform");
            System.arraycopy(sites[i], 0, markers, i * 4, 4);
        }
        attachFlags(scene, markers, flagTrigger, playerLayer);
        next.read(next.poses);
        next.initialize();
        flags = next;
        return next;
    }

    /** Each row holds world XYZ, quaternion XYZW, scaled half extents, local center and mass. */
    public synchronized void addFences(float[] rows) {
        long scene = ownerHandle();
        if (fences) throw new IllegalStateException("Fence group is already active");
        if (flagTrigger == null) throw new IllegalStateException("Missing player trigger");
        attachFences(scene, rows, flagTrigger, playerLayer);
        fences = true;
    }

    /** Each released slot persists as index, world XYZ, quaternion XYZW and alive (1 or 0). */
    public synchronized int readFences(float[] out) {
        long scene = ownerHandle();
        return fences ? readFencePoses(scene, out) : 0;
    }

    /** Game speed before this simulation step, used by player trigger enters. */
    public synchronized void setPlayerMph(float mph) {
        ownerHandle();
        if (!Float.isFinite(mph)) throw new IllegalArgumentException("Invalid player speed");
        playerMph = mph;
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

    /** Each row contains center, axis, radius, half segment and layer. A zero
     * radius denotes a box with half extents in the axis fields. Retire via removeRoad. */
    public synchronized int addScenery(float[] rows) {
        return attachScenery(ownerHandle(), rows);
    }

    private static native int attachScenery(long handle, float[] rows);

    /** Unload a chunk and clear its wheel contacts. Stale handles are harmless. */
    public synchronized boolean removeRoad(int roadHandle) {
        if (!detachMesh(ownerHandle(), roadHandle, packet)) return false;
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
            resetBody(bodyHandle(), x, y, z, headingDegrees, owner.packet);
            state.decode(owner.packet, 0);
        }
    }

    /** Integrate every active chassis once, then refresh all snapshots in place. */
    public void step(DriveCommand command) {
        step(command, 0);
    }

    /** A single pavement wetness sample applies to all vehicles in the scene. */
    public void step(DriveCommand command, float roadWetness) {
        step(command, roadWetness, null);
    }

    /** Each wheel samples winter at its latest completed fixed-step contact. */
    public synchronized void step(DriveCommand command, float roadWetness, AlpineWinter winter) {
        long scene = ownerHandle();
        if (command.motorTorque.length != state.rpm.length) throw new IllegalArgumentException("Wheel count");
        float pavementGrip = RoadGrip.scale(roadWetness);
        if (winter != null && !winter.enabled()) winter = null;
        int used = command.encode(packet, 0, state, winter, pavementGrip);
        for (int i = 1; i < members.size(); ++i) {
            VehiclePhysics member = members.get(i);
            used = member.attachedCommand.encode(packet, used, member.state, winter, pavementGrip);
        }
        simulate(scene, packet, used, playerMph, pavementGrip);
        for (int i=0; i<cones.size(); ++i) cones.get(i).capture();
        if (flags != null) flags.capture();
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
                cones.clear();
                flags = null;
                fences = false;
                flagTrigger = null;
                packet = null;
            } else {
                release();
                members.remove(this);
            }
        }
    }

    private static native long create(long owner, float[] parameters, float[] shapes);
    private static native void addPlane(long handle, float y);
    private static native void attachCones(long handle, int group, float[] vertices, float[] poses, int layer,
                                           float mass, float drag, float angularDrag);
    private static native void readCones(long handle, int group, float[] poses);
    private static native void detachCones(long handle, int group);
    private static native void attachFlags(long handle, float[] sites, float[] trigger, int bodyLayer);
    private static native void readFlags(long handle, float[] poses);
    private static native void detachFlags(long handle);
    private static native void attachFences(long handle, float[] rows, float[] trigger, int bodyLayer);
    private static native int readFencePoses(long handle, float[] out);
    private static native long cookMesh(float[] xyz, int[] indices);
    private static native void freeMesh(long mesh);
    /** Attach oriented race walls to the shared scene. Retire the group with removeRoad. */
    public synchronized int addBarriers(float[] spec, float[] poses, int layer) {
        return attachBarriers(ownerHandle(),spec,poses,layer);
    }
    private static native int attachBarriers(long handle, float[] spec, float[] poses, int layer);
    private static native int attachMesh(long handle, long mesh, int layer);
    private static native boolean detachMesh(long handle, int roadHandle, float[] states);
    private static native float queryRoadHeight(long handle, float x, float y, float z);
    private static native float querySegment(long handle, float x, float y, float z,
                                             float endX, float endY, float endZ, int layerMask);
    private static native void resetBody(long handle, float x, float y, float z, float heading, float[] state);
    private static native void simulate(long handle, float[] packet, int used, float playerMph, float roadGrip);
    private static native void destroy(long handle);
}
