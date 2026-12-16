#include "Vehicle.h"
#include "Tire.h"

#include <PxPhysicsAPI.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <limits>
#include <mutex>
#include <stdexcept>
#include <unordered_map>
#include <vector>

namespace drive {
using namespace physx;

static_assert(PX_PHYSICS_VERSION == 0x04010100, "Expected PhysX 4.1.1");
static_assert(MaxWheels == PX_MAX_NB_WHEELS, "Wheel count must match SDK");

namespace {
constexpr float Step = 0.01f;
constexpr unsigned WheelLayer = 20;
constexpr uint32_t CollisionMasks[] = {
    34637312, 0, 0, 1061888, 51397648, 0, 0, 1048576,
    512, 1862913, 8175129, 9728, 799752, 7781896, 4243984, 1860609,
    0, 1056768, 46592, 39884288, 6465177, 1582080, 35152896, 0,
    16, 4718609, 0, 0, 0, 0, 0, 0
};

void require(bool condition, const char* message) {
    if (!condition) throw std::invalid_argument(message);
}

void finite(const float* data, size_t length) {
    for (size_t i = 0; i < length; ++i) require(std::isfinite(data[i]), "Non-finite physics input");
}

PxVec3 vec(const float* p) { return {p[0], p[1], p[2]}; }
void write(float* out, PxVec3 v) { out[0] = v.x; out[1] = v.y; out[2] = v.z; }

struct Log final : PxErrorCallback {
    void reportError(PxErrorCode::Enum code, const char* message, const char*, int line) override {
        __android_log_print(ANDROID_LOG_WARN, "DrivePhysX", "%d (line %d) %s", code, line, message);
    }
};

// Process-wide SDK. Every vehicle owns an independent scene and query buffers.
struct Sdk {
    PxDefaultAllocator allocator;
    Log log;
    PxFoundation* foundation;
    PxPhysics* physics;
    PxCooking* cooking;
    std::mutex cookingLock;
    PxDefaultCpuDispatcher* dispatcher;
    PxMaterial* car;
    PxMaterial* ground;
    PxVehicleDrivableSurfaceToTireFrictionPairs* pairs;

    Sdk() {
        foundation = PxCreateFoundation(PX_PHYSICS_VERSION, allocator, log);
        require(foundation, "Could not initialize PhysX foundation");
        physics = PxCreatePhysics(PX_PHYSICS_VERSION, *foundation, PxTolerancesScale());
        require(physics && PxInitVehicleSDK(*physics), "Could not initialize PhysX vehicles");
        PxVehicleSetBasisVectors(PxVec3(0, 1, 0), PxVec3(0, 0, 1));
        PxVehicleSetUpdateMode(PxVehicleUpdateMode::eVELOCITY_CHANGE);
        cooking = PxCreateCooking(PX_PHYSICS_VERSION, *foundation,
                                  PxCookingParams(physics->getTolerancesScale()));
        dispatcher = PxDefaultCpuDispatcherCreate(0);
        car = physics->createMaterial(0.15f, 0.15f, 0.4f);
        ground = physics->createMaterial(0.6f, 0.6f, 0.f);
        pairs = PxVehicleDrivableSurfaceToTireFrictionPairs::allocate(1, 1);
        require(cooking && dispatcher && car && ground && pairs, "Could not initialize PhysX resources");
        const PxMaterial* materials[] = {ground};
        PxVehicleDrivableSurfaceType surface{};
        surface.mType = 0;
        pairs->setup(1, 1, materials, &surface);
    }

    ~Sdk() {
        pairs->release();
        ground->release();
        car->release();
        dispatcher->release();
        cooking->release();
        PxCloseVehicleSDK();
        physics->release();
        foundation->release();
    }
};

Sdk& sdk() {
    static Sdk instance;
    return instance;
}

PxFilterFlags simulationFilter(PxFilterObjectAttributes, PxFilterData a,
                               PxFilterObjectAttributes, PxFilterData b,
                               PxPairFlags& flags, const void*, PxU32) {
    if (!(a.word1 & b.word0) || !(b.word1 & a.word0)) return PxFilterFlag::eSUPPRESS;
    flags = PxPairFlag::eCONTACT_DEFAULT;
    return PxFilterFlag::eDEFAULT;
}

PxQueryHitType::Enum wheelFilter(PxFilterData, PxFilterData object,
                                 const void*, PxU32, PxHitFlags&) {
    const bool drivesOn = object.word3 && (CollisionMasks[WheelLayer] & object.word0);
    return drivesOn ? PxQueryHitType::eBLOCK : PxQueryHitType::eNONE;
}

void attach(PxRigidActor& actor, const PxGeometry& shape, PxMaterial& material, unsigned layer,
            bool staticSurface, const PxTransform& local = PxTransform(PxIdentity)) {
    require(layer < 32 && local.isValid(), "Invalid collider");
    auto* item = PxRigidActorExt::createExclusiveShape(actor, shape, material);
    require(item, "Failed to create collision shape");
    item->setLocalPose(local);
    item->setContactOffset(0.01f);
    const PxFilterData filter(1u << layer, CollisionMasks[layer], layer, staticSurface ? 1 : 0);
    item->setQueryFilterData(filter);
    item->setSimulationFilterData(filter);
}

TireCurve curve(const float* p) {
    require(p[0] > 0 && p[1] > 0 && p[2] > p[0], "Invalid tire curve");
    return {p[0], p[1], p[2], p[3], p[4]};
}

struct Release {
    template<class T> void operator()(T* object) const { object->release(); }
};
using Surface = std::unique_ptr<PxRigidStatic, Release>;

} // namespace

struct Vehicle::World {
    Sdk& engine = sdk();
    PxScene* scene = nullptr;
    PxRigidDynamic* body = nullptr;
    PxVehicleNoDrive* vehicle = nullptr;
    PxBatchQuery* query = nullptr;
    std::vector<Surface> planes;
    std::unordered_map<int, Surface> roads;
    unsigned count = 0;
    Tire tires[MaxWheels]{};
    float wheelY[MaxWheels]{};
    PxRaycastQueryResult rays[MaxWheels]{};
    PxRaycastHit hits[MaxWheels]{};
    PxWheelQueryResult results[MaxWheels]{};

    ~World() {
        if (query) query->release();
        if (vehicle) vehicle->free();
        if (body) body->release();
        roads.clear();
        planes.clear();
        if (scene) scene->release();
    }

    void createBody(const float* data, const float* shapes, size_t shapeLength);
    void configureWheels(const float* data);
    Surface addSurface(const PxGeometry& geometry, const PxTransform& pose, unsigned layer) {
        Surface actor(engine.physics->createRigidStatic(pose));
        require(actor != nullptr, "Invalid surface pose");
        attach(*actor, geometry, *engine.ground, layer, true);
        scene->addActor(*actor);
        return actor;
    }
};

void Vehicle::World::createBody(const float* data, const float* p, size_t length) {
    require(length != 0, "No chassis geometry");
    const float* end = p + length;
    body = engine.physics->createRigidDynamic(PxTransform(PxIdentity));
    require(body, "Cannot create rigid body");
    while (p < end) {
        require(end - p >= 3 && p[1] >= 0 && p[1] < 32, "Invalid collider header");
        const float type = p[0];
        const auto layer = static_cast<unsigned>(p[1]);
        p += 2;
        if (type == 2) {
            require(*p >= 4 && *p <= (end - p - 1) / 3, "Invalid hull vertex count");
            PxConvexMeshDesc desc;
            desc.points.count = static_cast<PxU32>(*p++);
            desc.points.stride = 3 * sizeof(float);
            desc.points.data = p;
            desc.flags = PxConvexFlag::eCOMPUTE_CONVEX;
            std::lock_guard lock(engine.cookingLock);
            std::unique_ptr<PxConvexMesh, Release> mesh(
                engine.cooking->createConvexMesh(desc, engine.physics->getPhysicsInsertionCallback()));
            require(mesh != nullptr, "Could not cook convex chassis");
            attach(*body, PxConvexMeshGeometry(mesh.get()), *engine.car, layer, false);
            p += desc.points.count * 3;
        } else {
            require(end - p >= 6, "Truncated collider");
            PxTransform pose(vec(p));
            if (type == 0) {
                require(p[3] > 0 && p[4] > 0 && p[5] >= 0 && p[5] <= 2, "Invalid capsule");
                if (p[5] == 1) pose.q = PxQuat(PxHalfPi, PxVec3(0, 0, 1));
                if (p[5] == 2) pose.q = PxQuat(-PxHalfPi, PxVec3(0, 1, 0));
                const float half = p[4] * 0.5f - p[3];
                if (half > 0) attach(*body, PxCapsuleGeometry(p[3], half), *engine.car, layer, false, pose);
                else attach(*body, PxSphereGeometry(p[3]), *engine.car, layer, false, pose);
            } else {
                require(type == 1 && p[3] > 0 && p[4] > 0 && p[5] > 0, "Invalid box");
                attach(*body, PxBoxGeometry(vec(p + 3) * 0.5f), *engine.car, layer, false, pose);
            }
            p += 6;
        }
    }
    const PxVec3 com = vec(data + 3);
    require(PxRigidBodyExt::setMassAndUpdateInertia(*body, data[0], &com), "Invalid body inertia");
    if (data[6] > 0) {
        require(data[7] > 0 && data[8] > 0, "Invalid principal moments");
        body->setMassSpaceInertiaTensor(vec(data + 6));
    }
    body->setLinearDamping(data[1]);
    body->setAngularDamping(data[2]);
    // The driving controller overrides the scene's default sleep threshold.
    body->setSleepThreshold(0.f);
    body->setMaxAngularVelocity(14.f);
    body->setMaxDepenetrationVelocity(10.f);
    body->setSolverIterationCounts(6, 1);
    scene->addActor(*body);
}

void Vehicle::World::configureWheels(const float* data) {
    const PxVec3 com = vec(data + 3);
    const PxVec3 down(0, -1, 0);
    PxVec3 centers[MaxWheels];
    float sprung[MaxWheels]{};
    for (unsigned i = 0; i < count; ++i) {
        const float* w = data + ConfigBase + i * WheelConfig;
        require(w[3] > 0 && w[4] > 0 && w[5] > 0 && w[6] >= 0 &&
                w[7] >= 0 && w[7] <= 1 && w[9] > 0 && w[10] >= 0, "Invalid suspension");
        wheelY[i] = w[1];
        centers[i] = vec(w) - com + down * ((1.f - w[7]) * w[4]);
        tires[i] = {curve(w + 11), curve(w + 16)};
    }
    PxVehicleComputeSprungMasses(count, centers, PxVec3(0.f), data[0], 1, sprung);
    if (std::any_of(sprung, sprung + count, [](float m) { return m < 0; })) {
        std::fill_n(sprung, count, data[0] / count);
    }

    auto* sim = PxVehicleWheelsSimData::allocate(count);
    require(sim, "Could not allocate wheel simulation");
    sim->setSubStepCount(5.f, static_cast<PxU32>(data[10]), static_cast<PxU32>(data[11]));
    sim->setMinLongSlipDenominator(4.f);
    for (unsigned i = 0; i < count; ++i) {
        const float* w = data + ConfigBase + i * WheelConfig;
        PxVehicleWheelData wheel;
        wheel.mRadius = w[3];
        wheel.mWidth = 0.1f;
        wheel.mMass = w[9];
        wheel.mMOI = 0.5f * w[9] * w[3] * w[3];
        wheel.mDampingRate = w[10];
        sim->setWheelData(i, wheel);
        sim->setTireData(i, PxVehicleTireData());
        PxVehicleSuspensionData suspension;
        suspension.mSpringStrength = w[5];
        suspension.mSpringDamperRate = w[6];
        suspension.mMaxCompression = w[4] * (1.f - w[7]);
        suspension.mMaxDroop = w[4] * w[7];
        suspension.mSprungMass = std::max(sprung[i], 1e-5f);
        sim->setSuspensionData(i, suspension);
        sim->setSuspTravelDirection(i, down);
        sim->setWheelCentreOffset(i, centers[i]);
        const PxVec3 application = centers[i] + down * (w[3] - w[8]);
        sim->setSuspForceAppPointOffset(i, application);
        sim->setTireForceAppPointOffset(i, application);
        sim->setWheelShapeMapping(i, -1);
        sim->setSceneQueryFilterData(i, PxFilterData(1u << WheelLayer, CollisionMasks[WheelLayer], 0, 0));
    }
    vehicle = PxVehicleNoDrive::create(engine.physics, body, *sim);
    sim->free();
    require(vehicle, "Could not create vehicle");
    vehicle->mWheelsDynData.setTireForceShaderFunction(tireForce);
    for (unsigned i = 0; i < count; ++i) {
        vehicle->mWheelsDynData.setTireForceShaderData(i, &tires[i]);
    }
}

Vehicle::Vehicle(const float* data, size_t length, const float* shapes, size_t shapeLength)
        : world(std::make_unique<World>()) {
    finite(data, length);
    finite(shapes, shapeLength);
    require(length >= ConfigBase && data[0] > 0 && data[1] >= 0 && data[2] >= 0 &&
            data[9] >= 2 && data[9] <= MaxWheels && data[10] >= 1 && data[10] <= 255 &&
            data[11] >= 1 && data[11] <= 255, "Invalid vehicle configuration");
    World& w = *world;
    w.count = static_cast<unsigned>(data[9]);
    require(length == ConfigBase + w.count * WheelConfig, "Wheel count mismatch");

    PxSceneDesc scene(w.engine.physics->getTolerancesScale());
    scene.gravity = PxVec3(0, -9.81f, 0);
    scene.bounceThresholdVelocity = 2.f;
    scene.cpuDispatcher = w.engine.dispatcher;
    scene.filterShader = simulationFilter;
    w.scene = w.engine.physics->createScene(scene);
    require(w.scene, "Could not create scene");
    w.createBody(data, shapes, shapeLength);
    w.configureWheels(data);
    PxBatchQueryDesc batch(w.count, 0, 0);
    batch.queryMemory.userRaycastResultBuffer = w.rays;
    batch.queryMemory.userRaycastTouchBuffer = w.hits;
    batch.queryMemory.raycastTouchBufferSize = w.count;
    batch.preFilterShader = wheelFilter;
    w.query = w.scene->createBatchQuery(batch);
    require(w.query, "Could not create suspension query");
}

Vehicle::~Vehicle() = default;
unsigned Vehicle::wheels() const { return world->count; }

void Vehicle::addPlane(float height) {
    require(std::isfinite(height), "Invalid plane height");
    auto pose = PxTransformFromPlaneEquation(PxPlane(0, 1, 0, -height));
    world->planes.push_back(world->addSurface(PxPlaneGeometry(), pose, 0));
}

RoadMesh::RoadMesh(const float* xyz, size_t floats, const uint32_t* indices, size_t count) {
    require(xyz && floats >= 9 && floats % 3 == 0, "Invalid road vertices");
    require(indices ? count >= 3 && count % 3 == 0 : count == 0 && floats % 9 == 0,
            "Invalid road triangles");
    finite(xyz, floats);
    for (size_t i = 0; i < count; ++i) require(indices[i] < floats / 3, "Road index out of bounds");
    PxTriangleMeshDesc desc;
    desc.points.count = static_cast<PxU32>(floats / 3);
    desc.points.stride = 3 * sizeof(float);
    desc.points.data = xyz;
    desc.triangles.count = static_cast<PxU32>(count / 3);
    desc.triangles.stride = 3 * sizeof(uint32_t);
    desc.triangles.data = indices;
    Sdk& engine = sdk();
    std::lock_guard lock(engine.cookingLock);
    mesh = engine.cooking->createTriangleMesh(desc, engine.physics->getPhysicsInsertionCallback());
    require(mesh, "Could not cook road mesh");
}

RoadMesh::~RoadMesh() { mesh->release(); }

int Vehicle::addMesh(const float* xyz, size_t floats, const uint32_t* indices, size_t count, int layer) {
    require(indices && count > 0, "Missing road triangles");
    return addMesh(RoadMesh(xyz, floats, indices, count), layer);
}

int Vehicle::addMesh(const RoadMesh& road, int layer) {
    require(layer >= 0 && layer < 32, "Invalid road layer");
    // Do not recycle IDs. A stale handle can survive a scene or vehicle change.
    static std::atomic<uint64_t> nextId{1};
    const auto id = nextId.fetch_add(1, std::memory_order_relaxed);
    require(id <= std::numeric_limits<int>::max(), "Road handles exhausted");
    world->roads.emplace(int(id), world->addSurface(PxTriangleMeshGeometry(road.mesh),
                                                    PxTransform(PxIdentity), layer));
    return int(id);
}

bool Vehicle::removeRoad(int handle) {
    auto& w = *world;
    auto entry = w.roads.find(handle);
    if (entry == w.roads.end()) return false;
    // All query results belong to the last completed step. Invalidate the
    // affected contacts before releasing the actor and its exclusive shape.
    const auto* actor = entry->second.get();
    for (unsigned i = 0; i < w.count; ++i) {
        if (w.results[i].tireContactActor == actor) w.results[i] = PxWheelQueryResult();
        if (w.rays[i].hasBlock && w.rays[i].block.actor == actor) w.rays[i] = PxRaycastQueryResult{};
        if (w.hits[i].actor == actor) w.hits[i] = PxRaycastHit{};
    }
    w.roads.erase(entry);
    return true;
}

void Vehicle::reset(float x, float y, float z, float heading) {
    const PxTransform pose(PxVec3(x, y, z), PxQuat(heading * (PxPi / 180.f), PxVec3(0, 1, 0)));
    require(pose.isValid(), "Invalid reset pose");
    world->vehicle->setToRestState();
    world->body->setGlobalPose(pose);
    world->body->wakeUp();
    std::fill_n(world->results, wheels(), PxWheelQueryResult());
}

void Vehicle::step(const float* command) {
    World& w = *world;
    finite(command, CommandBase + WheelCommand * w.count);
    if (command[6] != 0) {
        w.body->setLinearVelocity(vec(command + 7));
        w.body->setAngularVelocity(vec(command + 10));
    }
    const PxVec3 force = vec(command);
    const PxVec3 torque = vec(command + 3);
    if (!force.isZero()) w.body->addForce(force);
    if (!torque.isZero()) w.body->addTorque(torque);
    for (unsigned i = 0; i < w.count; ++i) {
        const float* c = command + CommandBase + WheelCommand * i;
        const float angle = std::clamp(c[0], -360.f, 360.f);
        w.vehicle->setSteerAngle(i, std::fabs(angle) < 1e-5f ? 0.f : (angle / 360.f) * 2.f * PxPi);
        w.vehicle->setDriveTorque(i, c[1]);
        w.vehicle->setBrakeTorque(i, c[2]);
        w.tires[i].longitudinal.stiffness = c[3];
        w.tires[i].lateral.stiffness = c[4];
        auto& sim = w.vehicle->mWheelsSimData;
        auto wheel = sim.getWheelData(i);
        if (wheel.mDampingRate != c[5]) {
            wheel.mDampingRate = c[5];
            sim.setWheelData(i, wheel);
        }
    }
    PxVehicleWheels* vehicles[] = {w.vehicle};
    PxVehicleSuspensionRaycasts(w.query, 1, vehicles, w.count, w.rays);
    PxVehicleWheelQueryResult batch{w.results, w.count};
    PxVehicleUpdates(Step, w.scene->getGravity(), *w.engine.pairs, 1, vehicles, &batch);
    w.scene->simulate(Step);
    w.scene->fetchResults(true);
}

void Vehicle::snapshot(float* out) const {
    const World& w = *world;
    const PxTransform pose = w.body->getGlobalPose();
    write(out, pose.p);
    out[3] = pose.q.x;
    out[4] = pose.q.y;
    out[5] = pose.q.z;
    out[6] = pose.q.w;
    write(out + 7, w.body->getLinearVelocity());
    write(out + 10, w.body->getAngularVelocity());
    const auto& dyn = w.vehicle->mWheelsDynData;
    for (unsigned i = 0; i < w.count; ++i) {
        float* hit = out + StateBase + WheelState * i;
        const PxWheelQueryResult& r = w.results[i];
        hit[0] = dyn.getWheelRotationSpeed(i) / PxTwoPi * 60.f;
        hit[1] = r.longitudinalSlip;
        hit[2] = r.lateralSlip;
        hit[3] = r.suspSpringForce;
        hit[4] = r.suspJounce;
        hit[5] = dyn.getWheelRotationAngle(i);
        hit[6] = r.tireContactShape ? pose.transformInv(r.tireContactPoint).y - w.wheelY[i] : 0.f;
        hit[7] = r.tireContactShape ? float(r.tireContactShape->getQueryFilterData().word2) : -1.f;
        write(hit + 8, r.tireContactPoint);
        write(hit + 11, r.tireContactNormal);
        write(hit + 14, r.tireLongitudinalDir);
        write(hit + 17, r.tireLateralDir);
    }
}

} // namespace drive
