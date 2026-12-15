# The public 4.1 branch advanced past 4.1.1. Pin the 4.1.1 changeset and
# verify the archive before reading source or loading its CMake scripts.
function(fetch_physx)
    set(revision ae80dede0546d652040ae6260a810e53e20a06fa)
    set(archive_hash dd7db4c7879659658753029de57d04b18047ec04687b60f70335cde148a48d68)
    get_filename_component(cache "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/../../../.cxx/physx" ABSOLUTE)
    file(MAKE_DIRECTORY "${cache}")
    # Android Studio may configure two ABIs concurrently.
    file(LOCK "${cache}/download.lock" GUARD FUNCTION TIMEOUT 900)
    set(pkg "PhysX-${revision}")
    set(archive "${cache}/${pkg}.zip")
    if(NOT EXISTS "${cache}/${pkg}/.ready")
        file(DOWNLOAD
            "https://codeload.github.com/NVIDIAGameWorks/PhysX/zip/${revision}"
            "${archive}" EXPECTED_HASH "SHA256=${archive_hash}" TLS_VERIFY ON SHOW_PROGRESS)
        file(ARCHIVE_EXTRACT INPUT "${archive}" DESTINATION "${cache}"
            PATTERNS "${pkg}/physx/source/*" "${pkg}/physx/include/*" "${pkg}/pxshared/include/*")
        file(TOUCH "${cache}/${pkg}/.ready")
    endif()
    # Clang 19 rejects a non-const reference to the const mAToB member.
    set(header "${cache}/${pkg}/physx/source/geomutils/src/gjk/GuGJKType.h")
    file(READ "${header}" original)
    string(REPLACE "PX_FORCE_INLINE Ps::aos::PsMatTransformV& getRelativeTransform()"
        "PX_FORCE_INLINE const Ps::aos::PsMatTransformV& getRelativeTransform()"
        adjusted "${original}")
    if(NOT adjusted STREQUAL original)
        file(WRITE "${header}" "${adjusted}")
    endif()
    # Clang checks lane immediates even in the unselected branch of a
    # template. A low half has two lanes. This preserves indices 0 and 1.
    set(header "${cache}/${pkg}/physx/source/foundation/include/unix/neon/PsUnixNeonInlineAoS.h")
    file(READ "${header}" original)
    set(adjusted "${original}")
    foreach(type f32 u32)
        string(REPLACE "vdupq_lane_${type}(vget_low_${type}(a), index)"
            "vdupq_lane_${type}(vget_low_${type}(a), (index & 1))"
            adjusted "${adjusted}")
    endforeach()
    if(NOT adjusted STREQUAL original)
        file(WRITE "${header}" "${adjusted}")
    endif()
    set(PHYSX_ROOT_DIR "${cache}/${pkg}/physx" PARENT_SCOPE)
    set(PXSHARED_PATH "${cache}/${pkg}/pxshared" PARENT_SCOPE)
endfunction()

fetch_physx()
set(PROJECT_CMAKE_FILES_DIR source/compiler/cmake)
set(TARGET_BUILD_PLATFORM android)
set(PX_GENERATE_STATIC_LIBRARIES ON)
set(PHYSX_ANDROID_COMPILE_DEFS __STDC_LIMIT_MACROS NDEBUG PX_SUPPORT_PVD=0 PX_PHYSX_STATIC_LIB)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Use NVIDIA's per-target source lists, without their old project generator
# or obsolete global compiler options. Keep the SDK optimized in debug APKs.
set_property(GLOBAL PROPERTY JOB_POOLS physx_compile=5)
foreach(component PhysXFoundation LowLevel LowLevelAABB LowLevelDynamics PhysX
        PhysXCommon PhysXCooking PhysXExtensions PhysXVehicle PhysXPvdSDK
        PhysXTask SceneQuery SimulationController FastXml)
    include("${PHYSX_ROOT_DIR}/${PROJECT_CMAKE_FILES_DIR}/${component}.cmake")
    target_compile_options(${component} PRIVATE
        -O2 -g0 -fno-rtti -fno-exceptions -fno-strict-aliasing -fvisibility=hidden
        -ffunction-sections -fdata-sections -Wno-invalid-offsetof
        -Wno-implicit-const-int-float-conversion -Wno-invalid-noreturn)
    set_target_properties(${component} PROPERTIES CXX_STANDARD 11 JOB_POOL_COMPILE physx_compile)
endforeach()
