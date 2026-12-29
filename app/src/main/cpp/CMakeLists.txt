cmake_minimum_required(VERSION 3.22.1)
project(tinyasr_jni LANGUAGES C CXX)

set(TINYASR_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/tinyasr")
set(TINYASR_INCLUDE_DIR "${TINYASR_ROOT}/include")
set(TINYASR_LIB "${TINYASR_ROOT}/target/aarch64-linux-android/release/libtinyasr.a")

if(NOT EXISTS "${TINYASR_LIB}")
    message(FATAL_ERROR "libtinyasr.a not found at ${TINYASR_LIB}. Run scripts/build_tinyasr_android.sh first.")
endif()

add_library(tinyasr_static STATIC IMPORTED)
set_target_properties(tinyasr_static PROPERTIES
    IMPORTED_LOCATION "${TINYASR_LIB}"
    INTERFACE_INCLUDE_DIRECTORIES "${TINYASR_INCLUDE_DIR}"
)

add_library(tinyasr_jni SHARED
    tinyasr_jni.cpp
)

target_include_directories(tinyasr_jni PRIVATE "${TINYASR_INCLUDE_DIR}")

target_compile_options(tinyasr_jni PRIVATE -O2 -Wall -Wextra)

# 16KB page size alignment for Android 15+ devices
target_link_options(tinyasr_jni PRIVATE "-Wl,-z,max-page-size=16384")

find_library(log-lib log)

target_link_libraries(tinyasr_jni
    tinyasr_static
    ${log-lib}
    m
    dl
    c
)
