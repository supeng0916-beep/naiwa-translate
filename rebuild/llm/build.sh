#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Please set ANDROID_NDK_HOME to NDK r27d}"
llama_source=${LLAMA_SOURCE:-"$PWD/../llama.cpp"}
output=${BUILD_DIR:-"$PWD/../arm64"}
cmake -G Ninja -B "$output" -S . -DCMAKE_BUILD_TYPE=Release \
  -DLLAMA_SOURCE="$llama_source" -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_PLATFORM=android-29 -DANDROID_ABI=arm64-v8a -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8-a \
  -DGGML_OPENMP=OFF -DBUILD_SHARED_LIBS=OFF -DGGML_LLAMAFILE=OFF
cmake --build "$output" --target "${TARGET:-naiwallm}" -j "${JOBS:-6}"
