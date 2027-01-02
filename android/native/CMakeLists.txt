cmake_minimum_required(VERSION 3.22.1)
project(main LANGUAGES C CXX)

# Rust performance crates (zero external dependencies; builds offline).
if(NOT TML_CARGO_EXECUTABLE)
    find_program(TML_CARGO_EXECUTABLE cargo
        HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin"
        NO_CMAKE_FIND_ROOT_PATH
        REQUIRED
    )
endif()
get_filename_component(TML_CARGO_BIN_DIR "${TML_CARGO_EXECUTABLE}" DIRECTORY)
if(NOT TML_RUSTC_EXECUTABLE)
    find_program(TML_RUSTC_EXECUTABLE rustc
        HINTS "${TML_CARGO_BIN_DIR}" "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin"
        NO_CMAKE_FIND_ROOT_PATH
        REQUIRED
    )
endif()
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(TML_RUST_TARGET "aarch64-linux-android")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(TML_RUST_TARGET "armv7-linux-androideabi")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(TML_RUST_TARGET "x86_64-linux-android")
elseif(ANDROID_ABI STREQUAL "x86")
    set(TML_RUST_TARGET "i686-linux-android")
else()
    message(FATAL_ERROR "Unsupported ANDROID_ABI for Rust perf crates: ${ANDROID_ABI}")
endif()
if(CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(TML_RUST_PROFILE_DIR "debug")
    set(TML_RUST_PROFILE_FLAGS)
else()
    set(TML_RUST_PROFILE_DIR "release")
    set(TML_RUST_PROFILE_FLAGS --release)
endif()
set(TML_PERF_RS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/perf-rs")
set(TML_PERF_RS_MANIFEST "${TML_PERF_RS_DIR}/Cargo.toml")

if(TML_MOBILE_TERRARIA_CONVERTER)
    add_subdirectory(mobile-terraria)
endif()
add_subdirectory(launcher-ui)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(ANDROID_ABI STREQUAL "armeabi-v7a")
    # Must load independently of libc++_shared, which itself imports the missing symbol.
    add_library(tml_arm_unwind SHARED src/arm_unwind.c)
    target_link_libraries(tml_arm_unwind PRIVATE dl)
    target_link_options(tml_arm_unwind PRIVATE
        "-Wl,-z,global"
        "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/libtml_arm_unwind.map"
    )
    set_property(TARGET tml_arm_unwind APPEND PROPERTY LINK_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/libtml_arm_unwind.map")
endif()

set(LIBS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../external")
set(DOTNETHOST_DIR "${CMAKE_CURRENT_SOURCE_DIR}/dotnethost")

include(FetchContent)
find_package(Git REQUIRED)
# Backport libsdl-org/SDL#13016 with the property names consumed by FNA3D,
# add persistent on-disk VkPipelineCache support in SDL_gpu_vulkan.c,
# and integrate Android SwappyVk/SwappyGL frame pacing hooks.
set(SDL_PATCH_SCRIPT "${CMAKE_CURRENT_SOURCE_DIR}/cmake/ApplyPatchIdempotent.cmake")
set(SDL_VULKAN_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-optional-features.patch")
set(SDL_VULKAN_PIPELINE_CACHE_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-pipeline-cache.patch")
set(SDL_DIAGNOSTIC_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-cache-diagnostics.patch")
set(SDL_DRIVER_CACHE_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-driver-cache.patch")
set(SDL_FRAGMENT_SAMPLER_CACHE_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-fragment-sampler-cache.patch")
set(SDL_SWAPPY_PACING_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-swappy-pacing.patch")
set(SDL_SURFACE_LIFETIME_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-surface-lifetime.patch")
set(SDL_PREROTATION_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-prerotation.patch")
set(SDL_MOBILEGLUES_EGL_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-mobileglues-egl.patch")
set(SDL_MOBILEGL_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-mobilegl.patch")
set(SDL_ANDROID_RENDERER_FIXES_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-android-renderer-fixes.patch")
set(SDL_VULKAN_ANDROID_STABILITY_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-android-stability.patch")
set(SDL_VULKAN_PERF_WAVE4_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-perf-wave4.patch")
set(SDL_AAUDIO_RECOVERY_FIX_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-aaudio-recovery-fix.patch")
set(SDL_AAUDIO_BLUETOOTH_LATENCY_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-aaudio-bluetooth-latency.patch")
set(SDL_ANDROID_EGL_BLOB_CACHE_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-android-egl-blob-cache.patch")
set(SDL_VULKAN_PRESENT_CAS_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-present-cas.patch")
set(SDL_RENDERER_RECOVERY_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-android-renderer-recovery.patch")
set(SDL_VULKAN_BLIT_COPY_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-blit-copy.patch")
set(SDL_VULKAN_EXPORT_CACHE_PATH_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-export-cache-path.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
    "${SDL_MOBILEGL_PATCH}"
    "${SDL_PATCH_SCRIPT}"
    "${SDL_VULKAN_PATCH}"
    "${SDL_VULKAN_PIPELINE_CACHE_PATCH}"
    "${SDL_SWAPPY_PACING_PATCH}"
    "${SDL_DRIVER_CACHE_PATCH}"
    "${SDL_FRAGMENT_SAMPLER_CACHE_PATCH}"
    "${SDL_DIAGNOSTIC_PATCH}"
    "${SDL_SURFACE_LIFETIME_PATCH}"
    "${SDL_PREROTATION_PATCH}"
    "${SDL_MOBILEGLUES_EGL_PATCH}"
    "${SDL_ANDROID_RENDERER_FIXES_PATCH}"
    "${SDL_VULKAN_ANDROID_STABILITY_PATCH}"
    "${SDL_VULKAN_PERF_WAVE4_PATCH}"
    "${SDL_AAUDIO_RECOVERY_FIX_PATCH}"
    "${SDL_AAUDIO_BLUETOOTH_LATENCY_PATCH}"
    "${SDL_ANDROID_EGL_BLOB_CACHE_PATCH}"
    "${SDL_VULKAN_PRESENT_CAS_PATCH}"
    "${SDL_RENDERER_RECOVERY_PATCH}"
    "${SDL_VULKAN_BLIT_COPY_PATCH}"
    "${SDL_VULKAN_EXPORT_CACHE_PATH_PATCH}"
)
FetchContent_Declare(
    SDL3
    URL https://codeload.github.com/RotatingArtDev/SDL/zip/8cddfc209463f76072304c0425024fed47c69361
    URL_HASH SHA256=0eb11d4e57e48d4fdf595849f80b5a669369e3c1c6f1235546c67cc366f734db
    PATCH_COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_PIPELINE_CACHE_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_SWAPPY_PACING_PATCH}" -P "${SDL_PATCH_SCRIPT}"
)
if(DEFINED ENV{TML_SDL3_SOURCE_DIR} AND NOT "$ENV{TML_SDL3_SOURCE_DIR}" STREQUAL "")
    if(NOT EXISTS "$ENV{TML_SDL3_SOURCE_DIR}/CMakeLists.txt")
        message(FATAL_ERROR "TML_SDL3_SOURCE_DIR must point to an SDL source tree")
    endif()
    set(FETCHCONTENT_SOURCE_DIR_SDL3 "$ENV{TML_SDL3_SOURCE_DIR}" CACHE PATH "Local SDL3 source override" FORCE)
else()
    # An old local override must not silently replace the pinned source on later builds.
    unset(FETCHCONTENT_SOURCE_DIR_SDL3 CACHE)
endif()
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TESTS OFF CACHE BOOL "" FORCE)
set(SDL_GPU ON CACHE BOOL "" FORCE)
set(SDL_VULKAN ON CACHE BOOL "" FORCE)
set(SDL_VIDEO_OPENGL ON CACHE BOOL "" FORCE)
set(SDL_VIDEO_OPENGL_ES ON CACHE BOOL "" FORCE)
set(SDL_VIDEO_OPENGL_EGL ON CACHE BOOL "" FORCE)
set(SDL_OPENGLES ON CACHE BOOL "" FORCE)
set(SDL_CAMERA OFF CACHE BOOL "" FORCE)
set(SDL_DIALOG OFF CACHE BOOL "" FORCE)
set(SDL_DISKAUDIO OFF CACHE BOOL "" FORCE)
set(SDL_DUMMYAUDIO OFF CACHE BOOL "" FORCE)
set(SDL_DUMMYVIDEO OFF CACHE BOOL "" FORCE)
set(SDL_DUMMYCAMERA OFF CACHE BOOL "" FORCE)
set(SDL_OFFSCREEN OFF CACHE BOOL "" FORCE)
set(SDL_RENDER_VULKAN OFF CACHE BOOL "" FORCE)
set(SDL_RENDER_GPU OFF CACHE BOOL "" FORCE)
set(SDL_SENSOR OFF CACHE BOOL "" FORCE)
set(SDL_HAPTIC OFF CACHE BOOL "" FORCE)
set(SDL_VIRTUAL_JOYSTICK OFF CACHE BOOL "" FORCE)
set(SDL_POWER OFF CACHE BOOL "" FORCE)
set(SDL_TEST_LIBRARY OFF CACHE BOOL "" FORCE)
set(SDL_ASSERTIONS "disabled" CACHE STRING "" FORCE)
FetchContent_MakeAvailable(SDL3)
target_compile_definitions(SDL3-shared PRIVATE SDL_LEAN_AND_MEAN=1)
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_FRAGMENT_SAMPLER_CACHE_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_DIAGNOSTIC_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_DRIVER_CACHE_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_SURFACE_LIFETIME_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_MOBILEGLUES_EGL_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_MOBILEGL_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_PREROTATION_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_ANDROID_RENDERER_FIXES_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_ANDROID_STABILITY_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_PERF_WAVE4_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_AAUDIO_RECOVERY_FIX_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_AAUDIO_BLUETOOTH_LATENCY_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_ANDROID_EGL_BLOB_CACHE_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_PRESENT_CAS_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_RENDERER_RECOVERY_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

set(gpu_profile_patch "${CMAKE_CURRENT_SOURCE_DIR}/cmake/sdl-vulkan-gpu-profile.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${gpu_profile_patch}")
target_include_directories(SDL3-shared PRIVATE "${LIBS_DIR}/FNA3D/src/GPUProfiles")
execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${gpu_profile_patch}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_BLIT_COPY_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

execute_process(
    COMMAND "${CMAKE_COMMAND}" "-DGIT_EXECUTABLE=${GIT_EXECUTABLE}" "-DPATCH_FILE=${SDL_VULKAN_EXPORT_CACHE_PATH_PATCH}" -P "${SDL_PATCH_SCRIPT}"
    WORKING_DIRECTORY "${SDL3_SOURCE_DIR}"
    COMMAND_ERROR_IS_FATAL ANY
)

file(GLOB ndk_shader_tool_dirs "${CMAKE_ANDROID_NDK}/shader-tools/*")
find_program(TML_GLSLC glslc PATHS ${ndk_shader_tool_dirs} NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH REQUIRED)
set(present_shader_dir "${CMAKE_CURRENT_BINARY_DIR}/present-shaders")
foreach(stage vert frag)
    set(shader_source "${CMAKE_CURRENT_SOURCE_DIR}/shaders/present.${stage}")
    set(shader_header "${present_shader_dir}/tml_present_${stage}.inc")
    add_custom_command(OUTPUT "${shader_header}"
        COMMAND "${CMAKE_COMMAND}" -E make_directory "${present_shader_dir}"
        COMMAND "${TML_GLSLC}" --target-env=vulkan1.0 -O -mfmt=c "${shader_source}" -o "${shader_header}"
        DEPENDS "${shader_source}"
        VERBATIM
    )
    list(APPEND present_shader_headers "${shader_header}")
endforeach()
set(cas_shader_source "${CMAKE_CURRENT_SOURCE_DIR}/shaders/present_cas.frag")
set(cas_shader_header "${present_shader_dir}/tml_present_cas_frag.inc")
add_custom_command(OUTPUT "${cas_shader_header}"
    COMMAND "${CMAKE_COMMAND}" -E make_directory "${present_shader_dir}"
    COMMAND "${TML_GLSLC}" --target-env=vulkan1.0 -O -mfmt=c "${cas_shader_source}" -o "${cas_shader_header}"
    DEPENDS "${cas_shader_source}"
    VERBATIM
)
list(APPEND present_shader_headers "${cas_shader_header}")
add_custom_target(tml_present_shaders DEPENDS ${present_shader_headers})
add_dependencies(SDL3-shared tml_present_shaders)
target_include_directories(SDL3-shared PRIVATE "${present_shader_dir}")

if(CMAKE_HOST_WIN32)
    set(SDL_JNI_CHECK "${CMAKE_CURRENT_SOURCE_DIR}/../../scripts/checks/check-sdl-jni.ps1")
    set(SDL_JNI_COMMAND powershell -NoProfile -ExecutionPolicy Bypass -File "${SDL_JNI_CHECK}" -SdlSourcePath)
else()
    find_package(Python3 3.9 REQUIRED COMPONENTS Interpreter)
    set(SDL_JNI_CHECK "${CMAKE_CURRENT_SOURCE_DIR}/../../scripts/checks/check-sdl-jni.py")
    set(SDL_JNI_COMMAND "${Python3_EXECUTABLE}" "${SDL_JNI_CHECK}")
endif()
file(GLOB SDL_JAVA_BINDINGS CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/java/org/libsdl/app/*.java")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
    "${SDL_JNI_CHECK}"
    "${SDL3_SOURCE_DIR}/src/core/android/SDL_android.c"
    "${SDL3_SOURCE_DIR}/src/hidapi/android/hid.cpp"
    "${SDL3_SOURCE_DIR}/include/SDL3/SDL_version.h"
    ${SDL_JAVA_BINDINGS}
)
execute_process(
    COMMAND ${SDL_JNI_COMMAND} "${SDL3_SOURCE_DIR}"
    RESULT_VARIABLE SDL_JNI_CHECK_RESULT
    OUTPUT_VARIABLE SDL_JNI_CHECK_OUTPUT
    ERROR_VARIABLE SDL_JNI_CHECK_ERROR
)
if(NOT SDL_JNI_CHECK_RESULT EQUAL 0)
    message(FATAL_ERROR "SDL JNI compatibility check failed:\n${SDL_JNI_CHECK_OUTPUT}${SDL_JNI_CHECK_ERROR}")
endif()
message(STATUS "SDL source: ${SDL3_SOURCE_DIR}")
message(STATUS "${SDL_JNI_CHECK_OUTPUT}")

if(ANDROID_ABI STREQUAL "arm64-v8a")
    add_subdirectory(turnip)
endif()

set(SDL3_INCLUDE_DIRS "${SDL3_SOURCE_DIR}/include")
set(SDL3_LIBRARIES SDL3-shared)

include(cmake/Sdl2CompatOptions.cmake)
include(cmake/FaudioOptions.cmake)
include(cmake/Fna3dOptions.cmake)
include(cmake/Theorafile.cmake)

# Use -O3 + ThinLTO on hot rendering/audio/ASTC paths, and -Os/-Oz on cold glue/compat layers.
foreach(hot_target FNA3D mojoshader FAudio-shared astcenc-neon-static astcenc-none-static)
    if(TARGET ${hot_target})
        target_compile_options(${hot_target} PRIVATE
            "$<$<CONFIG:Debug>:-O2>"
            "$<$<NOT:$<CONFIG:Debug>>:-O3;-flto=thin;-ffunction-sections;-fdata-sections>"
        )
    endif()
endforeach()
foreach(size_target SDL3-shared theorafile)
    if(TARGET ${size_target})
        target_compile_options(${size_target} PRIVATE
            "$<$<CONFIG:Debug>:-O2>"
            "$<$<NOT:$<CONFIG:Debug>>:-Os;-flto=thin;-ffunction-sections;-fdata-sections>"
        )
    endif()
endforeach()
if(TARGET SDL2)
    target_compile_options(SDL2 PRIVATE
        "$<$<CONFIG:Debug>:-O2>"
        "$<$<NOT:$<CONFIG:Debug>>:-Oz;-flto=thin;-ffunction-sections;-fdata-sections>"
    )
endif()
# Keep -O3 on SDL3 hot Vulkan/audio paths while building the rest of SDL3 with -Os.
file(GLOB SDL3_HOT_SOURCES "${SDL3_SOURCE_DIR}/src/gpu/vulkan/*.c" "${SDL3_SOURCE_DIR}/src/audio/*.c")
set_source_files_properties(${SDL3_HOT_SOURCES} PROPERTIES COMPILE_OPTIONS "$<$<NOT:$<CONFIG:Debug>>:-O3>")
# Cold image decoding & shader profile tables in FNA3D/MojoShader compile smaller with -Os.
set_source_files_properties("${LIBS_DIR}/FNA3D/src/FNA3D_Image.c" PROPERTIES COMPILE_OPTIONS "$<$<NOT:$<CONFIG:Debug>>:-Os>")
file(GLOB MOJOSHADER_PROFILE_SOURCES "${LIBS_DIR}/FNA3D/MojoShader/profiles/*.c")
set_source_files_properties(${MOJOSHADER_PROFILE_SOURCES} PROPERTIES COMPILE_OPTIONS "$<$<NOT:$<CONFIG:Debug>>:-Os>")
# Disable exceptions/RTTI on pure-performance C++ static libraries that never throw.
foreach(noexc_target astcenc-neon-static astcenc-none-static)
    if(TARGET ${noexc_target})
        target_compile_options(${noexc_target} PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions;-fno-rtti>")
    endif()
endforeach()
foreach(shared_perf_target SDL3-shared SDL2 FNA3D FAudio-shared theorafile)
    if(TARGET ${shared_perf_target})
        target_link_options(${shared_perf_target} PRIVATE "$<$<NOT:$<CONFIG:Debug>>:-flto=thin;-Wl,--gc-sections;-Wl,--icf=safe>")
    endif()
endforeach()
target_link_options(FNA3D PRIVATE "-Wl,--exclude-libs,ALL")

add_subdirectory("${DOTNETHOST_DIR}" "${CMAKE_BINARY_DIR}/dotnethost")

set(TML_PERF_CORE_TARGET_DIR "${CMAKE_CURRENT_BINARY_DIR}/perf-core-rs-target")
set(TML_PERF_CORE_LIB "${TML_PERF_CORE_TARGET_DIR}/${TML_RUST_TARGET}/${TML_RUST_PROFILE_DIR}/libtml_perf_core.a")
file(GLOB_RECURSE TML_PERF_CORE_RS_SOURCES CONFIGURE_DEPENDS
    "${TML_PERF_RS_DIR}/Cargo.toml"
    "${TML_PERF_RS_DIR}/crates/perf-core/Cargo.toml"
    "${TML_PERF_RS_DIR}/crates/perf-core/src/*.rs"
)
add_custom_command(
    OUTPUT "${TML_PERF_CORE_LIB}"
    COMMAND "${CMAKE_COMMAND}" -E env "RUSTC=${TML_RUSTC_EXECUTABLE}"
        "${TML_CARGO_EXECUTABLE}" build
        --manifest-path "${TML_PERF_RS_MANIFEST}"
        -p tml-perf-core
        --target "${TML_RUST_TARGET}"
        ${TML_RUST_PROFILE_FLAGS}
        --offline
        --target-dir "${TML_PERF_CORE_TARGET_DIR}"
    COMMAND "${CMAKE_COMMAND}" -E touch "${TML_PERF_CORE_LIB}"
    DEPENDS ${TML_PERF_CORE_RS_SOURCES}
    COMMENT "Building Rust tml-perf-core (${TML_RUST_TARGET}, ${TML_RUST_PROFILE_DIR})"
    VERBATIM
)
add_custom_target(tml_perf_core_rs_build DEPENDS "${TML_PERF_CORE_LIB}")
add_library(tml_perf_core_rs STATIC IMPORTED)
set_target_properties(tml_perf_core_rs PROPERTIES IMPORTED_LOCATION "${TML_PERF_CORE_LIB}")
add_dependencies(tml_perf_core_rs tml_perf_core_rs_build)

add_library(main SHARED
    src/android_bridge.cpp
    src/discord_presence.cpp
    src/jni_entry.cpp
    src/logger.cpp
    src/vorbis_shim.c
    src/dotnet/dotnet_launcher.cpp
    src/dotnet/monomod_jit.cpp
    src/sdl/sdl_entry.cpp
    src/sdl/touch_controls.cpp
)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(NET10_VERSION_FILE "${CMAKE_CURRENT_SOURCE_DIR}/../runtime/runtime-version.txt")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${NET10_VERSION_FILE}")
    file(STRINGS "${NET10_VERSION_FILE}" NET10_VERSION LIMIT_COUNT 1)
    target_compile_definitions(main PRIVATE TML_NET10_VERSION="${NET10_VERSION}")
endif()
add_dependencies(main tml_perf_core_rs_build)

find_package(games-frame-pacing REQUIRED CONFIG)
find_library(ANDROID_LOG_LIB log REQUIRED)
find_library(ANDROID_LIB android REQUIRED)
find_library(CXX_SHARED_LIB c++_shared REQUIRED)

target_include_directories(main PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/include"
    "${LIBS_DIR}/SDL/include"
    "${LIBS_DIR}/FNA3D/include"
    "${LIBS_DIR}/FAudio/include"
    "${DOTNETHOST_DIR}/include"
)

target_compile_options(main PRIVATE
    "$<$<CONFIG:Debug>:-O2>"
    "$<$<NOT:$<CONFIG:Debug>>:-Os;-flto=thin;-ffunction-sections;-fdata-sections>"
)
set(TML_SWAPPY_EXPORTS
    "-Wl,-u,tml_swappy_is_enabled_config"
    "-Wl,-u,tml_swappy_vk_determine_device_extensions"
    "-Wl,-u,tml_swappy_vk_set_queue_family_index"
    "-Wl,-u,tml_swappy_vk_init_swapchain"
    "-Wl,-u,tml_swappy_vk_queue_present"
    "-Wl,-u,tml_swappy_vk_destroy_swapchain"
    "-Wl,-u,tml_swappy_vk_destroy_device"
    "-Wl,-u,tml_swappy_gl_init"
    "-Wl,-u,tml_swappy_gl_swap"
    "-Wl,-u,tml_swappy_gl_set_bypassed"
    "-Wl,-u,tml_swappy_gl_destroy"
    "-Wl,-u,tml_perf_render_kernels_version"
    "-Wl,-u,tml_perf_lightmap_blur_columns"
    "-Wl,-u,tml_perf_lightmap_blur_rows"
    "-Wl,-u,tml_perf_minimap_scan_slice"
    "-Wl,-u,tml_perf_copy_translate_vertices_xy"
    "-Wl,-u,tml_perf_copy_vertices_max_dist_sq"
    "-Wl,-u,tml_perf_translate_vertex_ranges_xy"
    "-Wl,-u,tml_cpu_pin_loader_thread"
    "-Wl,-u,tml_cpu_restore_thread_affinity"
    "-Wl,-u,tml_perf_scan_viewport_tiles"
    "-Wl,-u,tml_perf_scan_viewport_liquids"
    "-Wl,-u,tml_perf_apply_per_frame_lights"
    "-Wl,-u,tml_perf_tile_light_scan_slice"
    "-Wl,-u,tml_perf_copy_translate_vertex_ranges_xy"
    "-Wl,-u,tml_perf_scan_liquid_behind_candidates"
    "-Wl,-u,tml_perf_scan_black_runs"
    "-Wl,-u,tml_perf_scan_wall_candidates"
    "-Wl,-u,tml_perf_trail_sample_linear"
    "-Wl,-u,tml_perf_trail_sample_catmull"
    "-Wl,-u,tml_perf_scan_prepare_area"
    "-Wl,-u,tml_perf_scene_metrics_scan"
    "-Wl,-u,tml_perf_liquid_prepare_pass1"
    "-Wl,-u,tml_perf_liquid_prepare_finish"
    "-Wl,-u,tml_vorbis_abi_version"
    "-Wl,-u,tml_vorbis_open"
    "-Wl,-u,tml_vorbis_read_pcm16"
    "-Wl,-u,tml_vorbis_seek_pcm"
    "-Wl,-u,tml_vorbis_close"
)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    list(APPEND TML_SWAPPY_EXPORTS "-Wl,-u,gpu_clock_pin_set")
endif()
target_link_options(main PRIVATE
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/libmain.map"
    ${TML_SWAPPY_EXPORTS}
    "$<$<NOT:$<CONFIG:Debug>>:-flto=thin;-Wl,--gc-sections;-Wl,--icf=safe>"
)

target_link_libraries(main PRIVATE
    tml_perf_core_rs
    dotnethost
    SDL3-shared
    games-frame-pacing::swappy_static
    ${ANDROID_LOG_LIB}
    ${ANDROID_LIB}
    ${CXX_SHARED_LIB}
    dl
)
if(TARGET vorbisfile)
    target_compile_definitions(main PRIVATE TML_HAS_VORBISFILE=1)
    target_link_libraries(main PRIVATE vorbisfile vorbis ogg m)
endif()

# The stores process also loads main, before any game-library preloads. Keep the
# game's libraries as build dependencies, not DT_NEEDED entries on libmain.
add_dependencies(main FAudio-shared FNA3D SDL2)

set_target_properties(FNA3D PROPERTIES OUTPUT_NAME "FNA3D_sdl3" NO_SONAME TRUE)
target_link_options(FNA3D PRIVATE "-Wl,-soname,libFNA3D.so")
set_target_properties(FAudio-shared PROPERTIES OUTPUT_NAME "FAudio_sdl3" NO_SONAME TRUE)
target_link_options(FAudio-shared PRIVATE "-Wl,-soname,libFAudio.so")

set_target_properties(SDL2 PROPERTIES OUTPUT_NAME "SDL2_compat" NO_SONAME TRUE)
target_link_options(SDL2 PRIVATE "-Wl,-soname,libSDL2.so")
