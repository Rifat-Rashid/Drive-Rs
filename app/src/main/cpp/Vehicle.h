#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

namespace physx { class PxTriangleMesh; }

namespace drive {

constexpr unsigned MaxWheels = 20;
constexpr unsigned ConfigBase = 12, WheelConfig = 21;
constexpr unsigned CommandBase = 13, WheelCommand = 6;
constexpr unsigned StateBase = 13, WheelState = 20;
constexpr unsigned MaxImpacts = 32, ImpactHeader = 2, ImpactFields = 3;
constexpr unsigned impactOffset(unsigned count) { return StateBase + WheelState * count; }
constexpr unsigned stateCapacity(unsigned count) {
    return impactOffset(count) + ImpactHeader + MaxImpacts * ImpactFields;
}

// A cooked mesh retains one SDK reference. Each attached shape takes another.
class RoadMesh final {
public:
    RoadMesh(const float* xyz, size_t floats, const uint32_t* indices = nullptr, size_t count = 0);
    ~RoadMesh();
    RoadMesh(const RoadMesh&) = delete;
    RoadMesh& operator=(const RoadMesh&) = delete;

private:
    friend class Vehicle;
    physx::PxTriangleMesh* mesh;
};

class Vehicle final {
public:
    Vehicle(const float* config, size_t configLength, const float* shapes, size_t shapeLength);
    Vehicle(Vehicle& owner, const float* config, size_t configLength, const float* shapes, size_t shapeLength);
    ~Vehicle();
    unsigned wheels() const;
    size_t memberCount() const;
    Vehicle& member(size_t index);
    void addPlane(float height);
    int addMesh(const float* xyz, size_t floats, const uint32_t* indices, size_t count, int layer);
    int addMesh(const RoadMesh& road, int layer);
    int addScenery(const float* rows, size_t length);
    int addBarriers(const float* spec, size_t specSize, const float* poses, size_t poseFloats, int layer);
    bool removeRoad(int handle);
    float roadHeight(float x, float y, float z) const;
    float linecastDistance(float x, float y, float z, float endX, float endY, float endZ,
                           uint32_t layerMask) const;
    // Each loaded road tile owns an independent group of uniformly scaled props.
    void addCones(int group, const float* vertices, size_t vertexFloats, const float* poses, size_t poseFloats,
                  int layer, float mass, float drag, float angularDrag);
    const float* conePoses(int group, size_t poseFloats);
    void clearCones(int group);
    // Course markers use world XYZ and yaw in degrees. The player's trigger
    // capsule is local XYZ, radius and total height along +Z.
    void addFlags(const float* markers, size_t markerFloats, const float* trigger, size_t triggerFloats,
                  int bodyLayer);
    const float* flagPoses(size_t poseFloats);
    // Road props occupy the same layer and use the same player sensor as flags.
    // Each input is XYZ, quaternion XYZW, half extents, local center and mass.
    void addFences(const float* rows, size_t rowFloats, const float* trigger, size_t triggerFloats,
                   int bodyLayer);
    // Return every released slot, including expired slots. Output stride is nine floats.
    size_t fencePoses(const float*& data, size_t capacity);
    void clearFlags();
    void reset(float x, float y, float z, float headingDegrees);
    void setCommand(const float* command);
    void advance(float playerMph = 0.f, float roadGrip = 1.f);
    void step(const float* command);
    // Reserve stateCapacity(wheels()) floats. Only the returned prefix is valid.
    unsigned snapshot(float* state) const;

private:
    struct Scene;
    struct World;
    Vehicle(std::shared_ptr<Scene> shared, const float* config, size_t configLength,
            const float* shapes, size_t shapeLength);
    void attachBreakables(const float* rows, size_t rowFloats, const float* trigger, size_t triggerFloats,
                          int bodyLayer, bool fences);
    // The scene outlives every member's body, wheel constraints and query.
    std::shared_ptr<Scene> scene;
    std::unique_ptr<World> world;
};

} // namespace drive
