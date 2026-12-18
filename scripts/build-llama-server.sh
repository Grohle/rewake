#!/usr/bin/env bash
# Cross-compiles llama.cpp's llama-server for arm64 Android and drops it into the app as
# android/app/src/main/jniLibs/arm64-v8a/libllama_server.so (the app runs it as a separate process).
#
# Needs: the Android NDK (r27+; tested with 29.0.14206865), CMake 3.22+ and Ninja.
#   ANDROID_NDK=/path/to/ndk ./scripts/build-llama-server.sh
#
# Pinned to the tag the app was tested with. CPU only, static, generic armv8-a (works on Cortex-A53).
set -euo pipefail

TAG="${LLAMA_TAG:-v1.2.0}"
NDK="${ANDROID_NDK:-${ANDROID_NDK_HOME:-}}"
[ -n "$NDK" ] || { echo "Set ANDROID_NDK to your NDK folder"; exit 1; }

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORK:-$ROOT/out/llama}"
OUT="$ROOT/android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$WORK" "$OUT"

if [ ! -d "$WORK/src" ]; then
  curl -fL "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$TAG.tar.gz" -o "$WORK/llama.tgz"
  mkdir -p "$WORK/src" && tar xzf "$WORK/llama.tgz" -C "$WORK/src" --strip-components=1
fi

cmake -S "$WORK/src" -B "$WORK/build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF \
  -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8-a -DGGML_OPENMP=OFF \
  -DLLAMA_BUILD_SERVER=ON -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
  -DLLAMA_OPENSSL=OFF -DLLAMA_CURL=OFF

cmake --build "$WORK/build" --target llama-server -j "$(nproc 2>/dev/null || echo 4)"

STRIP="$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-strip* | head -1)"
cp "$WORK/build/bin/llama-server" "$OUT/libllama_server.so"
"$STRIP" "$OUT/libllama_server.so"
ls -l "$OUT/libllama_server.so"
echo "Done. Rebuild the app: cd android && ./gradlew :app:assembleRelease"
