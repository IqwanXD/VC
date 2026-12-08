cmake_minimum_required(VERSION 3.22)
project(voicedsp CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(voicedsp SHARED
        dsp.cpp
        engine.cpp
        jni_bridge.cpp)

target_compile_options(voicedsp PRIVATE -O2)
target_link_libraries(voicedsp PRIVATE oboe::oboe log)
