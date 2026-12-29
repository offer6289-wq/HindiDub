#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
NDK_DIR="${ANDROID_NDK_HOME:-$SDK_DIR/ndk/28.2.13676358}"
NDK_BIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin"
TINYASR_DIR="$ROOT_DIR/third_party/tinyasr"
TINYASR_COMMIT="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"

if [ ! -d "$TINYASR_DIR/.git" ]; then
  echo "Cloning dkaraush/tinyasr (pinned at $TINYASR_COMMIT)..."
  mkdir -p "$ROOT_DIR/third_party"
  git clone --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr.git "$TINYASR_DIR"
  git -C "$TINYASR_DIR" checkout "$TINYASR_COMMIT"
fi

echo "Building libtinyasr.a for aarch64-linux-android..."
cd "$TINYASR_DIR"

CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK_BIN/aarch64-linux-android26-clang" \
CC_aarch64_linux_android="$NDK_BIN/aarch64-linux-android26-clang" \
AR_aarch64_linux_android="$NDK_BIN/llvm-ar" \
cargo build --release --target aarch64-linux-android --features c-api

ls -lh "$TINYASR_DIR/target/aarch64-linux-android/release/libtinyasr.a"
