cmake_minimum_required(VERSION 3.22.1)
project(zerovm_native_core VERSION 0.1.0 LANGUAGES C CXX)

option(ZEROVM_BUILD_TESTS "Build native core tests" ON)

add_library(zerovm_core SHARED
    src/runtime.cpp
)
target_include_directories(zerovm_core
    PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include
    PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/src
)
target_compile_features(zerovm_core PUBLIC cxx_std_20)
target_compile_options(zerovm_core PRIVATE
    -Wall -Wextra -Wpedantic -Wconversion -Wsign-conversion
    -fvisibility=hidden
)
target_compile_definitions(zerovm_core PRIVATE ZEROVM_CORE_BUILD=1)

if(ANDROID)
    target_link_libraries(zerovm_core PRIVATE log)
endif()

if(ZEROVM_BUILD_TESTS AND NOT ANDROID)
    enable_testing()
    add_executable(zerovm_core_tests tests/runtime_test.cpp)
    target_link_libraries(zerovm_core_tests PRIVATE zerovm_core)
    target_compile_features(zerovm_core_tests PRIVATE cxx_std_20)
    add_test(NAME zerovm_core_tests COMMAND zerovm_core_tests)
endif()
