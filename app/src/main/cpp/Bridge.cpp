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
    const jsize length = StateBase + WheelState * vehicle.wheels();
    if (!out || env->GetArrayLength(out) != length) throw std::invalid_argument("State size");
    std::array<float, StateBase + WheelState * MaxWheels> snapshot;
    vehicle.snapshot(snapshot.data());
    env->SetFloatArrayRegion(out, 0, length, snapshot.data());
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_create(JNIEnv* env, jclass, jfloatArray config,
                                                      jfloatArray geometry) {
    jlong handle = 0;
    checked(env, [&] {
        const auto data = floats(env, config);
        const auto shapes = floats(env, geometry);
        auto* scene = new Vehicle(data.data(), data.size(), shapes.data(), shapes.size());
        handle = reinterpret_cast<jlong>(scene);
    });
    return handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_addPlane(JNIEnv* env, jclass, jlong scene, jfloat height) {
    checked(env, [&] { get(scene).addPlane(height); });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_addMesh(JNIEnv* env, jclass, jlong scene, jfloatArray xyz,
                                                       jintArray triangles, jint layer) {
    checked(env, [&] {
        if (!triangles) throw std::invalid_argument("Missing mesh indices");
        const auto vertices = floats(env, xyz);
        std::vector<uint32_t> indices(env->GetArrayLength(triangles));
        if (!indices.empty()) {
            env->GetIntArrayRegion(triangles, 0, indices.size(), reinterpret_cast<jint*>(indices.data()));
        }
        get(scene).addMesh(vertices.data(), vertices.size(), indices.data(), indices.size(), layer);
    });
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

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_simulate(JNIEnv* env, jclass, jlong scene,
                                                        jfloatArray input, jfloatArray state) {
    checked(env, [&] {
        auto& vehicle = get(scene);
        const jsize length = CommandBase + WheelCommand * vehicle.wheels();
        if (!input || env->GetArrayLength(input) != length) throw std::invalid_argument("Command size");
        std::array<float, CommandBase + WheelCommand * MaxWheels> command;
        env->GetFloatArrayRegion(input, 0, length, command.data());
        vehicle.step(command.data());
        writeState(env, vehicle, state);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_genius_drivers_physics_VehiclePhysics_destroy(JNIEnv*, jclass, jlong scene) {
    delete reinterpret_cast<Vehicle*>(scene);
}
