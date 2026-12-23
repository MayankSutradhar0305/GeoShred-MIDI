cmake_minimum_required(VERSION 3.22.1)
project(geoshred_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(geoshred_engine SHARED
    native_bridge.cpp
    engine/ScaleEngine.cpp
    engine/PitchRounding.cpp
    engine/MpeAllocator.cpp
    engine/InstrumentEngine.cpp
)

target_include_directories(geoshred_engine PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/engine
)

target_compile_options(geoshred_engine PRIVATE
    -O3
    -ffast-math
    -fomit-frame-pointer
    -fno-exceptions
    -fno-rtti
    -Wall
    -Wextra
    $<$<STREQUAL:${ANDROID_ABI},arm64-v8a>:-mtune=cortex-a73>
    $<$<CONFIG:RelWithDebInfo>:-flto=thin>
    $<$<CONFIG:Release>:-flto=thin>
)

target_link_options(geoshred_engine PRIVATE
    $<$<CONFIG:RelWithDebInfo>:-flto=thin>
    $<$<CONFIG:Release>:-flto=thin>
)

find_library(log-lib log)
find_library(dl-lib dl)

# Note: Do NOT link libamidi.so directly so minSdk 26-28 (Android 8.1/9) devices
# never fail dlopen at startup; libamidi.so is dynamically loaded on API 29+.
target_link_libraries(geoshred_engine
    ${log-lib}
    ${dl-lib}
)
