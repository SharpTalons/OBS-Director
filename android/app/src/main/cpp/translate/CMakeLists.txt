# Second captions: Mozilla's translator (MPL-2.0: bergamot inference and its fork of marian) with our JNI part, built
# into one library, libtranslate.so. A project of its own, apart from captions. README.md has the parts and licences.
#
# The sources are fetched at pinned commits with checksums, never copied into the repo, and patched with patches/.
# Without a network: the OBSD_TRANSLATE_SOURCE (a mozilla/translations checkout with its submodules) and
# OBSD_PCRE2_SOURCE (unpacked PCRE2) environment variables, see app/build.gradle.kts.
#
# It also builds by itself on a computer, for the tests that run the real code:
#   cmake -S app/src/main/cpp/translate -B <folder> -DCMAKE_BUILD_TYPE=Release && cmake --build <folder>
#   OBSD_TRANSLATE_HOST_LIB=<folder>/libtranslate.so OBSD_TRANSLATE_MODELS=<folder of en-fr, en-ar, ...> ./gradlew testDebugUnitTest
cmake_minimum_required(VERSION 3.22)
project(translate C CXX)

set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
set(CMAKE_POLICY_DEFAULT_CMP0069 NEW)
# (some of the fetched projects ask for a CMake older than this one supports)
set(CMAKE_POLICY_VERSION_MINIMUM 3.5)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)

# fetch(name sha256 url [SOURCE_DIR folder]): only the download, no build files of its own are run
function(fetch name sha256 url)
  FetchContent_Declare(
    ${name}
    URL ${url}
    URL_HASH SHA256=${sha256}
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
    SOURCE_SUBDIR
    none
    ${ARGN}
  )
  FetchContent_MakeAvailable(${name})
  set(${name}_SOURCE_DIR ${${name}_SOURCE_DIR} PARENT_SCOPE)
endfunction()

set(GH https://github.com)
fetch(mozt 240e58bba59afc4bd058c644661482b2737b0673d6f236f4ef1b7dafa37b4820
    ${GH}/mozilla/translations/archive/69c16b73f5e907466799d79e14b8df2241479c41.tar.gz
)
fetch(pcre2 86b9cb0aa3bcb7994faa88018292bc704cdbb708e785f7c74352ff6ea7d3175b
    ${GH}/PCRE2Project/pcre2/releases/download/pcre2-10.44/pcre2-10.44.tar.gz
)

set(MT ${mozt_SOURCE_DIR}/inference)
set(T ${MT}/marian-fork/src/3rd_party)

# The submodules, where the archive has empty folders. A checkout given by hand already has them.
function(part folder sha256 repo commit)
  file(GLOB there ${folder}/*)
  if(NOT there)
    string(MAKE_C_IDENTIFIER ${repo} name)
    fetch(${name} ${sha256} ${GH}/${repo}/archive/${commit}.tar.gz SOURCE_DIR ${folder})
  endif()
endfunction()
part(${MT}/3rd_party/ssplit-cpp 937ded1229ee69f340772056a4ff6daaede5b899f12c4c7b091c40f430c56fd8
    browsermt/ssplit-cpp a311f9865ade34db1e8e080e6cc146f55dafb067
)
part(${T}/sentencepiece 4d2148ae7e240cd113586004d2cf0102f7ab1bae363b91b2934ee83c5ae3dbbe
    browsermt/sentencepiece ae41b7740d7006596bb9257e83340b2620db9d00
)
part(${T}/ruy 6593ec4323ae69e542bde97711d5680069cb802301512063289b1103c5374244
    google/ruy 2d950b3bfa7ebfbe7a97ecb44b1cc4da5ac1d6f0
)
part(${T}/ruy/third_party/cpuinfo f3c16d5d393d6d1fa6b6ed8621dd0a535552df9bc88cbba739375dde38a93142
    pytorch/cpuinfo 5916273f79a21551890fd3d56fc5375a78d1598d
)
part(${T}/simd_utils 829325e164ee2be5dffed51ccf8cc4b776edbb4269d174e79f6708fd89fca59f
    browsermt/simd_utils d0793d86aea9036a5bc77b9ca7791dff024168ca
)
part(${T}/intgemm 8e827c445dbb1b117a9667616bac23b3c945e626da0a3466786cfd058ed2f41d
    kpu/intgemm f7401513da71758dacce52fed1c7855549abee59
)

# Our changes, once. (git is told not to look for a repository above the sources: inside one it would skip the files.)
find_package(Git REQUIRED)
get_filename_component(above ${mozt_SOURCE_DIR} DIRECTORY)
set(PATCH ${CMAKE_CURRENT_LIST_DIR}/patches/marian-for-android.patch)
unset(ENV{GIT_DIR})
set(ENV{GIT_CEILING_DIRECTORIES} ${above})
execute_process(
  COMMAND ${GIT_EXECUTABLE} apply --reverse --check ${PATCH}
  WORKING_DIRECTORY ${mozt_SOURCE_DIR}
  RESULT_VARIABLE applied
  OUTPUT_QUIET
  ERROR_QUIET
)
if(NOT applied EQUAL 0)
  execute_process(COMMAND ${GIT_EXECUTABLE} apply ${PATCH} WORKING_DIRECTORY ${mozt_SOURCE_DIR} RESULT_VARIABLE failed)
  if(failed)
    message(FATAL_ERROR "patches/marian-for-android.patch doesn't apply to ${mozt_SOURCE_DIR}")
  endif()
endif()

# optimised in debug builds too (unoptimised it would be many times slower); these come after the flags of the build type
add_compile_options(-O3 -ffunction-sections -fdata-sections)

# PCRE2 (BSD), built here: Android has none. ssplit's FindPCRE2 takes these cache values as found.
set(PCRE2_BUILD_PCRE2GREP OFF CACHE BOOL "")
set(PCRE2_BUILD_TESTS OFF CACHE BOOL "")
set(PCRE2_SUPPORT_JIT OFF CACHE BOOL "")
set(BUILD_SHARED_LIBS OFF CACHE BOOL "")
add_subdirectory(${pcre2_SOURCE_DIR} pcre2 EXCLUDE_FROM_ALL)
set(PCRE2_LIBRARIES pcre2-8-static CACHE STRING "" FORCE)
# only pcre2.h goes on the include path: PCRE2's build folder also has a config.h that sentencepiece would pick up
configure_file(${pcre2_SOURCE_DIR}/src/pcre2.h.generic ${CMAKE_CURRENT_BINARY_DIR}/pcre2-include/pcre2.h COPYONLY)
set(PCRE2_INCLUDE_DIRS ${CMAKE_CURRENT_BINARY_DIR}/pcre2-include CACHE PATH "" FORCE)

# BUILD_ARCH: marian's default, "native", would put the building computer's flags into the phone's build
if(ANDROID)
  set(BUILD_ARCH armv8-a CACHE STRING "")
else()
  set(BUILD_ARCH x86-64-v3 CACHE STRING "")
endif()
set(COMPILE_CUDA OFF CACHE BOOL "")
set(COMPILE_LIBRARY_ONLY ON CACHE BOOL "")
set(USE_SENTENCEPIECE ON CACHE BOOL "")
set(USE_STATIC_LIBS ON CACHE BOOL "")
set(USE_MKL OFF CACHE BOOL "")
set(USE_RUY ON CACHE BOOL "")
# no OpenBLAS: ruy does the float products, on a computer too
set(USE_RUY_SGEMM ON CACHE BOOL "")
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "")
set(SSPLIT_COMPILE_LIBRARY_ONLY ON CACHE BOOL "")
set(USE_DOXYGEN OFF CACHE BOOL "")
set(CMAKE_DISABLE_FIND_PACKAGE_Tcmalloc ON)
# no OpenMP
set(CMAKE_DISABLE_FIND_PACKAGE_OpenMP ON)

include_directories(${PCRE2_INCLUDE_DIRS})

# the same order as inference/CMakeLists.txt, without its command line programs and its git submodule step
add_subdirectory(${MT}/3rd_party 3rd_party EXCLUDE_FROM_ALL)
add_subdirectory(${MT}/src/translator translator EXCLUDE_FROM_ALL)
add_subdirectory(${MT}/marian-fork marian-fork EXCLUDE_FROM_ALL)
get_property(INCDIRS DIRECTORY ${MT}/marian-fork/src PROPERTY INCLUDE_DIRECTORIES)
target_include_directories(marian PUBLIC ${INCDIRS})
target_include_directories(bergamot-translator-source PUBLIC ${MT} ${MT}/src)
# the translator folder includes marian's headers but is added before marian-fork sets its definitions (ARM, ...):
# give it, and our files, the same ones, so all see one layout
get_property(MARIAN_DEFS DIRECTORY ${MT}/marian-fork/src PROPERTY COMPILE_DEFINITIONS)
target_compile_definitions(bergamot-translator-source PRIVATE ${MARIAN_DEFS})

add_library(translate SHARED translate_engine.cpp translate_jni.cpp)
target_include_directories(
  translate
  PRIVATE
    ${CMAKE_CURRENT_LIST_DIR}
    ${MT}
    ${MT}/src
    ${MT}/marian-fork/src
    ${MT}/marian-fork/src/3rd_party
    ${CMAKE_CURRENT_BINARY_DIR}/translator
    ${CMAKE_CURRENT_BINARY_DIR}/marian-fork/src
)
target_link_libraries(translate PRIVATE bergamot-translator-source)
set_target_properties(translate PROPERTIES CXX_STANDARD 17)
target_compile_definitions(translate PRIVATE ${MARIAN_DEFS})
target_compile_options(translate PRIVATE -fvisibility=hidden)
target_link_options(
  translate
  PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/exports.map
)
if(ANDROID)
  target_link_options(translate PRIVATE -Wl,-z,max-page-size=16384 -Wl,--no-undefined)
  target_link_libraries(translate PRIVATE log)
else()
  find_package(JNI REQUIRED)
  target_include_directories(translate PRIVATE ${JNI_INCLUDE_DIRS})
endif()
