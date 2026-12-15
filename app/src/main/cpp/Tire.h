#pragma once

#include <cmath>

namespace drive {

struct TireCurve {
    float peakSlip, peak, tailSlip, tail, stiffness;

    float magnitude(float slip) const {
        const float u = std::fabs(slip);
        if (u < peakSlip) {
            const float t = u / peakSlip;
            const float square = t * t;
            return (t + (square - t * square)) * peak;
        }
        if (u < tailSlip) {
            const float t = (u - peakSlip) / (tailSlip - peakSlip);
            const float square = t * t;
            const float delta = tail - peak;
            return peak + ((t * square) * (delta * -2.f) + square * (delta * 3.f));
        }
        return tail;
    }
};

struct Tire {
    TireCurve longitudinal, lateral;
};

// PhysX supplies the slips and filtered load. The controller supplies the
// surface-dependent stiffness, applied after limiting combined tire force.
inline void tireForce(const void* data, float, float longSlip, float latSlip, float,
                      float, float radius, float, float, float, float load, float, float,
                      float& torque, float& forward, float& sideways, float& aligning) {
    const Tire& tire = *static_cast<const Tire*>(data);
    const float x = (longSlip >= 0 ? 1.f : -1.f) * tire.longitudinal.magnitude(longSlip);
    const float y = (latSlip >= 0 ? -1.f : 1.f) * tire.lateral.magnitude(latSlip);
    const float nx = x / tire.longitudinal.peak;
    const float ny = y / tire.lateral.peak;
    const float demand = nx * nx + ny * ny;
    const float scale = demand > 1.f ? 1.f / std::sqrt(demand) : 1.f;
    forward = x * load * scale * tire.longitudinal.stiffness;
    sideways = y * load * scale * tire.lateral.stiffness;
    torque = -forward * radius;
    aligning = 0.f;
}

} // namespace drive
