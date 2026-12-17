#!/usr/bin/env bash
# Builds Stockfish from this repository for Android arm64 and installs it as libstockfish.so.
# Usage: ANDROID_NDK=/path/to/ndk-r27c android/scripts/build-stockfish-android.sh [ARCH]
# ARCH defaults to armv8-dotprod (phones since ~2018); use armv8 for older CPUs.
set -euo pipefail
ARCH="${1:-armv8-dotprod}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK:?set ANDROID_NDK to the NDK directory}"
export PATH="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
cd "$ROOT/src"
make net
make -j"$(nproc)" ARCH="$ARCH" COMP=ndk build
OUT="$ROOT/android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT"
cp stockfish "$OUT/libstockfish.so"
llvm-strip "$OUT/libstockfish.so"
echo "Installed $OUT/libstockfish.so"
