#!/bin/sh
# Builds the speech engine for Android with the NDK in $ANDROID_NDK_HOME (r27 or later) and a stable Rust:
#   android/build-native.sh [abi ...]      (default: arm64-v8a armeabi-v7a x86_64)
set -e
cd "$(dirname "$0")/native"
bin=$(echo "${ANDROID_NDK_HOME:?set it to the NDK folder}"/toolchains/llvm/prebuilt/*/bin)
for abi in ${*:-arm64-v8a armeabi-v7a x86_64}; do
  flags="-C link-arg=-Wl,-z,max-page-size=16384" # 16 KB pages: needed by newer phones
  case $abi in
    arm64-v8a)   target=aarch64-linux-android   cc=aarch64-linux-android24-clang ;;
    armeabi-v7a) target=armv7-linux-androideabi cc=armv7a-linux-androideabi24-clang
                 flags="$flags -C target-feature=+neon" ;;
    x86_64)      target=x86_64-linux-android    cc=x86_64-linux-android24-clang ;;
    *) echo "unknown ABI $abi"; exit 1 ;;
  esac
  rustup target add "$target" >/dev/null 2>&1 || true
  var=CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')
  env "${var}_LINKER=$bin/$cc" "${var}_RUSTFLAGS=$flags" \
    cargo build --release --target "$target"
  mkdir -p "../app/src/main/jniLibs/$abi"
  cp "target/$target/release/libsedanevis.so" "../app/src/main/jniLibs/$abi/"
done
