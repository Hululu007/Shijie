#!/bin/bash
# 用混淆工具链编译 native 校验库（arm64 + armv7a）
#
# 混淆 pass 自带随机性，同一份源码两次编译结果不同；而 guard 哈希参与插件 AAD，
# 一变就要重封全部插件。所以按「源码 + 白盒头文件 + 工具链版本」的哈希缓存产物：
# 源码没变就复用同一份 .so，插件与版本号才能保持稳定。
#
# 路径可用环境变量覆盖，默认值对应 Docker 里的挂载布局：
#   KOREPLAY_REPO_ROOT    仓库根目录（默认 /w）
#   KOREPLAY_OLLVM_DIR    工具链目录（默认 $KOREPLAY_REPO_ROOT/build/ollvm）
#   KOREPLAY_NDK_TOOLCHAINS  NDK 的 toolchains 目录（默认 /ndk）
set -euo pipefail

ROOT=${KOREPLAY_REPO_ROOT:-/w}
OLLVM=${KOREPLAY_OLLVM_DIR:-$ROOT/build/ollvm}
TOOLCHAINS=${KOREPLAY_NDK_TOOLCHAINS:-/ndk}
HOST_TAG=${KOREPLAY_NDK_HOST_TAG:-}
if [ -z "$HOST_TAG" ]; then
  HOST_TAG=$(ls "$TOOLCHAINS/llvm/prebuilt" | head -n 1)
fi
NDK="$TOOLCHAINS/llvm/prebuilt/$HOST_TAG"
MATERIAL=$ROOT/app-mobile/build/generated/mobileguard
CPP=$ROOT/app-mobile/src/main/cpp
CLANG=$OLLVM/bin/clang-14
chmod +x "$CLANG"

# 工具链自带的运行时（builtins / unwind）来自 NDK，拷进工具链的 resource dir
RUNTIME=$NDK/lib/clang/17/lib/linux
DEST=$OLLVM/lib/clang/14.0.6/lib/linux
mkdir -p "$DEST/aarch64" "$DEST/arm"
for file in libclang_rt.builtins-aarch64-android.a libclang_rt.builtins-arm-android.a libunwind.a; do
  [ -f "$RUNTIME/$file" ] && cp -f "$RUNTIME/$file" "$DEST/"
done
for arch in aarch64 arm; do
  [ -f "$RUNTIME/$arch/libunwind.a" ] && cp -f "$RUNTIME/$arch/libunwind.a" "$DEST/$arch/"
done

COMMON="-fPIC -O2 -fvisibility=hidden -fvisibility-inlines-hidden -std=c++17 -fno-exceptions -fno-rtti"
FLAGS="-mllvm -passes=sub,mba"

# 缓存键：参与编译与材料生成的输入 + 工具链版本
TOOLCHAIN_ID=$("$CLANG" --version | head -n 1)
KEY=$(cat "$CPP/mobile_guard.cpp" "$CPP/guard_cipher.cpp" "$CPP/guard.map" \
          "$MATERIAL/guard_wb.h" "$MATERIAL/guard_material.h" 2>/dev/null \
      | sha256sum | cut -c1-16)
CACHE=$ROOT/build/ollvm-cache/$KEY
printf 'toolchain=%s\nkey=%s\n' "$TOOLCHAIN_ID" "$KEY" | sed 's/^/  /'

build() {
  local abi="$1" triple="$2" libdir="$3"
  local out=$ROOT/app-mobile/src/main/jniLibs/$abi/libmobile_guard.so
  mkdir -p "$(dirname "$out")"
  if [ -f "$CACHE/$abi/libmobile_guard.so" ]; then
    cp -f "$CACHE/$abi/libmobile_guard.so" "$out"
    echo "cached  $abi: $(stat -c %s "$out") bytes"
    return
  fi
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON $FLAGS \
    -ffile-prefix-map="$ROOT"=. -c "$CPP/mobile_guard.cpp" -o "/tmp/guard_$abi.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON \
    -ffile-prefix-map="$ROOT"=. -c "$CPP/guard_cipher.cpp" -o "/tmp/cipher_$abi.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -shared -fuse-ld=lld \
    -Wl,-soname,libmobile_guard.so -Wl,--build-id=none -Wl,--exclude-libs,ALL \
    -Wl,--version-script="$CPP/guard.map" \
    -L "$NDK/sysroot/usr/lib/$libdir/26" -L "$NDK/sysroot/usr/lib/$libdir" \
    "$NDK/sysroot/usr/lib/$libdir/libc++_static.a" \
    -Wl,--start-group "$NDK/sysroot/usr/lib/$libdir/libc++abi.a" -Wl,--end-group \
    "/tmp/guard_$abi.o" "/tmp/cipher_$abi.o" -o "$out"
  mkdir -p "$CACHE/$abi"
  cp -f "$out" "$CACHE/$abi/libmobile_guard.so"
  echo "built   $abi: $(stat -c %s "$out") bytes"
}

build arm64-v8a aarch64-linux-android26 aarch64-linux-android
build armeabi-v7a armv7a-linux-androideabi26 arm-linux-androideabi
