cmake_minimum_required(VERSION 3.28...3.30)

include("${CMAKE_CURRENT_SOURCE_DIR}/cmake/common/bootstrap.cmake" NO_POLICY_SCOPE)

project(${_name} VERSION ${_version})

# OBS Director needs the frontend API (record control, docks, chapters) and Qt (dock, network).
option(ENABLE_FRONTEND_API "Use obs-frontend-api for UI functionality" ON)
option(ENABLE_QT "Use Qt functionality" ON)

include(compilerconfig)
include(defaults)
include(helpers)

add_library(${CMAKE_PROJECT_NAME} MODULE)

find_package(libobs REQUIRED)
target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE OBS::libobs)

find_package(obs-frontend-api REQUIRED)
target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE OBS::obs-frontend-api)

find_package(Qt6 REQUIRED COMPONENTS Core Widgets Network)
target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE Qt6::Core Qt6::Widgets Qt6::Network)
set_target_properties(
  ${CMAKE_PROJECT_NAME}
  PROPERTIES AUTOMOC ON AUTOUIC ON AUTORCC ON
)

target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE ws2_32 winhttp dwmapi)

# Save as AAC uses FFmpeg from obs-deps, delay-loaded on first use. OBS ships its own FFmpeg, but
# its version changes with OBS, so the plugin brings the copy it was built with, in
# obs-director/ffmpeg (src/aac-export.cpp loads it from there).
find_path(FFMPEG_INCLUDE_DIR NAMES libavcodec/avcodec.h REQUIRED)
set(_ffmpeg_dlls)
foreach(_lib IN ITEMS avutil avcodec avformat swresample)
  find_library(FFMPEG_${_lib}_LIBRARY NAMES ${_lib} REQUIRED)
  target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE "${FFMPEG_${_lib}_LIBRARY}")
  string(TOUPPER "${_lib}" _upper)
  set(_header "${FFMPEG_INCLUDE_DIR}/lib${_lib}/version_major.h")
  if(NOT EXISTS "${_header}")
    set(_header "${FFMPEG_INCLUDE_DIR}/lib${_lib}/version.h")
  endif()
  file(STRINGS "${_header}" _major REGEX "#define LIB${_upper}_VERSION_MAJOR[ \t]+[0-9]+")
  string(REGEX REPLACE ".*VERSION_MAJOR[ \t]+([0-9]+).*" "\\1" _major "${_major}")
  message(STATUS "OBS Director: FFmpeg ${_lib}-${_major}")
  list(APPEND _ffmpeg_dlls "${_lib}-${_major}.dll")
  target_link_options(${CMAKE_PROJECT_NAME} PRIVATE "/DELAYLOAD:${_lib}-${_major}.dll")
endforeach()
target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE "${FFMPEG_INCLUDE_DIR}")
target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE delayimp)
# the DLLs sit in obs-deps' bin, next to its lib; with what they need themselves
get_filename_component(_ffmpeg_bin "${FFMPEG_avcodec_LIBRARY}" DIRECTORY)
get_filename_component(_ffmpeg_bin "${_ffmpeg_bin}/../bin" ABSOLUTE)
file(GLOB _ffmpeg_extra "${_ffmpeg_bin}/libx264-*.dll")
foreach(_dll IN LISTS _ffmpeg_dlls ITEMS zlib.dll librist.dll srt.dll)
  if(NOT EXISTS "${_ffmpeg_bin}/${_dll}")
    message(FATAL_ERROR "OBS Director: ${_dll} not found in ${_ffmpeg_bin}")
  endif()
  list(APPEND _ffmpeg_extra "${_ffmpeg_bin}/${_dll}")
endforeach()
install(FILES ${_ffmpeg_extra} DESTINATION "${CMAKE_PROJECT_NAME}/ffmpeg")

target_sources(
  ${CMAKE_PROJECT_NAME}
  PRIVATE
    src/plugin-main.cpp
    src/director-server.cpp
    src/director-server.hpp
    src/udp-audio.cpp
    src/udp-audio.hpp
    src/video-preview.cpp
    src/video-preview.hpp
    src/desk-dock.cpp
    src/desk-dock.hpp
    src/web-server.cpp
    src/update-check.cpp
    src/update-check.hpp
    src/aac-export.cpp
    src/aac-export.hpp
    src/recording-catalog.cpp
    src/recording-catalog.hpp
    src/booth-lists.cpp
    src/booth-lists.hpp
    src/qr-image.cpp
    src/qr-image.hpp
    src/third-party/qrcodegen/qrcodegen.cpp
    src/third-party/qrcodegen/qrcodegen.hpp
    clip-cutter/ui-kit.cpp
    clip-cutter/ui-kit.hpp
    src/web/web.qrc
)

# the plugin's own windows share the PC app's look
target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE clip-cutter)

set_target_properties_plugin(${CMAKE_PROJECT_NAME} PROPERTIES OUTPUT_NAME ${_name})

# OBS Director's PC app (it was called Clip Cutter; the file is still clip-cutter.exe): a separate
# program that makes the booth's clip videos from OBS's recordings and lets the booth manage who
# may connect (clip-cutter/main.cpp). It sits in obs-director/clip-cutter with its own Qt, ffmpeg.exe and
# ffprobe.exe, so it runs while OBS is closed and a slow cut never slows OBS.
add_executable(clip-cutter WIN32)
target_sources(
  clip-cutter
  PRIVATE
    clip-cutter/main.cpp
    clip-cutter/main-window.cpp
    clip-cutter/main-window.hpp
    clip-cutter/cutter-engine.cpp
    clip-cutter/cutter-engine.hpp
    clip-cutter/clip-model.cpp
    clip-cutter/clip-model.hpp
    clip-cutter/editor.cpp
    clip-cutter/editor.hpp
    clip-cutter/notify.cpp
    clip-cutter/notify.hpp
    clip-cutter/peaks.cpp
    clip-cutter/peaks.hpp
    clip-cutter/sys-stats.cpp
    clip-cutter/sys-stats.hpp
    clip-cutter/users-page.cpp
    clip-cutter/users-page.hpp
    clip-cutter/page-parts.cpp
    clip-cutter/page-parts.hpp
    clip-cutter/services-page.cpp
    clip-cutter/services-page.hpp
    clip-cutter/waiting-page.cpp
    clip-cutter/waiting-page.hpp
    clip-cutter/made-page.cpp
    clip-cutter/made-page.hpp
    clip-cutter/settings-page.cpp
    clip-cutter/settings-page.hpp
    clip-cutter/pc-tools.cpp
    clip-cutter/pc-tools.hpp
    clip-cutter/booth-link.cpp
    clip-cutter/booth-link.hpp
    clip-cutter/booth-web.cpp
    clip-cutter/booth-backup.cpp
    clip-cutter/booth-backup.hpp
    clip-cutter/ui-kit.cpp
    clip-cutter/ui-kit.hpp
    clip-cutter/pc.qrc
    src/web/web.qrc
    src/booth-lists.cpp
    src/booth-lists.hpp
    src/qr-image.cpp
    src/qr-image.hpp
    src/third-party/qrcodegen/qrcodegen.cpp
    src/third-party/qrcodegen/qrcodegen.hpp
)
target_include_directories(clip-cutter PRIVATE src clip-cutter)
target_link_libraries(clip-cutter PRIVATE Qt6::Core Qt6::Gui Qt6::Widgets Qt6::Network)
# the version the Settings page shows and the plugin updates from
target_compile_definitions(clip-cutter PRIVATE OBSD_VERSION="${PLUGIN_VERSION}")
if(WIN32)
  # the editor plays the clip's sound through Windows' wave player; the status strip reads the
  # processes and the graphics card's counters
  target_link_libraries(
    clip-cutter
    PRIVATE winmm pdh psapi dwmapi winhttp shell32
  )
  # the .exe's icon (Start menu, taskbar)
  target_sources(clip-cutter PRIVATE clip-cutter/obs-director.rc)
endif()
set_target_properties(clip-cutter PROPERTIES AUTOMOC ON AUTORCC ON)
install(TARGETS clip-cutter RUNTIME DESTINATION "${CMAKE_PROJECT_NAME}/clip-cutter")
set(_qt_root "${QT6_INSTALL_PREFIX}")
if(NOT _qt_root)
  get_filename_component(_qt_root "${Qt6_DIR}/../../.." ABSOLUTE)
endif()
set(_cutter_qt)
foreach(_qt IN ITEMS Core Gui Widgets Network)
  if(NOT EXISTS "${_qt_root}/bin/Qt6${_qt}.dll")
    message(FATAL_ERROR "OBS Director: Qt6${_qt}.dll not found in ${_qt_root}/bin")
  endif()
  list(APPEND _cutter_qt "${_qt_root}/bin/Qt6${_qt}.dll")
endforeach()
install(FILES ${_cutter_qt} DESTINATION "${CMAKE_PROJECT_NAME}/clip-cutter")
install(FILES "${_qt_root}/plugins/platforms/qwindows.dll" DESTINATION "${CMAKE_PROJECT_NAME}/clip-cutter/platforms")
file(GLOB _qt_styles "${_qt_root}/plugins/styles/q*windowsstyle.dll")
if(_qt_styles)
  install(FILES ${_qt_styles} DESTINATION "${CMAKE_PROJECT_NAME}/clip-cutter/styles")
endif()
# ffmpeg.exe and ffprobe.exe from obs-deps, with every DLL they load
foreach(_exe IN ITEMS ffmpeg.exe ffprobe.exe)
  if(NOT EXISTS "${_ffmpeg_bin}/${_exe}")
    message(FATAL_ERROR "OBS Director: ${_exe} not found in ${_ffmpeg_bin}")
  endif()
endforeach()
file(GLOB _cutter_ffmpeg "${_ffmpeg_bin}/av*.dll" "${_ffmpeg_bin}/sw*.dll" "${_ffmpeg_bin}/postproc*.dll")
list(APPEND _cutter_ffmpeg ${_ffmpeg_extra})
list(REMOVE_DUPLICATES _cutter_ffmpeg)
install(
  FILES "${_ffmpeg_bin}/ffmpeg.exe" "${_ffmpeg_bin}/ffprobe.exe" ${_cutter_ffmpeg}
  DESTINATION "${CMAKE_PROJECT_NAME}/clip-cutter"
)
