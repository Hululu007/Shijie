#!/bin/bash
# 用 CI 编好的混淆工具链在本机容器里编译 native 校验库（arm64 与 armv7a 各一份）
# 敏感段（密钥派生/白盒/RSA/VM）带混淆，AES 批量解密单独编译不混淆
set -euo pipefail

RUNTIME=/ndk/llvm/prebuilt/windows-x86_64/lib/clang/17/lib/linux
DEST=/w/build/ollvm/lib/clang/14.0.6/lib/linux
mkdir -p "$DEST/aarch64" "$DEST/arm"
cp -f "$RUNTIME"/libclang_rt.builtins-aarch64-android.a "$RUNTIME"/libclang_rt.builtins-arm-android.a \
      "$RUNTIME"/libunwind.a "$DEST"/ 2>/dev/null || true
cp -f "$RUNTIME"/aarch64/libunwind.a "$DEST/aarch64/" 2>/dev/null || true
cp -f "$RUNTIME"/arm/libunwind.a "$DEST/arm/" 2>/dev/null || true

CLANG=/w/build/ollvm/bin/clang-14
chmod +x "$CLANG"
NDK=/ndk/llvm/prebuilt/windows-x86_64
MATERIAL=/w/app-mobile/build/generated/mobileguard
CPP=/w/app-mobile/src/main/cpp

COMMON="-fPIC -O2 -fvisibility=hidden -fvisibility-inlines-hidden -std=c++17 -fno-exceptions -fno-rtti"
FLAGS="-mllvm -passes=sub,mba"

build() {
  local abi="$1" triple="$2" libdir="$3"
  local out="/w/app-mobile/src/main/jniLibs/$abi/libmobile_guard.so"
  mkdir -p "$(dirname "$out")"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON $FLAGS \
    -ffile-prefix-map=/w=. -c "$CPP/mobile_guard.cpp" -o "/tmp/guard_${abi}.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON \
    -ffile-prefix-map=/w=. -c "$CPP/guard_cipher.cpp" -o "/tmp/cipher_${abi}.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -shared -fuse-ld=lld \
    -Wl,-soname,libmobile_guard.so -Wl,--build-id=none -Wl,--exclude-libs,ALL \
    -Wl,--version-script="$CPP/guard.map" \
    -L "$NDK/sysroot/usr/lib/$libdir/26" -L "$NDK/sysroot/usr/lib/$libdir" \
    "$NDK/sysroot/usr/lib/$libdir/libc++_static.a" \
    -Wl,--start-group "$NDK/sysroot/usr/lib/$libdir/libc++abi.a" -Wl,--end-group \
    "/tmp/guard_${abi}.o" "/tmp/cipher_${abi}.o" -o "$out"
  echo "built $abi: $(stat -c %s "$out") bytes"
}

build arm64-v8a aarch64-linux-android26 aarch64-linux-android
build armeabi-v7a armv7a-linux-androideabi26 arm-linux-androideabi
