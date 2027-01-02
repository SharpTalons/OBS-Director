# Automatic captions: our JNI part and whisper.cpp (MIT), built into one stripped library, twice on the phone:
# for any arm64 and for those with dotprod and fp16. CaptionNative.kt picks one.
#
# whisper.cpp is fetched, not copied into the repo. Without a network: gradle -PwhisperSource=<unpacked source folder>
# or the OBSD_WHISPER_SOURCE environment variable (see build.gradle.kts).
cmake_minimum_required(VERSION 3.22)
project(captions C CXX)

# (kept: inside a function "the current folder" is the caller's)
set(CAPTIONS_CPP ${CMAKE_CURRENT_LIST_DIR})

include(FetchContent)
# SOURCE_SUBDIR names no folder on purpose: only the download is wanted, its own build files aren't used
FetchContent_Declare(
  whisper
  URL https://github.com/ggml-org/whisper.cpp/archive/refs/tags/v1.9.6.tar.gz
  URL_HASH SHA256=7ab15dc88022d2425ad94dcffd8abbf1b6d7018089b4e48d6b40780738e0b445
  DOWNLOAD_EXTRACT_TIMESTAMP TRUE
  SOURCE_SUBDIR
  none
)
FetchContent_MakeAvailable(whisper)

set(W ${whisper_SOURCE_DIR})
set(G ${W}/ggml/src)
if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
  set(ARCH arm)
  set(ARCH_SOURCES ${G}/ggml-cpu/arch/arm/quants.c ${G}/ggml-cpu/arch/arm/repack.cpp)
else()
  # the host build for the tests (src/test/cpp)
  set(ARCH x86)
  set(ARCH_SOURCES ${G}/ggml-cpu/arch/x86/quants.c ${G}/ggml-cpu/arch/x86/repack.cpp)
endif()

set(GGML_VERSION "1.9.6")
set(GGML_BUILD_COMMIT "v1.9.6")
configure_file(${G}/ggml-version.h.in ${CMAKE_CURRENT_BINARY_DIR}/ggml-version.h @ONLY)

set(
  SOURCES
  ${W}/src/whisper.cpp
  ${W}/src/aneforge/whisper-aneforge.cpp
  ${G}/ggml.c
  ${G}/ggml.cpp
  ${G}/ggml-alloc.c
  ${G}/ggml-backend.cpp
  ${G}/ggml-backend-meta.cpp
  ${G}/ggml-opt.cpp
  ${G}/ggml-threading.cpp
  ${G}/ggml-quants.c
  ${G}/gguf.cpp
  ${G}/ggml-backend-dl.cpp
  ${G}/ggml-backend-reg.cpp
  ${G}/ggml-cpu/ggml-cpu.c
  ${G}/ggml-cpu/ggml-cpu.cpp
  ${G}/ggml-cpu/repack.cpp
  ${G}/ggml-cpu/hbm.cpp
  ${G}/ggml-cpu/quants.c
  ${G}/ggml-cpu/traits.cpp
  ${G}/ggml-cpu/binary-ops.cpp
  ${G}/ggml-cpu/unary-ops.cpp
  ${G}/ggml-cpu/vec.cpp
  ${G}/ggml-cpu/ops.cpp
  ${G}/ggml-cpu/amx/amx.cpp
  ${G}/ggml-cpu/amx/mmq.cpp
  ${G}/ggml-cpu/tiled/tiled.cpp
  ${G}/ggml-cpu/tiled/tiled-kernel.cpp
  ${ARCH_SOURCES}
  ${CMAKE_CURRENT_LIST_DIR}/caption_engine.cpp
)

# what a library or the test program is built with. No OpenMP: ggml's own threads.
function(captions_setup name)
  target_include_directories(
    ${name}
    PRIVATE ${CAPTIONS_CPP} ${W}/include ${W}/src ${W}/ggml/include ${G} ${G}/ggml-cpu ${CMAKE_CURRENT_BINARY_DIR}
  )
  target_compile_definitions(
    ${name}
    PRIVATE
      GGML_USE_CPU
      GGML_USE_CPU_REPACK
      GGML_SCHED_MAX_COPIES=4
      _GNU_SOURCE
      _XOPEN_SOURCE=600
      NDEBUG
      WHISPER_VERSION="1.9.6"
  )
  set_target_properties(${name} PROPERTIES C_STANDARD 11 CXX_STANDARD 17)
  # optimised in debug builds too: unoptimised it would be many times slower
  target_compile_options(
    ${name}
    PRIVATE -O3 -ffunction-sections -fdata-sections -fvisibility=hidden ${ARGN}
  )
endfunction()

if(ANDROID)
  function(captions_library name march)
    add_library(${name} SHARED ${SOURCES} caption_jni.cpp)
    captions_setup(${name} -march=${march})
    target_link_options(
      ${name}
      PRIVATE
        -Wl,--gc-sections
        -Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/exports.map
        -Wl,-z,max-page-size=16384
        -Wl,--wrap=ggml_backend_sched_graph_compute
    )
    target_link_libraries(${name} PRIVATE log)
  endfunction()
  captions_library(captions_v8 armv8-a)
  captions_library(captions_dot armv8.2-a+dotprod+fp16)
endif()

# Second captions' translator: a project of its own, kept apart (the captions tests on a computer don't build it)
if(ANDROID)
  add_subdirectory(translate)
endif()
