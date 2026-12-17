#include "Vehicle.h"

#include <jni.h>
#include <array>
#include <stdexcept>
#include <vector>

namespace {
using namespace drive;

template<typename Action>
void checked(JNIEnv* env, Action action) {
    try {
        action();
    } catch (const std::exception& ex) {
        if (!env->ExceptionCheck()) {
            env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), ex.what());
        }
    }
}

Vehicle& get(jlong handle) {
    if (!handle) throw std::invalid_argument("Missing physics scene");
    return *reinterpret_cast<Vehicle*>(handle);
}

std::vector<float> floats(JNIEnv* env, jfloatArray data) {
    if (!data) throw std::invalid_argument("Missing float data");
    std::vector<float> buffer(env->GetArrayLength(data));
    if (!buffer.empty()) env->GetFloatArrayRegion(data, 0, buffer.size(), buffer.data());
    return buffer;
}

void writeState(JNIEnv* env, Vehicle& vehicle, jfloatArray out) {
    const jsize capacity = stateCapacity(vehicle.wheels());
    if (!out || env->GetArrayLength(out) != capacity) throw std::invalid_argument("State size");
    std::array<float, stateCapacity(MaxWheels)> snapshot;
    const jsize length = vehicle.snapshot(snapshot.data());
    env->SetFloatArrayRegion(out, 0, length, snapshot.data());
}

jsize packetCount(JNIEnv* env, Vehicle& owner, jobjectArray packets) {
    const auto count = static_cast<jsize>(owner.memberCount());
    if (!packets || env->GetArrayLength(packets) != count)
        throw std::invalid_argument("Vehicle count mismatch");
    return count;
}

void writeFleet(JNIEnv* env, Vehicle& owner, jobjectArray states) {
    const jsize count = packetCount(env, owner, states);
    for (jsize i = 0; i < count; ++i) {
        auto out = static_cast<jfloatArray>(env->GetObjectArrayElement(states, i));
        writeState(env, owner.member(i), out);
        env->DeleteLocalRef(out);
    }
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_create(JNIEnv* env, jclass, jlong owner, jfloatArray config,
                                                      jfloatArray geometry) {
    jlong handle = 0;
    checked(env, [&] {
        const auto data = floats(env, config);
        const auto shapes = floats(env, geometry);
        auto* scene = owner ? new Vehicle(get(owner), data.data(), data.size(), shapes.data(), shapes.size())
                            : new Vehicle(data.data(), data.size(), shapes.data(), shapes.size());
        handle = reinterpret_cast<jlong>(scene);
    });
    return handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_addPlane(JNIEnv* env, jclass, jlong scene, jfloat height) {
    checked(env, [&] { get(scene).addPlane(height); });
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_cookMesh(JNIEnv* env, jclass, jfloatArray xyz,
                                                       jintArray triangles) {
    jlong mesh = 0;
    checked(env, [&] {
        const auto vertices = floats(env, xyz);
        std::vector<uint32_t> indices;
        if (triangles) {
            indices.resize(env->GetArrayLength(triangles));
            if (indices.empty()) throw std::invalid_argument("Missing mesh indices");
            env->GetIntArrayRegion(triangles, 0, indices.size(), reinterpret_cast<jint*>(indices.data()));
        }
        mesh = reinterpret_cast<jlong>(new RoadMesh(vertices.data(), vertices.size(),
                                                    triangles ? indices.data() : nullptr, indices.size()));
    });
    return mesh;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_freeMesh(JNIEnv*, jclass, jlong mesh) {
    delete reinterpret_cast<RoadMesh*>(mesh);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachMesh(JNIEnv* env, jclass, jlong scene,
                                                         jlong mesh, jint layer) {
    jint id = 0;
    checked(env, [&] {
        if (!mesh) throw std::invalid_argument("Missing road mesh");
        id = get(scene).addMesh(*reinterpret_cast<RoadMesh*>(mesh), layer);
    });
    return id;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachScenery(JNIEnv* env, jclass, jlong scene,
                                                            jfloatArray rows) {
    jint id = 0;
    checked(env, [&] {
        auto data = floats(env, rows);
        id = get(scene).addScenery(data.data(), data.size());
    });
    return id;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachBarriers(JNIEnv* env, jclass, jlong scene,
                                                            jfloatArray spec, jfloatArray poses, jint layer) {
    jint id = 0;
    checked(env, [&] {
        auto box = floats(env, spec);
        auto walls = floats(env, poses);
        id = get(scene).addBarriers(box.data(), box.size(), walls.data(), walls.size(), layer);
    });
    return id;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_detachMesh(JNIEnv* env, jclass, jlong scene,
                                                         jint handle, jobjectArray states) {
    bool removed = false;
    checked(env, [&] {
        auto& vehicle = get(scene);
        removed = vehicle.removeRoad(handle);
        if (removed) writeFleet(env, vehicle, states);
    });
    return removed;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachCones(JNIEnv* env, jclass, jlong scene, jint group,
                                                           jfloatArray xyz, jfloatArray transforms,
                                                           jint layer, jfloat mass, jfloat drag, jfloat spinDrag) {
    checked(env, [&] {
        const auto vertices = floats(env, xyz);
        const auto poses = floats(env, transforms);
        get(scene).addCones(group, vertices.data(), vertices.size(), poses.data(), poses.size(),
                            layer, mass, drag, spinDrag);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_readCones(JNIEnv* env, jclass, jlong scene, jint group, jfloatArray out) {
    checked(env, [&] {
        if (!out) throw std::invalid_argument("Missing prop buffer");
        const auto count = env->GetArrayLength(out);
        env->SetFloatArrayRegion(out, 0, count, get(scene).conePoses(group, count));
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_detachCones(JNIEnv* env, jclass, jlong scene, jint group) {
    checked(env, [&] { get(scene).clearCones(group); });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachFlags(JNIEnv* env, jclass, jlong scene,
                                                           jfloatArray sites, jfloatArray trigger,
                                                           jint bodyLayer) {
    checked(env, [&] {
        const auto markers = floats(env, sites);
        const auto capsule = floats(env, trigger);
        get(scene).addFlags(markers.data(), markers.size(), capsule.data(), capsule.size(), bodyLayer);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_readFlags(JNIEnv* env, jclass, jlong scene, jfloatArray out) {
    checked(env, [&] {
        if (!out) throw std::invalid_argument("Missing flag buffer");
        const auto count = env->GetArrayLength(out);
        env->SetFloatArrayRegion(out, 0, count, get(scene).flagPoses(count));
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_detachFlags(JNIEnv* env, jclass, jlong scene) {
    checked(env, [&] { get(scene).clearFlags(); });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_attachFences(JNIEnv* env, jclass, jlong scene,
                                                            jfloatArray rows, jfloatArray trigger,
                                                            jint bodyLayer) {
    checked(env, [&] {
        const auto boxes = floats(env, rows);
        const auto capsule = floats(env, trigger);
        get(scene).addFences(boxes.data(), boxes.size(), capsule.data(), capsule.size(), bodyLayer);
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_readFencePoses(JNIEnv* env, jclass, jlong scene,
                                                              jfloatArray out) {
    jint count = 0;
    checked(env, [&] {
        if (!out) throw std::invalid_argument("Missing fence buffer");
        const float* data = nullptr;
        count = static_cast<jint>(get(scene).fencePoses(data, env->GetArrayLength(out)));
        if (count > 0) env->SetFloatArrayRegion(out, 0, count * 9, data);
    });
    return count;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_resetBody(JNIEnv* env, jclass, jlong scene, jfloat x,
                                                         jfloat y, jfloat z, jfloat heading,
                                                         jfloatArray state) {
    checked(env, [&] {
        auto& vehicle = get(scene);
        vehicle.reset(x, y, z, heading);
        writeState(env, vehicle, state);
    });
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_queryRoadHeight(JNIEnv* env, jclass, jlong vehicle,
                                                               jfloat x, jfloat y, jfloat z) {
    float result = 0;
    checked(env, [&] { result = get(vehicle).roadHeight(x, y, z); });
    return result;
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_querySegment(JNIEnv* env, jclass, jlong vehicle,
                                                            jfloat x, jfloat y, jfloat z,
                                                            jfloat endX, jfloat endY, jfloat endZ,
                                                            jint layerMask) {
    float result = 0;
    checked(env, [&] {
        result = get(vehicle).linecastDistance(x, y, z, endX, endY, endZ, static_cast<uint32_t>(layerMask));
    });
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_simulate(JNIEnv* env, jclass, jlong scene,
                                                        jobjectArray inputs, jobjectArray states,
                                                        jfloat playerMph, jfloat roadGrip) {
    checked(env, [&] {
        auto& owner = get(scene);
        const jsize count = packetCount(env, owner, inputs);
        std::array<float, CommandBase + WheelCommand * MaxWheels> command;
        for (jsize i = 0; i < count; ++i) {
            auto& car = owner.member(i);
            const jsize length = CommandBase + WheelCommand * car.wheels();
            auto input = static_cast<jfloatArray>(env->GetObjectArrayElement(inputs, i));
            if (!input || env->GetArrayLength(input) != length) throw std::invalid_argument("Command size");
            env->GetFloatArrayRegion(input, 0, length, command.data());
            env->DeleteLocalRef(input);
            car.setCommand(command.data());
        }
        owner.advance(playerMph, roadGrip);
        writeFleet(env, owner, states);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_destroy(JNIEnv*, jclass, jlong scene) {
    delete reinterpret_cast<Vehicle*>(scene);
}
