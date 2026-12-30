#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
NDK_DIR="${ANDROID_NDK_HOME:-$SDK_DIR/ndk/28.2.13676358}"
CMAKE_BIN="$SDK_DIR/cmake/3.22.1/bin/cmake"
if [ ! -x "$CMAKE_BIN" ]; then
  CMAKE_BIN="$(command -v cmake)"
fi
OUT_DIR="$ROOT_DIR/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT_DIR" "$ROOT_DIR/third_party"

WHISPER_TAG="v1.9.6"
WHISPER_COMMIT="96ec4d9823e9d0211944172da35f9f29134af990"
WHISPER_DIR="$ROOT_DIR/third_party/whisper.cpp"

LLAMA_TAG="v1.2.0"
LLAMA_COMMIT="7b923e60af99239b876f33c192b736623ab573cf"
LLAMA_DIR="$ROOT_DIR/third_party/llama.cpp"

if [ ! -d "$WHISPER_DIR/.git" ]; then
  echo "Cloning ggml-org/whisper.cpp ($WHISPER_TAG @ $WHISPER_COMMIT)..."
  git clone --depth 1 --branch "$WHISPER_TAG" https://github.com/ggml-org/whisper.cpp.git "$WHISPER_DIR"
fi

if [ ! -d "$LLAMA_DIR/.git" ]; then
  echo "Cloning ggml-org/llama.cpp ($LLAMA_TAG @ $LLAMA_COMMIT)..."
  git clone --depth 1 --branch "$LLAMA_TAG" https://github.com/ggml-org/llama.cpp.git "$LLAMA_DIR"
fi

NPROC="$(nproc 2>/dev/null || echo 4)"

echo "=== Building libwhisper_jni.so (arm64-v8a, android-26) ==="
WHISPER_BUILD="$ROOT_DIR/third_party/.build_whisper_arm64"
"$CMAKE_BIN" -S "$ROOT_DIR/app/src/main/cpp/whisper" -B "$WHISPER_BUILD" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK_DIR/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DWHISPER_ROOT="$WHISPER_DIR"
"$CMAKE_BIN" --build "$WHISPER_BUILD" --target whisper_jni -j "$NPROC"
cp "$WHISPER_BUILD/libwhisper_jni.so" "$OUT_DIR/libwhisper_jni.so"

echo "=== Building libllama_jni.so (arm64-v8a, android-26) ==="
LLAMA_BUILD="$ROOT_DIR/third_party/.build_llama_arm64"
"$CMAKE_BIN" -S "$ROOT_DIR/app/src/main/cpp/llama" -B "$LLAMA_BUILD" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK_DIR/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DLLAMA_ROOT="$LLAMA_DIR"
"$CMAKE_BIN" --build "$LLAMA_BUILD" --target llama_jni -j "$NPROC"
cp "$LLAMA_BUILD/libllama_jni.so" "$OUT_DIR/libllama_jni.so"

echo "=== Building libmt_onnx_jni.so (arm64-v8a, android-26) ==="
MT_BUILD="$ROOT_DIR/third_party/.build_mt_arm64"
"$CMAKE_BIN" -S "$ROOT_DIR/app/src/main/cpp/mt" -B "$MT_BUILD" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK_DIR/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release
"$CMAKE_BIN" --build "$MT_BUILD" --target mt_onnx_jni -j "$NPROC"
cp "$MT_BUILD/libmt_onnx_jni.so" "$OUT_DIR/libmt_onnx_jni.so"

STRIP_BIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
if [ -x "$STRIP_BIN" ]; then
  "$STRIP_BIN" --strip-unneeded "$OUT_DIR/libwhisper_jni.so" "$OUT_DIR/libllama_jni.so" "$OUT_DIR/libmt_onnx_jni.so"
fi

ls -lh "$OUT_DIR/libwhisper_jni.so" "$OUT_DIR/libllama_jni.so" "$OUT_DIR/libmt_onnx_jni.so"
