cmake_minimum_required(VERSION 3.22.1)
project(mt_onnx_jni LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

add_library(mt_onnx_jni SHARED
    mt_onnx_jni.cpp
)

target_include_directories(mt_onnx_jni PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
)

target_compile_options(mt_onnx_jni PRIVATE -O3 -Wall -Wextra -fvisibility=hidden)

# 16KB page size alignment for Android 15+ devices
target_link_options(mt_onnx_jni PRIVATE "-Wl,-z,max-page-size=16384")

find_library(log-lib log)

target_link_libraries(mt_onnx_jni
    ${log-lib}
    dl
    m
    c
)
