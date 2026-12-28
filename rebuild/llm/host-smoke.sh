#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
: "${GGUF:?Set GGUF to the absolute path of the HY-MT1.5-1.8B-Q4_K_M.gguf file}"
out=${HOST_BUILD_DIR:-"$PWD/../host"}
llama=${HOST_LLAMA:-/opt/homebrew/opt/llama.cpp}
ggml=${HOST_GGML:-/opt/homebrew/opt/ggml}
mkdir -p "$out"
clang++ -std=c++17 -O2 -dynamiclib -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/darwin" \
  -I"$llama/include" -I"$ggml/include" -L"$llama/lib" -L"$ggml/lib" \
  -lllama -lggml -o "$out/libnaiwallm.dylib" bridge.cpp
"$JAVA_HOME/bin/javac" -encoding UTF-8 -d "$out" NaiwaLLM.java
"$JAVA_HOME/bin/java" -cp "$out" -Djava.library.path="$out" cn.zimu.local.NaiwaLLM "$GGUF"
