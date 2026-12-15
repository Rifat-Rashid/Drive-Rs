#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

namespace drive {

constexpr unsigned MaxWheels = 20;
constexpr unsigned ConfigBase = 12, WheelConfig = 21;
constexpr unsigned CommandBase = 13, WheelCommand = 6;
constexpr unsigned StateBase = 13, WheelState = 20;

class Vehicle final {
public:
    Vehicle(const float* config, size_t configLength, const float* shapes, size_t shapeLength);
    ~Vehicle();
    unsigned wheels() const;
    void addPlane(float height);
    void addMesh(const float* xyz, size_t floats, const uint32_t* indices, size_t count, int layer);
    void reset(float x, float y, float z, float headingDegrees);
    void step(const float* command);
    void snapshot(float* state) const;

private:
    struct World;
    std::unique_ptr<World> world;
};

} // namespace drive
