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
    Values state(stateCapacity(4));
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
    Values state(stateCapacity(car.wheels()));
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

static Values coast(const Values& config) {
    const auto count = static_cast<unsigned>(config[9]);
    Values input(CommandBase + count * WheelCommand);
    for (unsigned i = 0; i < count; ++i) {
        const auto* wheel = config.data() + ConfigBase + i * WheelConfig;
        auto* command = input.data() + CommandBase + i * WheelCommand;
        command[3] = wheel[15];
        command[4] = wheel[20];
        command[5] = wheel[10];
    }
    return input;
}

static void testSceneQueries(const Values& config) {
    const Values body = {1, 10, 0, 0, 0, 1.6f, .7f, 3.8f};
    Vehicle player(config.data(), config.size(), body.data(), body.size());
    Vehicle ai(player, config.data(), config.size(), body.data(), body.size());
    player.reset(0, 5, 0, 0);
    ai.reset(0, 5, 10, 0);
    constexpr uint32_t indices[] = {0, 1, 2, 2, 3, 0};
    auto deck = [&](float height, int layer) {
        const float p[] = {-20,height,-20, -20,height,20, 20,height,20, 20,height,-20};
        return player.addMesh(p, 12, indices, 6, layer);
    };
    player.addPlane(2);
    deck(1, 9);
    check(std::isnan(player.roadHeight(0, 8, 0)), "Road probe hit terrain, plane or chassis");
    const int lower = deck(-4, 15);
    const int upper = deck(-1, 15);
    check(std::fabs(ai.roadHeight(0, 8, 0) + 1) < 1.e-4f, "Missing upper pavement");
    check(std::fabs(player.roadHeight(0, -2, 0) + 4) < 1.e-4f, "Wrong pavement below overpass");
    check(std::isnan(player.roadHeight(0, -5, 0)), "Pavement probe looked upward");
    check(std::isnan(player.roadHeight(30, 8, 0)), "Pavement probe outside mesh");
    auto front = [&](float z, uint32_t mask) {
        // The segment starts behind the player. Its own front and rear faces must be ignored.
        return player.linecastDistance(0, 5, -3, 0, 5, z, mask);
    };
    check(std::fabs(front(20, 1u << 10) - 11.1f) < 1.e-4f, "Sensor self hit or wrong distance");
    check(std::isnan(front(8, 1u << 10)), "Sensor exceeded endpoint");
    check(std::isnan(front(20, 0)) && std::isnan(front(20, 1u << 15)), "Sensor ignored layer mask");
    check(std::isnan(front(-3, ~0u)), "Zero length sensor reported contact");
    check(std::fabs(ai.linecastDistance(0, 5, 10, 0, 5, -3, ~0u) - 8.1f) < 1.e-4f,
          "Sensor ignored the owner instead of the casting car");
    check(std::fabs(ai.linecastDistance(2, 8, 2, 2, -8, 2, (1u << 9) | (1u << 15)) - 7) < 1.e-4f,
          "Sensor missed nearest static shape");
    const float wall[] = {-5,0,4, -5,10,4, 5,10,4, 5,0,4};
    const int barrier = player.addMesh(wall, 12, indices, 6, 31);
    const uint32_t mask = (1u << 10) | (1u << 31);
    check(std::fabs(front(20, mask) - 7) < 1.e-4f, "Sensor missed closer high-bit layer");
    check(player.removeRoad(barrier) && std::fabs(front(20, mask) - 11.1f) < 1.e-4f,
          "Sensor retained an unloaded obstacle");
    check(player.removeRoad(upper) && std::fabs(ai.roadHeight(0, 8, 0) + 4) < 1.e-4f,
          "Query retained an unloaded road");
    check(player.removeRoad(lower) && std::isnan(ai.roadHeight(0, 8, 0)), "Query retained last surface");
    std::puts("sceneQueries pavement=pass linecast=pass");
}

static void testStartingGrid(const Values& config, const Values& geometry) {
    Vehicle owner(config.data(), config.size(), geometry.data(), geometry.size());
    std::vector<std::unique_ptr<Vehicle>> opponents;
    std::vector<int> attachments;
    constexpr uint32_t indices[] = {0, 1, 2, 2, 3, 0};
    // Four independent surfaces per cell exercise more than a full 36-tile circuit.
    for (int i = 0; i < 36; ++i) {
        const float x = 16.f * (i % 6);
        const float z = 16.f * (i / 6);
        float y = 0;
        for (int layer : {15, 9, 3, 7}) {
            const float p[] = {x-8,y,z-8, x-8,y,z+8, x+8,y,z+8, x+8,y,z-8};
            attachments.push_back(owner.addMesh(p, 12, indices, 6, layer));
            y -= 2;
        }
    }
    const auto input = coast(config);
    for (unsigned i = 0; i < 24; ++i) {
        if (i) opponents.push_back(std::make_unique<Vehicle>(owner, config.data(), config.size(),
                                                             geometry.data(), geometry.size()));
        Vehicle& car = owner.member(i);
        const float x = 16.f * (i % 6);
        const float z = 16.f * (i / 6);
        const float floor = car.roadHeight(x, 5, z);
        check(std::fabs(floor) < 1.e-4f, "Grid missed road");
        car.reset(x, floor + 1.5f, z, 0);
        car.setCommand(input.data());
    }
    check(owner.memberCount() == 24, "Grid missing drivers");
    for (int i = 0; i < 300; ++i) owner.advance();
    Values state(stateCapacity(owner.wheels()));
    auto checkField = [&](int layer) {
        for (size_t n = 0; n < owner.memberCount(); ++n) {
            auto& car = owner.member(n);
            car.snapshot(state.data());
            for (unsigned j = 0; j < car.wheels(); ++j) {
                check(state[StateBase + WheelState * j + 7] == layer, "Incorrect grid wheel contact");
            }
        }
    };
    checkField(15);
    for (int id : attachments) check(owner.removeRoad(id), "Grid road unload failed");
    checkField(-1);
    opponents.clear();
    owner.advance();
    check(owner.memberCount() == 1 && std::isnan(owner.roadHeight(0, 5, 0)), "Grid cleanup failed");
    std::printf("grid cars=24 tiles=36 attachments=%zu steps=300\n", attachments.size());
}

// Free fall removes all tire forces and static surfaces from this measurement.
// The layer-8 control must pass through without any longitudinal impulse.
static void testMomentum(Values config, const Values& geometry) {
    config[1] = 0;
    for (bool collide : {false, true}) {
        Values body = collide ? geometry : Values{1, 8, 0, 0, 0, 1.6f, .7f, 3.8f};
        Vehicle first(config.data(), config.size(), body.data(), body.size());
        Vehicle second(first, config.data(), config.size(), body.data(), body.size());
        first.reset(0, 20, 0, 0);
        second.reset(0, 20, 7.f, 0);
        Values input = coast(config);
        Values a(stateCapacity(first.wheels())), b(a.size());
        second.setCommand(input.data());
        input[6] = 1;
        input[9] = 15;
        const unsigned offset = impactOffset(first.wheels());
        unsigned events = 0;
        float impulse = 0, speed = 0;
        for (int i = 0; i < 60; ++i) {
            first.step(input.data());
            input[6] = input[9] = 0;
            first.snapshot(a.data());
            second.snapshot(b.data());
            check(a[offset] == b[offset] && a[offset + 1] == 0 && b[offset + 1] == 0,
                  "Contact entry missing from one vehicle");
            for (unsigned j = 0; j < unsigned(a[offset]); ++j) {
                const auto p = offset + ImpactHeader + j * ImpactFields;
                check(a[p + 1] == b[p + 1] && a[p + 2] == b[p + 2], "Asymmetric contact impulse or speed");
                if (events == 0) speed = a[p + 2];
                impulse += a[p + 1];
                ++events;
            }
        }
        std::printf("dynamicContacts=%u impulseNs=%.4f firstSpeed=%.5f\n", events, impulse, speed);
        if (collide) {
            check(events > 0 && impulse > 0 && std::fabs(speed - 15.f) < .01f, "Missing impact report");
            if (geometry.size() == 8 && geometry[0] == 1) {
                check(events == 1 && std::fabs(impulse / config[0] - b[9]) < .02f,
                      "Contact impulse does not match change in longitudinal momentum");
            }
        } else check(events == 0, "Filtered layers produced an impact");
        std::printf("freeFall collide=%d firstVZ=%.5f secondVZ=%.5f firstZ=%.5f secondZ=%.5f\n",
                    int(collide), a[9], b[9], a[2], b[2]);
        check(std::fabs(a[9] + b[9] - 15.f) < .01f, "Unbalanced collision impulse");
        if (collide) check(b[9] > 1 && a[2] < b[2], "Chassis collision produced no impulse");
        else check(std::fabs(b[9]) < .001f && a[2] > b[2], "Ignored layers collided");
    }
}

// A vertical triangle surface is struck by the chassis, without a ground
// plane or wheel contacts. Two wall sections exercise same-tick events.
static void testWallEntries(Values config) {
    config[1] = 0;
    const Values body = {1, 10, 0, 0, 0, 1.6f, .7f, 3.8f};
    constexpr uint32_t indices[] = {0, 1, 2, 2, 3, 0};
    for (int sections = 0; sections <= 2; ++sections) {
        Vehicle car(config.data(), config.size(), body.data(), body.size());
        auto wall = [&](float minX, float maxX, int layer) {
            const float points[] = {minX,-10,0, minX,10,0, maxX,10,0, maxX,-10,0};
            return car.addMesh(points, 12, indices, 6, layer);
        };
        const int left = wall(-10, sections == 2 ? 0 : 10, sections == 0 ? 8 : 0);
        const int right = sections == 2 ? wall(0, 10, 3) : 0;
        car.reset(0, 5, -5.1f, 0);
        Values state(stateCapacity(car.wheels()));
        Values drive = coast(config);
        drive[6] = 1;
        drive[9] = 15;
        const unsigned offset = impactOffset(car.wheels());
        unsigned most = 0, seen = 0;
        float total = 0, speed = 0;
        for (int i = 0; i < 50; ++i) {
            car.step(drive.data());
            drive[6] = drive[9] = 0;
            const auto written = car.snapshot(state.data());
            const unsigned n = unsigned(state[offset]);
            check(written == offset + ImpactHeader + n * ImpactFields && state[offset + 1] == 0,
                  "Impact packet size");
            most = std::max(most, n);
            for (unsigned j = 0; j < n; ++j) {
                const auto p = offset + ImpactHeader + j * ImpactFields;
                seen |= 1u << unsigned(state[p]);
                total += state[p + 1];
                speed = std::max(speed, state[p + 2]);
            }
            for (unsigned j = 0; j < car.wheels(); ++j) {
                check(state[StateBase + j * WheelState + 7] == -1, "Wall incorrectly used as suspension ground");
            }
        }
        std::printf("wallSections=%d maxEntries=%u layerMask=%u impulseNs=%.4f speed=%.4f finalZ=%.4f\n",
                    sections, most, seen, total, speed, state[2]);
        if (sections == 0) {
            check(most == 0 && state[2] > 0, "Filtered wall blocked the chassis");
        } else {
            check(most == unsigned(sections) && seen == (sections == 2 ? 9u : 1u),
                  "Incorrect static collider layers or missing simultaneous impact");
            check(total > 0 && speed >= 14.99f && speed < 16.f && state[2] < 0,
                  "Layer zero wall failed to stop the chassis");
        }
        check(state[offset] == 0, "Impact was replayed without a new touch");
        check(car.removeRoad(left), "Wall removal");
        if (right) check(car.removeRoad(right), "Second wall removal");
        car.reset(0, 5, -5.1f, 0);
        check(car.snapshot(state.data()) == offset + ImpactHeader && state[offset] == 0,
              "Reset retained impacts");
    }
}

static void testFlags(const Values& config) {
    // This chassis has a layer-12 child shape. The front of the Z-axis
    // trigger reaches a flag before the solid chassis does.
    constexpr float body[] = {1, 12, 0, 0, 0, 1.6f, .7f, 3.8f};
    constexpr float trigger[] = {0, 0, 0, 1, 6};
    constexpr float sites[] = {0, 0, 0, 0, 40, 1, 20, 90};
    Vehicle car(config.data(), config.size(), body, 8);
    const auto input = coast(config);
    Values state(stateCapacity(car.wheels()));
    auto step = [&](int ticks, float mph) {
        for (int i = 0; i < ticks; ++i) {
            car.setCommand(input.data());
            car.advance(mph);
        }
        car.snapshot(state.data());
        return car.flagPoses(16);
    };
    auto ray = [&] { return car.linecastDistance(0, 3, -5, 0, 3, 5, 1u << 19); };
    car.reset(0, 3, -2.5f, 0);
    check(std::isnan(ray()), "Unexpected flag outside event");
    car.addFlags(sites, 8, trigger, 5, 10);
    const auto* poses = car.flagPoses(16);
    check(poses[7] == 1 && poses[8] == 40 && poses[9] == 1 && poses[10] == 20 &&
          std::fabs(poses[12] - .70710678f) < .00001f && poses[15] == 1, "Flag placement");
    check(std::fabs(ray() - (5 + .0058292765f - .125f)) < .001f, "Flag geometry");
    check(step(3, 15)[1] == 0 && step(3, 16)[1] == 0, "Flag triggered at threshold or on stay");
    check(state[impactOffset(car.wheels())] == 0, "Flag sensor caused a solid impact");
    car.reset(10, 3, -2.5f, 0);
    step(1, 0);
    car.reset(0, 3, -2.5f, 0);
    step(1, 15.01f);
    car.reset(10, 3, -2.5f, 0);
    poses = step(10, 0);
    check(poses[1] < -.04f && poses[9] == 1, "Flag trigger did not release one body");
    // Re-enter the capsule while the flag is already falling. Keep the
    // velocity and restart the expiry interval at the second enter.
    car.reset(0, 3, -2.5f, 0);
    float y = poses[1];
    check(step(1, 16)[1] < y - .009f, "Second trigger reset momentum");
    car.reset(10, 3, -2.5f, 0);
    check(step(1279, 0)[7] == 1, "Flag expired early");
    poses = step(1, 0);
    check(poses[7] == 0 && poses[15] == 1, "Flag expiry changed marker indices");
    car.clearFlags();

    for (int layer : {0, 10}) {
        car.reset(0, 3, -1.95f, 0);
        car.addFlags(sites, 8, trigger, 5, layer);
        step(1, 0);
        unsigned offset = impactOffset(car.wheels());
        check(state[offset] > 0 && state[offset + ImpactHeader] == 19, "Missing solid flag impact");
        car.reset(10, 3, -2.5f, 0);
        check((step(10, 0)[1] < -.04f) == (layer == 10), "Wrong body layer for solid flag hit");
        car.clearFlags();
        check(std::isnan(ray()), "Flag remained after cleanup");
    }
    std::puts("flags=2 threshold=15 reentryExpiryTicks=1280 bodyLayers=0,10");
}

static void testSharedScene(const Values& config, const Values& geometry) {
    constexpr float road[] = {-50,0,-50, -50,0,50, 50,0,50, 50,0,50, 50,0,-50, -50,0,-50};
    RoadMesh tile(road, 18);
    for (int cycle = 0; cycle < 3; ++cycle) {
        Vehicle player(config.data(), config.size(), geometry.data(), geometry.size());
        int layer = player.addMesh(tile, 15);
        auto traffic = std::make_unique<Vehicle>(player, config.data(), config.size(),
                                                 geometry.data(), geometry.size());
        Values input = coast(config);
        Values idle = coast(config);
        Values a(stateCapacity(player.wheels())), b(a.size());
        check(player.memberCount() == 2 && &player.member(1) == traffic.get(), "Missing scene member");
        bool rejected = false;
        try { traffic->advance(); }
        catch (const std::invalid_argument&) { rejected = true; }
        check(rejected, "Attached vehicle advanced the scene twice");
        player.reset(0, 1.5f, 0, 0);
        traffic->reset(0, 1.5f, 7.f, 0);
        traffic->setCommand(idle.data());
        for (int i = 0; i < 300; ++i) player.step(input.data());
        auto verifyContacts = [&](int expected) {
            player.snapshot(a.data());
            traffic->snapshot(b.data());
            for (unsigned i = 0; i < player.wheels(); ++i) {
                auto offset = StateBase + i * WheelState + 7;
                check(a[offset] == expected && b[offset] == expected, "Shared mesh contact lifetime");
            }
        };
        verifyContacts(15);
        check(player.removeRoad(layer), "Shared mesh unload");
        verifyContacts(-1);
        player.addMesh(tile, 15);
        player.step(input.data());
        verifyContacts(15);

        // Only the rear car receives the initial velocity. The other car
        // coasts from rest and can gain speed only through chassis contact.
        input[6] = 1;
        input[9] = 15;
        float peak = 0;
        for (int i = 0; i < 100; ++i) {
            player.step(input.data());
            input[6] = input[9] = 0;
            player.snapshot(a.data());
            traffic->snapshot(b.data());
            if (cycle == 0 && (i == 0 || (i + 1) % 20 == 0)) {
                std::printf("impact tick=%d z=%.4f,%.4f vz=%.4f,%.4f\n", i + 1, a[2], b[2], a[9], b[9]);
            }
            check(a[2] < b[2], "Chassis passed through the traffic car");
            peak = std::max(peak, b[9]);
        }
        check(peak > 1 && b[2] > 7.5f, "No momentum transferred to traffic");
        std::printf("sharedScene=%d victimPeakSpeed=%.5f attackerZ=%.5f victimZ=%.5f\n",
                    cycle + 1, peak, a[2], b[2]);

        // Remove a middle member, then advance the remaining car independently.
        Vehicle next(player, config.data(), config.size(), geometry.data(), geometry.size());
        next.reset(15, 1.5f, 0, 0);
        traffic.reset();
        check(player.memberCount() == 2 && &player.member(1) == &next, "Despawn left stale pointers");
        next.setCommand(idle.data());
        player.step(input.data());
        next.snapshot(b.data());
        check(std::fabs(b[8] + 0.0981f) < .001f, "Shared scene advanced more than one fixed step");
        next.reset(15, 1.5f, 0, 0);
        for (int i = 0; i < 200; ++i) player.step(input.data());
        next.snapshot(b.data());
        check(b[StateBase + 7] == 15, "Reloaded car lost shared ground");
    }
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
        testMomentum(config, shapes);
        testWallEntries(config);
        testFlags(config);
        testSharedScene(config, shapes);
        testSceneQueries(config);
        testStartingGrid(config, shapes);
        std::puts("PASS");
        return 0;
    } catch (const std::exception& ex) {
        std::fprintf(stderr, "FAIL %s\n", ex.what());
        return 1;
    }
}
