# libopus is built from source (git submodule at ./opus, pinned to a release tag): F-Droid
# requires native code to be built from source, and there is no prebuilt binary to trust.
cmake_minimum_required(VERSION 3.22)
project(melobox_transcode C)

set(OPUS_BUILD_SHARED_LIBRARY OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
set(OPUS_INSTALL_PKG_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
set(OPUS_INSTALL_CMAKE_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
# Deep-learning extensions need downloaded model weights: not used for music encoding.
set(OPUS_DRED OFF CACHE BOOL "" FORCE)
set(OPUS_OSCE OFF CACHE BOOL "" FORCE)
add_subdirectory(opus EXCLUDE_FROM_ALL)

add_library(melobox_opus SHARED opus_jni.c)
target_link_libraries(melobox_opus PRIVATE opus)
# 16 KB page alignment (required for Play on Android 15+ devices).
target_link_options(melobox_opus PRIVATE "-Wl,-z,max-page-size=16384")
