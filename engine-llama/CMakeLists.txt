cmake_minimum_required(VERSION 3.22)
project(orbit_engine LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Identical output regardless of checkout path; ship only stripped CPU code.
add_compile_options("-ffile-prefix-map=${ANDROID_NDK}=ndk" "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=engine" "-ffile-prefix-map=${CMAKE_BINARY_DIR}=build" -g0)
foreach(opt BUILD_SHARED_LIBS GGML_NATIVE GGML_OPENMP GGML_LLAMAFILE GGML_CPU_ALL_VARIANTS GGML_BACKEND_DL GGML_VULKAN GGML_CUDA GGML_METAL GGML_OPENCL GGML_BLAS LLAMA_BUILD_COMMON LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TESTS LLAMA_BUILD_SERVER LLAMA_BUILD_APP LLAMA_OPENSSL GGML_BUILD_TESTS GGML_BUILD_EXAMPLES)
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()
# Keep the x86 emulator and generic ARM devices on baseline instructions.
if(ANDROID_ABI STREQUAL "x86_64")
    foreach(opt GGML_AVX GGML_AVX2 GGML_FMA GGML_F16C GGML_BMI2)
        set(${opt} OFF CACHE BOOL "" FORCE)
    endforeach()
endif()
# A plain Git checkout has an empty submodule folder. Materialize only the
# recorded gitlink from its named upstream; never select a moving branch.
if(NOT EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/vendor/llama.cpp/CMakeLists.txt")
    find_package(Git REQUIRED)
    execute_process(COMMAND "${GIT_EXECUTABLE}"
        -c submodule.llama-cpp.url=https://github.com/ggml-org/llama.cpp.git
        submodule update --init --depth 1 -- engine-llama/vendor/llama.cpp
        WORKING_DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}/.." RESULT_VARIABLE fetch_result)
    if(NOT fetch_result EQUAL 0)
        message(FATAL_ERROR "Initialize engine-llama/vendor/llama.cpp at the recorded revision before building.")
    endif()
endif()
add_subdirectory(vendor/llama.cpp)
add_library(orbit_engine SHARED src/main/cpp/engine.cpp)
target_link_libraries(orbit_engine PRIVATE llama android log)
target_link_options(orbit_engine PRIVATE "-Wl,--exclude-libs,ALL" "-Wl,-s")
