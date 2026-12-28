#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK r27d}"
so=${1:-"$PWD/../arm64/libnaiwallm.so"}
bin=("$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
"${bin[0]}/llvm-readelf" -h -l -d "$so" > /dev/null
"${bin[0]}/llvm-readelf" -h -l -d "$so" | awk '
/Machine:/ {print; if ($2 != "AArch64") err=1; arch++}
$1=="LOAD" {print; if ($NF!="0x4000") err=1; loads++}
/\(NEEDED\)/ {print; if ($NF !~ /^\[lib(c|android|m|log|dl)\.so\]$/) err=1}
END {if (!loads || !arch || err) exit 1}'
test "$("${bin[0]}/llvm-nm" -D --defined-only "$so" | awk '{print $3}' | LC_ALL=C sort)" = "$(printf '%s\n' Java_cn_zimu_local_NaiwaLLM_{cancel,close,generate,open})"
shasum -a 256 "$so"
