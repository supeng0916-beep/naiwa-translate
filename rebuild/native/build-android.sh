#!/bin/bash
# Build using a local Android NDK r27d and the pinned sources alongside this script.
set -euo pipefail
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to an Android NDK root}"
cd "$(dirname "$0")"
DEPS=${THIRD_PARTY_ROOT:-"$PWD/deps"}
if [ ! -e "$DEPS/CTranslate2/CMakeLists.txt" ]; then
  mkdir -p "$DEPS"
  git clone --depth 1 --branch v4.6.3 https://github.com/OpenNMT/CTranslate2.git "$DEPS/CTranslate2"
  git -C "$DEPS/CTranslate2" submodule update --init --depth 1 third_party/spdlog third_party/ruy
  git -C "$DEPS/CTranslate2/third_party/ruy" submodule update --init --depth 1 third_party/cpuinfo
fi
if [ ! -e "$DEPS/sentencepiece/CMakeLists.txt" ]; then
  git clone --depth 1 --branch v0.2.1 https://github.com/google/sentencepiece.git "$DEPS/sentencepiece"
fi
# Android bionic does not expose pthread_setaffinity_np. Leave CPU core scheduling to Android.
if ! grep -Fq '!defined(__linux__) || defined(__ANDROID__) || defined(_OPENMP)' "$DEPS/CTranslate2/src/thread_pool.cc"; then
  git -C "$DEPS/CTranslate2" apply "$PWD/android-pthread.patch"
fi
OUT="${BUILD_DIR:-$PWD/build-arm64}"
cmake -S . -B "$OUT" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DTHIRD_PARTY_ROOT="$DEPS" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_PLATFORM=android-29 -DANDROID_ABI=arm64-v8a \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DANDROID_STL=c++_static
cmake --build "$OUT" --target zimumt -j "${JOBS:-6}"
echo "Compiled $OUT/libzimumt.so"
