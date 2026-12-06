cmake_minimum_required(VERSION 3.22.1)
project(slimecore C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)

set(CUBIOMES_DIR ${CMAKE_CURRENT_SOURCE_DIR}/cubiomes-bedrock)

add_library(slimecore SHARED
    jni_bridge.cpp
    ${CUBIOMES_DIR}/generator.c
    ${CUBIOMES_DIR}/layers.c
    ${CUBIOMES_DIR}/biomenoise.c
    ${CUBIOMES_DIR}/noise.c
    ${CUBIOMES_DIR}/biomes.c
    ${CUBIOMES_DIR}/mt.c
)

target_include_directories(slimecore PRIVATE ${CUBIOMES_DIR})

# 32 位整数回绕语义必须显式固定（史莱姆判定依赖）
target_compile_options(slimecore PRIVATE -fwrapv -fvisibility=hidden -Wall)

target_link_libraries(slimecore
    android
    log
    m
)
