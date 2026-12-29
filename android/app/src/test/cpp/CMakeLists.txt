# For a computer only, never part of the app: the same native code as the phone's, as
#  - caption_harness, which tries the engine on a sound file, and
#  - libcaptions_host, the JNI library the unit tests load through CaptionNative.
#   cmake -S app/src/test/cpp -B <folder> [-DFETCHCONTENT_SOURCE_DIR_WHISPER=<source>] && cmake --build <folder>
#   OBSD_CAPTIONS_HOST_LIB=<folder>/libcaptions_host.so OBSD_CAPTIONS_MODELS=<folder with the models and gb.wav> ./gradlew testDebugUnitTest
cmake_minimum_required(VERSION 3.22)
project(captions_host C CXX)

include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/CMakeLists.txt)

find_package(JNI REQUIRED)
find_package(Threads REQUIRED)

add_executable(caption_harness ${SOURCES} ${CMAKE_CURRENT_LIST_DIR}/caption_harness.cpp)
add_library(captions_host SHARED ${SOURCES} ${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/caption_jni.cpp)
captions_setup(caption_harness -march=native)
captions_setup(captions_host -march=native)
target_include_directories(captions_host PRIVATE ${JNI_INCLUDE_DIRS})
target_link_options(caption_harness PRIVATE -Wl,--wrap=ggml_backend_sched_graph_compute)
target_link_options(
  captions_host
  PRIVATE
    -Wl,--wrap=ggml_backend_sched_graph_compute
    -Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/exports.map
)
target_link_libraries(caption_harness PRIVATE Threads::Threads ${CMAKE_DL_LIBS} m)
target_link_libraries(captions_host PRIVATE Threads::Threads ${CMAKE_DL_LIBS} m)
