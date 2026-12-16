#include "../Tire.h"
#include "../Vehicle.h"

#include <algorithm>
#include <array>
#include <cstdio>
#include <stdexcept>
#include <vector>

using namespace drive;
using Values = std::vector<float>;

static void check(bool ok, const char* message) {
    if (!ok) throw std::runtime_error(message);
}

// Optional little-endian input stream for testing a specific vehicle and a
// reference force table without including either in the executable or APK.
static Values readFloats() {
    uint32_t size = 0;
    check(std::fread(&size, sizeof(size), 1, stdin) == 1 && size <= 10000000, "Input size");
    Values values(size);
    check(std::fread(values.data(), sizeof(float), size, stdin) == size, "Incomplete input");
    return values;
}

static void testTires(const Values& table) {
    check(table.size() % 18 == 0, "Invalid force table");
    float maxError = 0;
    unsigned mismatches = 0;
    for (size_t i = 0; i < table.size(); i += 18) {
        auto* p = table.data() + i;
        Tire tire{{p[0], p[1], p[2], p[3], p[4]}, {p[5], p[6], p[7], p[8], p[9]}};
        for (float friction : {1.f, 0.125f}) {
            float result[4]{};
            tireForce(&tire, friction, p[10], p[11], 0, 0, p[13], 1 / p[13], 0, 0, p[12],
                      9.81f, 1 / 9.81f, result[0], result[1], result[2], result[3]);
            for (unsigned k = 0; k < 4; ++k) {
                float delta = std::fabs(result[k] - p[14 + k]);
                check(std::isfinite(delta), "Non-finite tire force");
                if (delta > 0) ++mismatches;
                maxError = std::max(maxError, delta);
            }
        }
    }
    std::printf("tireCases=%zu frictionInputs=2 mismatchedScalars=%u maxError=%.9f\n",
                table.size() / 18, mismatches, maxError);
    check(maxError <= 0.001f, "Tire reference discrepancy");
}

static void testScene(const Values& config, const Values& geometry, bool mesh) {
    Vehicle car(config.data(), config.size(), geometry.data(), geometry.size());
    check(car.wheels() == 4, "Four-wheel test fixture required");
    Values input(CommandBase + 4 * WheelCommand);
    Values state(StateBase + 4 * WheelState);
    for (int i = 0; i < 4; ++i) {
        const auto* w = config.data() + ConfigBase + WheelConfig * i;
        auto* c = input.data() + CommandBase + WheelCommand * i;
        c[3] = w[15];
        c[4] = w[20];
        c[5] = w[10];
    }
    constexpr float vertices[] = {-100, 0, -100, -100, 0, 100, 100, 0, 100, 100, 0, -100};
    constexpr uint32_t triangle[] = {0, 1, 2, 2, 3, 0};
    if (mesh) car.addMesh(vertices, 12, triangle, 6, 15);
    else car.addPlane(0);

    auto run = [&](int frames, float torque, float brake, float steer) {
        for (int i = 0; i < 4; ++i) {
            auto* command = input.data() + CommandBase + WheelCommand * i;
            command[0] = i < 2 ? steer : 0;
            command[1] = i >= 2 ? torque : 0;
            command[2] = brake;
        }
        for (int i = 0; i < frames; ++i) {
            // Keep the actor awake while measuring equilibrium. A sleeping
            // vehicle retains its last contact samples from before sleep.
            if (input[6] != 0) std::copy_n(state.data() + 7, 6, input.data() + 7);
            car.step(input.data());
            car.snapshot(state.data());
            for (float value : state) check(std::isfinite(value), "Non-finite snapshot");
        }
    };
    car.reset(0, 1.5f, 0, 0);
    run(1, 0, 0, 0);
    check(state[StateBase + 7] == -1, "Unexpected airborne contact");
    input[6] = 1;
    run(299, 0, 0, 0);
    input[6] = 0;
    float restY = state[1], load = 0;
    for (int i = 0; i < 4; ++i) {
        const float* hit = state.data() + StateBase + WheelState * i;
        check(hit[7] == (mesh ? 15 : 0), "Missing or incorrect wheel contact");
        check(hit[12] > 0.99f && hit[6] < 0, "Ground normal or hit point");
        load += hit[3];
    }
    std::printf("settleY=%g Vy=%g loadN=%g weightN=%g suspension=%g\n",
                restY, state[8], load, config[0] * 9.81f, state[StateBase + 4]);
    // The reported load is the last substep's spring force. The integrated
    // body velocity includes all substeps, so test equilibrium using the pose.
    const float* front = config.data() + ConfigBase;
    const float expectedHeight = front[3] + (1 - front[7]) * front[4] - front[1];
    check(load > 0 && std::fabs(restY - expectedHeight) < .01f && std::fabs(state[8]) < .01f,
          "Suspension did not settle");
    run(300, 450, 0, 0);
    float speed = state[9], z = state[2];
    check(speed > 3 && z > 5 && std::fabs(state[0]) < 0.2f, "Forward acceleration");
    run(100, 200, 0, 12);
    float yaw = state[11], turnX = state[0];
    check(yaw > 0 && turnX > 0, "Positive steering must turn toward +X");
    run(200, 0, 1400, 0);
    float stop = std::hypot(state[7], state[9]);
    check(stop < 0.4f, "Failed to brake");
    car.reset(0, 1.f, 0, 90);
    run(300, 0, 0, 0);
    run(150, -400, 0, 0);
    check(state[7] < -1 && std::fabs(state[9]) < .2f, "Reverse and heading conversion");
    std::printf("surface=%s restY=%.5f loadN=%.2f speed3s=%.5f distance3s=%.5f "
                "yawRate=%.5f turnX=%.5f stopSpeed=%.5f reverseVX=%.5f\n",
                mesh ? "mesh" : "plane", restY, load, speed, z, yaw, turnX, stop, state[7]);
}

static void testStreaming(const Values& config, const Values& geometry) {
    constexpr float left[] = {-10, 0, -20, -10, 0, 20, 0, 0, 20, 0, 0, -20};
    constexpr uint32_t indices[] = {0, 1, 2, 2, 3, 0};
    constexpr float right[] = {0, 0, -20, 0, 0, 20, 10, 0, 20,
                               10, 0, 20, 10, 0, -20, 0, 0, -20};
    RoadMesh chunk(left, 12, indices, 6);
    Vehicle car(config.data(), config.size(), geometry.data(), geometry.size());
    car.addPlane(-1.f);
    int current = car.addMesh(chunk, 15);
    const int neighbor = car.addMesh(RoadMesh(right, 18), 9);
    check(current > 0 && neighbor > 0 && current != neighbor, "Invalid chunk handles");
    check(!car.removeRoad(0) && !car.removeRoad(-1), "Invalid handles must be inert");
    {
        Vehicle other(config.data(), config.size(), geometry.data(), geometry.size());
        int second = other.addMesh(chunk, 15);
        check(!other.removeRoad(current) && !car.removeRoad(second), "Handle crossed scenes");
    }
    bool rejected = false;
    try { car.addMesh(chunk, 32); }
    catch (const std::invalid_argument&) { rejected = true; }
    check(rejected, "Invalid contact layer accepted");
    rejected = false;
    try { RoadMesh bad(left, 12); }
    catch (const std::invalid_argument&) { rejected = true; }
    check(rejected, "Incomplete triangle accepted");
    rejected = false;
    constexpr uint32_t invalid[] = {0, 1, 4};
    try { RoadMesh bad(left, 12, invalid, 3); }
    catch (const std::invalid_argument&) { rejected = true; }
    check(rejected, "Out-of-range vertex accepted");

    Values input(CommandBase + car.wheels() * WheelCommand);
    Values state(StateBase + car.wheels() * WheelState);
    for (unsigned i = 0; i < car.wheels(); ++i) {
        const auto* w = config.data() + ConfigBase + WheelConfig * i;
        auto* c = input.data() + CommandBase + WheelCommand * i;
        c[3] = w[15];
        c[4] = w[20];
        c[5] = w[10];
    }
    auto verifyContacts = [&](int leftLayer, int rightLayer) {
        car.snapshot(state.data());
        for (unsigned i = 0; i < car.wheels(); ++i) {
            const auto* hit = state.data() + StateBase + WheelState * i;
            const int expected = config[ConfigBase + WheelConfig * i] < 0 ? leftLayer : rightLayer;
            check(hit[7] == expected, "Incorrect contact after streaming operation");
            if (expected == -1) check(hit[3] == 0, "Unloaded contact retained spring force");
        }
    };
    car.reset(0, 1.5f, 0, 0);
    for (int i = 0; i < 300; ++i) car.step(input.data());
    verifyContacts(15, 9);
    float rest = state[1];
    for (int i = 0; i < 512; ++i) {
        int previous = current;
        check(car.removeRoad(previous), "Could not detach road");
        verifyContacts(-1, 9);
        if (i == 0) {
            car.step(input.data());
            verifyContacts(-1, 9);
        }
        current = car.addMesh(chunk, 15);
        check(!car.removeRoad(previous), "Stale handle detached replacement");
        car.step(input.data());
        verifyContacts(15, 9);
    }
    check(car.removeRoad(neighbor) && car.removeRoad(current), "Final chunk unload");
    verifyContacts(-1, -1);
    for (int i = 0; i < 300; ++i) car.step(input.data());
    verifyContacts(0, 0);
    check(std::fabs(state[1] - rest + 1.f) < .01f, "Static plane lost after chunk unload");
    std::printf("streaming swaps=512 restY=%.5f lowerPlaneY=%.5f\n", rest, state[1]);
}

int main(int argc, char**) {
    try {
        // A synthetic four-wheel fixture permits testing a clean checkout.
        Values config = {1400, 0, 0, 0, -.38f, 0, 0, 0, 0, 4, 5, 1};
        Values shapes = {1, 10, 0, 0, 0, 1.6f, 0.7f, 3.8f};
        for (float z : {1.2f, -1.2f}) for (float x : {.75f, -.75f}) {
            config.insert(config.end(), {x, -.3f, z, .31f, .25f, 50000, 2200, .5f, 0, 20, .25f,
                .4f, 1, .8f, .5f, 1, .2f, 1, .5f, .75f, 1});
        }
        if (argc > 1) {
            config = readFloats();
            shapes = readFloats();
            testTires(readFloats());
        }
        testScene(config, shapes, false);
        testScene(config, shapes, true);
        testStreaming(config, shapes);
        std::puts("PASS");
        return 0;
    } catch (const std::exception& ex) {
        std::fprintf(stderr, "FAIL %s\n", ex.what());
        return 1;
    }
}
