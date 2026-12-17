#include "Vehicle.h"
#include "Tire.h"

#include <PxPhysicsAPI.h>
#include <android/log.h>
#include <algorithm>
#include <array>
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
constexpr unsigned WheelLayer = 20, PavementLayer = 15;
constexpr unsigned FlagLayer = 19, PlayerTriggerLayer = 25;
constexpr float FlagTriggerMph = 15.f;
constexpr unsigned FlagLifetime = static_cast<unsigned>((768.f / 60.f) / Step + 0.5f);
constexpr unsigned FenceLifetime = static_cast<unsigned>((384.f / 60.f) / Step + 0.5f);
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

// Process-wide SDK. Multiple independent scenes can each simulate a fleet.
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

PxFilterFlags simulationFilter(PxFilterObjectAttributes attrA, PxFilterData a,
                               PxFilterObjectAttributes attrB, PxFilterData b,
                               PxPairFlags& flags, const void*, PxU32) {
    if (!(a.word1 & b.word0) || !(b.word1 & a.word0)) return PxFilterFlag::eSUPPRESS;
    if (PxFilterObjectIsTrigger(attrA) || PxFilterObjectIsTrigger(attrB)) {
        flags = PxPairFlag::eTRIGGER_DEFAULT;
        return PxFilterFlag::eDEFAULT;
    }
    flags = PxPairFlag::eCONTACT_DEFAULT | PxPairFlag::eNOTIFY_TOUCH_FOUND |
            PxPairFlag::eNOTIFY_CONTACT_POINTS | PxPairFlag::ePRE_SOLVER_VELOCITY;
    return PxFilterFlag::eDEFAULT;
}

struct Impacts {
    struct Entry {
        PxU32 layer;
        float impulse, speed;
    };
    std::array<Entry, MaxImpacts> entries{};
    unsigned count = 0;
    bool overflow = false;

    void clear() { count = 0; overflow = false; }

    void add(const PxShape& other, float impulse, float speed) {
        if (count == entries.size()) {
            overflow = true;
            return;
        }
        entries[count++] = {other.getSimulationFilterData().word2, impulse, speed};
    }
};

struct Release {
    template<class T> void operator()(T* object) const { object->release(); }
};

struct Flag {
    std::unique_ptr<PxRigidActor, Release> actor;
    PxVec3 halfExtents = PxVec3(1.2372128f, 6.5f, 0.25f) * 0.5f;
    PxVec3 center = PxVec3(-0.4877712f, 3.6257386f, 0.0058292765f);
    PxTransform lastPose{PxIdentity};
    float mass = 5.f;
    bool fence = false;
    bool struck = false;
    unsigned remaining = 0;
};

struct Contacts final : PxSimulationEventCallback {
    float playerMph = 0.f;
    const PxRigidActor* player = nullptr;
    unsigned playerLayer = 0;
    std::vector<Flag*> entered;

    // Storage is reserved once, before attaching the group. Each slot can
    // appear at most once per step, even if several shapes enter it together.
    void mark(Flag& flag) {
        if (flag.struck) return;
        flag.struck = true;
        entered.push_back(&flag);
    }

    // Only breakable shapes have userData. Defer all actor changes until after
    // fetchResults. A solid chassis collision does not require the speed gate.
    void hitFlag(const PxShape& flag, const PxShape& other) {
        if (!flag.userData) return;
        // Attached bodies take precedence over individual shape layers. Each
        // AI vehicle has a layer-10 root, even when its layer-12 child hits.
        const auto* actor = other.getActor();
        const auto layer = actor == player ? playerLayer :
                           actor->userData ? 10u : other.getSimulationFilterData().word2;
        if (layer == 10 || (layer == PlayerTriggerLayer && playerMph > FlagTriggerMph))
            mark(*static_cast<Flag*>(flag.userData));
    }

    // The SDK stores contactCount as a byte. One scratch array serves every
    // shape pair during synchronous fetchResults, including multi-point hits.
    std::array<PxContactPairPoint, std::numeric_limits<PxU8>::max()> points;

    static PxVec3 velocity(const PxRigidActor& actor) {
        const auto* dynamic = actor.is<PxRigidDynamic>();
        return dynamic ? dynamic->getLinearVelocity() : PxVec3(0.f);
    }

    static float relativeSpeed(const PxContactPairHeader& header) {
        // Discrete simulation supplies a single velocity set per actor pair.
        if (header.extraDataStream && header.extraDataStreamSize) {
            PxContactPairExtraDataIterator it(header.extraDataStream, header.extraDataStreamSize);
            if (it.nextItemSet() && it.preSolverVelocity) {
                const auto* v = it.preSolverVelocity->linearVelocity;
                return (v[0] - v[1]).magnitude();
            }
        }
        // Contact callbacks run before the simulation results are swapped in.
        return (velocity(*header.actors[0]) - velocity(*header.actors[1])).magnitude();
    }

    void onContact(const PxContactPairHeader& header, const PxContactPair* pairs, PxU32 count) override {
        if (header.flags & (PxContactPairHeaderFlag::eREMOVED_ACTOR_0 |
                            PxContactPairHeaderFlag::eREMOVED_ACTOR_1)) return;
        auto* first = static_cast<Impacts*>(header.actors[0]->userData);
        auto* second = static_cast<Impacts*>(header.actors[1]->userData);
        const float speed = relativeSpeed(header);
        for (PxU32 i = 0; i < count; ++i) {
            const auto& pair = pairs[i];
            if (!(pair.events & PxPairFlag::eNOTIFY_TOUCH_FOUND) ||
                (pair.flags & (PxContactPairFlag::eREMOVED_SHAPE_0 | PxContactPairFlag::eREMOVED_SHAPE_1)))
                continue;
            hitFlag(*pair.shapes[0], *pair.shapes[1]);
            hitFlag(*pair.shapes[1], *pair.shapes[0]);
            const PxU32 n = pair.extractContacts(points.data(), points.size());
            PxVec3 total(0.f);
            for (PxU32 j = 0; j < n; ++j) total += points[j].impulse;
            const float impulse = total.magnitude();
            if (first) first->add(*pair.shapes[1], impulse, speed);
            if (second) second->add(*pair.shapes[0], impulse, speed);
        }
    }

    void onConstraintBreak(PxConstraintInfo*, PxU32) override {}
    void onWake(PxActor**, PxU32) override {}
    void onSleep(PxActor**, PxU32) override {}
    void onTrigger(PxTriggerPair* pairs, PxU32 count) override {
        if (playerMph <= FlagTriggerMph) return;
        for (PxU32 i = 0; i < count; ++i) {
            const auto& pair = pairs[i];
            if (pair.status != PxPairFlag::eNOTIFY_TOUCH_FOUND ||
                (pair.flags & (PxTriggerPairFlag::eREMOVED_SHAPE_TRIGGER |
                               PxTriggerPairFlag::eREMOVED_SHAPE_OTHER))) continue;
            if (pair.triggerShape->getSimulationFilterData().word2 == PlayerTriggerLayer &&
                pair.otherShape->userData)
                mark(*static_cast<Flag*>(pair.otherShape->userData));
        }
    }
    void onAdvance(const PxRigidBody* const*, const PxTransform*, PxU32) override {}
};

PxQueryHitType::Enum wheelFilter(PxFilterData, PxFilterData object,
                                 const void*, PxU32, PxHitFlags&) {
    const bool drivesOn = object.word3 && (CollisionMasks[WheelLayer] & object.word0);
    return drivesOn ? PxQueryHitType::eBLOCK : PxQueryHitType::eNONE;
}

// Unbatched queries already filter on shape.word0 (the layer bit). Ignore
// every shape belonging to the casting car before selecting the closest hit.
struct ExcludeBody final : PxQueryFilterCallback {
    explicit ExcludeBody(const PxRigidActor* self) : self(self) {}
    const PxRigidActor* self;

    PxQueryHitType::Enum preFilter(const PxFilterData&, const PxShape*, const PxRigidActor* actor,
                                   PxHitFlags&) override {
        return actor == self ? PxQueryHitType::eNONE : PxQueryHitType::eBLOCK;
    }
    PxQueryHitType::Enum postFilter(const PxFilterData&, const PxQueryHit&) override {
        return PxQueryHitType::eBLOCK;
    }
};

PxShape* attach(PxRigidActor& actor, const PxGeometry& shape, PxMaterial& material, unsigned layer,
                bool staticSurface, const PxTransform& local = PxTransform(PxIdentity)) {
    require(layer < 32 && local.isValid(), "Invalid collider");
    auto* item = PxRigidActorExt::createExclusiveShape(actor, shape, material);
    require(item, "Failed to create collision shape");
    item->setLocalPose(local);
    item->setContactOffset(0.01f);
    const PxFilterData filter(1u << layer, CollisionMasks[layer], layer, staticSurface ? 1 : 0);
    item->setQueryFilterData(filter);
    item->setSimulationFilterData(filter);
    return item;
}

void attachFlag(PxRigidActor& actor, PxMaterial& material, Flag& flag) {
    attach(actor, PxBoxGeometry(flag.halfExtents), material, FlagLayer, false,
           PxTransform(flag.center))->userData = &flag;
}

TireCurve curve(const float* p) {
    require(p[0] > 0 && p[1] > 0 && p[2] > p[0], "Invalid tire curve");
    return {p[0], p[1], p[2], p[3], p[4]};
}

using Surface = std::unique_ptr<PxRigidStatic, Release>;

} // namespace

struct Vehicle::Scene {
    Sdk& engine = sdk();
    Contacts contacts;
    PxScene* physics;
    std::vector<Surface> planes;
    std::unordered_map<int, Surface> roads;
    struct ConeGroup {
        std::vector<std::unique_ptr<PxRigidDynamic, Release>> actors;
        std::vector<float> poses;
    };
    std::unordered_map<int, ConeGroup> cones;
    std::vector<Flag> flags, fences;
    std::vector<Flag*> moving, released;
    std::vector<float> flagBuffer, fenceBuffer;
    std::vector<Vehicle*> members;
    std::vector<PxVehicleWheels*> wheels;
    std::vector<PxVehicleWheelQueryResult> wheelResults;

    Scene() {
        PxSceneDesc desc(engine.physics->getTolerancesScale());
        desc.gravity = PxVec3(0, -9.81f, 0);
        desc.bounceThresholdVelocity = 2.f;
        desc.cpuDispatcher = engine.dispatcher;
        desc.filterShader = simulationFilter;
        desc.simulationEventCallback = &contacts;
        physics = engine.physics->createScene(desc);
        require(physics, "Could not create scene");
    }

    ~Scene() {
        flags.clear();
        fences.clear();
        cones.clear();
        roads.clear();
        planes.clear();
        physics->release();
    }

    void updateFlags() {
        // Thousands of untouched fence segments can share the scene. Only
        // count down active bodies and process newly entered shapes.
        for (size_t i = 0; i < moving.size();) {
            auto& flag = *moving[i];
            if (!flag.struck && --flag.remaining == 0) {
                flag.lastPose = flag.actor->getGlobalPose();
                flag.actor.reset();
                moving[i] = moving.back();
                moving.pop_back();
            } else {
                ++i;
            }
        }
        for (auto* entered : contacts.entered) {
            auto& flag = *entered;
            if (!flag.remaining) {
                // Replace the stationary collider once. Subsequent enters
                // restart removal without resetting pose, velocity or spin.
                std::unique_ptr<PxRigidDynamic, Release> body(
                    engine.physics->createRigidDynamic(flag.actor->getGlobalPose()));
                require(body != nullptr, "Could not release flag");
                attachFlag(*body, *engine.ground, flag);
                require(PxRigidBodyExt::setMassAndUpdateInertia(*body, flag.mass), "Invalid prop inertia");
                body->setSleepThreshold(0.05f);
                body->setMaxAngularVelocity(14.f);
                body->setMaxDepenetrationVelocity(10.f);
                body->setSolverIterationCounts(6, 1);
                flag.actor = std::move(body);
                physics->addActor(*flag.actor);
                moving.push_back(entered);
                if (flag.fence) released.push_back(entered);
            }
            flag.remaining = flag.fence ? FenceLifetime : FlagLifetime;
            flag.struck = false;
        }
        contacts.entered.clear();
    }

    Surface addSurface(const PxGeometry& geometry, const PxTransform& pose, unsigned layer) {
        Surface actor(engine.physics->createRigidStatic(pose));
        require(actor != nullptr, "Invalid surface pose");
        attach(*actor, geometry, *engine.ground, layer, true);
        physics->addActor(*actor);
        return actor;
    }
};

struct Vehicle::World {
    Sdk& engine = sdk();
    Impacts impacts;
    PxRigidDynamic* body = nullptr;
    PxShape* flagTrigger = nullptr; // One overlap shape for both road fences and course flags.
    std::array<float, 5> triggerSpec{};
    PxVehicleNoDrive* vehicle = nullptr;
    PxBatchQuery* query = nullptr;
    std::array<float, CommandBase + WheelCommand * MaxWheels> command{};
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
    }

    void createBody(const float* data, const float* shapes, size_t shapeLength);
    void configureWheels(const float* data);
    void applyCommand();
    void invalidateContacts(const PxRigidStatic* actor);
};

void Vehicle::World::createBody(const float* data, const float* p, size_t length) {
    require(length != 0, "No chassis geometry");
    const float* end = p + length;
    body = engine.physics->createRigidDynamic(PxTransform(PxIdentity));
    require(body, "Cannot create rigid body");
    body->userData = &impacts;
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
        : Vehicle(std::make_shared<Scene>(), data, length, shapes, shapeLength) {}

Vehicle::Vehicle(Vehicle& owner, const float* data, size_t length, const float* shapes, size_t shapeLength)
        : Vehicle(owner.scene, data, length, shapes, shapeLength) {}

Vehicle::Vehicle(std::shared_ptr<Scene> shared, const float* data, size_t length, const float* shapes,
                 size_t shapeLength)
        : scene(std::move(shared)), world(std::make_unique<World>()) {
    finite(data, length);
    finite(shapes, shapeLength);
    require(length >= ConfigBase && data[0] > 0 && data[1] >= 0 && data[2] >= 0 &&
            data[9] >= 2 && data[9] <= MaxWheels && data[10] >= 1 && data[10] <= 255 &&
            data[11] >= 1 && data[11] <= 255, "Invalid vehicle configuration");
    World& w = *world;
    w.count = static_cast<unsigned>(data[9]);
    require(length == ConfigBase + w.count * WheelConfig, "Wheel count mismatch");

    w.createBody(data, shapes, shapeLength);
    scene->physics->addActor(*w.body);
    w.configureWheels(data);
    PxBatchQueryDesc batch(w.count, 0, 0);
    batch.queryMemory.userRaycastResultBuffer = w.rays;
    batch.queryMemory.userRaycastTouchBuffer = w.hits;
    batch.queryMemory.raycastTouchBufferSize = w.count;
    batch.preFilterShader = wheelFilter;
    w.query = scene->physics->createBatchQuery(batch);
    require(w.query, "Could not create suspension query");
    scene->members.push_back(this);
}

Vehicle::~Vehicle() {
    if (world->flagTrigger) {
        scene->contacts.entered.clear();
        scene->moving.clear();
        scene->released.clear();
        scene->fences.clear();
        scene->fenceBuffer.clear();
        clearFlags();
    }
    auto& members = scene->members;
    members.erase(std::find(members.begin(), members.end(), this));
    // Drop cached pointers to the outgoing body's wheel buffers.
    scene->wheels.clear();
    scene->wheelResults.clear();
}

unsigned Vehicle::wheels() const { return world->count; }
size_t Vehicle::memberCount() const { return scene->members.size(); }
Vehicle& Vehicle::member(size_t index) { return *scene->members.at(index); }

void Vehicle::addPlane(float height) {
    require(std::isfinite(height), "Invalid plane height");
    auto pose = PxTransformFromPlaneEquation(PxPlane(0, 1, 0, -height));
    scene->planes.push_back(scene->addSurface(PxPlaneGeometry(), pose, 0));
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

// Do not recycle IDs. A stale handle can survive a scene or vehicle change.
static int nextSurfaceId() {
    static std::atomic<uint64_t> nextId{1};
    const auto id = nextId.fetch_add(1, std::memory_order_relaxed);
    require(id <= std::numeric_limits<int>::max(), "Road handles exhausted");
    return int(id);
}

int Vehicle::addBarriers(const float* spec, size_t specSize, const float* poses, size_t poseFloats, int layer) {
    require(spec && specSize == 9 && poses && poseFloats && poseFloats % 9 == 0, "Barrier data");
    require(layer >= 0 && layer < 32 && poseFloats / 9 <= 65535, "Barrier count or layer");
    const PxBoxGeometry box(vec(spec) * .5f);
    const PxVec3 center = vec(spec + 3);
    require(box.isValid() && center.isFinite() && spec[6] >= 0 && spec[7] >= 0 &&
            spec[8] >= 0 && spec[8] <= 1, "Barrier properties");
    auto* physics = scene->engine.physics;
    std::unique_ptr<PxMaterial, Release> material(physics->createMaterial(spec[6], spec[7], spec[8]));
    Surface actor(physics->createRigidStatic(PxTransform(PxIdentity)));
    require(actor && material, "Failed to allocate barriers");
    for (size_t i = 0; i < poseFloats; i += 9) {
        const auto p = poses + i;
        const auto forward = vec(p + 3), up = vec(p + 6);
        require(forward.isNormalized() && up.isNormalized() && PxAbs(forward.dot(up)) < .001f,
                "Invalid barrier orientation");
        const PxMat33 basis(up.cross(forward), up, forward);
        const PxTransform pose(vec(p) + basis * center, PxQuat(basis).getNormalized());
        attach(*actor, box, *material, unsigned(layer), true, pose);
    }
    const int id = nextSurfaceId();
    scene->physics->addActor(*actor);
    scene->roads.emplace(id, std::move(actor));
    return id;
}

// One actor per group. Keep authoring layers per shape, including non-pavement
// objects, so scene queries and vehicle contacts observe the same filters.
int Vehicle::addScenery(const float* rows, size_t length) {
    require(rows && length && length % 9 == 0 && length / 9 <= 65535, "Scenery size");
    finite(rows, length);
    Surface actor(scene->engine.physics->createRigidStatic(PxTransform(PxIdentity)));
    require(actor != nullptr, "Could not allocate scenery");
    for (size_t offset = 0; offset < length; offset += 9) {
        const float* p = rows + offset;
        require(p[8] >= 0 && p[8] < 32 && unsigned(p[8]) == p[8], "Scenery layer");
        const auto layer = unsigned(p[8]);
        const auto center = vec(p), axis = vec(p + 3);
        const float radius = p[6], half = p[7];
        require(radius >= 0 && half >= 0, "Invalid scenery dimensions");
        if (!radius) {
            const PxBoxGeometry box(axis);
            require(!half && box.isValid(), "Invalid scenery box");
            attach(*actor, box, *scene->engine.ground, layer, true, PxTransform(center));
        } else if (!half) {
            attach(*actor, PxSphereGeometry(radius), *scene->engine.ground, layer, true, PxTransform(center));
        } else {
            require(axis.isNormalized(), "Invalid capsule direction");
            // Capsules are symmetric. Pick the nearer of the two axis signs
            // so this rotation from local +X also handles an antiparallel axis.
            const PxVec3 dir = axis.x < 0 ? -axis : axis;
            const PxQuat q = PxQuat(0.f, -dir.z, dir.y, 1.f + dir.x).getNormalized();
            attach(*actor, PxCapsuleGeometry(radius, half), *scene->engine.ground,
                   layer, true, PxTransform(center, q));
        }
    }
    const int id = nextSurfaceId();
    scene->physics->addActor(*actor);
    scene->roads.emplace(id, std::move(actor));
    return id;
}

int Vehicle::addMesh(const RoadMesh& road, int layer) {
    require(layer >= 0 && layer < 32, "Invalid road layer");
    const int id = nextSurfaceId();
    scene->roads.emplace(int(id), scene->addSurface(PxTriangleMeshGeometry(road.mesh),
                                                    PxTransform(PxIdentity), layer));
    return int(id);
}

bool Vehicle::removeRoad(int handle) {
    auto entry = scene->roads.find(handle);
    if (entry == scene->roads.end()) return false;
    // All query results belong to the last completed step. Invalidate the
    // affected contacts before releasing the actor and its exclusive shape.
    for (auto* car : scene->members) car->world->invalidateContacts(entry->second.get());
    scene->roads.erase(entry);
    return true;
}

void Vehicle::addCones(int group, const float* vertices, size_t vertexFloats, const float* poses, size_t poseFloats,
                       int layer, float mass, float drag, float angularDrag) {
    require(scene->members.front() == this && !scene->cones.count(group), "Invalid prop group owner");
    require(vertices && vertexFloats >= 12 && vertexFloats % 3 == 0, "Invalid prop hull");
    require(poses && poseFloats && poseFloats % 8 == 0, "Invalid prop poses");
    require(layer >= 0 && layer < 32 && std::isfinite(mass) && mass > 0 &&
            std::isfinite(drag) && drag >= 0 && std::isfinite(angularDrag) && angularDrag >= 0,
            "Invalid prop parameters");
    finite(vertices, vertexFloats);
    finite(poses, poseFloats);

    auto& engine = scene->engine;
    PxConvexMeshDesc desc;
    desc.points.count = static_cast<PxU32>(vertexFloats / 3);
    desc.points.stride = 3 * sizeof(float);
    desc.points.data = vertices;
    desc.flags = PxConvexFlag::eCOMPUTE_CONVEX;
    std::unique_ptr<PxConvexMesh, Release> mesh;
    {
        std::lock_guard lock(engine.cookingLock);
        mesh.reset(engine.cooking->createConvexMesh(desc, engine.physics->getPhysicsInsertionCallback()));
    }
    require(mesh != nullptr, "Could not cook prop hull");

    // Build off-scene so an invalid pose cannot leave a partial course attached.
    Scene::ConeGroup next;
    auto& actors = next.actors;
    actors.reserve(poseFloats / 8);
    for (size_t offset = 0; offset < poseFloats; offset += 8) {
        const float* p = poses + offset;
        const PxQuat q(p[3], p[4], p[5], p[6]);
        const PxMeshScale scale{PxVec3(p[7]), PxQuat(PxIdentity)};
        require(q.isUnit() && scale.isValidForConvexMesh(), "Invalid prop transform");
        std::unique_ptr<PxRigidDynamic, Release> body(
            engine.physics->createRigidDynamic(PxTransform(vec(p), q)));
        require(body != nullptr, "Could not create prop");
        attach(*body, PxConvexMeshGeometry(mesh.get(), scale), *engine.ground, layer, false);
        require(PxRigidBodyExt::setMassAndUpdateInertia(*body, mass), "Invalid prop inertia");
        body->setLinearDamping(drag);
        body->setAngularDamping(angularDrag);
        body->setSleepThreshold(0.05f);
        body->setMaxAngularVelocity(14.f);
        body->setMaxDepenetrationVelocity(10.f);
        body->setSolverIterationCounts(6, 1);
        actors.push_back(std::move(body));
    }
    next.poses.assign(poses, poses + poseFloats);
    auto entry = scene->cones.emplace(group, std::move(next));
    for (auto& actor : entry.first->second.actors) scene->physics->addActor(*actor);
}

const float* Vehicle::conePoses(int group, size_t poseFloats) {
    const auto found = scene->cones.find(group);
    require(found != scene->cones.end() && poseFloats == found->second.poses.size(), "Invalid prop state size");
    auto& cones = found->second;
    float* out = cones.poses.data();
    for (const auto& actor : cones.actors) {
        const auto pose = actor->getGlobalPose();
        write(out, pose.p);
        out[3] = pose.q.x;
        out[4] = pose.q.y;
        out[5] = pose.q.z;
        out[6] = pose.q.w;
        out += 8; // Keep the authored scale.
    }
    return cones.poses.data();
}

void Vehicle::clearCones(int group) {
    scene->cones.erase(group);
}

void Vehicle::addFlags(const float* markers, size_t markerFloats, const float* trigger, size_t triggerFloats,
                       int bodyLayer) {
    attachBreakables(markers, markerFloats, trigger, triggerFloats, bodyLayer, false);
}

void Vehicle::addFences(const float* rows, size_t rowFloats, const float* trigger, size_t triggerFloats,
                        int bodyLayer) {
    attachBreakables(rows, rowFloats, trigger, triggerFloats, bodyLayer, true);
}

void Vehicle::attachBreakables(const float* rows, size_t rowFloats, const float* trigger, size_t triggerFloats,
                               int bodyLayer, bool fences) {
    const size_t stride = fences ? 14 : 4;
    auto& group = fences ? scene->fences : scene->flags;
    require(scene->members.front() == this && group.empty(), "Invalid breakable group owner");
    require(rows && rowFloats && rowFloats % stride == 0 && rowFloats / stride <= (1u << 24),
            "Invalid prop sites");
    require(trigger && triggerFloats == 5 && trigger[3] > 0.f && trigger[4] > 2.f * trigger[3] &&
            bodyLayer >= 0 && bodyLayer < 32, "Invalid player capsule");
    finite(rows, rowFloats);
    finite(trigger, triggerFloats);
    if (world->flagTrigger) {
        require(scene->contacts.playerLayer == static_cast<unsigned>(bodyLayer) &&
                std::equal(trigger, trigger + triggerFloats, world->triggerSpec.begin()),
                "Conflicting player capsule");
    }
    auto& engine = scene->engine;
    // Keep flag addresses stable for their exclusive shapes' callbacks.
    std::vector<Flag> flags(rowFloats / stride);
    std::vector<PxActor*> actors;
    actors.reserve(flags.size());
    for (auto& flag : flags) {
        PxQuat rotation;
        if (fences) {
            flag.fence = true;
            rotation = PxQuat(rows[3], rows[4], rows[5], rows[6]);
            flag.halfExtents = vec(rows + 7);
            flag.center = vec(rows + 10);
            flag.mass = rows[13];
            require(rotation.isSane() && PxBoxGeometry(flag.halfExtents).isValid() && flag.mass > 0,
                    "Invalid fence properties");
            rotation.normalize();
        } else {
            rotation = PxQuat(rows[3] * (PxPi / 180.f), PxVec3(0, 1, 0));
        }
        flag.actor.reset(engine.physics->createRigidStatic(PxTransform(vec(rows), rotation)));
        require(flag.actor != nullptr, "Could not create flag");
        attachFlag(*flag.actor, *engine.ground, flag);
        actors.push_back(flag.actor.get());
        rows += stride;
    }
    size_t total = scene->flags.size() + scene->fences.size() + flags.size();
    scene->contacts.entered.reserve(total);
    scene->moving.reserve(total);
    if (fences) scene->released.reserve(flags.size());
    auto& buffer = fences ? scene->fenceBuffer : scene->flagBuffer;
    buffer.resize(flags.size() * (fences ? 9 : 8));

    // An overlap-only shape. It must not change suspension raycasts, chassis
    // mass or solid contacts. Restrict its notifications to layer 19.
    if (!world->flagTrigger) {
        const PxCapsuleGeometry capsule(trigger[3], trigger[4] * 0.5f - trigger[3]);
        auto* sensor = PxRigidActorExt::createExclusiveShape(*world->body, capsule, *engine.car,
                                                            PxShapeFlag::eTRIGGER_SHAPE);
        require(sensor, "Could not create flag trigger");
        sensor->setLocalPose(PxTransform(vec(trigger), PxQuat(-PxHalfPi, PxVec3(0, 1, 0))));
        sensor->setSimulationFilterData(PxFilterData(1u << PlayerTriggerLayer, 1u << FlagLayer,
                                                    PlayerTriggerLayer, 0));
        world->flagTrigger = sensor;
        std::copy_n(trigger, triggerFloats, world->triggerSpec.begin());
        scene->contacts.player = world->body;
        scene->contacts.playerLayer = bodyLayer;
    }
    scene->physics->addActors(actors.data(), static_cast<PxU32>(actors.size()));
    group.swap(flags);
}

const float* Vehicle::flagPoses(size_t poseFloats) {
    require(!scene->flags.empty() && poseFloats == scene->flagBuffer.size(),
            "Invalid flag state size");
    float* out = scene->flagBuffer.data();
    for (const auto& flag : scene->flags) {
        if (flag.actor) {
            const auto pose = flag.actor->getGlobalPose();
            write(out, pose.p);
            out[3] = pose.q.x;
            out[4] = pose.q.y;
            out[5] = pose.q.z;
            out[6] = pose.q.w;
        }
        out[7] = flag.actor ? 1.f : 0.f;
        out += 8;
    }
    return scene->flagBuffer.data();
}

size_t Vehicle::fencePoses(const float*& data, size_t capacity) {
    require(scene->members.front() == this && !scene->fences.empty() && capacity >= scene->released.size() * 9,
            "Invalid fence state buffer");
    float* out = scene->fenceBuffer.data();
    data = out;
    for (const auto* flag : scene->released) {
        const auto pose = flag->actor ? flag->actor->getGlobalPose() : flag->lastPose;
        out[0] = static_cast<float>(flag - scene->fences.data());
        write(out + 1, pose.p);
        out[4] = pose.q.x;
        out[5] = pose.q.y;
        out[6] = pose.q.z;
        out[7] = pose.q.w;
        out[8] = flag->actor ? 1.f : 0.f;
        out += 9;
    }
    return scene->released.size();
}

void Vehicle::clearFlags() {
    require(scene->members.front() == this, "Invalid flag group owner");
    // Closing a drift zone retires only its course markers. The road may
    // still have moving segments and a history of expired fence slots.
    auto removeMarkers = [](std::vector<Flag*>& list) {
        list.erase(std::remove_if(list.begin(), list.end(), [](const Flag* f) { return !f->fence; }),
                   list.end());
    };
    removeMarkers(scene->contacts.entered);
    removeMarkers(scene->moving);
    if (world->flagTrigger && scene->fences.empty()) {
        world->body->detachShape(*world->flagTrigger);
        world->flagTrigger = nullptr;
        scene->contacts.player = nullptr;
    }
    scene->flags.clear();
    scene->flagBuffer.clear();
}

float Vehicle::roadHeight(float x, float y, float z) const {
    const PxVec3 point(x, y, z);
    require(point.isFinite(), "Invalid pavement query");
    const PxQueryFilterData filter(PxFilterData(1u << 15, 0, 0, 0), PxQueryFlag::eSTATIC);
    PxRaycastBuffer hit;
    if (scene->physics->raycast(point, PxVec3(0, -1, 0), PX_MAX_F32, hit,
                                PxHitFlag::ePOSITION, filter)) return hit.block.position.y;
    return std::numeric_limits<float>::quiet_NaN();
}

float Vehicle::linecastDistance(float x, float y, float z, float endX, float endY, float endZ,
                                uint32_t layerMask) const {
    const PxVec3 point(x, y, z);
    const PxVec3 ray = PxVec3(endX, endY, endZ) - point;
    const float length = ray.magnitude();
    require(point.isFinite() && std::isfinite(length), "Invalid sensor segment");
    // PhysX treats zero filter data as an unrestricted query.
    if (!layerMask || !length) return std::numeric_limits<float>::quiet_NaN();
    const PxQueryFilterData filter(PxFilterData(layerMask, 0, 0, 0),
        PxQueryFlag::eSTATIC | PxQueryFlag::eDYNAMIC | PxQueryFlag::ePREFILTER);
    ExcludeBody exclude(world->body);
    PxRaycastBuffer hit;
    if (scene->physics->raycast(point, ray / length, length, hit, PxHitFlags(), filter, &exclude))
        return hit.block.distance;
    return std::numeric_limits<float>::quiet_NaN();
}

void Vehicle::World::invalidateContacts(const PxRigidStatic* actor) {
    for (unsigned i = 0; i < count; ++i) {
        if (results[i].tireContactActor == actor) results[i] = PxWheelQueryResult();
        if (rays[i].hasBlock && rays[i].block.actor == actor) rays[i] = PxRaycastQueryResult{};
        if (hits[i].actor == actor) hits[i] = PxRaycastHit{};
    }
}

void Vehicle::reset(float x, float y, float z, float heading) {
    const PxTransform pose(PxVec3(x, y, z), PxQuat(heading * (PxPi / 180.f), PxVec3(0, 1, 0)));
    require(pose.isValid(), "Invalid reset pose");
    world->vehicle->setToRestState();
    world->impacts.clear();
    world->body->setGlobalPose(pose);
    world->body->wakeUp();
    std::fill_n(world->results, wheels(), PxWheelQueryResult());
}

void Vehicle::step(const float* command) {
    setCommand(command);
    advance();
}

void Vehicle::setCommand(const float* command) {
    const size_t length = CommandBase + WheelCommand * wheels();
    finite(command, length);
    std::copy_n(command, length, world->command.begin());
}

void Vehicle::World::applyCommand() {
    if (command[6] != 0) {
        body->setLinearVelocity(vec(command.data() + 7));
        body->setAngularVelocity(vec(command.data() + 10));
    }
    const PxVec3 force = vec(command.data());
    const PxVec3 torque = vec(command.data() + 3);
    if (!force.isZero()) body->addForce(force);
    if (!torque.isZero()) body->addTorque(torque);
    for (unsigned i = 0; i < count; ++i) {
        const float* c = command.data() + CommandBase + WheelCommand * i;
        const float angle = std::clamp(c[0], -360.f, 360.f);
        vehicle->setSteerAngle(i, std::fabs(angle) < 1e-5f ? 0.f : (angle / 360.f) * 2.f * PxPi);
        vehicle->setDriveTorque(i, c[1]);
        vehicle->setBrakeTorque(i, c[2]);
        tires[i].longitudinal.stiffness = c[3];
        tires[i].lateral.stiffness = c[4];
        auto& sim = vehicle->mWheelsSimData;
        auto wheel = sim.getWheelData(i);
        if (wheel.mDampingRate != c[5]) {
            wheel.mDampingRate = c[5];
            sim.setWheelData(i, wheel);
        }
    }
}

void Vehicle::advance(float playerMph, float roadGrip) {
    require(roadGrip > 0.f && roadGrip <= 1.f, "Invalid road grip");
    require(scene->members.front() == this, "Only the scene owner can advance physics");
    const auto count = static_cast<PxU32>(memberCount());
    scene->wheels.resize(count);
    scene->wheelResults.resize(count);
    for (PxU32 i = 0; i < count; ++i) {
        World& w = *member(i).world;
        w.impacts.clear();
        w.applyCommand();
        scene->wheels[i] = w.vehicle;
        scene->wheelResults[i] = {w.results, w.count};
        PxVehicleSuspensionRaycasts(w.query, 1, &scene->wheels[i], w.count, w.rays);
        // Use this tick's suspension hits. applyCommand restores both base
        // stiffnesses every step, so exiting pavement restores grip immediately.
        if (roadGrip < 1.f) {
            for (unsigned j = 0; j < w.count; ++j) {
                const auto& hit = w.rays[j];
                if (!hit.hasBlock || hit.block.shape->getQueryFilterData().word2 != PavementLayer) continue;
                w.tires[j].longitudinal.stiffness *= roadGrip;
                w.tires[j].lateral.stiffness *= roadGrip;
            }
        }
    }
    // A single solve lets chassis contacts exchange impulses in the same tick.
    auto& physics = *scene->physics;
    PxVehicleUpdates(Step, physics.getGravity(), *scene->engine.pairs, count,
                     scene->wheels.data(), scene->wheelResults.data());
    scene->contacts.playerMph = playerMph;
    physics.simulate(Step);
    physics.fetchResults(true);
    scene->updateFlags();
}

unsigned Vehicle::snapshot(float* out) const {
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
    unsigned p = impactOffset(w.count);
    out[p++] = float(w.impacts.count);
    out[p++] = w.impacts.overflow ? 1.f : 0.f;
    for (unsigned i = 0; i < w.impacts.count; ++i) {
        const auto& impact = w.impacts.entries[i];
        out[p++] = float(impact.layer);
        out[p++] = impact.impulse;
        out[p++] = impact.speed;
    }
    return p;
}

} // namespace drive
