#!/bin/bash
# Build sing-box for Android (ARM32 and ARM64) with Cloudflare WARP support
#
# Бинарник кладётся в jniLibs как libsingbox.so: приложение исполняет его из
# nativeLibraryDir, потому что SELinux (execute_no_trans) запрещает запуск
# исполняемых файлов из files/ при targetSdk 35.
#
# NB: после пересборки бинарника подними BINARY_VERSION в SingBoxRunner.kt?
# Для jniLibs-пути версия не нужна (файл ставит установщик APK), но сделай
# reinstall APK на устройство, чтобы обновить libsingbox.so в nativeLibraryDir.
#
# Usage: ./build_singbox_android.sh [ndk_path]

set -e

SING_BOX_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JNILIBS_DIR="${SING_BOX_DIR}/android-tv/app/src/main/jniLibs"

# NDK path - can be passed as argument or use default
NDK_PATH="${1:-$HOME/Android/Sdk/ndk/26.1.10909125}"

if [ ! -d "$NDK_PATH" ]; then
    echo "NDK not found at $NDK_PATH"
    echo "Usage: $0 [ndk_path]"
    echo "Install NDK r26 or later via Android Studio SDK Manager"
    exit 1
fi

# Toolchain paths
TOOLCHAIN="${NDK_PATH}/toolchains/llvm/prebuilt/linux-x86_64"

mkdir -p "${JNILIBS_DIR}/armeabi-v7a" "${JNILIBS_DIR}/arm64-v8a"

# Build for ARM32 (armeabi-v7a) - Xiaomi Box S 3rd Gen
echo "Building for ARM32 (armeabi-v7a)..."
export CC="${TOOLCHAIN}/bin/armv7a-linux-androideabi21-clang"
export CXX="${TOOLCHAIN}/bin/armv7a-linux-androideabi21-clang++"
export GOOS=android
export GOARCH=arm
export GOARM=7
export CGO_ENABLED=1

cd "${SING_BOX_DIR}"
go build -tags "with_cloudflared with_gvisor with_wireguard" -o "${JNILIBS_DIR}/armeabi-v7a/libsingbox.so" ./cmd/sing-box

if [ -f "${JNILIBS_DIR}/armeabi-v7a/libsingbox.so" ]; then
    echo "✓ ARM32 build successful: ${JNILIBS_DIR}/armeabi-v7a/libsingbox.so"
    ls -lh "${JNILIBS_DIR}/armeabi-v7a/libsingbox.so"
else
    echo "✗ ARM32 build failed"
    exit 1
fi

# Build for ARM64 (arm64-v8a) - for future compatibility
echo "Building for ARM64 (arm64-v8a)..."
export CC="${TOOLCHAIN}/bin/aarch64-linux-android21-clang"
export CXX="${TOOLCHAIN}/bin/aarch64-linux-android21-clang++"
export GOOS=android
export GOARCH=arm64
export CGO_ENABLED=1

cd "${SING_BOX_DIR}"
go build -tags "with_cloudflared with_gvisor with_wireguard" -o "${JNILIBS_DIR}/arm64-v8a/libsingbox.so" ./cmd/sing-box

if [ -f "${JNILIBS_DIR}/arm64-v8a/libsingbox.so" ]; then
    echo "✓ ARM64 build successful: ${JNILIBS_DIR}/arm64-v8a/libsingbox.so"
    ls -lh "${JNILIBS_DIR}/arm64-v8a/libsingbox.so"
else
    echo "✗ ARM64 build failed"
    exit 1
fi

echo ""
echo "All done! Binaries ready in ${JNILIBS_DIR}:"
find "${JNILIBS_DIR}" -name libsingbox.so -exec ls -lh {} \;
echo ""
echo "Next: rebuild APK and reinstall it on the device."
