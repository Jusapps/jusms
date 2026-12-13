cmake_minimum_required(VERSION 3.22.1)
project(smsllm C CXX)

# Always optimised: see app/build.gradle.kts.
set(CMAKE_BUILD_TYPE Release)

set(LLAMA_DIR ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp)

# Only libllama and ggml, linked statically into one libsmsllm.so.
set(BUILD_SHARED_LIBS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON     OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER     OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP        OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP            OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS       OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES    OFF CACHE BOOL "" FORCE)
# ARMv8.2 with dot product and fp16: every arm64 phone from about 2019 on,
# budget ones included (Cortex-A55/A75 and later).
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

# Size: every function and datum in its own section, internal symbols
# hidden, so the linker can drop what the app never reaches (training,
# unused backends' glue, most of the public API). Speed is unchanged (-O3).
set(SIZE_FLAGS "-ffunction-sections -fdata-sections -fvisibility=hidden -flto=thin")
set(CMAKE_C_FLAGS   "${CMAKE_C_FLAGS} ${SIZE_FLAGS}")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${SIZE_FLAGS} -fvisibility-inlines-hidden")

add_subdirectory(${LLAMA_DIR} llama-build)

add_library(smsllm SHARED llm_jni.cpp)
target_compile_options(smsllm PRIVATE -Wno-deprecated-declarations)
target_link_libraries(smsllm PRIVATE llama android log)
# Exports only the JNI entry points; drops unreached code and folds
# identical functions.
target_link_options(smsllm PRIVATE
    "-Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/exports.map"
    -flto=thin -Wl,--gc-sections -Wl,--icf=all -Wl,--exclude-libs,ALL -Wl,-O2)
set_target_properties(smsllm PROPERTIES LINK_DEPENDS ${CMAKE_CURRENT_LIST_DIR}/exports.map)
