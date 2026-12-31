#!/usr/bin/env bash
# Builds the offline transcription library (libtinyasrjni.so, arm64) into the app.
# Needs the Android NDK (ANDROID_NDK_HOME or ANDROID_NDK_LATEST_HOME) and rustup.
# Source: https://github.com/dkaraush/tinyasr (Apache 2.0), at the commit below.
set -euo pipefail

REV=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
ROOT=$(cd "$(dirname "$0")/.." && pwd)
NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?set ANDROID_NDK_HOME}}
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

git -C "$WORK" init -q
git -C "$WORK" fetch -q --depth 1 https://github.com/dkaraush/tinyasr "$REV"
git -C "$WORK" checkout -q FETCH_HEAD
test "$(git -C "$WORK" rev-parse HEAD)" = "$REV"

rustup target add aarch64-linux-android
cargo build --release --features c-api --target aarch64-linux-android --manifest-path "$WORK/Cargo.toml"

OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT"
"$BIN/aarch64-linux-android29-clang" -shared -fPIC -O2 -Wall -Werror \
  -Wl,-z,max-page-size=16384 -I "$WORK/include" \
  "$ROOT/app/src/main/cpp/tinyasr_jni.c" \
  "$WORK/target/aarch64-linux-android/release/libtinyasr.a" \
  -lm -ldl -o "$OUT/libtinyasrjni.so"
"$BIN/llvm-strip" "$OUT/libtinyasrjni.so"
ls -l "$OUT/libtinyasrjni.so"
